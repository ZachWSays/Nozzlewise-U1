// nozzlewise-tray shows Nozzlewise's icon in the desktop's tray. The app starts it and tells it what to show, one line of JSON
// at a time: {"tip": "...", "printers": [{"id": "...", "text": "..."}]}, or {"awake": true} to keep the screen on. It answers with a word a line: open, quit, "printer <id>",
// and here or gone, for whether the desktop has a tray at all. It ends when the app does.
package main

import (
	"bufio"
	"encoding/json"
	"fmt"
	"os"
	"sync"
	"time"

	"fyne.io/systray"
	"github.com/godbus/dbus/v5"
)

type printer struct{ ID, Text string }
type news struct {
	Tip      string
	Printers []printer
	Awake    *bool
}

var out sync.Mutex

func say(s string) { out.Lock(); defer out.Unlock(); fmt.Println(s) }

func on(m *systray.MenuItem, word string) {
	go func() {
		for range m.ClickedCh {
			say(word)
		}
	}()
}

// menu builds the menu anew for these printers and gives their lines.
func menu(ps []printer) []*systray.MenuItem {
	systray.ResetMenu()
	on(systray.AddMenuItem("Open Nozzlewise", ""), "open")
	var lines []*systray.MenuItem
	if len(ps) > 0 {
		systray.AddSeparator()
	}
	for _, p := range ps {
		m := systray.AddMenuItem(p.Text, "")
		on(m, "printer "+p.ID)
		lines = append(lines, m)
	}
	systray.AddSeparator()
	on(systray.AddMenuItem("Quit", ""), "quit")
	return lines
}

func same(a, b []printer) bool {
	if len(a) != len(b) {
		return false
	}
	for i := range a {
		if a[i].ID != b[i].ID {
			return false
		}
	}
	return true
}

// watch says whether there is a tray. Fedora's usual desktop has none without an extension.
func watch() {
	was := ""
	for ; ; time.Sleep(5 * time.Second) {
		now := "gone"
		if c, err := dbus.SessionBus(); err == nil {
			const w = "org.kde.StatusNotifierWatcher"
			var has bool
			if c.BusObject().Call("org.freedesktop.DBus.NameHasOwner", 0, w).Store(&has) == nil && has {
				now = "here"
				if v, err := c.Object(w, "/StatusNotifierWatcher").GetProperty(w + ".IsStatusNotifierHostRegistered"); err == nil {
					if b, ok := v.Value().(bool); ok && !b {
						now = "gone"
					}
				}
			}
		}
		if now != was {
			say(now)
			was = now
		}
	}
}

// asks are the ways to keep the screen on, and their undoing. GNOME, Cinnamon and MATE know the first, others the second.
// 8 is "don't mark the session as idle", which is what turns the screen off, locks it and puts the computer to sleep.
var asks = []struct {
	name, path, on, off string
	args                []any
}{
	{"org.gnome.SessionManager", "/org/gnome/SessionManager", "Inhibit", "Uninhibit", []any{"nozzlewise", uint32(0), "Watching the printer", uint32(8)}},
	{"org.freedesktop.ScreenSaver", "/org/freedesktop/ScreenSaver", "Inhibit", "UnInhibit", []any{"nozzlewise", "Watching the printer"}},
}
var free func()

// awake keeps the screen on, or lets it go dark again. The desktop also lets go when this program ends.
func awake(on bool) {
	if free != nil {
		free()
		free = nil
	}
	c, err := dbus.SessionBus()
	if !on || err != nil {
		return
	}
	for _, a := range asks {
		o := c.Object(a.name, dbus.ObjectPath(a.path))
		var cookie uint32
		if o.Call(a.name+"."+a.on, 0, a.args...).Store(&cookie) == nil {
			free = func() { o.Call(a.name+"."+a.off, 0, cookie) }
			return
		}
	}
}

func main() {
	icon, err := os.ReadFile(os.Args[1])
	if err != nil {
		fmt.Fprintln(os.Stderr, err)
		os.Exit(1)
	}
	name := "Nozzlewise"
	if len(os.Args) > 2 {
		name = os.Args[2]
	}
	systray.SetOnTapped(func() { say("open") })
	systray.Run(func() {
		systray.SetIcon(icon)
		systray.SetTitle(name)
		systray.SetTooltip(name)
		menu(nil)
		go watch()
		go func() {
			var had news
			var lines []*systray.MenuItem
			in := bufio.NewScanner(os.Stdin)
			in.Buffer(nil, 1<<20)
			for in.Scan() {
				var n news
				if json.Unmarshal(in.Bytes(), &n) != nil {
					continue
				}
				if n.Awake != nil {
					awake(*n.Awake)
					continue
				}
				if !same(n.Printers, had.Printers) {
					lines = menu(n.Printers)
				} else {
					for i, p := range n.Printers {
						if p != had.Printers[i] {
							lines[i].SetTitle(p.Text)
						}
					}
				}
				if n.Tip != had.Tip {
					systray.SetTooltip(n.Tip)
				}
				had = n
			}
			systray.Quit()
		}()
	}, func() {})
}
