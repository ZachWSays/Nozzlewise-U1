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

	"fyne.io/systray"
)

type printer struct{ ID, Text string }
type news struct {
	Tip      string
	Printers []printer
	Awake    *bool
	// Only on Windows, where this program shows the notifications too.
	Toast *toast
	Gone  string
}

type button struct{ Text, Word string }
type toast struct {
	Tag, Title, Text, Open, Picture string
	Urgent                          bool
	Buttons                         []button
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

func main() {
	if begun() {
		return
	}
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
				if n.Toast != nil || n.Gone != "" {
					notice(n.Toast, n.Gone)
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
