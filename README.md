# Nozzlewise for U1

An Android app to watch, control and print to a Snapmaker U1 from your phone. Search for a model, slice it and send it to the printer, all in the app and without a computer. It works at home over Wi-Fi without an account, on the printer's own firmware.

Not made by or connected with Snapmaker.

<table>
<tr>
<td width="33%" valign="top"><img src="docs/screenshots/find.jpg" alt="The app has found a Snapmaker U1 on the Wi-Fi"><br>Finds your U1 on your Wi-Fi</td>
<td width="33%" valign="top"><img src="docs/screenshots/printing.jpg" alt="A print at 62% with camera picture, time left and toolheads"><br>Camera, progress and temperatures</td>
<td width="33%" valign="top"><img src="docs/screenshots/control.jpg" alt="Toolheads, bed temperature and buttons to move the printer"><br>Move it and see every toolhead</td>
</tr>
<tr>
<td width="33%" valign="top"><img src="docs/screenshots/model.jpg" alt="A two-colour planter on the bed in 3D"><br>Turn, scale and copy a model</td>
<td width="33%" valign="top"><img src="docs/screenshots/colours.jpg" alt="Each colour of the model with the nozzle it prints from"><br>Match each colour to a loaded spool</td>
<td width="33%" valign="top"><img src="docs/screenshots/layers.jpg" alt="The sliced layers with time, weight and a Send button"><br>Check the layers, then send it</td>
</tr>
<tr>
<td width="33%" valign="top"><img src="docs/screenshots/nozzle.jpg" alt="Standard or high flow, and a switch for hardened"><br>Tell it which nozzles you have</td>
<td width="33%" valign="top"><img src="docs/screenshots/remote.jpg" alt="Three steps to set up remote access"><br>Optional remote access, step by step</td>
<td width="33%" valign="top"><img src="docs/screenshots/themes.jpg" alt="Small pictures of the themes"><br>Themes, or your own background</td>
</tr>
</table>

The print states in the pictures on this page are examples.

## Install

1. On an Android phone (Android 8 or newer, 64-bit ARM), download the `.apk` file from the [newest release](https://github.com/ZachWSays/Nozzlewise-U1/releases/latest) and open it. Allow installing from that source when Android asks.
2. Switch the U1 on and connect the phone to the same Wi-Fi.
3. Open the app and tap **Find my printer**, then **Connect**.

Nozzlewise tells you when there is a new version.

## From search to print, on your phone

1. **Search.** The **3Drop** tab opens [three-drop.com](https://three-drop.com), which searches several model sites at once. Download as many files as you like, also as a ZIP. They gather in a list, and you tick which ones go on the plate in the **Slice** tab. Some sites ask you to sign in first. You can also open an STL, 3MF or ZIP from your phone, or share one to Nozzlewise from another app.
2. **Slice.** Place the model, turn it, change its size or make copies. Choose supports, walls, infill and which nozzle prints each colour, then slice. This happens on the phone itself, with OrcaSlicer's presets for the U1 and all four nozzle sizes. You can also import your own printer from Orca.
3. **Print.** Look through the layers, send the file to the U1 and start it. Nozzlewise first checks that the right filament is loaded.

## Tips: what to tap and hold

<table>
<tr>
<td width="33%" valign="top"><img src="docs/screenshots/tip-hold-the-printer.jpg" alt="Hold the printer in the list and a menu opens"></td>
<td width="33%" valign="top"><img src="docs/screenshots/tip-tap-a-toolhead.jpg" alt="Tap a toolhead to change, load or unload its filament"></td>
<td width="33%" valign="top"><img src="docs/screenshots/tip-download-a-kit.jpg" alt="Tap Choose, then tick the parts for this plate"></td>
</tr>
<tr>
<td width="33%" valign="top"><img src="docs/screenshots/tip-3d-view.jpg" alt="What one and two fingers do in the 3D view"></td>
<td width="33%" valign="top"><img src="docs/screenshots/tip-skip-objects.jpg" alt="Tap Skip objects during a print, then the one that failed"></td>
<td width="33%" valign="top"><img src="docs/screenshots/tip-your-own-layout.jpg" alt="Tap the grid button, drag the dots to move and the bar to resize"></td>
</tr>
</table>

| To do this | Do that |
|---|---|
| Open updates, print history, maintenance or settings | **Hold** the printer in the list |
| Set a toolhead's filament, colour, temperature or nozzle | **Tap** the toolhead |
| Load or unload filament | **Tap** the toolhead, then **Load** or **Unload** (not during a print) |
| Print a kit with many parts | Download them all in the **3Drop** tab, tap **Choose** and tick the ones for this plate |
| Turn the 3D view | Drag with **one finger**, with **Look** on |
| Zoom or slide the 3D view | Use **two fingers** |
| Move a model on the bed | Tap **Move**, then drag it |
| Lay a model on another side | Tap **Lay on a face**, then tap that side |
| Leave out one part that failed | Tap **Skip objects** during the print |
| Move the boxes on a printer's page | Tap the **grid button** at the top, then drag the dots. Drag the bar on the edge to change the width |
| Open a model from another app | **Share** the file to Nozzlewise |
| See your printer on the home screen | Hold an empty spot there, choose **Widgets**, then **Nozzlewise** |

## What else it does

- Shows the camera, progress, temperatures and what is loaded in each nozzle.
- Pauses, resumes and cancels prints, moves the printer, sets temperatures, fans and the light.
- Tells you when a print finishes, pauses or goes wrong. Everything is checked on the phone; nothing goes through a server of ours.
- Knows whether each nozzle is standard or high flow, and slices for it.

## Away from home

This is optional. The app can install [Tailscale](https://tailscale.com), a free private connection, on the printer. Open **Settings**, then **Remote access**, and follow the steps there. You need the printer's Root Access for a minute, which is under Settings, Maintenance on its screen.

This changes the printer's software. A firmware update removes it, and you can install it again. **Remove from the printer** undoes all of it. What is installed is in `android/app/src/u1/assets/remote/nozzlewise.sh`; the Tailscale program comes from Tailscale's own site and is checked before use.

On paxx12's extended firmware, the app switches on the Tailscale that firmware already has.

## Build

You need JDK 21 and the Android SDK.

```bash
cd android
./gradlew :app:testReleaseUnitTest :app:assembleRelease
```

Without a `signing-u1.properties` file the result is signed with your own debug key, so it can't update an app from the releases page. `./build-tailnet.sh` rebuilds the Tailscale library in `android/app/libs`.

## Licence

AGPL-3.0, see `LICENSE`. Parts by others are listed in `licenses/`. The slicing engine is [Your One Slicer for Android](https://github.com/taylormadearmy/u1-slicer-for-android), built on Snapmaker Orca and OrcaSlicer. The camera check uses the [PrintGuard](licenses/PrintGuard-models.md) model.
