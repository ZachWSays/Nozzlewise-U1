#!/usr/bin/env python3
"""Collects the filaments the owner's own app offers besides those in an export, for the Snapmaker U1.

    python3 tools/more-filaments.py android/app/src

Run it after bundle-presets.py and u1-presets.py. Snapmaker's own presets are in src/own's snapmaker.json already; more.json only
lists them. What only OrcaSlicer has is copied from the U1 edition's assets with all it builds on, because the two use the same
names for different presets.

Elegoo and Overture have no presets for the U1 anywhere. Theirs in OrcaSlicer's library are for any printer, so each is put on top
of Snapmaker's for the same kind of plastic: what belongs to the plastic is the brand's, what belongs to the printer (bed, pressure
advance, retraction, cooling time) stays Snapmaker's, and the flow never goes over what Snapmaker allows. "set" says which of the two files a filament builds on.
"""
import json, re, sys

src = sys.argv[1]
def read(p): return json.load(open(f"{src}/{p}", encoding="utf-8"))
mine = read("own/assets/slicing/snapmaker.json")["filament"]
theirs = read("u1/assets/slicing/snapmaker.json")["filament"]; ready = read("u1/assets/slicing/ready.json")

# Snapmaker has unfinished presets too, without so much as a temperature. Those are left out.
VITAL = ("nozzle_temperature", "nozzle_temperature_initial_layer", "filament_max_volumetric_speed", "filament_type", "hot_plate_temp", "filament_density", "filament_flow_ratio", "fan_max_speed")
def whole(presets, n):
    got = set()
    while n: got |= presets[n].keys(); n = presets[n].get("inherits")
    return got.issuperset(VITAL)

library = read("main/assets/slicing/orca.json")["filament"]
def full(presets, n):
    d = presets[n]; return {**(full(presets, d["inherits"]) if d.get("inherits") else {}), **d}
def one(v): return v[0] if isinstance(v, list) else v
PLASTIC = ("nozzle_temperature", "nozzle_temperature_initial_layer", "nozzle_temperature_range_low", "nozzle_temperature_range_high", "filament_density", "filament_flow_ratio", "fan_min_speed", "fan_max_speed")
# What to build on, by what the name holds; the first that fits. None: Snapmaker has nothing like it for the U1.
LIKE = (("ASA-CF", None), ("PET-CF", None), ("PAHT-CF", "Generic PA-CF"), ("PLA-CF", "Generic PLA-CF"), ("PETG-CF", "Generic PETG-CF"), ("PETG-GF", "Generic PETG-GF"), ("Rapid PETG", "Generic PETG HF"), ("PETG HF", "Generic PETG HF"),
        ("PETG", "Generic PETG"), ("Rapid TPU", "Generic TPU 95A HF"), ("TPU", "Generic TPU"), ("ABS", "Generic ABS"), ("ASA", "Generic ASA"), ("PC", "Generic PC"), ("Silk", "Generic PLA Silk"), ("Rapid PLA", "Generic PLA High Speed"), ("PLA", "Generic PLA"))
FILLED = r"Glow|Marble|Wood|Sparkle|Galaxy|Rock" # would block a 0.2 mm nozzle
def branded(have, size):
    flow = lambda n: float(one(full(mine, n)["filament_max_volumetric_speed"]))
    for n in sorted(library):
        if not re.match(r"(Elegoo|Overture) .*@System$", n): continue
        plain = n.replace(" @System", "").replace("Translucent2", "Translucent"); like = next(b for w, b in LIKE if w in plain); base = have.get(like)
        if not base or size == "0.2" and re.search(FILLED, plain): continue
        theirs_ = full(library, n); most = flow(have["Snapmaker PLA SnapSpeed"]) if like == "Generic PLA" else flow(base)
        yield {"name": plain, "inherits": base, "set": "snapmaker", **{k: [str(one(theirs_[k]))] for k in PLASTIC if k in theirs_}, "filament_max_volumetric_speed": [f"{min(float(one(theirs_['filament_max_volumetric_speed'])), most):g}"]}

lists, kept = {}, {}
for b in ready:
    printer = b["machine"]["inherits"]; size = re.search(r"\((.*) nozzle\)", printer)[1]
    have = {re.sub(r" @U1.*$", "", n): n for n in mine if n.endswith(f" @U1 {size} nozzle")}
    left = [n for n, p in have.items() if not whole(mine, p)]; have = {n: p for n, p in have.items() if n not in left}
    rows = [{"name": n, "inherits": p, "set": "snapmaker"} for n, p in have.items()]
    for f in b["filament"]:
        if f["name"] in have or not whole(theirs, f["inherits"]): continue
        if re.match(r"Elegoo |Overture ", f["name"]): continue # on Snapmaker's presets instead, below
        rows.append({**{k: v for k, v in f.items() if k != "filament_settings_id"}, "set": "more"}); n = f["inherits"]
        while n: kept[n] = theirs[n]; n = theirs[n].get("inherits")
    brands = list(branded(have, size)); rows += brands; print(len(brands), "from Elegoo and Overture")
    lists[printer] = sorted(rows, key=lambda r: r["name"]); print(printer, len(have), "from Snapmaker,", len(rows) - len(have) - len(brands), "from OrcaSlicer, unfinished:", left)
json.dump({"filament": kept, "renamed": {"filament": {}}, "lists": lists}, open(f"{src}/own/assets/slicing/more.json", "w", encoding="utf-8"), ensure_ascii=False, separators=(",", ":"), sort_keys=True)
