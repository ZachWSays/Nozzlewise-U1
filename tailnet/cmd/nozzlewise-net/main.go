// nozzlewise-net is the Tailscale side of the Linux app, in a process of its own.
//
// The phone app has this library inside it. On Linux the app starts this program and talks to it in lines of JSON:
// commands come in on standard input, answers and news go out on standard output. It ends when the app does.
package main

import (
	"bufio"
	"encoding/json"
	"fmt"
	"log"
	"os"
	"sync"

	"printdeck/tailnet"
)

type ask struct {
	ID      int    `json:"id"`
	Do      string `json:"do"`
	Dir     string `json:"dir"`
	Name    string `json:"name"`
	Control string `json:"control"`
}

type answer struct {
	ID    int    `json:"id"`
	Error string `json:"error,omitempty"`
	Text  string `json:"text,omitempty"`
	Port  int    `json:"port,omitempty"`
	Key   string `json:"key,omitempty"`
}

type out struct {
	mu sync.Mutex
	e  *json.Encoder
}

func (o *out) say(v any) { o.mu.Lock(); defer o.mu.Unlock(); o.e.Encode(v) }

// OnChange tells the app that the connection's state is another than before.
func (o *out) OnChange() { o.say(map[string]string{"news": "change"}) }

func main() {
	log.SetOutput(os.Stderr)
	o := &out{e: json.NewEncoder(os.Stdout)}
	os.Stdout = os.Stderr // nothing else may write between the answers
	var mu sync.Mutex
	var node *tailnet.Node
	in := bufio.NewScanner(os.Stdin)
	for in.Scan() {
		var a ask
		if err := json.Unmarshal(in.Bytes(), &a); err != nil {
			continue
		}
		if a.Do == "start" { // before anything else may be asked
			r := answer{ID: a.ID}
			n, err := tailnet.Start(a.Dir, a.Name, a.Control, o)
			if err != nil {
				r.Error = err.Error()
			} else {
				mu.Lock()
				node = n
				mu.Unlock()
				r.Port, r.Key = n.ProxyPort(), n.ProxyKey()
			}
			o.say(r)
			continue
		}
		go func() {
			r := answer{ID: a.ID}
			mu.Lock()
			n := node
			mu.Unlock()
			var err error
			if n == nil {
				err = fmt.Errorf("not started")
			} else {
				switch a.Do {
				case "status":
					r.Text = n.StatusJSON()
				case "discover":
					r.Text = n.DiscoverJSON()
				case "login":
					err = n.Login()
				case "logout":
					err = n.Logout()
				case "network":
					n.NetworkChanged()
				default:
					err = fmt.Errorf("unknown: %s", a.Do)
				}
			}
			if err != nil {
				r.Error = err.Error()
			}
			o.say(r)
		}()
	}
	mu.Lock()
	defer mu.Unlock()
	if node != nil {
		node.Close()
	}
}
