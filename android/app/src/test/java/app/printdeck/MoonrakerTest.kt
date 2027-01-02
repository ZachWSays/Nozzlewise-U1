package app.printdeck

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MoonrakerTest {
    private val status = """{"webhooks":{"state":"ready"},"print_stats":{"state":"printing","filename":"parts/fan duct.gcode","print_duration":3600,"total_duration":3700,"filament_used":12.5,"message":"",
      "info":{"total_layer":null,"current_layer":null},"exception":{"id":532,"index":0,"code":2,"message":"detected noodle","level":2}},
      "virtual_sdcard":{"progress":0.4,"file_position":600},"toolhead":{"extruder":"extruder1","homed_axes":"xyz","position":[1,2,3.4,0]},
      "gcode_move":{"speed_factor":1.1,"extrude_factor":1.0,"gcode_position":[1,2,3.4,0],"homing_origin":[0,0,0.05,0]},"heater_bed":{"temperature":60.2,"target":60},
      "extruder":{"temperature":150,"target":150},"extruder1":{"temperature":219.9,"target":220},"filament_switch_sensor e0_runout":{"enabled":true,"filament_detected":false},
      "exception_manager":{"exceptions":[]}}"""

    @Test fun `a U1's light is white only even when its settings can't be read`() = runBlocking {
        for (u1 in listOf(true, false)) { val s = MockWebServer(); s.dispatcher = object : Dispatcher() { override fun dispatch(r: RecordedRequest) = when {
            r.path == "/printer/objects/list" -> MockResponse().setBody("""{"result":{"objects":["print_stats","webhooks","led cavity_led"${if (u1) ",\"machine_state_manager\",\"print_task_config\"" else ""}]}}""")
            "configfile" in r.body.readUtf8() -> MockResponse().setResponseCode(500)
            else -> MockResponse().setBody("""{"result":{"status":{"webhooks":{"state":"ready"},"print_stats":{"state":"standby"},"led cavity_led":{"color_data":[[0,0,0,1]]}}}}""")
        } }; s.start(); val m = Moonraker(Printer("1", "U1", s.hostName, s.port)) { OkHttpClient() }; assertTrue(m.poll().lights.single().on)
            assertEquals(if (u1) setOf("led cavity_led") else emptySet<String>(), m.whiteOnly); s.shutdown() }
    }

    @Test fun `writes down a spool on the U1`() = runBlocking {
        val s = MockWebServer(); val sent = ArrayList<String>(); var state = "standby"; var deaf = false
        val type = mutableListOf("PCTG", "PLA", "NONE", "PETG"); val sub = mutableListOf("NONE", "Matte", "NONE", ""); val vendor = mutableListOf("Generic", "Snapmaker", "NONE", "Generic"); val colour = mutableListOf("000000FF", "FFFFFFFF", "FFFFFFFF", "F7F617FF")
        fun j(l: List<Any>) = org.json.JSONArray(l)
        s.dispatcher = object : Dispatcher() { override fun dispatch(r: RecordedRequest): MockResponse = when (r.requestUrl!!.encodedPath) {
            "/printer/objects/list" -> MockResponse().setBody("""{"result":{"objects":["print_stats","webhooks","machine_state_manager","print_task_config"]}}""")
            "/printer/gcode/script" -> { val g = JSONObject(r.body.readUtf8()).getString("script"); sent += g; val a = Regex("(\\w+)='([^']*)'").findAll(g).associate { it.groupValues[1] to it.groupValues[2] }; val n = a.getValue("CONFIG_EXTRUDER").toInt()
                if (!deaf) { a["FILAMENT_TYPE"]?.let { type[n] = it; sub[n] = a.getValue("FILAMENT_SUBTYPE"); vendor[n] = a.getValue("VENDOR") }; a["FILAMENT_COLOR_RGBA"]?.let { colour[n] = it } }; MockResponse().setBody("""{"result":"ok"}""") }
            else -> MockResponse().setBody("""{"result":{"status":{"webhooks":{"state":"ready"},"print_stats":{"state":"$state"},"print_task_config":{"filament_type":${j(type)},"filament_sub_type":${j(sub)},"filament_vendor":${j(vendor)},"filament_color_rgba":${j(colour)},"filament_exist":[true,true,false,true],"filament_official":[false,true,false,false]}}}}""")
        } }
        s.start(); val m = Moonraker(Printer("1", "U1", s.hostName, s.port)) { OkHttpClient() }
        assertNull(m.setSpool(0, Reel("TPU", "95A HF"), null)); assertEquals("SET_PRINT_FILAMENT_CONFIG CONFIG_EXTRUDER='0' FILAMENT_TYPE='TPU' FILAMENT_SUBTYPE='95A HF' VENDOR='Generic'", sent.single())
        assertEquals("TPU 95A HF", m.poll().spools!!.slots[0].title); assertEquals(0, m.poll().spools!!.slots[0].color)
        assertNull(m.setSpool(3, null, 0x8E24AA)); assertEquals("SET_PRINT_FILAMENT_CONFIG CONFIG_EXTRUDER='3' FILAMENT_COLOR_RGBA='8E24AAFF'", sent.last()); assertEquals("PETG", m.poll().spools!!.slots[3].title)
        // A tagged spool, an empty nozzle and a print in progress are left alone.
        assertTrue(m.setSpool(1, null, 0)!!.contains("tag")); assertTrue(m.setSpool(2, null, 0)!!.contains("Nothing")); state = "printing"; assertTrue(m.setSpool(0, null, 0)!!.contains("printing")); state = "paused"; assertTrue(m.setSpool(0, null, 0)!!.contains("printing")); assertEquals(2, sent.size)
        state = "standby"; deaf = true; assertTrue(m.setSpool(0, Reel("PLA"), null)!!.contains("didn't take")); deaf = false
        // Everything on the list comes back as it was sent, and the slicer's check knows its material.
        for (r in Filaments.all) { assertNull(r.name, m.setSpool(0, r, null)); assertEquals(r.name, m.poll().spools!!.slots[0].title) }
        assertEquals(23, Filaments.all.map { it.name }.distinct().size); assertEquals("Snapmaker Matte PLA", m.poll().spools!!.slots[1].title)
        for (c in Filaments.colours) assertEquals(c, Filaments.colour(c.rgb)); assertEquals("Purple", Filaments.colourName(0x8D23A9)); assertEquals("#123456", Filaments.colourName(0x123456))
        assertEquals(listOf("Silk PLA", "Support for PLA", "TPU 95A", "PETG HF", "PCTG"), listOf(Filaments.name("PLA", "Silk"), Filaments.name("PLA", "Support"), Filaments.name("TPU", "95A"), Filaments.name("PETG", "HF"), Filaments.name("PCTG", "")))
        s.shutdown()
    }

    @Test fun `loads and unloads a toolhead of the U1 only when that makes sense, and says what went wrong`() = runBlocking {
        val s = MockWebServer(); val sent = ArrayList<String>(); var state = "standby"; var main = "0"; var said = 200; var auto = true; var works = true
        val ch = arrayOf("load_finish", "preload_finish", "wait_insert", "load_finish"); val err = Array(4) { "ok" }; val failed = Array(4) { "none" }; val port = arrayOf(true, true, false, true); val steps = ArrayDeque<String>()
        fun f(n: Int) = """"extruder$n":{"module_exist":$works,"filament_detected":${port[n]},"disable_auto":${!auto},"channel_state":"${ch[n]}","channel_error":"${err[n]}","channel_error_state":"${failed[n]}"}"""
        s.dispatcher = object : Dispatcher() { override fun dispatch(r: RecordedRequest): MockResponse = when (r.requestUrl!!.encodedPath) {
            "/printer/objects/list" -> MockResponse().setBody("""{"result":{"objects":["print_stats","webhooks","machine_state_manager","print_task_config","filament_feed left","filament_feed right","filament_motion_sensor e0_filament","gcode_macro AUTO_FEEDING"]}}""")
            "/printer/gcode/script" -> { val g = JSONObject(r.body.readUtf8()).getString("script"); sent += g; val n = Regex("EXTRUDER=(\\d)").find(g)!!.groupValues[1].toInt()
                if (said == 0) { ch[n] = "unload_heating"; steps += listOf("unload_doing", "unload_finish"); MockResponse().setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.DISCONNECT_AFTER_REQUEST) }
                else if (said != 200) { ch[n] = "load_fail"; err[n] = "wheel_speed"; failed[n] = "load_feeding"; MockResponse().setResponseCode(400).setBody("""{"error":{"code":400,"message":"extruder[1]: state: load_feeding, error: wheel_speed!"}}""") }
                else { if (works) ch[n] = if (" LOAD=1" in g) "load_finish" else "unload_finish"; MockResponse().setBody("""{"result":"ok"}""") } }
            else -> { val body = """{"result":{"status":{"webhooks":{"state":"ready"},"print_stats":{"state":"$state"},"machine_state_manager":{"main_state":$main},"filament_feed left":{${f(0)},${f(1)}},"filament_feed right":{${f(2)},${f(3)}},"print_task_config":{"filament_type":["PLA","PETG","NONE","TPU"],"filament_exist":[true,true,false,true],"filament_soft":[false,false,false,true]}}}}"""
                steps.removeFirstOrNull()?.let { ch[0] = it }; MockResponse().setBody(body) }
        } }
        s.start(); val m = Moonraker(Printer("1", "U1", s.hostName, s.port)) { OkHttpClient() }
        val p = m.poll(); assertEquals(setOf(0, 1, 2, 3), p.feeders.keys); assertTrue(p.feeders[3]!!.soft); assertFalse(p.feeders[0]!!.soft); assertFalse(p.occupied)
        assertEquals("Already loaded.", p.noFeeding(0, true)); assertNull(p.noFeeding(0, false)); assertNull(p.noFeeding(1, true)); assertTrue(p.noFeeding(2, true)!!.contains("nozzle 3")); assertEquals("Nothing is loaded here.", p.noFeeding(2, false)); assertNotNull(p.noFeeding(5, true))
        assertNull(m.feed(1, true)); assertEquals("AUTO_FEEDING EXTRUDER=1 LOAD=1", sent.single()); assertNull(m.feed(1, false)); assertEquals("AUTO_FEEDING EXTRUDER=1 UNLOAD=1", sent.last())
        // Nothing is sent in the middle of a print, a calibration or another feeder's work, nor what the printer would silently ignore.
        state = "printing"; assertTrue(m.feed(1, true)!!.contains("print")); state = "paused"; assertTrue(m.feed(0, false)!!.contains("print")); state = "complete"; assertNull(m.poll().noFeeding(0, false)); state = "standby"
        main = "2"; assertTrue(m.feed(1, true)!!.contains("something else")); main = "\"BED_LEVELING\""; assertTrue(m.feed(1, true)!!.contains("something else")); main = "\"IDLE\""
        ch[3] = "load_heating"; assertEquals("Heating", m.poll().feeders[3]!!.doing); assertTrue(m.feed(1, true)!!.contains("nozzle 4")); ch[3] = "load_finish"
        auto = false; assertTrue(m.feed(1, true)!!.contains("Automatic")); auto = true; assertTrue(m.feed(2, true)!!.contains("feeder")); assertEquals(2, sent.size)
        said = 400; m.feed(1, true)!!.let { assertTrue(it, "tangled" in it && "feeding filament" in it) }; err[1] = "ok"; assertEquals(3, sent.size)
        // The phone loses touch halfway: it isn't sent again, and the printer's own account counts.
        said = 0; assertNull(m.feed(0, false)); assertEquals("unload_finish", ch[0]); assertEquals(1, sent.count { it == "AUTO_FEEDING EXTRUDER=0 UNLOAD=1" })
        for (x in listOf("load_finish", "unload_finish", "preload_finish", "wait_insert", "load_fail", "unload_fail", "none", "inited", "manual_sta_finish", "test")) assertNull(x, Feeder(x).doing)
        for (x in listOf("prepare", "homing", "picking", "heating", "feeding", "extruding", "flushing")) assertNotNull(x, Feeder("load_$x").doing); for (x in listOf("prepare", "homing", "picking", "heating", "heat_finish", "doing")) assertNotNull(x, Feeder("unload_$x").doing)
        s.shutdown()
    }

    @Test fun `the U1's own record of its nozzles is read and changed, but never during a print`() = runBlocking {
        val s = MockWebServer(); val sent = ArrayList<String>(); val high = arrayOf(false, true); val size = arrayOf("0.4", "0.6"); var state = "standby"; var old = false
        s.dispatcher = object : Dispatcher() { override fun dispatch(r: RecordedRequest): MockResponse = when (r.requestUrl!!.encodedPath) {
            "/printer/objects/list" -> MockResponse().setBody("""{"result":{"objects":["print_stats","webhooks","machine_state_manager","print_task_config","extruder","extruder1"]}}""")
            "/printer/gcode/script" -> { val g = JSONObject(r.body.readUtf8()).getString("script"); sent += g; val at = if ("extruder1" in g) 1 else 0; if ("DIAMETER=" in g) size[at] = g.substringAfter("DIAMETER=") else high[at] = "high_flow" in g; MockResponse().setBody("""{"result":"ok"}""") }
            else -> {
                fun e(n: Int) = """{"temperature":25,"target":0,"nozzle_diameter":${size[n]}""" + (if (old) "}" else ""","nozzle_volume_type":"${if (high[n]) "high_flow" else "standard"}"}""")
                MockResponse().setBody("""{"result":{"status":{"webhooks":{"state":"ready"},"print_stats":{"state":"$state"},"extruder":${e(0)},"extruder1":${e(1)}}}}""") }
        } }
        s.start(); val m = Moonraker(Printer("1", "U1", s.hostName, s.port)) { OkHttpClient() }
        assertEquals(mapOf(0 to Fitted(0.4, false), 1 to Fitted(0.6, true)), m.poll().nozzles)
        assertNull(m.setFlow(0, true)); assertEquals("SET_NOZZLE_PROPERTIES EXTRUDER=extruder VOLUME_TYPE=high_flow", sent.last()); assertNull(m.setFlow(1, false)); assertEquals("SET_NOZZLE_PROPERTIES EXTRUDER=extruder1 VOLUME_TYPE=standard", sent.last())
        state = "printing"; assertTrue(m.setFlow(0, false)!!.contains("printing")); state = "standby"; old = true; assertEquals(null, m.poll().nozzles[0]!!.high); assertNotNull(m.setFlow(0, false)); assertNotNull(m.setSize(0, 0.8)); assertEquals(2, sent.size); old = false
        assertNull(m.setSize(1, 0.8)); assertEquals("SET_NOZZLE_PROPERTIES EXTRUDER=extruder1 DIAMETER=0.8", sent.last()); assertEquals(Fitted(0.8, false), m.poll().nozzles[1]); state = "paused"; assertTrue(m.setSize(1, 0.4)!!.contains("printing")); state = "standby"
        val p = Printer("1", "U1", "h", 7125, highFlow = setOf(3, 1), hardened = setOf(2), sizes = mapOf(0 to 0.4, 3 to 0.6)); assertEquals(p, Printer.from(p.toJson())); s.shutdown()
    }

    @Test fun `reads a printing U1`() = runBlocking {
        val s = MockWebServer(); val asked = ArrayList<String>()
        s.dispatcher = object : Dispatcher() {
            override fun dispatch(r: RecordedRequest): MockResponse {
                asked += "${r.method} ${r.path}"
                return MockResponse().setBody(when (r.requestUrl!!.encodedPath) {
                    "/printer/objects/list" -> """{"result":{"objects":["print_stats","webhooks","virtual_sdcard","machine_state_manager","print_task_config","gcode_macro LOAD","gcode_macro _HIDDEN"]}}"""
                    "/printer/objects/query" -> { assertTrue(JSONObject(r.body.readUtf8()).getJSONObject("objects").has("print_stats")); """{"result":{"status":$status}}""" }
                    "/server/files/metadata" -> """{"result":{"estimated_time":7200,"gcode_start_byte":100,"gcode_end_byte":1100,"layer_height":0.2,"first_layer_height":0.2,"layer_count":50,"thumbnails":[{"width":32,"relative_path":".thumbs/s.png"},{"width":300,"relative_path":".thumbs/b.png"}]}}"""
                    "/server/webcams/list" -> """{"result":{"webcams":[{"name":"gui","enabled":true,"service":"iframe","stream_url":"/screen/","snapshot_url":"/screen/snapshot"},{"name":"case","snapshot_url":"/webcam/snapshot.jpg","stream_url":"/webcam/webrtc","service":"webrtc-camerastreamer","enabled":true},{"name":"stock","snapshot_url":"/server/files/camera/monitor.jpg"},{"name":"usb","service":"mjpegstreamer-adaptive","stream_url":"http://localhost:8080/?action=stream"}]}}"""
                    else -> return MockResponse().setResponseCode(400).setBody("""{"error":{"code":400,"message":"{'error': 'WebRequestError', 'message': 'Must home axis first'}"}}""")
                })
            }
        }
        s.start()
        val m = Moonraker(Printer("1", "U1", s.hostName, s.port)) { OkHttpClient() }
        val r = m.poll()
        assertEquals(Phase.Printing, r.phase); assertEquals(0.5, r.progress, 1e-9); assertEquals(3600.0, r.remaining!!, 1.0)
        assertEquals(17, r.layer); assertEquals(50, r.layers); assertEquals(listOf("Nozzle 1", "Nozzle 2", "Bed"), r.heaters.map { it.label })
        assertEquals("extruder1", r.activeTool); assertEquals(0.05, r.zOffset, 1e-9); assertEquals(listOf("E0 runout"), r.filamentOut)
        assertEquals("The printer's camera sees spaghetti", r.faults.single().message)
        assertTrue(m.isU1); assertEquals(listOf("LOAD"), m.macros); assertEquals("parts/.thumbs/b.png", m.currentMeta()!!.thumb)
        val web = "http://${s.hostName}"; val all = m.webcams(); val cams = all.dropLast(1)
        // The touchscreen can be looked at but never stands in for the camera, wherever it is listed.
        assertEquals("Printer screen", all.last().label); assertEquals("$web/screen/snapshot", all.last().snapshot); assertNull(all.last().h264)
        assertFalse(PrinterState(Printer("1", "x", "h", 1, camera = "gui"), webcams = all.reversed()).webcam!!.screen); assertNull(PrinterState(Printer("1", "x", "h", 1), webcams = listOf(all.last())).webcam)
        assertEquals(listOf("$web/webcam/snapshot.jpg", "$web:8080/?action=snapshot", "http://${s.hostName}:${s.port}/server/files/camera/monitor.jpg"), cams.map { it.snapshot })
        val file = if (BuildConfig.U1) null else "$web/webcam/stream" // the U1 edition only believes in video there once a picture came
        assertEquals(listOf("$web/webcam/stream.h264", null, file?.plus(".h264")), cams.map { it.h264 })
        assertEquals(listOf("$web/webcam/stream.mjpg?fps=10", "$web:8080/?action=stream", file?.plus(".mjpg?fps=10")), cams.map { it.mjpeg })
        assertEquals("Must home axis first", runCatching { m.gcode("G1 X5") }.exceptionOrNull()!!.message)
        assertTrue(m.fileUrl("parts/fan duct.gcode").toString().endsWith("/server/files/gcodes/parts/fan%20duct.gcode"))
        assertEquals(1, asked.count { "metadata" in it }); s.shutdown()
    }

    @Test fun `the camera is found on Snapmaker's own firmware and on the extended one`() = runBlocking {
        val jpg = okio.Buffer().write(byteArrayOf(-1, -40, -1, -32, 0, 16)); val page = MockResponse().setHeader("Content-Type", "text/html").setBody("\n<!DOCTYPE html><html>Fluidd</html>")
        var server = false; var screen = false; var list = ""; val told = java.util.concurrent.LinkedBlockingQueue<String>(); val s = MockWebServer()
        s.dispatcher = object : Dispatcher() { override fun dispatch(r: RecordedRequest): MockResponse = when (r.path) {
            "/printer/objects/list" -> MockResponse().setBody("""{"result":{"objects":["print_stats","machine_state_manager","print_task_config"]}}"""); "/printer/objects/query" -> MockResponse().setBody("""{"result":{"status":$status}}""")
            "/server/webcams/list" -> MockResponse().setBody("""{"result":{"webcams":[$list]}}"""); "/server/files/camera/monitor.jpg" -> MockResponse().setBody(jpg.clone())
            "/websocket" -> MockResponse().withWebSocketUpgrade(object : okhttp3.WebSocketListener() { override fun onClosing(w: okhttp3.WebSocket, code: Int, reason: String) { w.close(code, null) }; override fun onMessage(w: okhttp3.WebSocket, t: String) { told += t; w.send("""{"jsonrpc":"2.0","id":7,"result":{"state":"success"}}""") } })
            "/webcam/snapshot.jpg" -> if (server) MockResponse().setBody(jpg.clone()) else page; "/screen/snapshot" -> if (screen) MockResponse().setBody(jpg.clone()) else page
            else -> page } }; s.start()
        // The web interface, port 80 on a printer, is at the same pretend server.
        val c = OkHttpClient.Builder().addInterceptor { x -> x.proceed(x.request().let { q -> if (q.url.port == 80) q.newBuilder().url(q.url.newBuilder().port(s.port).build()).build() else q }) }.build()
        val m = Moonraker(Printer("1", "U1", s.hostName, s.port), true) { c }; m.poll(); val web = "http://${s.hostName}"; val file = "$web:${s.port}/server/files/camera/monitor.jpg"
        // The owner's app never falls back to the stock picture, not even while neither the list nor the camera server answers.
        Moonraker(Printer("1", "U1", s.hostName, s.port), false) { c }.let { o -> o.poll(); o.webcams().single().let { assertEquals("$web/webcam/snapshot.jpg", it.snapshot); assertEquals("$web/webcam/stream.h264", it.h264); assertFalse(it.stock) } }
        // Stock: no list, and a web page at every address it doesn't know.
        val one = m.webcams().single(); assertEquals(file, one.snapshot); assertTrue(one.stock); assertNull(one.h264); assertNull(one.mjpeg); assertFalse(one.screen); assertEquals(6, m.bytes(one.snapshot).size)
        m.wakeCamera(one); val said = JSONObject(told.poll(5, java.util.concurrent.TimeUnit.SECONDS)!!); assertEquals("camera.start_monitor", said.getString("method")); assertEquals("lan", said.getJSONObject("params").getString("domain"))
        list = """{"name":"case","snapshot_url":"/server/files/camera/monitor.jpg"}"""; m.webcams().single().let { assertEquals("Case", it.label); assertNull(it.h264) }
        server = true; assertEquals("$web/webcam/stream.h264", m.webcams().single().h264); list = ""; screen = true
        m.webcams().let { l -> assertEquals(listOf("$web/webcam/snapshot.jpg", "$web/screen/snapshot"), l.map { it.snapshot }); assertEquals("$web/webcam/stream.h264", l[0].h264) }
        s.shutdown()
    }
    @Test fun `a filter request the device refused is taken back before asking again`() = runBlocking {
        val s = MockWebServer(); repeat(3) { s.enqueue(MockResponse().setBody("""{"result":"ok"}""")) }; s.start()
        val m = Moonraker(Printer("1", "x", s.hostName, s.port)) { OkHttpClient() }
        fun sent() = JSONObject(s.takeRequest().body.readUtf8()).getString("script")
        m.filter(AirFilter("output_pin dragonbreath_filter", asked = true, reason = "off"), true)
        assertEquals("SET_PIN PIN=dragonbreath_filter VALUE=0", sent()); assertEquals("SET_PIN PIN=dragonbreath_filter VALUE=1", sent())
        m.filter(AirFilter("output_pin dragonbreath_filter", asked = true, reason = "requested"), false); assertEquals("SET_PIN PIN=dragonbreath_filter VALUE=0", sent()); s.shutdown()
    }

    @Test fun `401 asks for a key and a stopped Klipper is not an error`() = runBlocking {
        val s = MockWebServer(); s.enqueue(MockResponse().setResponseCode(401).setBody("{}"))
        s.enqueue(MockResponse().setResponseCode(503).setBody("""{"error":{"code":503,"message":"Klippy Host not connected"}}"""))
        s.enqueue(MockResponse().setBody("""{"result":{"klippy_connected":false,"klippy_state":"disconnected"}}""")); s.enqueue(MockResponse().setResponseCode(503).setBody("{}"))
        s.start(); val m = Moonraker(Printer("1", "x", s.hostName, s.port, "k")) { OkHttpClient() }
        assertTrue(runCatching { m.poll() }.exceptionOrNull() is Unauthorized); assertEquals("k", s.takeRequest().getHeader("X-Api-Key"))
        assertEquals(Phase.Down, m.poll().phase); s.shutdown()
    }
}
