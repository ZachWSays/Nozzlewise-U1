#!/bin/bash
# Makes the installer for Windows in dist/, from Linux:
#   [QUICK=1] JDK=<unpacked Java 21 for Linux> WINJDK=<the same Java for Windows, unpacked> [EDITION=u1] windows/package.sh
# Needs what ../package.sh does, and makensis (NSIS) and go-winres (github.com/tc-hib/go-winres).
set -euo pipefail
cd "$(dirname "$0")/.."; here=$PWD; : "${JDK:?Set JDK}" "${WINJDK:?Set WINJDK}"
edition=${EDITION:-$(sed -n 's/^edition=//p' gradle.properties)}
if [ "$edition" = u1 ]; then app=nozzlewise-u1; name="Nozzlewise for U1"; home=https://github.com/ZachWSays/Nozzlewise-U1; build=build-windows-u1; what="Watch and run your Snapmaker U1"
else app=nozzlewise; name=Nozzlewise; home=https://github.com/ZachWSays/Nozzlewise; build=build-windows; what="Watch and run your 3D printers"; fi
v=$(sed -n 's/^version = "\(.*\)"/\1/p' build.gradle.kts); w=$here/$build/package; r=$w/root; rm -rf "$w"; mkdir -p "$r/app/resources" dist
${GRADLE:-gradle} -q jars -Pos=windows -Pedition="$edition"

# The icon, and the details that Windows shows about each program. The app reads InternalName and ProductVersion of an update before it takes it.
convert ../docs/icon.png -define icon:auto-resize=256,64,48,32,24,16 "$w/icon.ico"; convert ../docs/icon.png -resize 256x256 "$w/icon.png"
mark() { # <file> <what it is>
  cat > "$w/winres.json" <<J
{"RT_GROUP_ICON":{"APP":{"0000":"icon.png"}},"RT_VERSION":{"#1":{"0000":{"fixed":{"file_version":"$v.0","product_version":"$v.0"},"info":{"0409":{"CompanyName":"Nozzlewise","FileDescription":"$2","FileVersion":"$v","InternalName":"$app","LegalCopyright":"AGPL-3.0","ProductName":"$name","ProductVersion":"$v"}}}}}}
J
  (cd "$w" && go-winres patch --in winres.json --no-backup --authenticode=remove "$1"); }

tags=$(grep -oE 'ts_omit_ssh[^"]*' ../build-tailnet.sh | sed 's/ts_omit_desktop_sessions,//')
(cd ../tailnet && CGO_ENABLED=0 GOOS=windows GOARCH=amd64 go build -trimpath -ldflags="-s -w -H windowsgui" -tags "$tags" -o "$r/app/resources/nozzlewise-net.exe" ./cmd/nozzlewise-net)
(cd tray && CGO_ENABLED=0 GOOS=windows GOARCH=amd64 go build -trimpath -ldflags="-s -w -H windowsgui -X main.edition=$app" -o "$r/app/resources/nozzlewise-tray.exe" .)
cp "$w/icon.ico" "$r/app/resources/tray.ico"; cp "$w/icon.png" "$r/app/resources/icon.png"

cp "$build"/jars/*.jar "$r/app/"; a=$(ls "$r"/app/skiko-awt-runtime-angle-windows-x64-*.jar); unzip -qoj "$a" libEGL.dll libGLESv2.dll -d "$r/app/resources"; rm "$a"
# The camera check brings its versions for other systems along.
zip -qd "$r"/app/onnxruntime-*.jar 'ai/onnxruntime/native/osx*' 'ai/onnxruntime/native/linux*' 'ai/onnxruntime/native/win-arm64*' '*.pdb' || [ $? = 12 ]

"$JDK/bin/jlink" --module-path "$WINJDK/jmods" --add-modules java.base,java.desktop,java.logging,java.instrument,java.naming,java.net.http,jdk.unsupported,java.management,java.sql,jdk.crypto.ec,jdk.accessibility,jdk.crypto.mscapi --strip-debug --no-man-pages --no-header-files --strip-native-commands --output "$r/runtime" 2>/dev/null
# The program that starts it all comes from the Java for Windows: it is what jpackage itself would put there.
"$JDK/bin/jmod" extract --dir "$w/jpackage" "$WINJDK/jmods/jdk.jpackage.jmod" >/dev/null 2>&1; cp "$w/jpackage/classes/jdk/jpackage/internal/resources/jpackageapplauncherw.exe" "$r/$app.exe"; chmod 755 "$r/$app.exe"
{ echo "[Application]"; (cd "$r/app"; ls *.jar | sed 's/^/app.classpath=$APPDIR\\/'); echo "app.mainclass=app.printdeck.MainKt"; echo; echo "[JavaOptions]"
  for o in "-Djpackage.app-version=$v" '-Dcompose.application.resources.dir=$APPDIR\resources' -Dcompose.application.configure.swing.globals=true --add-exports=java.desktop/sun.awt=ALL-UNNAMED --add-opens=java.desktop/java.awt.event=ALL-UNNAMED -Xms64m -Xmx1g -XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=25 -XX:+ExplicitGCInvokesConcurrent -XX:G1PeriodicGCInterval=60000 --enable-native-access=ALL-UNNAMED; do echo "java-options=$o"; done; } | sed 's/$/\r/' > "$r/app/$app.cfg"
mark "$r/$app.exe" "$name"; mark "$r/app/resources/nozzlewise-tray.exe" "$name"; mark "$r/app/resources/nozzlewise-net.exe" "$name, connection"
cp ../LICENSE "$r/LICENSE.txt"; cp -r ../licenses "$r/licenses"; [ "$edition" != u1 ] || rm -f "$r/licenses/MetalMania-OFL.txt"

makensis -V2 ${QUICK:+-DQUICK} -INPUTCHARSET UTF8 -DAPP=$app -DNAME="$name" -DVERSION=$v -DHOME="$home" -DWHAT="$what" -DROOT="$r" -DICON="$w/icon.ico" -DSIZE="$(du -sk "$r" | cut -f1)" -DOUT="$here/dist/$app-$v-setup.exe" windows/installer.nsi
ls -lh "dist/$app-$v-setup.exe"
