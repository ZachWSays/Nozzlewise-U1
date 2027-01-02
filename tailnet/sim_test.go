package tailnet

import (
	"bytes"
	"crypto/sha256"
	"encoding/json"
	"fmt"
	"image"
	"image/color"
	"image/draw"
	"image/jpeg"
	"image/png"
	"io"
	"math"
	"mime/multipart"
	"net/http"
	"os"
	"strconv"
	"strings"
	"sync"
	"testing"
	"time"
)

// TestSimulatedPrinters runs a private tailnet with a pretend Snapmaker U1 and Creator Pro on it,
// for trying the app in an emulator. Set SIM=1 to run it; it prints what to forward with adb.
//
//	SIM=1 SIM_PHOTOS=review.png go test -run Simulated -timeout 4h
func TestSimulatedPrinters(t *testing.T) {
	if os.Getenv("SIM") == "" {
		t.Skip("set SIM=1 to run the simulated printers")
	}
	ctl, cs := control(t, false)
	good, bad := photos(t)
	u1 := &sim{name: "lava", state: "standby", target: 0, cam: good, u1: true, spool: "PCTG"}
	ff := &sim{name: "secondpi", state: "standby", cam: good, locked: true}
	if f := os.Getenv("SIM_GCODE"); f != "" {
		u1.play = play(f)
		ff.play = play(os.Getenv("SIM_GCODE2"))
	}
	printer(t, ctl, "lava", 80, u1)
	printer(t, ctl, "secondpi", 7125, ff)
	printerAlso(t, "secondpi", 80, ff)
	if os.Getenv("SIM_LOCAL") != "" { // also without the tailnet, for tests on this computer
		go http.ListenAndServe("127.0.0.1:8901", u1)
		go http.ListenAndServe("127.0.0.1:8902", ff)
	}
	cs.RequireAuth = true
	cs.DERPMap.Regions[1].Nodes[0].STUNPort = -1
	derp := cs.DERPMap.Regions[1].Nodes[0].DERPPort
	http.HandleFunc("/approve", func(w http.ResponseWriter, r *http.Request) { fmt.Fprintln(w, cs.CompleteAuth(r.FormValue("url"))) })
	http.HandleFunc("/sim", func(w http.ResponseWriter, r *http.Request) {
		s := u1
		if r.FormValue("p") == "ff" {
			s = ff
		}
		s.mu.Lock()
		defer s.mu.Unlock()
		if v := r.FormValue("state"); v != "" {
			s.set(v)
		}
		switch r.FormValue("cam") {
		case "bad":
			s.cam = bad
		case "good":
			s.cam = good
		}
		if r.Form.Has("dragon") {
			s.dragon = r.FormValue("dragon")
		}
		if v := r.FormValue("hot"); v != "" {
			fmt.Sscan(v, &s.target)
		}
		if v := r.FormValue("plug"); v != "" {
			s.noPower, s.dead = v == "off", v == "off"
		}
		if v := r.FormValue("mode"); v != "" {
			fmt.Sscan(v, &s.mode)
		}
		if v := r.FormValue("klippy"); v != "" {
			s.klippy = v
		}
		if r.Form.Has("locked") {
			s.locked = r.FormValue("locked") == "1"
		}
		if v := r.FormValue("spool"); v != "" { // what is loaded at the U1's first nozzle
			s.spool = v
		}
		if v := r.FormValue("map"); v != "" { // where an earlier print sent each filament, such as 0,0,0,0
			s.tools = nil
			for _, f := range strings.Split(v, ",") {
				n := 0
				fmt.Sscan(f, &n)
				s.tools = append(s.tools, n)
			}
		}
		if v := r.FormValue("refuse"); v != "" { // what an upload is answered with: full or damaged
			s.refuse = v
		}
		if r.Form.Has("z") { // a height other than the print's own, as when the end code lowers the bed
			s.z = 0
			fmt.Sscan(r.FormValue("z"), &s.z)
		}
		if v := r.FormValue("progress"); v != "" {
			fmt.Sscan(v, &s.base)
			s.since = time.Now()
		}
		fmt.Fprintln(w, "ok", strings.Join(s.log, " | "))
	})
	// A stand-in for Govee's cloud with one plug per printer. Any key but "bad" works.
	plugs := map[string]*sim{"AA:01": u1, "AA:02": ff}
	http.HandleFunc("/router/api/v1/", func(w http.ResponseWriter, r *http.Request) {
		if r.Header.Get("Govee-API-Key") == "bad" {
			w.WriteHeader(401)
			return
		}
		type m = map[string]any
		sw := func(v int) []m {
			return []m{{"type": "devices.capabilities.online", "instance": "online", "state": m{"value": true}}, {"type": "devices.capabilities.on_off", "instance": "powerSwitch", "state": m{"value": v}}}
		}
		if strings.HasSuffix(r.URL.Path, "/devices") {
			json.NewEncoder(w).Encode(m{"code": 200, "data": []m{{"sku": "H5083", "device": "AA:01", "deviceName": "Snapmaker plug", "type": "devices.types.socket", "capabilities": sw(1)}, {"sku": "H5083", "device": "AA:02", "deviceName": "Flashforge plug", "type": "devices.types.socket", "capabilities": sw(1)}}})
			return
		}
		var b struct {
			Payload struct {
				Device     string
				Capability struct{ Value int }
			}
		}
		json.NewDecoder(r.Body).Decode(&b)
		s := plugs[b.Payload.Device]
		s.mu.Lock()
		defer s.mu.Unlock()
		if strings.HasSuffix(r.URL.Path, "/control") {
			fmt.Printf("GOVEE %s -> %d (computer still up: %v)\n", s.name, b.Payload.Capability.Value, !s.dead)
			s.noPower = b.Payload.Capability.Value == 0
			s.dead = true
			if !s.noPower {
				time.AfterFunc(25*time.Second, func() { s.mu.Lock(); s.dead = s.noPower; s.set("standby"); s.klippy = ""; s.mu.Unlock() })
			}
		}
		json.NewEncoder(w).Encode(m{"code": 200, "payload": m{"capabilities": sw(map[bool]int{true: 0, false: 1}[s.noPower])}})
	})
	fmt.Printf("SIM control=%s derp=%d\n", ctl, derp)
	t.Fatal(http.ListenAndServe("127.0.0.1:8899", nil))
}

var began = time.Now()

type sim struct {
	kept           map[string]any // Moonraker's own storage, where the phones share what they know
	spool          string
	z              float64
	noPower, dead  bool
	filter         float64
	dragon         string
	mu             sync.Mutex
	name, state    string
	klippy         string
	file           string
	target         float64
	base           float64
	since          time.Time
	cam            image.Image
	u1, locked     bool
	log            []string
	n              int
	speed, zoff    float64
	exhaust, inner float64
	jobs           int
	jobStatus      string
	skipped        []string
	mode           int
	led            map[string][]float64
	tools          []int      // the U1's extruder_map_table
	sizes          [4]float64 // of its nozzles; 0 is the usual 0.4
	flows          [4]string  // standard, unless it says high_flow
	ahead          [3]bool    // bed leveling, flow calibration and timelapse for the next print
	used           [4]bool
	refuse         string
	sent           []map[string]any // uploaded files
	cal            calibration
	play           *played
}

func (s *sim) set(v string) {
	p := s.progress()
	was := s.state == "printing" || s.state == "paused"
	if v == "printing" && s.state != "paused" {
		s.jobs++
		s.jobStatus = "in_progress"
	} else if was && v != "paused" && v != "printing" {
		s.jobStatus = map[string]string{"complete": "completed", "error": "error"}[v]
		if s.jobStatus == "" {
			s.jobStatus = "cancelled"
		}
	}
	s.state = v
	switch v {
	case "printing":
		if s.file == "" {
			s.file = "parts/fan_duct_v7.gcode"
		}
		s.target = 220
		s.base, s.since = p, time.Now()
	case "paused":
		s.base = p
	default:
		s.target = 0
		if was { // as the U1 does after every print
			s.tools, s.used = nil, [4]bool{true, true, true, true}
		}
	}
	if v == "standby" {
		s.file = ""
	}
}

func (s *sim) size(n int) float64 {
	if s.sizes[n] > 0 {
		return s.sizes[n]
	}
	return 0.4
}

func (s *sim) flow(n int) string {
	if !s.u1 {
		return ""
	}
	if s.flows[n] != "" {
		return s.flows[n]
	}
	return "standard"
}

func (s *sim) progress() float64 {
	if s.state == "printing" {
		return math.Min(0.999, s.base+time.Since(s.since).Seconds()/s.long())
	}
	return s.base
}

// long is how many seconds the print takes.
func (s *sim) long() float64 {
	if s.play != nil {
		return s.play.long
	}
	return 5400
}

func (s *sim) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	s.mu.Lock()
	defer s.mu.Unlock()
	fail := func(code int, m string) {
		w.WriteHeader(code)
		json.NewEncoder(w).Encode(map[string]any{"error": map[string]any{"code": code, "message": m}})
	}
	ok := func(v any) { json.NewEncoder(w).Encode(map[string]any{"result": v}) }
	if s.dead {
		panic(http.ErrAbortHandler)
	}
	if s.locked && r.Header.Get("X-Api-Key") == "" {
		fail(401, "Unauthorized")
		return
	}
	if s.speed == 0 {
		s.speed = 1
	}
	if s.cal.mesh == "" {
		s.cal = calibration{mesh: "idle", offsets: "idle", wheels: "adjust_idle", moto: "idle"}
	}
	if s.led == nil {
		s.led = map[string][]float64{"led_strip": {1, 1, 1, 0}, "chamber_ring": {0, 0, 0, 0}, "cavity_led": {0, 0, 0, 1}}
	}
	if r.URL.Path == "/server/files/upload" { // before anything asks for a form value, which would read the file
		s.upload(w, r, fail)
		return
	}
	if strings.HasSuffix(r.URL.Path, "/stream.h264") || r.FormValue("action") == "stream" {
		s.mu.Unlock()
		s.stream(w, r)
		s.mu.Lock()
		return
	}
	if r.URL.Path == "/server/database/item" {
		if r.Method == "POST" {
			var in struct {
				Key   string
				Value any
			}
			json.NewDecoder(r.Body).Decode(&in)
			if s.kept == nil {
				s.kept = map[string]any{}
			}
			s.kept[in.Key] = in.Value
			ok(map[string]any{"key": in.Key, "value": in.Value})
		} else if v, there := s.kept[r.FormValue("key")]; there {
			ok(map[string]any{"key": r.FormValue("key"), "value": v})
		} else {
			fail(404, "Key not found")
		}
		return
	}
	var body []byte
	if r.Method == "POST" && !strings.Contains(r.URL.Path, "query") {
		b, _ := io.ReadAll(r.Body)
		s.command(b)
		body = b
		s.log = append(s.log, r.URL.String()+" "+string(b))
	}
	type m = map[string]any
	files := []m{{"path": "parts/fan_duct_v7.gcode", "modified": 1798156800, "size": 8123456}, {"path": "orbiter_mount_left.gcode", "modified": 1798070400, "size": 4123456}, {"path": "benchy_0.2mm_PETG.gcode", "modified": 1797897600, "size": 3123456}}
	files = append(files, s.sent...)
	if len(s.tools) == 0 {
		s.tools = []int{0, 1, 2, 3, 0, 0}
	}
	switch p := r.URL.Path; {
	case p == "/server/info":
		ok(m{"klippy_connected": true, "klippy_state": s.kl(), "moonraker_version": "v0.9"})
	case p == "/printer/info":
		ok(m{"state": s.kl(), "state_message": "MCU 'mcu' shutdown: Timer too close\nThis often indicates the host computer is overloaded.", "hostname": s.name})
	case p == "/printer/objects/list":
		o := []string{"webhooks", "print_stats", "virtual_sdcard", "toolhead", "gcode_move", "heater_bed", "extruder", "fan", "exclude_object", "filament_switch_sensor runout", "gcode_macro LOAD_FILAMENT", "gcode_macro UNLOAD_FILAMENT", "gcode_macro BED_MESH_ALL", "gcode_macro _x"}
		if s.u1 {
			o = append(o, "dragonbreath", "heater_generic dragonbreath", "output_pin dragonbreath_filter", "purifier", "temperature_sensor cavity", "led cavity_led", "extruder1", "extruder2", "extruder3", "machine_state_manager", "print_task_config", "bed_mesh", "stepper_resonance_calibrate", "extruder_offset_calibration", "auto_screws_tilt_adjust")
		}
		if !s.u1 {
			o = append(o, "pca9533 led_strip", "neopixel chamber_ring")
		}
		ok(m{"objects": o})
	case p == "/printer/objects/query":
		s.n++
		pr := s.progress()
		near := func(v float64) float64 {
			if v == 0 {
				return 24.6
			}
			return v + math.Sin(float64(s.n))/3
		}
		bed := 0.0
		if s.target > 0 {
			bed = 60
		}
		z := 0.2 + math.Floor(pr*180)*0.2
		if s.z > 0 {
			z = s.z
		}
		st := m{"webhooks": m{"state": s.kl(), "state_message": "MCU 'mcu' shutdown: Timer too close\nThis often indicates the host computer is overloaded."},
			"print_stats":    m{"state": s.state, "filename": s.file, "print_duration": pr * 5400, "total_duration": pr*5400 + 300, "filament_used": pr * 9000, "message": "", "info": m{"total_layer": nil, "current_layer": nil}},
			"virtual_sdcard": m{"progress": pr, "file_position": 1000 + pr*8000000},
			"toolhead":       m{"homed_axes": map[bool]string{true: "xyz", false: ""}[s.file != ""], "extruder": "extruder", "position": []float64{20, 30, z, 0}, "axis_minimum": s.reach(0), "axis_maximum": s.reach(1), "square_corner_velocity": 5},
			"gcode_move":     m{"speed_factor": s.speed, "extrude_factor": 1, "gcode_position": []float64{20 + float64(s.n%50), 30, z, 0}, "homing_origin": []float64{0, 0, 0, 0}},
			"heater_bed":     m{"temperature": near(bed), "target": bed}, "extruder": m{"temperature": near(s.target), "target": s.target, "pressure_advance": 0.02, "nozzle_diameter": s.size(0), "nozzle_volume_type": s.flow(0)}, "fan": m{"speed": 0.6},
			"exclude_object":                s.parts(),
			"filament_switch_sensor runout": m{"enabled": true, "filament_detected": true}}
		if s.play != nil {
			x, y, z, v, read, tool := s.play.now(pr * s.play.long)
			if s.state != "printing" {
				v = 0
			}
			st["motion_report"] = m{"live_position": []float64{x, y, z, 0}, "live_velocity": v}
			st["virtual_sdcard"] = m{"progress": pr, "file_position": read}
			st["gcode_move"].(m)["gcode_position"] = []float64{x, y, z, 0}
			st["toolhead"].(m)["position"] = []float64{x, y, z, 0}
			if s.u1 && tool < len(s.tools) && s.tools[tool] > 0 {
				st["toolhead"].(m)["extruder"] = fmt.Sprintf("extruder%d", s.tools[tool])
			}
		}
		if s.u1 {
			st["purifier"] = m{"power_detected": true, "mode": s.mode, "exhaust_fan": m{"speed": s.exhaust, "delay": 180}, "inner_fan": m{"speed": s.inner, "delay": 180}}
			reason := s.dragon
			if reason == "" {
				reason = map[bool]string{true: "requested", false: "off"}[s.filter > 0]
			}
			st["dragonbreath"] = m{"connected": true, "fan_percent": map[bool]int{true: 100, false: 0}[reason != "off"], "fan_reason": reason, "fault": reason == "fault", "fault_reason": "comms_lost"}
			st["heater_generic dragonbreath"] = m{"temperature": 33, "target": map[bool]int{true: 45, false: 0}[reason == "heater"]}
			st["output_pin dragonbreath_filter"] = m{"value": s.filter}
			st["print_task_config"] = m{"filament_type": []string{s.spool, "PETG", "PLA", "NONE"}, "filament_sub_type": []string{"NONE", "Basic", "Matte", "NONE"}, "filament_color_rgba": []string{"E8E8E8FF", "2244CCFF", "FF8800FF", "FFFFFFFF"},
				"filament_exist": []bool{true, true, true, false}, "extruder_map_table": s.tools,
				"auto_bed_leveling": s.ahead[0], "flow_calibrate": s.ahead[1], "time_lapse_camera": s.ahead[2], "flow_calib_extruders": []bool{true, true, true, true}, "extruders_used": s.used[:]}
			st["temperature_sensor cavity"] = m{"temperature": 34.2}
			st["led cavity_led"] = m{"color_data": [][]float64{s.led["cavity_led"]}}
			st["configfile"] = m{"settings": m{"led cavity_led": m{"white_pin": "PB1"}}}
		} else {
			st["pca9533 led_strip"] = m{"color_data": [][]float64{s.led["led_strip"]}}
			st["neopixel chamber_ring"] = m{"color_data": [][]float64{s.led["chamber_ring"]}}
			st["configfile"] = m{"settings": m{"neopixel chamber_ring": m{"color_order": []string{"GRB"}}, "input_shaper": m{"shaper_type_x": "mzv", "shaper_freq_x": 48.2, "shaper_type_y": "ei", "shaper_freq_y": 39}}}
		}
		if s.u1 {
			for i, t := range []float64{0, 0, 0} {
				st[fmt.Sprintf("extruder%d", i+1)] = m{"temperature": near(t) + float64(i)*3, "target": t, "nozzle_diameter": s.size(i + 1), "nozzle_volume_type": s.flow(i + 1)}
			}
			s.calibrating(st)
		}
		ok(m{"status": st, "eventtime": time.Since(began).Seconds()})
	case p == "/server/files/metadata" && s.play != nil:
		ok(m{"estimated_time": s.play.long, "size": len(s.play.text), "modified": 1798156800, "gcode_start_byte": 1000, "gcode_end_byte": len(s.play.text) - 1000, "layer_height": 0.2, "first_layer_height": 0.2, "layer_count": strings.Count(string(s.play.text), "\n;LAYER_CHANGE"), "object_height": 40, "filament_weight_total": 27.4, "filament_type": "PLA;PLA", "filament_colour": "#7A4FD6;#F0B030", "nozzle_diameter_list": []float64{0.4, 0.4, 0.4, 0.4}, "filament_weight": []float64{20.4, 7}, "thumbnails": []m{{"width": 300, "relative_path": ".thumbs/t.png"}}})
	case strings.HasPrefix(p, "/server/files/gcodes/") && strings.HasSuffix(p, ".gcode") && s.play != nil:
		http.ServeContent(w, r, "a.gcode", time.Time{}, strings.NewReader(string(s.play.text)))
	case p == "/server/files/metadata":
		ok(m{"estimated_time": 5400, "gcode_start_byte": 1000, "gcode_end_byte": 8001000, "layer_height": 0.2, "first_layer_height": 0.2, "layer_count": 180, "object_height": 36, "filament_weight_total": 27.4, "filament_type": "PLA;PETG", "filament_colour": "#E8E8E8;#2244CC", "nozzle_diameter_list": []float64{0.4, 0.4, 0.4, 0.4}, "filament_weight": []float64{27.4, 0}, "thumbnails": []m{{"width": 300, "relative_path": ".thumbs/t.png"}}})
	case p == "/server/files/list":
		ok(files)
	case strings.HasSuffix(p, ".png"):
		w.Write(vase())
	case p == "/server/webcams/list":
		if s.u1 {
			ok(m{"webcams": []m{{"name": "case", "enabled": true, "snapshot_url": "/webcam/snapshot.jpg", "stream_url": "/webcam/webrtc", "service": "webrtc-camerastreamer"}, {"name": "gui", "enabled": true, "service": "iframe", "stream_url": "/screen/", "snapshot_url": "/screen/snapshot"}}})
		} else {
			ok(m{"webcams": []m{{"name": "Pi camera", "enabled": true, "service": "mjpegstreamer-adaptive", "stream_url": "/webcam/?action=stream", "snapshot_url": "/webcam/?action=snapshot"}}})
		}
	case p == "/printer/control/purifier":
		ok(m{"state": "success"})
	case p == "/webcam/snapshot.jpg" || p == "/screen/snapshot" || r.FormValue("action") == "snapshot":
		s.n++
		f := image.NewRGBA(image.Rect(0, 0, 1280, 720))
		draw.Draw(f, f.Bounds(), image.NewUniform(color.RGBA{70, 70, 74, 255}), image.Point{}, draw.Src)
		b := s.cam.Bounds()
		for y := 0; y < 720; y++ {
			for x := 0; x < 720; x++ {
				f.Set(x+280, y, s.cam.At(b.Min.X+x*b.Dx()/720, b.Min.Y+y*b.Dy()/720))
			}
		}
		draw.Draw(f, image.Rect(0, 0, 16, 16), image.NewUniform(color.RGBA{uint8(s.n * 9), 60, 60, 255}), image.Point{}, draw.Src) // no two frames alike
		jpeg.Encode(w, f, nil)
	case p == "/server/history/list":
		j := []m{}
		if s.jobs > 0 {
			j = append(j, m{"job_id": fmt.Sprintf("%06X", s.jobs), "status": s.jobStatus, "filename": "parts/fan_duct_v7.gcode", "total_duration": 1500})
		}
		ok(m{"count": len(j), "jobs": j})
	case p == "/server/gcode_store":
		ok(m{"gcode_store": append([]m{{"message": "G28", "type": "command", "time": 1}, {"message": "// probe at 110.000,110.000 is z=0.012500", "type": "response", "time": 2}, {"message": "M104 S220", "type": "command", "time": 3}, {"message": "!! Must home axis first", "type": "response", "time": 4}}, s.cal.said...)})
	case p == "/printer/print/start":
		s.file, s.base, s.skipped = r.FormValue("filename"), 0, nil
		s.state = "standby"
		s.set("printing")
		ok("ok")
	case p == "/printer/print/pause":
		s.set("paused")
		ok("ok")
	case p == "/printer/print/resume":
		s.set("printing")
		ok("ok")
	case p == "/printer/print/cancel":
		s.set("cancelled")
		ok("ok")
	case p == "/printer/emergency_stop":
		s.klippy, s.state = "shutdown", "error"
		ok("ok")
	case p == "/printer/firmware_restart":
		s.klippy = ""
		s.set("standby")
		ok("ok")
	case p == "/machine/shutdown":
		ok("ok")
		time.AfterFunc(5*time.Second, func() { s.mu.Lock(); s.dead = true; s.mu.Unlock() })
	case p == "/printer/gcode/script":
		var c struct {
			Script string `json:"script"`
		}
		json.Unmarshal(body, &c)
		if s.u1 {
			if err := s.calibrate(c.Script); err != nil {
				fail(400, err.Error())
				return
			}
		}
		ok("ok")
	case p == "/":
		w.Header().Set("Content-Type", "text/html")
		io.WriteString(w, "<h1>Fluidd stand-in on "+s.name+"</h1><form onsubmit=\"event.preventDefault();o.textContent+=' entered: '+q.value\"><input id=q autofocus style='width:400px;height:40px'></form><p id=o></p>")
	default:
		if a, there := s.press(p); there && s.u1 {
			ok(a)
			return
		}
		fail(404, "Not Found")
	}
}

// command applies the few G-codes and calls whose effect the app shows.
// What Klipper's exclude_object reports for a plate of two ducts and a small clip.
func (s *sim) parts() map[string]any {
	box := func(name string, x, y, w, h float64) map[string]any {
		return map[string]any{"name": name, "center": []float64{x, y}, "polygon": [][]float64{{x - w, y - h}, {x + w, y - h}, {x + w, y + h}, {x - w, y + h}}}
	}
	return map[string]any{"objects": []map[string]any{box("CLIP.STL_ID_1_COPY_0", 0, 30, 4, 3), box("FAN_DUCT.STL_ID_0_COPY_0", -30, 0, 22, 15), box("FAN_DUCT.STL_ID_0_COPY_1", 30, 0, 22, 15)},
		"excluded_objects": append([]string{}, s.skipped...), "current_object": "FAN_DUCT.STL_ID_0_COPY_0"}
}

func (s *sim) command(b []byte) {
	var c struct {
		Script string  `json:"script"`
		Fan    string  `json:"fan"`
		Speed  float64 `json:"speed"`
	}
	json.Unmarshal(b, &c)
	switch c.Fan {
	case "exhaust":
		s.exhaust = c.Speed / 100
	case "inner":
		s.inner = c.Speed / 100
	}
	if _, v, ok := strings.Cut(c.Script, "PIN=dragonbreath_filter VALUE="); ok {
		fmt.Sscan(v, &s.filter)
	}
	if name, ok := strings.CutPrefix(c.Script, "EXCLUDE_OBJECT NAME="); ok {
		s.skipped = append(s.skipped, name)
	}
	for _, l := range strings.Split(c.Script, "\n") {
		if list, ok := strings.CutPrefix(l, "SET_PRINT_USED_EXTRUDERS EXTRUDERS="); ok {
			s.used = [4]bool{}
			for _, x := range strings.Split(list, ",") {
				if i, err := strconv.Atoi(x); err == nil && i >= 0 && i < 4 {
					s.used[i] = true
				}
			}
		}
		if strings.HasPrefix(l, "SET_PRINT_PREFERENCES ") {
			for i, k := range []string{"BED_LEVEL=", "FLOW_CALIBRATE=", "TIME_LAPSE_CAMERA="} {
				if _, v, ok := strings.Cut(l, k); ok {
					s.ahead[i] = strings.HasPrefix(v, "1")
				}
			}
		}
		if strings.HasPrefix(l, "SET_NOZZLE_PROPERTIES EXTRUDER=extruder") && s.u1 {
			at, mm := 0, 0.0
			for _, f := range strings.Fields(l)[1:] {
				k, x, _ := strings.Cut(f, "=")
				if k == "EXTRUDER" {
					fmt.Sscan(strings.TrimPrefix(x, "extruder"), &at)
				}
				if k == "DIAMETER" {
					fmt.Sscan(x, &mm)
				}
				if k == "VOLUME_TYPE" && at < 4 {
					s.flows[at] = x
				}
			}
			if at < 4 && mm > 0 {
				s.sizes[at] = mm
			}
		}
		from, to := 0, 0
		if n, _ := fmt.Sscanf(l, "SET_PRINT_EXTRUDER_MAP CONFIG_EXTRUDER=%d MAP_EXTRUDER=%d", &from, &to); n == 2 && s.u1 && from < len(s.tools) {
			s.tools[from] = to
		}
	}
	if strings.HasPrefix(c.Script, "DRAGONBREATH_RESET") {
		s.dragon = ""
	}
	if strings.HasPrefix(c.Script, "SET_LED") {
		v, name := []float64{0, 0, 0, 0}, ""
		for _, f := range strings.Fields(c.Script)[1:] {
			k, x, _ := strings.Cut(f, "=")
			if k == "LED" {
				name = x
			}
			for i, n := range []string{"RED", "GREEN", "BLUE", "WHITE"} {
				if k == n {
					fmt.Sscan(x, &v[i])
				}
			}
		}
		s.led[name] = v
	}
}

// The Creator Pro's Klipper counts from the middle of its bed.
func (s *sim) reach(end int) []float64 {
	if s.u1 {
		return [][]float64{{0, 0, -1, 0}, {271, 335, 275, 0}}[end]
	}
	return [][]float64{{-120, -80, -1, 0}, {120, 80, 150, 0}}[end]
}

// upload takes a file as Moonraker does: checksum first, then its name joins the list.
func (s *sim) upload(w http.ResponseWriter, r *http.Request, fail func(int, string)) {
	s.mu.Unlock() // polling goes on meanwhile
	parts, err := r.MultipartReader()
	form, name, size, sum := map[string]string{}, "", int64(0), ""
	for err == nil {
		var p *multipart.Part
		if p, err = parts.NextPart(); err != nil {
			break
		}
		if p.FormName() != "file" {
			b, _ := io.ReadAll(p)
			form[p.FormName()] = string(b)
			continue
		}
		h := sha256.New()
		name = p.FileName()
		size, err = io.Copy(h, p)
		sum = fmt.Sprintf("%x", h.Sum(nil))
	}
	s.mu.Lock()
	switch {
	case err != io.EOF:
		return // stopped halfway: Moonraker keeps nothing of it
	case s.refuse == "full":
		fail(413, "Request Entity Too Large")
	case s.refuse == "damaged" || form["checksum"] != "" && form["checksum"] != sum:
		fail(422, "Unprocessable Content")
	default:
		s.sent = append(s.sent, map[string]any{"path": name, "modified": time.Now().Unix(), "size": size})
		s.log = append(s.log, fmt.Sprintf("upload %s %d print=%s", name, size, form["print"]))
		w.WriteHeader(201)
		json.NewEncoder(w).Encode(map[string]any{"action": "create_file", "item": map[string]any{"path": name, "root": "gcodes", "size": size}, "print_started": false, "print_queued": false})
	}
	s.refuse = ""
}

// stream plays SIM_VIDEO as raw H.264 in real time, or counts frames as MJPEG.
func (s *sim) stream(w http.ResponseWriter, r *http.Request) {
	fl := w.(http.Flusher)
	if strings.HasSuffix(r.URL.Path, ".h264") {
		b, err := os.ReadFile(os.Getenv("SIM_VIDEO"))
		if err != nil {
			w.WriteHeader(503)
			return
		}
		w.Header().Set("Content-Type", "video/h264")
		for r.Context().Err() == nil {
			for i := 0; i < len(b) && r.Context().Err() == nil; i += len(b)/200 + 1 {
				w.Write(b[i:min(len(b), i+len(b)/200+1)])
				fl.Flush()
				time.Sleep(40 * time.Millisecond)
			}
		}
		return
	}
	w.Header().Set("Content-Type", "multipart/x-mixed-replace;boundary=boundarydonotcross")
	for n := 0; r.Context().Err() == nil; n++ {
		f := image.NewRGBA(image.Rect(0, 0, 640, 480))
		draw.Draw(f, f.Bounds(), image.NewUniform(color.RGBA{60, 80, 90, 255}), image.Point{}, draw.Src)
		draw.Draw(f, image.Rect(n*8%600, 200, n*8%600+40, 280), image.NewUniform(color.RGBA{230, 200, 120, 255}), image.Point{}, draw.Src)
		var j bytes.Buffer
		jpeg.Encode(&j, f, nil)
		fmt.Fprintf(w, "--boundarydonotcross\r\nContent-Type: image/jpeg\r\nContent-Length: %d\r\n\r\n", j.Len())
		w.Write(j.Bytes())
		io.WriteString(w, "\r\n")
		fl.Flush()
		time.Sleep(100 * time.Millisecond)
	}
}

func (s *sim) kl() string {
	if s.klippy == "" {
		return "ready"
	}
	return s.klippy
}

func photos(t *testing.T) (good, bad image.Image) {
	grey := image.NewUniform(color.RGBA{120, 120, 125, 255})
	f := image.NewRGBA(image.Rect(0, 0, 100, 100))
	draw.Draw(f, f.Bounds(), grey, image.Point{}, draw.Src)
	b, err := os.ReadFile(os.Getenv("SIM_PHOTOS"))
	if err != nil {
		return f, f
	}
	im, err := png.Decode(bytes.NewReader(b))
	if err != nil {
		t.Fatal(err)
	}
	sub := im.(interface {
		SubImage(image.Rectangle) image.Image
	})
	return sub.SubImage(image.Rect(1703, 526, 1903, 726)), sub.SubImage(image.Rect(926, 552, 1396, 1022))
}

// vase draws a shaded, layered vase on a transparent background as a stand-in slicer preview.
func vase() []byte {
	im := image.NewNRGBA(image.Rect(0, 0, 300, 300))
	for y := 30; y < 270; y++ {
		v := float64(y-30) / 240
		r := 48 + 34*math.Sin(v*4.4-0.3) + 14*v
		for x := 0; x < 300; x++ {
			d := (float64(x) - 150) / r
			if math.Abs(d) > 1 {
				continue
			}
			l := 0.45 + 0.55*math.Sqrt(1-d*d)*(0.8-0.35*d)
			l *= 0.88 + 0.12*math.Sin(float64(y)*1.3)
			im.SetNRGBA(x, y, color.NRGBA{uint8(250 * l), uint8(140 * l), uint8(60 * l), 255})
		}
	}
	var b bytes.Buffer
	png.Encode(&b, im)
	return b.Bytes()
}
