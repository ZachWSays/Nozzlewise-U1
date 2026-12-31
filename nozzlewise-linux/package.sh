#!/bin/bash
# Makes the packages in dist/. For the owner's edition a .deb and an .rpm; for the public one (EDITION=u1) also one for Arch and an AppImage.
#   JDK=<unpacked Amazon Corretto or Temurin 21> [EDITION=u1] ./package.sh
# Needs Go, Gradle (or GRADLE=...), ImageMagick, zip, dpkg-deb and rpmbuild, and for EDITION=u1 bsdtar, zstd, mksquashfs and
# APPIMAGE_RUNTIME=<runtime-x86_64 from github.com/AppImage/type2-runtime>. The Java has to be a self-contained one, see build.gradle.kts.
set -euo pipefail
cd "$(dirname "$0")"; here=$PWD; : "${JDK:?Set JDK to a self-contained Java 21}"
edition=${EDITION:-$(sed -n 's/^edition=//p' gradle.properties)}
if [ "$edition" = u1 ]; then app=nozzlewise-u1; name="Nozzlewise for U1"; id=io.github.zachwsays.nozzlewise_u1; home=https://github.com/ZachWSays/Nozzlewise-U1; what="Watch and run your Snapmaker U1"; build=build-u1
else app=nozzlewise; name=Nozzlewise; id=io.github.zachwsays.nozzlewise; home=https://github.com/ZachWSays/Nozzlewise; what="Watch and run your 3D printers"; build=build; fi
v=$(sed -n 's/^version = "\(.*\)"/\1/p' build.gradle.kts); w=$here/$build/package; beside=$here/$build/beside/linux-x64; rm -rf "$w"; mkdir -p "$beside" "$w" dist

# The Tailscale node, with the same parts left out as on the phone.
tags=$(grep -oE 'ts_omit_ssh[^"]*' ../build-tailnet.sh | sed 's/ts_omit_desktop_sessions,//')
(cd ../tailnet && CGO_ENABLED=0 go build -trimpath -ldflags="-s -w" -tags "$tags" -o "$beside/nozzlewise-net" ./cmd/nozzlewise-net)
(cd tray && CGO_ENABLED=0 go build -trimpath -ldflags="-s -w" -o "$beside/nozzlewise-tray" .)
convert ../docs/icon.png -resize 64x64 "$beside/tray.png"
${GRADLE:-gradle} -q createDistributable -Pedition="$edition" -Pjdk="$JDK"

r=$w/root; mkdir -p "$r/opt" "$r/usr/bin" "$r/usr/share/applications" "$r/usr/share/metainfo" "$r/usr/share/doc/$app"
cp -a "$build/compose/binaries/main/app/$app" "$r/opt/"
# The library behind the camera check brings its Windows, Mac and ARM versions along: 45 MB of nothing.
zip -qd "$r"/opt/$app/lib/app/onnxruntime-*.jar 'ai/onnxruntime/native/osx*' 'ai/onnxruntime/native/win*' 'ai/onnxruntime/native/linux-aarch64*'
find "$r/opt/$app" -name "nozzlewise-*" -path "*resources*" -exec chmod 755 {} +
ln -s /opt/$app/bin/$app "$r/usr/bin/$app"
fill() { sed "s/@APP@/$app/g; s/@NAME@/$name/g; s/@WHAT@/$what/g; s/@ID@/$id/g; s#@HOME@#$home#g; s/@VERSION@/$v/g; s/@DATE@/$(date +%F)/g" "$1"; }
fill nozzlewise.desktop > "$r/usr/share/applications/$app.desktop"
# What the app stores of Fedora, Mint and Ubuntu tell about it.
{ [ "$edition" = u1 ] && sed '/^@OWN/d; s/^@U1 //' nozzlewise.metainfo.xml || sed '/^@U1/d; s/^@OWN //' nozzlewise.metainfo.xml; } > "$w/metainfo"; fill "$w/metainfo" > "$r/usr/share/metainfo/$id.metainfo.xml"
# Every usual size. The menu entry names the file itself: a menu that is already open doesn't find a new icon by its name.
for n in 16 24 32 48 64 128 256 512; do d=$r/usr/share/icons/hicolor/${n}x$n/apps; mkdir -p "$d"; convert ../docs/icon.png -resize ${n}x$n "$d/$app.png"; done
cp ../LICENSE "$r/usr/share/doc/$app/"; cp -r ../licenses "$r/usr/share/doc/$app/"
[ "$edition" != u1 ] || rm -f "$r/usr/share/doc/$app/licenses/MetalMania-OFL.txt" # a typeface that only the other edition has
chmod -R u=rwX,go=rX "$r"

# The installer's page shows only this for a file that was downloaded, and never an icon.
if [ "$edition" = u1 ]; then about="Nozzlewise watches and runs the Snapmaker U1 from one window. It is the Linux edition of the phone app Nozzlewise for U1. Not made by or connected with Snapmaker.

- Live camera, progress, temperatures and alerts
- Pause, cancel, skip a failed object, change filament and calibrate
- Find models in the 3Drop tab, slice them with OrcaSlicer and send them to the printer
- Finds the printer on your home network. Remote access is optional

After installing, Nozzlewise for U1 is in the applications menu."
else about="Nozzlewise watches and runs Klipper printers, such as the Snapmaker U1, from one window. It is the Linux edition of the Nozzlewise phone app.

- Live cameras, progress, temperatures and alerts for every printer
- Pause, cancel, skip a failed object, change filament and calibrate the U1
- Find models in the 3Drop tab, slice them with OrcaSlicer and send them to a printer
- Reaches the printers from anywhere over Tailscale, without a separate VPN

After installing, Nozzlewise is in the applications menu."; fi
# What Chromium needs is named as well, though the browser itself is only fetched when it is wanted.
mkdir "$r/DEBIAN"; cat > "$r/DEBIAN/control" <<C
Package: $app
Version: $v
Architecture: amd64
Maintainer: Nozzlewise
Section: utils
Priority: optional
Installed-Size: $(du -sk "$r" | cut -f1)
Depends: libc6 (>= 2.35), libstdc++6, libgl1, libx11-6, libxext6, libxrender1, libxtst6, libxi6, libfontconfig1, libfreetype6, libnotify-bin, libglib2.0-bin, xdg-utils, pkexec, tar, libegl1, libgles2, libnss3, libnspr4, libatk1.0-0, libatk-bridge2.0-0, libatspi2.0-0, libcups2, libasound2, libxcomposite1, libxdamage1, libxfixes3, libxrandr2, libxcb1, libxkbcommon0, libgbm1, libpango-1.0-0, libcairo2, libexpat1, libdbus-1-3, libudev1
Recommends: flatpak
Homepage: $home
Description: $what
$(sed "s/^\$/./; s/^/ /" <<< "$about")
C
dpkg-deb --root-owner-group -Zxz --build "$r" "dist/${app}_${v}_amd64.deb" >/dev/null & deb=$!

cp -a "$r" "$w/rpmroot"; rm -rf "$w/rpmroot/DEBIAN"
cat > "$w/$app.spec" <<C
%global debug_package %{nil}
%global _build_id_links none
%global __os_install_post %{nil}
Name: $app
Version: $v
Release: 1
Summary: $what
License: AGPL-3.0-only
URL: $home
AutoReqProv: no
# By file, since Fedora and openSUSE give their packages different names.
Requires: glibc >= 2.35, tar, /usr/bin/notify-send, /usr/bin/gdbus, /usr/bin/xdg-open, /usr/bin/pkexec
Requires: libX11.so.6()(64bit), libXext.so.6()(64bit), libXrender.so.1()(64bit), libXtst.so.6()(64bit), libXi.so.6()(64bit), libfontconfig.so.1()(64bit), libfreetype.so.6()(64bit), libGL.so.1()(64bit), libEGL.so.1()(64bit), libGLESv2.so.2()(64bit), libstdc++.so.6()(64bit), libnss3.so()(64bit), libnspr4.so()(64bit), libatk-1.0.so.0()(64bit), libatk-bridge-2.0.so.0()(64bit), libatspi.so.0()(64bit), libcups.so.2()(64bit), libasound.so.2()(64bit), libXcomposite.so.1()(64bit), libXdamage.so.1()(64bit), libXfixes.so.3()(64bit), libXrandr.so.2()(64bit), libxcb.so.1()(64bit), libxkbcommon.so.0()(64bit), libgbm.so.1()(64bit), libpango-1.0.so.0()(64bit), libcairo.so.2()(64bit), libexpat.so.1()(64bit), libdbus-1.so.3()(64bit), libudev.so.1()(64bit)
Recommends: flatpak
%description
$about
%install
cp -a $w/rpmroot/. %{buildroot}/
%files
%defattr(-,root,root,-)
/opt/$app
/usr/bin/$app
/usr/share/applications/$app.desktop
/usr/share/icons/hicolor/*/apps/$app.png
/usr/share/metainfo/$id.metainfo.xml
/usr/share/doc/$app
C
rpmbuild -bb --quiet --target x86_64 --define "_topdir $w/rpm" --define "_binary_payload w3T4.zstdio" "$w/$app.spec"
cp "$w"/rpm/RPMS/x86_64/*.rpm dist/; wait $deb

if [ "$edition" = u1 ]; then
# Arch Linux and those made from it, such as Manjaro, EndeavourOS and CachyOS.
a=$w/arch; cp -a "$w/rpmroot" "$a"
{ printf '%s = %s\n' pkgname $app pkgbase $app pkgver "$v-1" pkgdesc "$what" url "$home" builddate "$(date +%s)" packager "Nozzlewise" size "$(du -sb "$a" | cut -f1)" arch x86_64 license AGPL-3.0-only
  for d in 'glibc>=2.35' gcc-libs libglvnd libx11 libxext libxrender libxtst libxi fontconfig freetype2 libnotify glib2 xdg-utils polkit tar nss nspr at-spi2-core libcups alsa-lib libxcomposite libxdamage libxfixes libxrandr libxcb libxkbcommon mesa pango cairo expat dbus systemd-libs; do echo "depend = $d"; done
  echo "optdepend = flatpak: slicing, with OrcaSlicer from Flathub"; } > "$a/.PKGINFO"
(cd "$a"; bsdtar -czf .MTREE --format=mtree --options='!all,use-set,type,uid,gid,mode,time,size,sha256,link' --uid 0 --gid 0 .PKGINFO opt usr
 bsdtar -cf - --uid 0 --gid 0 --uname root --gname root .PKGINFO .MTREE opt usr | zstd -q -T0 -12 -f -o "$here/dist/$app-$v-1-x86_64.pkg.tar.zst")
# One file for any other Linux.
i=$w/image; mkdir "$i"; cp -a "$w/rpmroot/opt" "$w/rpmroot/usr" "$i/"; rm "$i/usr/bin/$app"; ln -s ../../opt/$app/bin/$app "$i/usr/bin/$app"
sed "s#^Icon=.*#Icon=$app#; s#^Terminal=.*#&\nX-AppImage-Version=$v#" "$r/usr/share/applications/$app.desktop" > "$i/$app.desktop"; cp "$r/usr/share/icons/hicolor/256x256/apps/$app.png" "$i/"; ln -s $app.png "$i/.DirIcon"
printf '#!/bin/sh\nexec "$APPDIR/opt/%s/bin/%s" "$@"\n' $app $app > "$i/AppRun"; chmod 755 "$i/AppRun"
mksquashfs "$i" "$w/image.sqfs" -root-owned -noappend -quiet -no-progress -comp zstd -Xcompression-level 15 -b 256K
cat "${APPIMAGE_RUNTIME:?Set APPIMAGE_RUNTIME}" "$w/image.sqfs" > "dist/$app-$v-x86_64.AppImage"; chmod 755 "dist/$app-$v-x86_64.AppImage"
fi
ls -lh dist
