<img src="../docs/icon.png" width="110" alt="An owl printed in rainbow filament, with a brass nozzle for a beak">

# Nozzlewise for U1, on Windows and Linux

[![Try the app in your browser: open the demo](../docs/screenshots/try-it.jpg)](https://zachwsays.github.io/Nozzlewise-U1/)

**[Try the app in your browser](https://zachwsays.github.io/Nozzlewise-U1/)**: a working demo of the phone app, nothing to install. Or [pick your download](#which-file-to-download).

The same app as on the phone, in a window on your computer: watch and control a Snapmaker U1, find a model, slice it and send it. It works on Snapmaker's own firmware and on paxx12's extended firmware.

Built with AI, directed and tested by a U1 owner. Not made by or connected with Snapmaker.

<table>
<tr>
<td width="50%"><img src="docs/printer.jpg" alt="The printer's page with camera, progress, temperatures and controls"></td>
<td width="50%"><img src="docs/live.jpg" alt="The running print in 3D in place of the camera"></td>
</tr>
<tr>
<td width="50%"><img src="docs/drop.jpg" alt="The 3Drop tab, which searches the model sites"></td>
<td width="50%"><img src="docs/layers.jpg" alt="A sliced model with its prime tower, layer by layer"></td>
</tr>
<tr>
<td width="50%"><img src="docs/paint.jpg" alt="Painting a model with the loaded spools"></td>
<td width="50%"><img src="docs/start.jpg" alt="The start window: a nozzle for each color, and bed leveling, flow calibration and timelapse"></td>
</tr>
<tr>
<td width="50%"><img src="docs/modifiers.jpg" alt="Modifiers: an orange box over one part of a model, and what changes inside it"></td>
<td width="50%"><img src="docs/calibration-prints.jpg" alt="A temperature tower, ready to slice"></td>
</tr>
</table>

The prints in these pictures are simulated. The camera picture is from a real U1.

## Which file to download

Everything is on the [releases page](https://github.com/ZachWSays/Nozzlewise-U1/releases), under the newest release with **Windows and Linux** in its name. You need a 64-bit Intel or AMD computer.

| Your computer | File |
|---|---|
| Windows 10 or 11 | `setup.exe`, see [Windows](#windows) |
| Mint 22, Ubuntu 24.04, Debian 13 or newer, and others made from them, such as Pop!_OS and Zorin OS | `.deb` |
| Fedora, openSUSE Tumbleweed | `.rpm` |
| Arch, Manjaro, EndeavourOS, CachyOS | `.pkg.tar.zst` |
| Anything else, such as SteamOS and Bazzite | `.AppImage` |

### Windows

1. Download **[nozzlewise-u1-0.2.34-setup.exe](https://github.com/ZachWSays/Nozzlewise-U1/releases/download/linux-0.2.34/nozzlewise-u1-0.2.34-setup.exe)**.
2. Your browser or Windows will probably warn you, because the file isn't signed yet and few people have downloaded it. In the browser, choose to **keep** it. If Windows says "Windows protected your PC", click **More info**, then **Run anyway**.
3. Click **Install**. It installs for you alone, so Windows doesn't ask for a password.

A signature costs money or takes an application, so for now the warning stays. If you'd rather check the file first: its SHA-256 is on the release page, and all of the code is here. Updates from within the app don't show the warning.

### Linux

Open a terminal in the folder you downloaded to.

**Mint, Ubuntu, Debian:**

```bash
sudo apt install ./nozzlewise-u1_0.2.34_amd64.deb
```

**Fedora:**

```bash
sudo dnf install ./nozzlewise-u1-0.2.34-1.x86_64.rpm
```

**openSUSE** (the file has no signature of its own, so zypper has to be told that's fine):

```bash
sudo zypper install --allow-unsigned-rpm ./nozzlewise-u1-0.2.34-1.x86_64.rpm
```

**Arch and its relatives:**

```bash
sudo pacman -U ./nozzlewise-u1-0.2.34-1-x86_64.pkg.tar.zst
```

**The AppImage** is one file that needs no installing. Put it where it can stay, allow it to run, and open it:

```bash
chmod +x nozzlewise-u1-0.2.34-x86_64.AppImage
```

```bash
./nozzlewise-u1-0.2.34-x86_64.AppImage
```

**Settings**, **Check for updates** in the app can add it to your start menu. If it says "Cannot mount AppImage", install `fuse3`, or start it with `--appimage-extract-and-run`.

## The first time

1. Switch the U1 on, and connect the computer to the same network.
2. Click **Find my printer**, then **Connect**. No account needed.
3. **3Drop** tab: click **Get the browser** (Chromium, 150 MB, once).
4. **Slice** tab: click **Get OrcaSlicer** (about 1 GB, once). On Windows it comes from OrcaSlicer's own page on GitHub, and one you already have is left alone. On Linux it comes from Flathub, so your computer needs Flatpak; Mint, Fedora and SteamOS have it already. OrcaSlicer's presets for the U1 are built in.

## Updates

The app looks for a new version when you open it and every few hours. **Download and install** under **Settings**, **Check for updates** does the rest and opens the app again. Linux packages ask for your computer's password; Windows and the AppImage don't.

## Mouse, keys and touch

| To do this | Do that |
|---|---|
| Updates, print history, maintenance, calibration, settings | **Right-click** the printer, or hold a finger on it |
| Set a toolhead's filament, color or nozzle, load or unload | **Click** the toolhead |
| Watch the print in 3D | **3D print** on the video. Drag to turn it; click it once and the wheel zooms |
| Close what you just opened, or go one page back | **Escape** or the mouse's back button. Inside a web page, the mouse's |
| Camera full screen | **Click** the video, then the full screen button. **Escape** closes it. The screen stays on meanwhile |
| Turn, zoom, slide the 3D view | Drag, wheel, drag with the right button |
| Move a model or the prime tower | **Move** in the slicer, then drag it |
| Paint colors or supports | The left button paints, the right one turns the view |
| Make everything larger or smaller | **Settings**, **Appearance**, **Size** |
| Close the window, end the app | **Ctrl+W**, **Ctrl+Q** |

Closing the window doesn't end the app: it goes on watching and sends desktop notifications. **Quit** ends it. To end it from a terminal on Linux:

```bash
nozzlewise-u1 --quit
```

What the app can do is on the [main page](../README.md#everything-it-does). Different here: no home screen widget, and slicing is done by the regular OrcaSlicer behind the page.

## Away from home

Optional, as on the phone. **Right-click** the printer, then **Remote access** puts [Tailscale](https://tailscale.com) on the printer, or switches on the one in paxx12's firmware. The computer signs in through the app itself, so it needs no Tailscale program. More on the [main page](../README.md#away-from-home).

## Tested so far

- An edition of this app with the same code is in use on real computers with **Linux Mint 22** and **Fedora 45**.
- These packages were installed and opened in containers with a simulated U1: Mint 22, Ubuntu 24.04, Debian 13, Fedora 45, openSUSE Tumbleweed, Arch, and the AppImage.
- **Windows 11:** in use on a real computer, in an edition with the same code. This one was installed and opened on a clean Windows with a simulated U1. Windows 10 hasn't been tried.
- **Known on Windows:** 3Drop can scroll less smoothly in a very wide window, a touchscreen works like a mouse, and slicing shows no percentage.
- **Not tried yet:** SteamOS, Bazzite, Manjaro and the others named above. [Open an issue](https://github.com/ZachWSays/Nozzlewise-U1/issues) if something is off.

## Remove it

**Windows:** Settings, Apps, **Nozzlewise for U1**, Uninstall. Your settings stay unless you choose to remove them too.

**Linux:**

```bash
sudo apt remove nozzlewise-u1
```

Or `dnf remove`, `zypper remove`, `pacman -R`. For the AppImage, delete the file. Your settings stay in `~/.local/share/nozzlewise-u1`; delete that folder too if you want everything gone.

## Build

It compiles the phone app's own source from `../android` and changes what `changes.txt` lists. You need JDK 21, Go and the Android SDK. The packages also need `rpmbuild`, `bsdtar`, `mksquashfs` and the [AppImage runtime](https://github.com/AppImage/type2-runtime/releases).

```bash
gradle test
```

```bash
EDITION=u1 JDK=<folder of a self-contained Java 21> APPIMAGE_RUNTIME=<the runtime> ./package.sh
```

The Windows installer is made on Linux too, with `windows/package.sh`, which says at the top what it needs.

AGPL-3.0, like the phone app. The licenses of what comes along are in [Linux-app.md](../licenses/Linux-app.md).
