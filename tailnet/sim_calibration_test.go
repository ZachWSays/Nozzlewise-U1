package tailnet

import (
	"errors"
	"fmt"
	"math"
	"strings"
	"time"
)

// calibration is what the simulated U1 does while it calibrates: the states, the order and the refusals of Snapmaker's
// own firmware (u1-klipper), in seconds instead of minutes.
type calibration struct {
	main                        int
	bed                         float64
	mesh, offsets, wheels, moto string
	point, corner, mounted      int
	off                         float64
	abort, next, busy           bool
	plateGone                   int // how often the plate is still there when the app asks
	said                        []map[string]any
}

func (s *sim) say(text, kind string) {
	s.cal.said = append(s.cal.said, map[string]any{"message": text, "type": kind, "time": float64(time.Now().UnixNano()) / 1e9})
}

// rest lets the printer answer others for a while. It says whether the work was stopped meanwhile.
func (s *sim) rest(d time.Duration) bool {
	for end := time.Now().Add(d); time.Now().Before(end) && !s.cal.abort; {
		s.mu.Unlock()
		time.Sleep(50 * time.Millisecond)
		s.mu.Lock()
	}
	return s.cal.abort
}

func (s *sim) enter(state int) error {
	if s.cal.main != 0 {
		return errors.New(`{"coded": "0003-0530-0000-0001", "oneshot": 1, "msg":"the printer is busy"}`)
	}
	s.cal.main, s.cal.abort, s.cal.next = state, false, false
	return nil
}

// calibrate runs a script to its end, one after another as Klipper does. The lock is held by the caller.
func (s *sim) calibrate(script string) error {
	s.say(script, "command")
	for s.cal.busy {
		s.mu.Unlock()
		time.Sleep(50 * time.Millisecond)
		s.mu.Lock()
	}
	s.cal.busy = true
	defer func() { s.cal.busy = false }()
	for _, l := range strings.Split(script, "\n") {
		if err := s.calibrateOne(l); err != nil {
			s.say("!! "+err.Error(), "response")
			return err
		}
	}
	return nil
}

func (s *sim) calibrateOne(l string) error {
	c := &s.cal
	tool, name := 0, "extruder"
	if _, v, ok := strings.Cut(l, "TOOL_ID=T"); ok {
		fmt.Sscan(v[:1], &tool)
	}
	if tool > 0 {
		name = fmt.Sprintf("extruder%d", tool)
	}
	within := func(state int) error {
		if c.main != state {
			return errors.New(`{"coded": "0003-0530-0000-0002", "oneshot": 1, "msg":"not in this state"}`)
		}
		return nil
	}
	switch word, _, _ := strings.Cut(l, " "); word {
	case "M140":
		_, v, _ := strings.Cut(l, "S")
		c.bed = 0
		fmt.Sscan(v, &c.bed)
	case "G28":
		s.rest(2 * time.Second)
	case "BED_MESH_CALIBRATE":
		if err := s.enter(3); err != nil {
			return err
		}
		c.mesh = "preheating"
		stopped := s.rest(3 * time.Second)
		if !stopped {
			c.mesh = "prescanning"
			stopped = s.rest(2 * time.Second)
		}
		for c.point = 1; !stopped && c.point < 169; c.point++ {
			c.mesh = "probing"
			stopped = s.rest(50 * time.Millisecond)
		}
		c.mesh, c.main = map[bool]string{true: "aborted", false: "completed"}[stopped], 0
	case "SHAPER_CALIBRATE", "STEPPER_RESONANCE_FACTORY_CALIBRATE":
		if err := s.enter(map[string]int{"SHAPER_CALIBRATE": 5}[word] + map[bool]int{true: 14}[word != "SHAPER_CALIBRATE"]); err != nil {
			return err
		}
		s.rest(6 * time.Second)
		if word != "SHAPER_CALIBRATE" {
			c.moto = "completed"
		}
		c.main = 0
	case "T0", "T1", "T2", "T3":
		c.mounted = int(l[1] - '0')
		s.rest(time.Second)
	case "FLOW_CALIBRATE":
		if err := s.enter(4); err != nil {
			return err
		}
		s.rest(5 * time.Second)
		s.say(fmt.Sprintf("// Got pressure advance: %.6f", 0.021+float64(c.mounted)/250), "response")
		c.main = 0
	case "PARK_EXTRUDER", "PARK_EXTRUDER1", "PARK_EXTRUDER2", "PARK_EXTRUDER3":
		s.rest(2 * time.Second)
		c.mounted = -1
	case "ENTER_HOMING_ORIGIN_CALIBRATION":
		return s.enter(13)
	case "EXIT_HOMING_ORIGIN_CALIBRATION":
		if c.main == 13 {
			c.main = 0
		}
	case "EXTRUDER_OFFSET_ACTION_PRESTART":
		if err := s.enter(2); err != nil {
			return err
		}
		c.offsets, c.bed = "ready", 55
		s.rest(3 * time.Second)
	case "EXTRUDER_OFFSET_ACTION_HEAT", "EXTRUDER_OFFSET_ACTION_AUTO_CLEAN", "EXTRUDER_OFFSET_ACTION_MANUAL_CLEAN", "EXTRUDER_OFFSET_ACTION_WAIT_COOL":
		c.offsets, c.mounted = name+map[string]string{"HEAT": "_heating", "CLEAN": "_nozzle_clean", "COOL": "_wait_cooling"}[strings.Fields(l)[0][strings.LastIndex(strings.Fields(l)[0], "_")+1:]], tool
		s.rest(1500 * time.Millisecond)
		return within(2)
	case "EXTRUDER_OFFSET_ACTION_DETECT_PLATE":
		s.rest(time.Second)
		if c.plateGone++; c.plateGone%2 == 1 {
			return errors.New(`{"coded": "0003-0530-0000-0011", "oneshot": 1, "msg":"The plate has not been removed"}`)
		}
		return within(2)
	case "EXTRUDER_OFFSET_ACTION_PROBE_CALIBRATE":
		c.offsets, c.mounted = name+"_calibrating", tool
		if s.rest(3 * time.Second) {
			c.offsets = name + "_calibration_incomplete"
		} else {
			c.offsets = map[bool]string{true: "calibration_completed", false: name + "_calibration_done"}[tool == 3]
		}
	case "EXTRUDER_OFFSET_ACTION_EXIT":
		if err := within(2); err != nil {
			return err
		}
		c.main, c.bed, c.offsets = 0, 0, "idle"
	case "AUTO_SCREWS_TILT_ADJUST_ENTRY":
		c.wheels = "adjust_start"
		return s.enter(8)
	case "AUTO_SCREWS_TILT_ADJUST_HOMING", "AUTO_SCREWS_TILT_ADJUST_DETECT_PLATE", "AUTO_SCREWS_TILT_ADJUST_RESET_TO_INITIAL":
		s.rest(1500 * time.Millisecond)
		return within(8)
	case "AUTO_SCREWS_TILT_ADJUST_PROBE_REFERENCE_POINTS":
		c.wheels = "adjust_probe_refpoint"
		if s.rest(3 * time.Second) {
			c.wheels = "adjust_aborted"
		} else {
			c.wheels = "adjust_refpoint_done"
		}
		return within(8)
	case "AUTO_SCREWS_TILT_ADJUST_MANUAL_TUNING":
		for i, n := range []int{2, 3, 4, 1} {
			c.corner, c.next = n, false
			// Someone turns the wheel a little at a time.
			for c.off = []float64{0.42, -0.31, 0.12, -0.05}[i]; !c.next; {
				c.wheels = "adjust_wait_manual"
				if s.rest(700 * time.Millisecond) {
					c.wheels = "adjust_aborted"
					return nil
				}
				c.off -= math.Copysign(math.Min(math.Abs(c.off), 0.03), c.off)
			}
			c.wheels = "adjust_next_point_adjust"
			s.rest(time.Second)
		}
		c.wheels = "adjust_verify"
		if s.rest(3 * time.Second) {
			c.wheels = "adjust_aborted"
		} else {
			c.wheels = "adjust_complete"
		}
	case "AUTO_SCREWS_TILT_ADJUST_EXIT":
		if err := within(8); err != nil {
			return err
		}
		c.main, c.wheels = 0, "adjust_idle"
	}
	return nil
}

// press answers the calls that don't wait in line behind a running command.
func (s *sim) press(path string) (map[string]any, bool) {
	switch strings.TrimPrefix(path, "/printer/") {
	case "bed_mesh/abort_probe_mesh", "extruder_offset_calibration/probe_abort", "auto_screws_tilt_adjust/abort_screws_adjust":
		s.cal.abort = true
	case "auto_screws_tilt_adjust/next_point_adjust":
		if s.cal.wheels != "adjust_wait_manual" {
			return map[string]any{"state": "error", "message": "not waiting for a wheel"}, true
		}
		s.cal.next = true
	default:
		return nil, false
	}
	return map[string]any{"state": "success"}, true
}

func (s *sim) calibrating(st map[string]any) {
	type m = map[string]any
	c := &s.cal
	st["machine_state_manager"] = m{"main_state": c.main, "action_code": 0}
	st["bed_mesh"] = m{"progress": m{"current_point": c.point, "total_points": 169, "probe_state": c.mesh, "preheat_total_duration": 60, "preheat_remaining_time": 60}}
	st["stepper_resonance_calibrate"] = m{"state": c.moto, "error": ""}
	st["extruder_offset_calibration"] = m{"calibration_step": c.offsets}
	st["auto_screws_tilt_adjust"] = m{"probe_step": c.wheels, "current_point": c.corner, "need_adjusted_z": c.off, "adjust_tolerance": 0.025}
	at := []any{"extruder", 1}
	if c.mounted >= 0 {
		at = []any{"extruder" + map[bool]string{true: fmt.Sprint(c.mounted), false: ""}[c.mounted > 0], 0}
	}
	st["extruder"].(m)["real_extruder_stats"] = at
	if c.bed > 0 {
		st["heater_bed"] = m{"temperature": c.bed, "target": c.bed}
	}
}
