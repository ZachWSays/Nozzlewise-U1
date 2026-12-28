# Nozzlewise for U1

An Android app to watch, control and print to a Snapmaker U1 from your phone. Search for a model, slice it and send it to the printer, all in the app and without a computer. It works at home over Wi-Fi without an account, on the printer's own firmware.

**Away from home too, if you want it.** The app can set up [Tailscale](https://tailscale.com), a free private connection, on your U1. Then you can watch the camera, get alerts, slice and start prints from anywhere, much like at home. It's optional, and the app walks you through it: see [Away from home](#away-from-home).

Built with AI, directed and tested by a U1 owner. Not made by or connected with Snapmaker.

<table>
<tr>
<td width="50%"><img src="docs/screenshots/cover.jpg" alt="Nozzlewise for U1: the printer list and a running print with camera, progress and temperatures"></td>
<td width="50%"><img src="docs/screenshots/setup.jpg" alt="Set up in a minute: tap Connect. Remote access is optional"></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/search-to-print.jpg" alt="From model to print on the phone: place it, match the colours, check the layers and send"></td>
<td width="50%"><img src="docs/screenshots/download-a-kit.jpg" alt="Print a whole kit at once: tap Choose, then tick the parts for this plate"></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/hold-the-printer.jpg" alt="Hold the printer in the list for more: updates, history, maintenance and settings"></td>
<td width="50%"><img src="docs/screenshots/tap-a-toolhead.jpg" alt="Tap a toolhead to change, load or unload its filament"></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/skip-objects.jpg" alt="Tap Skip objects during a print, then the object that failed"></td>
<td width="50%"><img src="docs/screenshots/your-own-layout.jpg" alt="Tap the grid button, drag the dots to move a box and the bar to resize it"></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/3d-view.jpg" alt="One finger looks, moves or lays the model on a face; two fingers zoom and slide"></td>
<td width="50%"><img src="docs/screenshots/themes.jpg" alt="Pick a theme, or use your own photo as the background"></td>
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

The same list is in the app under **Settings**, then **Tips**.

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
