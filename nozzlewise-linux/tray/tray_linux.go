package main

import (
	"time"

	"github.com/godbus/dbus/v5"
)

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

func begun() bool                  { return false }
func notice(t *toast, gone string) {}
