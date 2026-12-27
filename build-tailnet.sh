#!/bin/sh
# Rebuilds android/app/libs/tailnet.aar. Needs Go 1.27+, the Android NDK, and gomobile on PATH.
set -e
cd "$(dirname "$0")/tailnet"
gomobile bind -target="${1:-android/arm64,android/amd64}" -androidapi 26 -trimpath -ldflags="-s -w" \
  -tags "ts_omit_ssh,ts_omit_taildrop,ts_omit_drive,ts_omit_kube,ts_omit_aws,ts_omit_webclient,ts_omit_completion,ts_omit_systray,ts_omit_tpm,ts_omit_desktop_sessions,ts_omit_capture,ts_omit_relayserver,ts_omit_bird" \
  -o ../android/app/libs/tailnet.aar .
rm -f ../android/app/libs/tailnet-sources.jar
