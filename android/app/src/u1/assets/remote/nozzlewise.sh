#!/bin/sh
# Nozzlewise's remote access for the Snapmaker U1. It runs on the printer, as root.
#
# Snapmaker's own firmware: puts Tailscale (https://tailscale.com, BSD-3-Clause) in a folder of its own and has it started with
# the printer. It runs in "userspace" mode, which needs no kernel module and leaves the printer's network settings alone.
# paxx12's extended firmware: only switches on the Tailscale that firmware already offers.
#
# Usage: nozzlewise.sh look | unpack < tailscale.tgz | stage < tailscale.tgz | swap | install | start | stop | run | up | status | remove
# ROOT is only set by the tests.

ROOT="${ROOT:-}"
CFG=/home/lava/printer_data/config/extended/extended2.cfg
SOCK="$ROOT/var/run/nozzlewise-tailscaled.sock"
PID="$ROOT/var/run/nozzlewise.pid"; KID="$ROOT/var/run/nozzlewise-tailscaled.pid"
MARK="# nozzlewise"
# The firmware runs only the start scripts it came with, so one of those has to start this one.
HOOK="$ROOT/etc/init.d/S99input-event-daemon"

if [ -d "$ROOT/userdata" ]; then D="$ROOT/userdata/nozzlewise"; else D="$ROOT/oem/apps/nozzlewise"; fi
extended() { [ -d "$ROOT/usr/local/share/firmware-config" ]; }
ts() { if extended; then /usr/local/bin/tailscale "$@"; else "$D/tailscale" --socket="$SOCK" "$@"; fi; }
# Puts the version from before a change back, with its sign-in.
back() {
    [ -x "$D.old/tailscaled" ] && [ -d "$D.old/state" ] && { rm -rf "$D/state"; mv "$D.old/state" "$D/state"; }
    for f in tailscale version tailscaled; do [ -f "$D.old/$f" ] && mv -f "$D.old/$f" "$D/"; done; rm -rf "$D.old" "$D.new"
}
alive() { [ -f "$1" ] && kill -0 "$(cat "$1")" 2>/dev/null; }

case "$1" in
look)
    echo "arch=$(uname -m)"
    extended && echo "firmware=extended" || echo "firmware=stock"
    extended && [ -x /usr/local/bin/extended-pkg ] && [ -x /etc/init.d/S99vpn ] && echo "vpn=yes"
    mkdir -p "$(dirname "$D")" && echo "free=$(df -Pk "$(dirname "$D")" | awk 'NR==2 {print $4}')"
    [ -x "$D/tailscaled" ] && echo "have=$(cat "$D/version" 2>/dev/null)"
    [ -f "$HOOK" ] && echo "hook=yes"
    # Someone may have put Tailscale on it already. Then it stays as it is.
    if ! extended && ! [ -x "$D/tailscaled" ] && pidof tailscaled >/dev/null 2>&1; then echo "other=yes"; fi
    ;;
unpack) # the Tailscale archive comes in through the pipe
    rm -rf "$D.new"; mkdir -p "$D.new" || exit 1
    tar xzf - -C "$D.new" || { rm -rf "$D.new"; echo "unpacking failed"; exit 1; }
    mkdir -p "$D/state" && chmod 700 "$D" "$D/state" || exit 1
    sh "$0" stop >/dev/null 2>&1
    mv -f "$D.new"/*/tailscale "$D.new"/*/tailscaled "$D/" || exit 1
    rm -rf "$D.new"; chmod 755 "$D/tailscale" "$D/tailscaled"
    "$D/tailscaled" --version >/dev/null || { echo "it doesn't run on this printer"; exit 1; }
    "$D/tailscaled" --version | head -n 1 > "$D/version"
    ;;
stage) # a newer one, put beside the one that runs
    rm -rf "$D.new"; mkdir -p "$D.new" && chmod 700 "$D.new" || exit 1
    tar xzf - -C "$D.new" || { rm -rf "$D.new"; echo "unpacking failed"; exit 1; }
    mv -f "$D.new"/*/tailscale "$D.new"/*/tailscaled "$D.new/" && chmod 755 "$D.new/tailscale" "$D.new/tailscaled" || { rm -rf "$D.new"; exit 1; }
    "$D.new/tailscaled" --version >/dev/null || { rm -rf "$D.new"; echo "it doesn't run on this printer"; exit 1; }
    ;;
swap) # changes to it, and back when it doesn't connect: then the answer is 3. Goes on by itself should the phone go away.
    trap '' HUP PIPE # not TERM: what is started here would then ignore it too, and could no longer be stopped
    SWAP=1; export SWAP
    [ -x "$D/tailscaled" ] && [ -x "$D.new/tailscaled" ] && [ -x "$D.new/tailscale" ] || exit 1
    want='"BackendState"'; ts status --json --peers=false 2>/dev/null | grep -q '"BackendState": *"Running"' && want='"BackendState": *"Running"'
    sh "$0" stop >/dev/null 2>&1
    rm -rf "$D.old"; mkdir -p "$D.old" && chmod 700 "$D.old" && cp -a "$D/state" "$D.old/state" || { rm -rf "$D.old" "$D.new"; sh "$0" start; echo "no room for a copy"; exit 1; }
    mv "$D/tailscale" "$D/tailscaled" "$D/version" "$D.old/"; mv "$D.new/tailscale" "$D.new/tailscaled" "$D/"
    "$D/tailscaled" --version | head -n 1 > "$D/version"
    [ "$0" = "$D/nozzlewise.sh" ] || cp "$0" "$D/nozzlewise.sh"; chmod 755 "$D/nozzlewise.sh"
    "$D/nozzlewise.sh" start >/dev/null 2>&1; n=0
    while [ $n -lt ${WAIT:-60} ]; do
        sleep 1; n=$((n+1))
        if ts status --json --peers=false 2>/dev/null | grep -q "$want"; then rm -rf "$D.old" "$D.new"; exit 0; fi
    done
    "$D/nozzlewise.sh" stop >/dev/null 2>&1
    back
    "$D/nozzlewise.sh" start >/dev/null 2>&1; exit 3
    ;;
install)
    if extended; then
        /usr/local/bin/extended-pkg tailscale download || exit 1
        /usr/local/bin/extended-config.py add "$CFG" remote_access vpn tailscale || exit 1
        /etc/init.d/S99vpn restart; exit
    fi
    [ -x "$D/tailscaled" ] || exit 1
    [ "$0" = "$D/nozzlewise.sh" ] || cp "$0" "$D/nozzlewise.sh"; chmod 755 "$D/nozzlewise.sh"
    if [ -f "$HOOK" ]; then
        if ! grep -q "$MARK" "$HOOK"; then
            awk -v l="[ -x ${D#"$ROOT"}/nozzlewise.sh ] && ${D#"$ROOT"}/nozzlewise.sh \"\$1\" >/dev/null 2>&1 & $MARK" '{print} NR==1 {print l}' "$HOOK" > "$HOOK.new" || exit 1
            cat "$HOOK.new" > "$HOOK"; rm -f "$HOOK.new"
        fi
        # Without this file the firmware undoes every change to its start scripts when it starts.
        if [ ! -f "$ROOT/oem/.debug" ]; then touch "$ROOT/oem/.debug"; echo "made by Nozzlewise" > "$ROOT/oem/.debug.nozzlewise"; fi
    fi
    "$D/nozzlewise.sh" start
    ;;
start)
    # The power went off in the middle of a change: nobody has seen the new one work, so the old one comes back.
    [ -z "$SWAP" ] && [ -d "$D.old" ] && back
    [ -x "$D/tailscaled" ] || exit 1
    alive "$PID" && exit 0
    if command -v start-stop-daemon >/dev/null; then start-stop-daemon -S -b -m -p "$PID" -x "$D/nozzlewise.sh" -- run
    else "$D/nozzlewise.sh" run >/dev/null 2>&1 </dev/null & echo $! > "$PID"; fi
    ;;
run) # keeps it running, and out of the way of the print
    mkdir -p "$ROOT/var/run"; calm=; command -v nice >/dev/null && calm="nice -n 10"
    while :; do
        GOMEMLIMIT=64MiB GOGC=70 TS_NO_LOGS_NO_SUPPORT=true $calm "$D/tailscaled" --tun=userspace-networking --statedir="$D/state" --socket="$SOCK" >/dev/null 2>&1 &
        kid=$!; echo "$kid" > "$KID"
        echo 900 > "/proc/$kid/oom_score_adj" 2>/dev/null # if memory runs short, this goes before the printer's own programs
        wait "$kid"; sleep 10
    done
    ;;
stop)
    alive "$PID" && kill "$(cat "$PID")" 2>/dev/null
    if alive "$KID"; then
        kill "$(cat "$KID")" 2>/dev/null; n=0
        while alive "$KID" && [ $n -lt 5 ]; do sleep 1; n=$((n+1)); done
        alive "$KID" && kill -9 "$(cat "$KID")" 2>/dev/null
    fi
    rm -f "$PID" "$KID"
    ;;
up) # asks Tailscale for a link to sign in with; "status" then has it
    if extended; then ts up --timeout=900s >/dev/null 2>&1 </dev/null &
    else ts up --hostname=snapmaker-u1 --accept-dns=false --timeout=900s >/dev/null 2>&1 </dev/null & fi
    ;;
status) ts status --json --peers=false ;;
remove)
    if extended; then
        /usr/local/bin/extended-config.py add "$CFG" remote_access vpn none; ts logout; /etc/init.d/S99vpn stop; exit 0
    fi
    alive "$KID" && ts logout >/dev/null 2>&1
    "$D/nozzlewise.sh" stop 2>/dev/null
    if [ -f "$HOOK" ] && grep -q "$MARK" "$HOOK"; then grep -v "$MARK" "$HOOK" > "$HOOK.new"; cat "$HOOK.new" > "$HOOK"; rm -f "$HOOK.new"; fi
    # Other additions may count on this file by now.
    if [ -f "$ROOT/oem/.debug.nozzlewise" ]; then
        rm -f "$ROOT/oem/.debug.nozzlewise"
        ls "$ROOT"/etc/init.d/*.stock "$ROOT"/oem/.debug.* >/dev/null 2>&1 || [ -d "$ROOT/userdata/helixscreen" ] || rm -f "$ROOT/oem/.debug"
    fi
    rm -rf "$D" "$D.new" "$D.old" "$SOCK"
    ;;
*) exit 0 ;;
esac
