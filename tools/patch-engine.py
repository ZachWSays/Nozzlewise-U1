"""Lets the slicing engine keep a profile's own prime tower setting, and take filaments that are mixed from others.

The engine is libprusaslicer-jni.so from github.com/taylormadearmy/u1-slicer-for-android (AGPL-3.0, commit 95ed8c0).

1. Its generic route, applyConfigToPrusa in sapil_print.cpp, always puts enable_prime_tower = 0 over the profile. This
   replaces the two instructions that store that value, so the profile decides.
2. The same route refuses a part whose filament has a higher number than the printer has nozzles. Mixed filaments
   (mixed_filament_definitions in the profile) come after the nozzles, so that check now allows 16. The app looks at
   the nozzles in the finished file itself. The value is 16 instead of the number of nozzles in one instruction.

Nothing else in the file changes. An engine that has the first change already gets the second.

    python3 tools/patch-engine.py original.so android/app/src/main/jniLibs/arm64-v8a/libprusaslicer-jni.so
"""
import hashlib, sys

SHA = "ef51826082b6e46ea94fb368e25e874312b3dfc1804623f461b082fce096fd0e"
CHANGES = [
    (0x786B3C, "001d40f9" "151d00f9", "e00315aa" "1f2003d5"),  # ldr x0, [x8, #0x38]; str x21, [x8, #0x38] -> mov x0, x21 (the unused value is freed); nop
    (0x782038, "28e340b9", "08028052"),  # ldr w8, [x25, #0xe0] -> mov w8, #16
]

data = bytearray(open(sys.argv[1], "rb").read()); original = bytearray(data)
for at, old, new in CHANGES:
    old, new = bytes.fromhex(old), bytes.fromhex(new)
    if data[at:at + len(old)] not in (old, new):
        sys.exit("This is not the engine the patch was made for.")
    original[at:at + len(old)] = old; data[at:at + len(new)] = new
if hashlib.sha256(original).hexdigest() != SHA:
    sys.exit("This is not the engine the patch was made for.")
open(sys.argv[2], "wb").write(data)
