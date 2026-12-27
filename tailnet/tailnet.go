// Package tailnet embeds a Tailscale node inside the PrintDeck Android app.
//
// The app joins the user's tailnet as its own device (no system VPN needed) and
// reaches printers through a small HTTP proxy that listens on loopback only and
// demands a random per-run key.
package tailnet

import (
	"context"
	"crypto/rand"
	"crypto/subtle"
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log"
	"net"
	"net/http"
	"net/http/httputil"
	"os"
	"sort"
	"strings"
	"sync"
	"time"

	"tailscale.com/envknob"
	_ "tailscale.com/feature/androidbin" // interface list, DNS and CA roots inside Android's sandbox
	"tailscale.com/ipn"
	"tailscale.com/tsnet"
)

// Listener is told whenever the connection state changes, so the app can refresh.
type Listener interface {
	OnChange()
}

// Node is a running embedded Tailscale node.
type Node struct {
	srv    *tsnet.Server
	ln     net.Listener
	proxy  *http.Server
	key    string
	tr     *http.Transport
	cancel context.CancelFunc
	ctx    context.Context
	once   sync.Once
}

// Start joins the tailnet. dir keeps the node's identity between runs.
// controlURL is empty for Tailscale itself, or a Headscale address.
func Start(dir, hostname, controlURL string, l Listener) (*Node, error) {
	envknob.SetNoLogsNoSupport() // do not upload connection logs
	// An Android app has no home, temp or log directory of its own, and the library panics without one.
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return nil, err
	}
	for _, k := range []string{"TS_LOGS_DIR", "HOME", "TMPDIR"} {
		os.Setenv(k, dir)
	}
	srv := &tsnet.Server{
		Dir:        dir,
		Hostname:   hostname,
		ControlURL: controlURL,
		Logf:       func(string, ...any) {},
		UserLogf:   func(f string, a ...any) { log.Printf("tailnet: "+f, a...) },
	}
	return start(srv, l)
}

func start(srv *tsnet.Server, l Listener) (*Node, error) {
	if err := srv.Start(); err != nil {
		srv.Close()
		return nil, err
	}
	b := make([]byte, 24)
	if _, err := rand.Read(b); err != nil {
		return nil, err
	}
	ctx, cancel := context.WithCancel(context.Background())
	n := &Node{srv: srv, key: hex.EncodeToString(b), ctx: ctx, cancel: cancel}
	n.tr = &http.Transport{
		DialContext:           srv.Dial,
		MaxIdleConnsPerHost:   6,
		IdleConnTimeout:       60 * time.Second,
		ResponseHeaderTimeout: 60 * time.Second,
		DisableCompression:    true,
	}
	ln, err := net.Listen("tcp4", "127.0.0.1:0")
	if err != nil {
		cancel()
		srv.Close()
		return nil, err
	}
	n.ln = ln
	n.proxy = &http.Server{Handler: http.HandlerFunc(n.serveProxy), ReadHeaderTimeout: 20 * time.Second}
	go n.proxy.Serve(ln)
	if l != nil {
		go n.watch(l)
	}
	return n, nil
}

func (n *Node) watch(l Listener) {
	for n.ctx.Err() == nil {
		lc, err := n.srv.LocalClient()
		if err == nil {
			w, err := lc.WatchIPNBus(n.ctx, ipn.NotifyInitialState)
			if err == nil {
				for {
					m, err := w.Next()
					if err != nil {
						break
					}
					if m.State != nil || m.BrowseToURL != nil || m.LoginFinished != nil || m.ErrMessage != nil {
						l.OnChange()
					}
				}
				w.Close()
			}
		}
		select {
		case <-n.ctx.Done():
		case <-time.After(2 * time.Second):
		}
	}
}

// ProxyPort is the loopback port of the HTTP proxy.
func (n *Node) ProxyPort() int { return n.ln.Addr().(*net.TCPAddr).Port }

// ProxyKey is the password (user "printdeck") the proxy requires.
func (n *Node) ProxyKey() string { return n.key }

type peer struct {
	Name   string `json:"name"`
	IP     string `json:"ip"`
	OS     string `json:"os"`
	Online bool   `json:"online"`
}

type status struct {
	State   string `json:"state"`
	AuthURL string `json:"authUrl"`
	Self    string `json:"self"`
	IP      string `json:"ip"`
	Account string `json:"account"`
	Expiry  int64  `json:"expiry"` // unix seconds, 0 if the key does not expire
	Peers   []peer `json:"peers"`
	Error   string `json:"error,omitempty"`
}

func (n *Node) status(ctx context.Context) status {
	out := status{State: "Starting", Peers: []peer{}}
	lc, err := n.srv.LocalClient()
	if err != nil {
		out.Error = err.Error()
		return out
	}
	st, err := lc.Status(ctx)
	if err != nil {
		out.Error = err.Error()
		return out
	}
	out.State, out.AuthURL = st.BackendState, st.AuthURL
	if st.Self != nil {
		out.Self = strings.TrimSuffix(st.Self.DNSName, ".")
		if u, ok := st.User[st.Self.UserID]; ok {
			out.Account = u.LoginName
		}
		if st.Self.KeyExpiry != nil {
			out.Expiry = st.Self.KeyExpiry.Unix()
		}
	}
	if len(st.TailscaleIPs) > 0 {
		out.IP = st.TailscaleIPs[0].String()
	}
	for _, p := range st.Peer {
		if len(p.TailscaleIPs) == 0 {
			continue
		}
		name, _, _ := strings.Cut(p.DNSName, ".")
		if name == "" {
			name = p.HostName
		}
		out.Peers = append(out.Peers, peer{Name: name, IP: p.TailscaleIPs[0].String(), OS: p.OS, Online: p.Online})
	}
	sort.Slice(out.Peers, func(i, j int) bool { return out.Peers[i].Name < out.Peers[j].Name })
	return out
}

// StatusJSON reports connection state, sign-in link and the devices on the tailnet.
func (n *Node) StatusJSON() string {
	ctx, cancel := context.WithTimeout(n.ctx, 10*time.Second)
	defer cancel()
	b, _ := json.Marshal(n.status(ctx))
	return string(b)
}

// Login asks for a fresh sign-in link, delivered through StatusJSON.
func (n *Node) Login() error {
	lc, err := n.srv.LocalClient()
	if err != nil {
		return err
	}
	return lc.StartLoginInteractive(n.ctx)
}

// Logout removes this phone from the tailnet.
func (n *Node) Logout() error {
	lc, err := n.srv.LocalClient()
	if err != nil {
		return err
	}
	ctx, cancel := context.WithTimeout(n.ctx, 15*time.Second)
	defer cancel()
	return lc.Logout(ctx)
}

// NetworkChanged tells Tailscale the phone moved between Wi-Fi and mobile data.
func (n *Node) NetworkChanged() {
	n.tr.CloseIdleConnections()
	if m, ok := n.srv.Sys().NetMon.GetOK(); ok {
		m.InjectEvent()
	}
}

// Close shuts the node down without signing out.
func (n *Node) Close() {
	n.once.Do(func() {
		n.cancel()
		n.proxy.Close()
		n.tr.CloseIdleConnections()
		n.srv.Close()
	})
}

type found struct {
	Name      string `json:"name"`
	IP        string `json:"ip"`
	Port      int    `json:"port"`
	NeedsAuth bool   `json:"needsAuth"`
}

// DiscoverJSON looks for Moonraker (Klipper's API) on every online device in the tailnet.
func (n *Node) DiscoverJSON() string {
	ctx, cancel := context.WithTimeout(n.ctx, 25*time.Second)
	defer cancel()
	st := n.status(ctx)
	var (
		mu  sync.Mutex
		wg  sync.WaitGroup
		out = []found{}
		sem = make(chan struct{}, 16)
	)
	for _, p := range st.Peers {
		if !p.Online || p.OS == "android" || p.OS == "iOS" {
			continue
		}
		wg.Add(1)
		go func() {
			defer wg.Done()
			sem <- struct{}{}
			defer func() { <-sem }()
			for _, port := range []int{7125, 80} {
				if ok, auth := n.probe(ctx, p.IP, port); ok {
					mu.Lock()
					out = append(out, found{p.Name, p.IP, port, auth})
					mu.Unlock()
					return
				}
			}
		}()
	}
	wg.Wait()
	sort.Slice(out, func(i, j int) bool { return out[i].Name < out[j].Name })
	b, _ := json.Marshal(out)
	return string(b)
}

func (n *Node) probe(ctx context.Context, ip string, port int) (ok, needsAuth bool) {
	ctx, cancel := context.WithTimeout(ctx, 8*time.Second)
	defer cancel()
	url := "http://" + net.JoinHostPort(ip, fmt.Sprint(port)) + "/server/info"
	req, err := http.NewRequestWithContext(ctx, "GET", url, nil)
	if err != nil {
		return false, false
	}
	res, err := n.tr.RoundTrip(req)
	if err != nil {
		return false, false
	}
	defer res.Body.Close()
	body, _ := io.ReadAll(io.LimitReader(res.Body, 64<<10))
	var r struct {
		Result struct {
			Klippy  *string `json:"klippy_state"`
			Version *string `json:"moonraker_version"`
		} `json:"result"`
		Error *struct {
			Code int `json:"code"`
		} `json:"error"`
	}
	if json.Unmarshal(body, &r) != nil {
		return false, false
	}
	if r.Result.Klippy != nil || r.Result.Version != nil {
		return true, false
	}
	if res.StatusCode == http.StatusUnauthorized && r.Error != nil && r.Error.Code == 401 {
		return true, true
	}
	return false, false
}

func (n *Node) authorized(r *http.Request) bool {
	h, ok := strings.CutPrefix(r.Header.Get("Proxy-Authorization"), "Basic ")
	if !ok {
		return false
	}
	raw, err := base64.StdEncoding.DecodeString(h)
	if err != nil {
		return false
	}
	return subtle.ConstantTimeCompare(raw, []byte("printdeck:"+n.key)) == 1
}

func (n *Node) serveProxy(w http.ResponseWriter, r *http.Request) {
	if !n.authorized(r) {
		w.Header().Set("Proxy-Authenticate", `Basic realm="printdeck"`)
		http.Error(w, "proxy key required", http.StatusProxyAuthRequired)
		return
	}
	if r.Method == http.MethodConnect {
		n.serveConnect(w, r)
		return
	}
	if r.URL.Host == "" || r.URL.Scheme != "http" {
		http.Error(w, "absolute http URL required", http.StatusBadRequest)
		return
	}
	rp := &httputil.ReverseProxy{
		Rewrite:       func(p *httputil.ProxyRequest) { p.Out.Host = p.In.URL.Host },
		Transport:     n.tr,
		FlushInterval: -1, // camera streams must not be buffered
		ErrorLog:      log.New(io.Discard, "", 0),
		ErrorHandler: func(w http.ResponseWriter, _ *http.Request, err error) {
			if !errors.Is(err, context.Canceled) {
				w.Header().Set("X-PrintDeck-Unreachable", "1")
				w.WriteHeader(http.StatusBadGateway)
				io.WriteString(w, err.Error())
			}
		},
	}
	rp.ServeHTTP(w, r)
}

func (n *Node) serveConnect(w http.ResponseWriter, r *http.Request) {
	ctx, cancel := context.WithTimeout(r.Context(), 20*time.Second)
	up, err := n.srv.Dial(ctx, "tcp", r.Host)
	cancel()
	if err != nil {
		http.Error(w, err.Error(), http.StatusBadGateway)
		return
	}
	defer up.Close()
	hj, ok := w.(http.Hijacker)
	if !ok {
		return
	}
	c, buf, err := hj.Hijack()
	if err != nil {
		return
	}
	defer c.Close()
	io.WriteString(c, "HTTP/1.1 200 Connection established\r\n\r\n")
	done := make(chan struct{}, 2)
	go func() { io.Copy(up, buf); done <- struct{}{} }()
	go func() { io.Copy(c, up); done <- struct{}{} }()
	<-done
}
