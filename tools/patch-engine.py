"""Lets the slicing engine keep a profile's own prime tower setting.

The engine is libprusaslicer-jni.so from github.com/taylormadearmy/u1-slicer-for-android (AGPL-3.0, commit 95ed8c0).
Its generic route, applyConfigToPrusa in sapil_print.cpp, always puts enable_prime_tower = 0 over the profile. This
replaces the two instructions that store that value, so the profile decides. Nothing else in the file changes.

    python3 tools/patch-engine.py original.so android/app/src/main/jniLibs/arm64-v8a/libprusaslicer-jni.so
"""
import hashlib, sys

AT = 0x786B3C
OLD = bytes.fromhex("001d40f9" "151d00f9")  # ldr x0, [x8, #0x38]; str x21, [x8, #0x38]
NEW = bytes.fromhex("e00315aa" "1f2003d5")  # mov x0, x21 (the unused value is freed); nop
SHA = "ef51826082b6e46ea94fb368e25e874312b3dfc1804623f461b082fce096fd0e"

data = bytearray(open(sys.argv[1], "rb").read())
if hashlib.sha256(data).hexdigest() != SHA or data[AT:AT + 8] != OLD:
    sys.exit("This is not the engine the patch was made for.")
data[AT:AT + 8] = NEW
open(sys.argv[2], "wb").write(data)
