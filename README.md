# Nozzlewise for U1

[![Try the app in your browser: open the demo](docs/screenshots/try-it.jpg)](https://zachwsays.github.io/Nozzlewise-U1/)

**[Try the app in your browser](https://zachwsays.github.io/Nozzlewise-U1/)**: a working demo, nothing to install. Or [download it](#install).

An Android app to watch, control and print to a Snapmaker U1 from your phone. There is also [a version for Windows and Linux computers](#on-windows-and-linux). Search for a model, slice it and send it to the printer, all in the app and without a computer. It works at home over Wi-Fi without an account, on Snapmaker's own firmware and on [paxx12's extended firmware](#firmware-snapmakers-own-and-paxx12s). Snapmaker's [top cover](#top-cover) and the [DragonBreath](#dragonbreath-and-panda-breath) chamber heater are supported too.

**Away from home too, if you want it.** The app can set up [Tailscale](https://tailscale.com), a free private connection, on your U1. Then you can watch the camera, get alerts, slice and start prints from anywhere, much like at home. It's optional, and the app walks you through it: see [Away from home](#away-from-home).

Built with AI, directed and tested by a U1 owner. Not made by or connected with Snapmaker.

<table>
<tr>
<td width="50%"><img src="docs/screenshots/cover.jpg" alt="Nozzlewise for U1: the printer list and a running print with camera, progress and temperatures"></td>
<td width="50%"><img src="docs/screenshots/setup.jpg" alt="Set up in a minute: tap Connect. Remote access is optional"></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/search-to-print.jpg" alt="From model to print on the phone: place it, match the colors, check the layers and send"></td>
<td width="50%"><img src="docs/screenshots/download-a-kit.jpg" alt="Print a whole kit at once: tap Choose, then tick the parts for this plate"></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/calibration.jpg" alt="The calibration page, and the boxes for bed leveling, flow calibration and timelapse when you start a print"></td>
<td width="50%"><img src="docs/screenshots/it-calls-you.jpg" alt="A window that says to pull the filament out, and the other times the app calls you"></td>
</tr>
</table>

The print states and spools in the pictures on this page are examples. There are more pictures under [Everything it does](#everything-it-does).

## Install

1. On an Android phone (Android 8 or newer, 64-bit ARM), download the `.apk` file from the [newest release](https://github.com/ZachWSays/Nozzlewise-U1/releases/latest) and open it. Allow installing from that source when Android asks.
2. Switch the U1 on and connect the phone to the same Wi-Fi.
3. Open the app and tap **Find my printer**, then **Connect**.

Nozzlewise tells you when there is a new version.

### On Windows and Linux

<table>
<tr>
<td width="50%"><img src="nozzlewise-linux/docs/printer.jpg" alt="The app in a window on Linux: camera, progress, temperatures and controls"></td>
<td width="50%"><img src="nozzlewise-linux/docs/layers.jpg" alt="A sliced model on Linux, layer by layer, ready to send"></td>
</tr>
</table>

The same app also runs in a window on your computer.

- **Windows 10 and 11:** [download the installer](https://github.com/ZachWSays/Nozzlewise-U1/releases/download/linux-0.2.35/nozzlewise-u1-0.2.35-setup.exe). It isn't signed yet, so Windows warns you first: [what to click](nozzlewise-linux/README.md#windows).
- **Linux:** Mint, Ubuntu, Debian, Fedora, openSUSE and Arch, and an AppImage for others. [Pick your file](nozzlewise-linux/README.md#which-file-to-download).

## From search to print, on your phone

1. **Search.** The **3Drop** tab opens [three-drop.com](https://three-drop.com), which searches several model sites at once. Download as many files as you like, also as a ZIP. They gather in a list, and you tick which ones go on the plate in the **Slice** tab. Ads and trackers are blocked with [EasyList and EasyPrivacy](https://easylist.to), whose newest lists the app fetches every few days; the shield at the top turns that off and on. Some sites ask you to sign in first. You can also open an STL, 3MF or ZIP from your phone, or share one to Nozzlewise from another app.
2. **Slice.** Place the model, turn it, change its size or make copies. Choose supports, walls, infill and which nozzle prints each color, then slice. This happens on the phone itself, with OrcaSlicer's presets for the U1 and all four nozzle sizes. You can also import your own printer from Orca.
3. **Print.** Look through the layers, send the file to the U1 and start it. Nozzlewise first checks that the right filament is loaded.

## Tips: what to tap and hold

The same list is in the app under **Settings**, then **Tips**.

| To do this | Do that |
|---|---|
| Open updates, print history, maintenance or settings | **Hold** the printer in the list |
| Set a toolhead's filament, color, temperature or nozzle size | **Tap** the toolhead |
| Choose a toolhead's spool from Spoolman | **Tap** the toolhead, then **Spool** (paxx12's firmware, see [Spoolman](#spoolman)) |
| Calibrate the printer | The **⋮** menu on its page, or **hold** it in the list, then **Calibration** |
| Load or unload filament | **Tap** the toolhead, then **Load** or **Unload** (not during a print) |
| Print a kit with many parts | Download them all in the **3Drop** tab, tap **Choose** and tick the ones for this plate |
| Show ads again, if a page doesn't work without them | The **shield** at the top of the **3Drop** tab |
| Turn the 3D view | Drag with **one finger**, with **Look** on |
| Zoom or slide the 3D view | Use **two fingers** |
| Move a model, one of its copies or the prime tower | Tap **Move**, then drag it |
| Put the Slice tab's boxes in your own order | The grid button at the top of the **Slice** tab, then drag them. The filament always stays on top |
| Space everything neatly on the bed | Tap **Arrange** on the 3D view. **Undo** beside it goes back |
| Change the prime tower or switch it off | **Prime tower** in the **Slice** tab, with a model that needs one |
| Print supports with another filament | **Supports** in the **Slice** tab, then **Supports printed with** or **Layer touching the model** |
| Paint colors on a model | **Paint colors** under **Print with** in the **Slice** tab |
| Paint supports, or keep them away | **Supports** in the **Slice** tab, then **Paint supports** |
| Print screw holes with a step inside | **Supports** in the **Slice** tab, then **Counterbore holes** |
| Close what you just opened, or go one page back | The phone's **back**. In the **Slice** tab the arrow at the top does the same |
| Lay a model on another side | Tap **Lay on a face**, then tap that side |
| Change only part of a model | **Modifiers** beside **Cut**, then drag the shape over that part |
| Print a calibration for a filament | **Calibration prints** in the **Slice** tab, or **Tune** beside a filament of your own |
| Add, rename or delete a filament of your own | The list where you choose a filament: **Add filament**, or **⋮** beside its name |
| See the speed, flow or temperature of every line | After slicing, **Color by** under the layers |
| Keep filaments the same on all your devices | **Settings**, **Share filaments** |
| Print a sliced file with other nozzles | In the window before a print starts, tap the nozzle beside a color |
| Watch the print in 3D | Tap **3D print** on the video. Drag sideways to turn it, zoom with two fingers, tap twice for the whole print |
| See the camera full screen | **Tap** the video, then the full screen button. Zoom with two fingers, or tap twice |
| Leave out one part that failed | Tap **Skip objects** during the print |
| Move the boxes on a printer's page | Tap the **grid button** at the top, then drag the dots. Drag the bar on the edge to change the width |
| Open a model from another app | **Share** the file to Nozzlewise |
| See your printer on the home screen | Hold an empty spot there, choose **Widgets**, then **Nozzlewise** |

## Everything it does

### Watching

<table>
<tr>
<td width="50%"><img src="docs/screenshots/live-3d.jpg" alt="Tap 3D print on the video to watch the print grow in 3D"></td>
<td width="50%"><img src="docs/screenshots/live-3d-full.jpg" alt="The live 3D view full screen, following the nozzle"></td>
</tr>
</table>

<table>
<tr>
<td width="50%"><img src="docs/screenshots/full-screen-camera.jpg" alt="Tap the video, then the full screen button. Pinch or tap twice to zoom"></td>
<td width="50%"><img src="docs/screenshots/hold-the-printer.jpg" alt="Hold the printer in the list for more: updates, history, maintenance, calibration and settings"></td>
</tr>
</table>

- Camera, progress, time left, layer and temperatures. The camera also shows on the first screen, and on the printer's page you can make it full screen and zoom in up to five times.
- The print in 3D, live. Tap **3D print** on the video: what is done shows in your loaded colors, the rest like glass, with all four toolheads and the one at work. Turn it, follow the nozzle, or slide back to earlier layers. It is drawn from the print file, about a second behind the printer, so it can't show a failed print. That's what the camera is for.
- Alerts when a print finishes, pauses or goes wrong, and when maintenance is due. You can also turn on alerts for a print starting, its third layer and a cancelled print.
- "Goes wrong" covers failed prints, filament running out, faults the U1 reports itself (its own spaghetti detection too), a temperature that drifts off, a print that stops moving, and a printer that stops answering.
- A camera check on the phone looks for spaghetti every 20 seconds. It misses some failures, so it's only a second pair of eyes. It can pause the print by itself if you turn that on.
- When the printer needs you, for example to pull filament out, or something goes wrong, a window opens in the middle of the screen. With the app closed you get an alert.
- A home screen widget with progress and finishing time.

### Controlling

<table>
<tr>
<td width="50%"><img src="docs/screenshots/tap-a-toolhead.jpg" alt="Tap a toolhead to change, load or unload its filament"></td>
<td width="50%"><img src="docs/screenshots/filaments-by-brand.jpg" alt="Tap a toolhead, then Filament, and open a brand or search"></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/skip-objects.jpg" alt="Tap Skip objects during a print, then the object that failed"></td>
<td width="50%"><img src="docs/screenshots/spoolman.jpg" alt="Grams left on each toolhead, and the list of spools from Spoolman"></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/nozzle-size.jpg" alt="Tap a toolhead, then Nozzle, and pick 0.2, 0.4, 0.6 or 0.8 mm"></td>
</tr>
</table>

- Pause, resume, cancel and emergency stop. Skip one failed object and let the rest finish.
- Change speed, flow, part fan and nozzle height during a print.
- Temperatures, homing and moving, the light and its brightness, and the printer's macros. It asks before it runs a macro.
- Load and unload each nozzle with the U1's own feeders, when no print is running.
- All of the U1's own calibrations: bed leveling, flow, vibration, home, motor vibration, toolhead offsets and manual leveling. They are sorted by how much they need you, and the app leads you through the ones that do.
- Set the filament and color on each toolhead. Filaments are sorted by brand, with a search: Generic, Snapmaker, Polymaker, Elegoo, Overture, SUNLU, eSUN, Bambu Lab, Prusament, Creality and many more. PCTG is there too. The choice is saved on the printer, so its screen shows it too. Spools the U1 read by their tag can't be changed.
- Set each nozzle to standard or high flow, and mark hardened ones.
- The printer's files, a console for G-code, and its web interface inside the app.
- Print history with "print again", and maintenance reminders that count printing hours.
- Lists updates the printer's own updater knows about. It never installs anything on the printer from there.

### Slicing on the phone

<table>
<tr>
<td width="50%"><img src="docs/screenshots/move-models.jpg" alt="Drag one model at a time, copies too; two that are too close turn red"></td>
<td width="50%"><img src="docs/screenshots/arrange.jpg" alt="Tap Arrange to space everything neatly, and Undo to go back"></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/prime-tower.jpg" alt="Tap Move and drag the prime tower, or choose its type and nozzle"></td>
<td width="50%"><img src="docs/screenshots/support-materials.jpg" alt="The support layer touching the model printed with another nozzle, and how it looks in the layers"></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/slice-order.jpg" alt="Tap the grid button in the Slice tab and drag its boxes into your own order"></td>
<td width="50%"><img src="docs/screenshots/help-it-stick.jpg" alt="Help it stick: a support layer in another filament prints slower, a little hotter and with less fan"></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/paint-colors.jpg" alt="Paint colors: pick one of the loaded spools, then tap a side of the model or brush it on"></td>
<td width="50%"><img src="docs/screenshots/painted-model.jpg" alt="The painted model, with a nozzle for each of its colors"></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/paint-supports.jpg" alt="Painting blue where supports go and red where they mustn't, and the supports that come out of it"></td>
<td width="50%"><img src="docs/screenshots/counterbore-holes.jpg" alt="Counterbore holes: a sacrificial layer closes the step inside a screw hole"></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/mix-a-color.jpg" alt="Mix a color: open a color's nozzle list, then slide how much of each spool"></td>
<td width="50%"><img src="docs/screenshots/mixed-model.jpg" alt="The model in its mixed color, and the time and filament after slicing"></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/print-settings.jpg" alt="Basic settings: layer height, walls, top and bottom layers, infill and brim"></td>
<td width="50%"><img src="docs/screenshots/3d-view.jpg" alt="One finger looks, moves or lays the model on a face; two fingers zoom and slide"></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/own-filament.jpg" alt="Add a filament under your own name, and tune it right away or later"></td>
<td width="50%"><img src="docs/screenshots/layer-colors.jpg" alt="The finished layers, colored by speed"></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/modifiers.jpg" alt="Tap Modifiers, drag the shape over a part of the model and pick what changes inside it"></td>
<td width="50%"><img src="docs/screenshots/calibration-prints.jpg" alt="Calibration prints: pick a test, print it and tap the part that came out best"></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/model-tools.jpg" alt="Lay flat, Mirror, Cut and Remove under the model, and its size"></td>
<td width="50%"><img src="docs/screenshots/cut-a-model.jpg" alt="Tap Cut, slide the line and add pins; both halves land on the bed"></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/advanced-settings.jpg" alt="Basic and Advanced settings folded away, and speed and temperature with a change in purple"></td>
<td width="50%"><img src="docs/screenshots/surface-settings.jpg" alt="Ironing, fuzzy skin, vase mode and wider holes"></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/choose-nozzles.jpg" alt="The start window with a nozzle to choose for each filament of the file"></td>
<td width="50%"><img src="docs/screenshots/nozzle-checks.jpg" alt="A warning that a nozzle holds another material, and what else is checked"></td>
</tr>
</table>

- STL, 3MF and ZIP files. From a 3MF only the shapes and colors are used, never its printer settings.
- OrcaSlicer's U1 presets for 0.2, 0.4, 0.6 and 0.8 mm nozzles are built in. You can also import your own from Orca as a "Printer config bundle".
- Tell the app which nozzle is fitted: tap a toolhead, then **Nozzle**, and choose 0.2, 0.4, 0.6 or 0.8 mm. The printer remembers it, and layer heights, speeds and filament settings follow.
- Move, turn, resize, copy, lay on a face, and put several different models on one plate.
- Several colors, matched to the spools that are loaded. Or print models one after another, which needs no tower.
- Remembers what was loaded in each nozzle, so you can match colors and filaments with the printer off.
- Paint colors on a model with the spools you have loaded, by brush or a whole face at a time. Models that already have colors can be touched up. The paint is kept with the model.
- Mix a color you have no spool of: two or three loaded spools of the same kind take turns layer by layer, and from a distance the eye blends them. It takes about twice as long and more filament, so try a small print first.
- A prime tower you can drag where you want it. Choose a rectangle, cone or ribbed one and which nozzle prints its outside, or switch it off.
- Normal and tree supports. Another nozzle can print all of them, or only the layer that touches the model. PLA under PETG, for example, doesn't stick, so the app then leaves no gap and the underside comes out smoother. That layer also prints slower, a little hotter and with less fan so it doesn't clump on the nozzle, unless you switch "Help it stick" off. The supports under it, and the prime tower, get a few solid layers of the other filament first, so nothing is printed over gaps. That takes a little more filament and time, and clearly more when a model itself mixes the two.
- During a nozzle change, the nozzle waits over the waste chute at the back, so it doesn't drip on the prime tower.
- Drag each model and copy to its own place, or tap **Arrange** to space them all neatly, with **Undo** to go back. What stands too close turns red.
- Paint supports on the model with a brush or a bucket: blue where they should go, red where they mustn't. Use them with the automatic ones, or only where you painted. Supports already painted into a downloaded 3MF come along.
- Screw holes with a step inside (counterbore holes) can get a sacrificial layer that you push or drill out, or be bridged bit by bit, so they need no supports.
- Lay a model flat, mirror it, stretch one side, cut it in two with pins to line the halves up, or take it off the bed.
- Modifiers: put a box, cylinder, ball or cone over part of a model, and give that part other infill, walls, speed or filament, cut a hole with it, or say where supports go. Shapes like that in a downloaded 3MF are read too.
- Your own filaments: tap **Add filament**, give it any name and say which one it is closest to. The app then offers to tune it with the calibration prints and ticks off what is done. Rename or delete it any time.
- **Share filaments between my devices**, in Settings, keeps your own filaments and what is chosen for each toolhead the same on your phones and computers. It is off until you turn it on, and is kept on your own printer. Anyone else who uses Nozzlewise with that printer and turns it on sees them too.
- After slicing, color the layers by line type, filament, speed, flow, temperature, fan speed, layer time, layer height, line width, acceleration or pressure advance, as in Orca.
- Calibration prints for a filament: temperature tower, flow rate, pressure advance, retraction and fastest flow. Tap the part that came out best and the app saves it in a filament of your own. For the printer: tolerance, speed rings, ringing and cornering. There the app explains the result and changes nothing on the printer. The U1's own flow calibration, which you can tick when you start a print, sets pressure advance itself and wins over a saved one.
- **Basic settings**: layer height, walls, top and bottom layers, infill and its pattern, brim and seam. It tells you when a part seems to need supports.
- **Advanced settings**, folded away until you want them: speed, nozzle and bed temperature, ironing, fuzzy skin, vase mode, wider holes and a narrower first layer. Your presets stay as they are.
- Look through the finished layers in 3D, then send the file or save the G-code.
- Before a print starts, it checks that the loaded filament matches the file.
- Choose which nozzle prints each color as you start, without slicing again. It works for any file that says which filaments it uses, for that print only. Empty nozzles and ones of another size can't be picked, and another material gets a warning first.
- Tick bed leveling, flow calibration or the printer's own timelapse as you start a print. Your choice is remembered.

### The app itself

<table>
<tr>
<td width="50%"><img src="docs/screenshots/your-own-layout.jpg" alt="Tap the grid button, drag the dots to move a box and the bar to resize it"></td>
<td width="50%"><img src="docs/screenshots/themes.jpg" alt="Pick a theme, or use your own photo as the background"></td>
</tr>
</table>

- Tells you about new versions, and downloads and installs them when you tap the button.
- A page with tips, under **Settings**.
- Themes, colors, fonts, your own background picture, and a layout you can rearrange.
- Backup and restore of your settings.

## Firmware: Snapmaker's own and paxx12's

It works on both. [paxx12's extended firmware](https://github.com/paxx12/SnapmakerU1-Extended-Firmware) is a separate community project, not made by Snapmaker or by us. You don't need it for this app. These are the differences:

| | Snapmaker's firmware | paxx12's extended firmware |
|---|---|---|
| Camera | Pictures, up to about four a second | Real video (H.264, or MJPEG if that doesn't work) |
| USB camera | No | Yes, once it's turned on in the firmware. Pick it from the drop-down on the camera picture |
| The printer's touchscreen | No | Can be viewed in the same drop-down, once Remote Screen is on in the firmware. View only: taps don't go through |
| Chamber heater and filter | No | Yes, see [DragonBreath and Panda Breath](#dragonbreath-and-panda-breath) |
| Spoolman | No | Yes, see [Spoolman](#spoolman) |
| Key | Not needed | Only if you turned on "Require Login". Copy the API key from Fluidd's settings into the app |
| Remote access | The app installs Tailscale on the printer | The app switches on the firmware's own Tailscale, which paxx12 calls experimental |
| Tailscale updates | The app tells you, and you tap Update | Come with the firmware |

The rest works the same way on both, including slicing, loading and unloading, the filament check and the top cover.

You turn on USB cameras, Remote Screen, Spoolman and the chamber heater in the firmware's own settings page, at `http://<printer address>/firmware-config`. The app doesn't change them.

## Top cover

For Snapmaker's own top cover, on either firmware. A **Top cover** box appears on the printer's page by itself when the cover is plugged in. There is nothing to set up.

- **Exhaust fan** and **Circulation fan**, each from off to 100%.
- The chamber temperature, as the printer measures it.
- Some prints keep the chamber warm. The printer then holds the exhaust fan off, so its slider is locked and the app says why.
- Other prints cool the chamber. Then the printer may change the exhaust speed by itself, also after you set it.

No box? Then the printer doesn't see the cover. Check its plug first.

## DragonBreath and Panda Breath

The Panda Breath is a chamber heater and air filter by BIQU. [DragonBreath](https://github.com/plastikman/DragonBreath) is open firmware for it. The app shows them once they are set up on the printer; it doesn't install them. On paxx12's firmware, that is under **Integrations** in its settings page.

**With DragonBreath:**
- **Chamber** shows the temperature, and a tap sets the target.
- **DragonBreath filter** turns the air filter on and off. The switch shows what the blower really does, and says when it's running for the heater, cooling the heater down, or filtering by itself because the bed is hot.
- You get an alert when it reports a fault, and **Clear fault** resets it once the cause is fixed.
- It says when the printer can't reach the device.

**With BIQU's own firmware:** the chamber temperature and target only. We haven't tested this one.

Read [paxx12's page about chamber heaters](https://snapmakeru1-extended-firmware.pages.dev/panda_breath) before you use one. It says the U1's motherboard needs extra cooling first.

## Spoolman

[Spoolman](https://github.com/Donkie/Spoolman) keeps a list of your spools and how much is left on each. You run it yourself, for example on a Raspberry Pi. The app works with it on paxx12's firmware only.

**To set it up:**
1. Open the firmware's settings page at `http://<printer address>/firmware-config`.
2. Under **Settings**, then **Integrations**, turn on **Spoolman Integration** and enter Spoolman's address, such as `http://192.168.1.100:7912`.
3. There is nothing to set in the app. It asks through the printer.

**What you get:**
- Tap a toolhead, then **Spool**, to pick what is on it from a list you can search. The printer fills in the filament and color.
- The grams left, on each toolhead with a spool from Spoolman.
- A note before a print if a spool may run out. You can start anyway.

**Good to know:**
- A spool can't be changed during a print, or on an empty toolhead.
- To set filament and color by hand again, open **Spool** and tap **Take this spool off**.
- If the printer read a tag on the spool, the firmware links that tag to the spool you pick. Taking the spool off unlinks it.
- New spools are added in Spoolman, not in the app.
- We tested this with a simulated U1, not yet on a real one. Please open an issue if something is off.

## Good to know

- Alerts come from your phone, not from a server. If the phone is off or has no connection, nobody is told. Allow background use when the app asks, or Android may delay them.
- There is no iPhone version, and it isn't on Google Play.
- You can turn on the printer's timelapse when you start a print, but the app doesn't show the finished videos.

## Away from home

This is optional. The app can install [Tailscale](https://tailscale.com), a free private connection, on the printer. Open **Settings**, then **Remote access**, and follow the steps there. You need the printer's Root Access for a minute, which is under Settings, Maintenance on its screen.

This changes the printer's software. A firmware update removes it, and you can install it again. **Remove from the printer** undoes all of it. What is installed is in `android/app/src/u1/assets/remote/nozzlewise.sh`; the Tailscale program comes from Tailscale's own site and is checked before use.

The app looks for a newer Tailscale about once a day and tells you when there is one. It only installs it when you tap **Update** under **Remote access**: do that at home, with Root Access turned on and no print running. If the new version can't connect, the printer goes back to the old one by itself.

On paxx12's extended firmware, the app switches on the Tailscale that firmware already has. That firmware also updates it.

## Build

You need JDK 21 and the Android SDK.

```bash
cd android
./gradlew :app:testReleaseUnitTest :app:assembleRelease
```

Without a `signing-u1.properties` file the result is signed with your own debug key, so it can't update an app from the releases page. `./build-tailnet.sh` rebuilds the Tailscale library in `android/app/libs`.

## Licence

AGPL-3.0, see `LICENSE`. Parts by others are listed in `licenses/`. The slicing engine is [Your One Slicer for Android](https://github.com/taylormadearmy/u1-slicer-for-android), built on Snapmaker Orca and OrcaSlicer. The camera check uses the [PrintGuard](licenses/PrintGuard-models.md) model.
