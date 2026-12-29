package tailnet

import (
	"math"
	"os"
	"sort"
	"strconv"
	"strings"
)

// played is a print file the simulator pretends to print at its real speed, so that the 3D view has a nozzle to follow. SIM_GCODE names it.
type played struct {
	text []byte
	legs []leg
	long float64 // seconds
}

// leg is one straight move: when it ends, where, and up to where the file was read by then.
type leg struct {
	at, x, y, z, speed float64
	byte, tool         int
}

func play(file string) *played {
	b, err := os.ReadFile(file)
	if err != nil {
		return nil
	}
	p := &played{text: b}
	var l leg
	feed, n, step := 3000.0, 0, false
	add := func(sec float64) { l.at += sec; p.legs = append(p.legs, l) }
	for _, s := range strings.SplitAfter(string(b), "\n") {
		n += len(s)
		l.byte = n
		s, _, _ = strings.Cut(strings.TrimSpace(s), ";")
		w := strings.Fields(s)
		if len(w) == 0 {
			continue
		}
		if t, err := strconv.Atoi(strings.TrimPrefix(w[0], "T")); w[0][0] == 'T' && err == nil && t < 4 { // to the dock and back
			x, y := l.x, l.y
			l.x, l.y, l.speed = 60+float64(l.tool)*60, 270, 300
			add(math.Hypot(l.x-x, l.y-y) / 300)
			l.tool = t
			l.speed = 0
			add(1.5)
			l.x, l.speed = 60+float64(t)*60, 300
			add(0.5)
			continue
		}
		if w[0] == "G90" || w[0] == "G91" {
			step = w[0] == "G91"
		}
		if w[0] != "G1" && w[0] != "G0" {
			continue
		}
		x, y, z := l.x, l.y, l.z
		for _, a := range w[1:] {
			v, err := strconv.ParseFloat(a[1:], 64)
			if err != nil {
				continue
			}
			if i := strings.IndexByte("XYZ", a[0]); step && i >= 0 {
				v += []float64{x, y, z}[i]
			}
			switch a[0] {
			case 'X':
				l.x = v
			case 'Y':
				l.y = v
			case 'Z':
				l.z = v
			case 'F':
				feed = v
			}
		}
		if d := math.Hypot(math.Hypot(l.x-x, l.y-y), l.z-z); d > 0 {
			l.speed = feed / 60
			add(d / l.speed)
		}
	}
	p.long = l.at
	return p
}

// now says where the nozzle is after t seconds, and how far the file was read, which Klipper does a second or two ahead.
func (p *played) now(t float64) (x, y, z, speed float64, byte, tool int) {
	find := func(t float64) int {
		return min(sort.Search(len(p.legs), func(i int) bool { return p.legs[i].at >= t }), len(p.legs)-1)
	}
	i := find(t)
	b := p.legs[i]
	a := b
	if i > 0 {
		a = p.legs[i-1]
	}
	u := 1.0
	if b.at > a.at {
		u = min(1, max(0, (t-a.at)/(b.at-a.at)))
	}
	return a.x + (b.x-a.x)*u, a.y + (b.y-a.y)*u, a.z + (b.z-a.z)*u, b.speed, p.legs[find(t+1.5)].byte, b.tool
}
