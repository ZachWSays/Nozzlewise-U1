package tailnet

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"net/url"
	"strings"
	"testing"
	"time"

	"tailscale.com/ipn/store/mem"
	"tailscale.com/net/netns"
	"tailscale.com/tailcfg"
	"tailscale.com/tsnet"
	"tailscale.com/tstest/integration"
	"tailscale.com/tstest/integration/testcontrol"
	"tailscale.com/types/logger"
)

type nop struct{ c chan struct{} }

func (n nop) OnChange() {
	select {
	case n.c <- struct{}{}:
	default:
	}
}

func control(t *testing.T, auth bool) (string, *testcontrol.Server) {
	netns.SetEnabled(false)
	t.Cleanup(func() { netns.SetEnabled(true) })
	c := &testcontrol.Server{
		DERPMap: integration.RunDERPAndSTUN(t, logger.Discard, "127.0.0.1"), RequireAuth: auth, AllOnline: true,
		DNSConfig: &tailcfg.DNSConfig{Proxied: true}, MagicDNSDomain: "tail-scale.ts.net", Logf: logger.Discard,
	}
	c.HTTPTestServer = httptest.NewUnstartedServer(c)
	c.HTTPTestServer.Start()
	t.Cleanup(c.HTTPTestServer.Close)
	return c.HTTPTestServer.URL, c
}

func printer(t *testing.T, ctl, name string, port int, h http.Handler) {
	s := &tsnet.Server{Dir: t.TempDir(), ControlURL: ctl, Hostname: name, Store: new(mem.Store), Ephemeral: true, Logf: logger.Discard, UserLogf: logger.Discard}
	t.Cleanup(func() { s.Close() })
	ctx, cancel := context.WithTimeout(context.Background(), 30*time.Second)
	defer cancel()
	if _, err := s.Up(ctx); err != nil {
		t.Fatal(err)
	}
	ln, err := s.Listen("tcp", fmt.Sprintf(":%d", port))
	if err != nil {
		t.Fatal(err)
	}
	go http.Serve(ln, h)
	nodes[name] = s
}

var nodes = map[string]*tsnet.Server{}

// printerAlso serves h on a second port of a printer that is already up.
func printerAlso(t *testing.T, name string, port int, h http.Handler) {
	ln, err := nodes[name].Listen("tcp", fmt.Sprintf(":%d", port))
	if err != nil {
		t.Fatal(err)
	}
	go http.Serve(ln, h)
}

func TestSignInDiscoverAndProxy(t *testing.T) {
	ctl, cs := control(t, false)
	printer(t, ctl, "lava", 80, http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Header.Get("Proxy-Authorization") != "" || r.Header.Get("X-Forwarded-For") != "" {
			t.Errorf("proxy headers leaked: %v", r.Header)
		}
		io.WriteString(w, `{"result":{"klippy_state":"ready","moonraker_version":"v1"}}`)
	}))
	printer(t, ctl, "secondpi", 7125, http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(401)
		io.WriteString(w, `{"error":{"code":401,"message":"Unauthorized"}}`)
	}))
	printer(t, ctl, "nas", 80, http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) { io.WriteString(w, "<html>") }))
	cs.RequireAuth = true

	ch := make(chan struct{}, 1)
	n, err := start(&tsnet.Server{Dir: t.TempDir(), ControlURL: ctl, Hostname: "printdeck", Logf: logger.Discard, UserLogf: logger.Discard}, nop{ch})
	if err != nil {
		t.Fatal(err)
	}
	defer n.Close()
	wait := func(what string, f func(status) bool) status {
		for i := 0; i < 300; i++ {
			if s := n.status(context.Background()); f(s) {
				return s
			}
			time.Sleep(100 * time.Millisecond)
		}
		t.Fatalf("timed out: %s; %s", what, n.StatusJSON())
		return status{}
	}
	s := wait("sign-in link", func(s status) bool { return s.AuthURL != "" })
	if s.State != "NeedsLogin" {
		t.Fatalf("state %s", s.State)
	}
	select {
	case <-ch:
	default:
		t.Error("listener was never told")
	}
	if !cs.CompleteAuth(s.AuthURL) {
		t.Fatal("auth not completed")
	}
	wait("running", func(s status) bool { return s.State == "Running" && len(s.Peers) == 3 })

	var f []found
	json.Unmarshal([]byte(n.DiscoverJSON()), &f)
	if len(f) != 2 || f[0].Name != "secondpi" || !f[0].NeedsAuth || f[0].Port != 7125 || f[1].Name != "lava" || f[1].Port != 80 || f[1].NeedsAuth {
		t.Fatalf("found %+v", f)
	}

	pu, _ := url.Parse(fmt.Sprintf("http://printdeck:%s@127.0.0.1:%d", n.ProxyKey(), n.ProxyPort()))
	get := func(p *url.URL, u string) (int, string) {
		c := &http.Client{Transport: &http.Transport{Proxy: http.ProxyURL(p)}, Timeout: 20 * time.Second}
		res, err := c.Get(u)
		if err != nil {
			t.Fatal(err)
		}
		defer res.Body.Close()
		b, _ := io.ReadAll(res.Body)
		return res.StatusCode, string(b)
	}
	if c, b := get(pu, "http://"+f[1].IP+"/server/info"); c != 200 || !strings.Contains(b, "ready") {
		t.Fatal(c, b)
	}
	bad := *pu
	bad.User = url.UserPassword("printdeck", "nope")
	if c, _ := get(&bad, "http://"+f[1].IP+"/server/info"); c != 407 {
		t.Fatalf("wrong key got %d", c)
	}
	n.NetworkChanged()
	if c, _ := get(pu, "http://"+f[1].IP+":80/"); c != 200 {
		t.Fatal("after network change", c)
	}
	if c, _ := get(pu, "http://"+f[1].IP+":9999/"); c != 502 {
		t.Fatalf("closed port got %d", c)
	}
}
