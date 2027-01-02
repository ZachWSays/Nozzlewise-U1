package main

import (
	"encoding/xml"
	"fmt"
	"net"
	"net/url"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"strings"
	"sync"
	"syscall"
	"time"
	"unsafe"

	"github.com/go-ole/go-ole"
)

var (
	kernel = syscall.NewLazyDLL("kernel32.dll")
	user   = syscall.NewLazyDLL("user32.dll")
)

// edition is what the installer calls this edition, for its folder, its kind of link and its name towards Windows' notifications. The build sets it.
var edition = "nozzlewise"

func app() string { return edition }

// begun is for a click on a notification. Windows opens the link behind it, such as nozzlewise:<word>, with this program,
// which passes the word on to the app. A word the app doesn't know does nothing but open its window, so a link on a web page can do no more.
func begun() bool {
	if len(os.Args) < 3 || os.Args[1] != "--hit" {
		return false
	}
	_, word, _ := strings.Cut(os.Args[2], ":")
	word = strings.Trim(word, "/")
	if len(word) > 50 {
		word = ""
	}
	user.NewProc("AllowSetForegroundWindow").Call(^uintptr(0))
	if door, err := os.ReadFile(filepath.Join(os.Getenv("LOCALAPPDATA"), app(), "data", "door")); err == nil { // see Door in Desk.kt
		port, secret, _ := strings.Cut(string(door), " ")
		if c, err := net.DialTimeout("tcp4", "127.0.0.1:"+port, 2*time.Second); err == nil {
			defer c.Close()
			c.Write([]byte(secret + " hit " + word))
			return true
		}
	}
	me, _ := os.Executable() // in <the app>\app\resources
	exec.Command(filepath.Join(filepath.Dir(me), "..", "..", app()+".exe")).Start()
	return true
}

func watch() { say("here") } // Windows always has one

var stay chan bool

// awake keeps the screen on, or lets it go dark again. Windows goes by the thread that asked, so that one stays.
func awake(on bool) {
	if stay == nil {
		stay = make(chan bool)
		go func() {
			runtime.LockOSThread()
			for b := range stay {
				f := uintptr(0x80000000) // from now on
				if b {
					f |= 1 | 2 // the computer and its screen
				}
				kernel.NewProc("SetThreadExecutionState").Call(f)
			}
		}()
	}
	stay <- on
}

func esc(s string) string {
	var b strings.Builder
	xml.EscapeText(&b, []byte(s))
	return b.String()
}

// page is the notification the way Windows wants it written.
func page(t *toast) string {
	to := func(w string) string { return `activationType="protocol" launch="` + app() + ":" + esc(w) + `"` }
	var b strings.Builder
	b.WriteString("<toast " + to(t.Open))
	if t.Urgent {
		b.WriteString(` scenario="reminder"`) // stays until someone has seen it
	}
	b.WriteString(`><visual><binding template="ToastGeneric"><text>` + esc(t.Title) + "</text><text>" + esc(t.Text) + "</text>")
	if t.Picture != "" {
		u := url.URL{Scheme: "file", Path: "/" + filepath.ToSlash(t.Picture)}
		b.WriteString(`<image placement="hero" src="` + esc(u.String()) + `"/>`)
	}
	b.WriteString("</binding></visual>")
	bs := t.Buttons
	if t.Urgent && len(bs) == 0 { // one that stays needs a button
		bs = []button{{"Open", t.Open}}
	}
	if len(bs) > 0 {
		b.WriteString("<actions>")
		for _, x := range bs {
			b.WriteString(`<action content="` + esc(x.Text) + `" activationType="protocol" arguments="` + app() + ":" + esc(x.Word) + `"/>`)
		}
		b.WriteString("</actions>")
	}
	b.WriteString("</toast>")
	return b.String()
}

// call uses the n-th function of a Windows object.
func call(o *ole.IInspectable, n int, a ...uintptr) error {
	f := *(*uintptr)(unsafe.Add(unsafe.Pointer(o.RawVTable), uintptr(n)*unsafe.Sizeof(uintptr(0))))
	r, _, _ := syscall.SyscallN(f, append([]uintptr{uintptr(unsafe.Pointer(o))}, a...)...)
	if int32(r) < 0 {
		return ole.NewError(r)
	}
	return nil
}
func as(o *ole.IInspectable, id string) (*ole.IInspectable, error) {
	d, err := o.QueryInterface(ole.NewGUID(id))
	return (*ole.IInspectable)(unsafe.Pointer(d)), err
}
func text(s string) uintptr { h, _ := ole.NewHString(s); return uintptr(h) }

const maker = "Windows.UI.Notifications.ToastNotificationManager"

func show(t *toast) error {
	doc, err := ole.RoActivateInstance("Windows.Data.Xml.Dom.XmlDocument")
	if err != nil {
		return err
	}
	io, err := as(doc, "6CD0E74E-EE65-4489-9EBF-CA43E87BA637")
	if err != nil {
		return err
	}
	if err = call(io, 6, text(page(t))); err != nil {
		return err
	}
	x, err := as(doc, "F7F3A506-1E87-42D6-BCFB-B8C809FA5494")
	if err != nil {
		return err
	}
	f, err := ole.RoGetActivationFactory("Windows.UI.Notifications.ToastNotification", ole.NewGUID("04124B20-82C6-4229-B109-FD9ED4662B53"))
	if err != nil {
		return err
	}
	var n, shower *ole.IInspectable
	if err = call(f, 6, uintptr(unsafe.Pointer(x)), uintptr(unsafe.Pointer(&n))); err != nil {
		return err
	}
	if two, e := as(n, "9DFB9FD1-143A-490E-90BF-B9FBA7132DE7"); e == nil { // by its tag a newer one takes its place
		call(two, 6, text(t.Tag))
		call(two, 8, text("n"))
	}
	m, err := ole.RoGetActivationFactory(maker, ole.NewGUID("50AC103F-D235-4598-BBEF-98FE4D1A3AD4"))
	if err != nil {
		return err
	}
	if err = call(m, 7, text(app()), uintptr(unsafe.Pointer(&shower))); err != nil {
		return err
	}
	return call(shower, 6, uintptr(unsafe.Pointer(n)))
}

func hide(tag string) error {
	m, err := ole.RoGetActivationFactory(maker, ole.NewGUID("7AB93C52-0E48-4750-BA9D-1A4113981847"))
	if err != nil {
		return err
	}
	var h *ole.IInspectable
	if err = call(m, 6, uintptr(unsafe.Pointer(&h))); err != nil {
		return err
	}
	return call(h, 8, text(tag), text("n"), text(app()))
}

var (
	work chan func() error
	once sync.Once
)

// notice shows a notification or takes one back.
func notice(t *toast, gone string) {
	once.Do(func() {
		work = make(chan func() error, 64)
		go func() {
			runtime.LockOSThread()
			ole.RoInitialize(1)
			for f := range work {
				if err := f(); err != nil {
					say(fmt.Sprint("trouble notification: ", strings.ReplaceAll(err.Error(), "\n", " ")))
				}
			}
		}()
	})
	if t != nil {
		work <- func() error { return show(t) }
	} else {
		work <- func() error { return hide(gone) }
	}
}
