#!/usr/bin/env python3
"""Collects the presets that come with "Nozzlewise for U1": OrcaSlicer's own for the Snapmaker U1, ready to use without an export.

    git clone --depth 1 -b v2.5.4 https://github.com/OrcaSlicer/OrcaSlicer orca
    python3 tools/u1-presets.py orca android/app/src/u1/assets/slicing

It writes snapmaker.json, the presets and what they build on, in the form tools/bundle-presets.py describes, and ready.json, one
printer for each nozzle size with the processes and filaments made for it and those of other brands, in the form the app keeps an import in.
"""
import glob, json, re, sys

orca, out = sys.argv[1:]
KINDS = ("machine", "process", "filament")
ABOUT = {"type", "name", "from", "instantiation", "setting_id", "filament_id", "description", "version", "is_custom_defined", "renamed_from",
         "compatible_printers", "compatible_printers_condition", "compatible_prints", "compatible_prints_condition", "machine_model_list"}
SIZES = ("0.4", "0.2", "0.6", "0.8")

every = {k: {} for k in KINDS}
def shipped(maker):
    for path in sorted(glob.glob(f"{orca}/resources/profiles/{maker}/**/*.json", recursive=True)):
        d = json.load(open(path, encoding="utf-8-sig")); kind = next((k for k in KINDS if f"/{k}/" in path), None)
        if kind and "name" in d and d.get("type") != "machine_model": yield kind, d
for kind, d in shipped("Snapmaker"): every[kind].setdefault(d["name"], d)
# Both sets have an "fdm_filament_pet" and a few others, which differ. The library's own go by another name, so that what builds on
# them keeps getting them: with Snapmaker's in their place, the generic PETG printed at 278 degrees instead of 255.
library = [d for kind, d in shipped("OrcaFilamentLibrary") if kind == "filament"]; twice = {d["name"] for d in library} & every["filament"].keys()
def ours(n): return f"{n} (library)" if n in twice else n
for d in library: every["filament"][ours(d["name"])] = {**d, "name": ours(d["name"]), **({"inherits": ours(d["inherits"])} if d.get("inherits") else {})}

def inherited(kind, name, key):
    while name:
        d = every[kind][name]
        if d.get(key): return d[key]
        name = d.get("inherits")

def full(presets, n):
    d = presets[n]; return {**(full(presets, d["inherits"]) if d.get("inherits") else {}), **d}
def one(v): return v[0] if isinstance(v, list) else v

# Other brands have no presets for the U1. Theirs, from OrcaSlicer's library or for the brand's own printer, are put on top of the U1's
# for the same kind of plastic: what belongs to the plastic is the brand's, what belongs to the printer stays the U1's, and the flow
# never goes over what the U1's allows. A plastic without anything like it for the U1 is the library's own, held to a careful flow.
BRANDS = r"(Generic|Elegoo|Overture|SUNLU|eSUN|JAYO|Bambu|PolyLite|PolyTerra|Fiberon|3D-Fuel|COEX) "
UNFIT = r"ASA[- ]CF|PCTG-[CG]F|EVA|CoPE|\bPE\b|PE-CF|SBS|ESD|TPE|\b60A|\b85A|for AMS|Bambu Support( For)? (W|G|PA/PET)$|UV Resistant"
ELSEWHERE = (("Creality", r"(Hyper (PLA|PLA-CF|PETG|PETG-CF|ABS|Marble|Stardust|Luminous)|CR-(PLA|PLA Matte|Silk|PETG|ABS|TPU|Wood)|EN-PLA\+|Ender-PLA|HP-ASA|HP-TPU) @K1C-all$"),
             ("Anycubic", r"Anycubic (PLA(?! Slik).*|PETG|ABS|ASA|TPU 95A) @Anycubic Kobra (S1|S1 Max|3 V2|3) 0\.4 nozzle$"),
             ("Prusa", r"Prusament (PLA|rPLA|PETG|ASA|PC Blend) @(CORE One|MK4S?)( 0\.4| HF0\.4)?$"), ("Qidi", r"HATCHBOX (PLA|PETG|ABS) @Qidi Q1 Pro 0\.4 nozzle$"))
HEAT = ("nozzle_temperature", "nozzle_temperature_initial_layer", "nozzle_temperature_range_low", "nozzle_temperature_range_high", "filament_density", "filament_type")
PLASTIC = (*HEAT, "filament_flow_ratio", "fan_min_speed", "fan_max_speed")
BED = [f"{p}_plate_temp{e}" for p in ("cool", "eng", "hot", "textured", "supertack", "textured_cool") for e in ("", "_initial_layer")] + ["temperature_vitrification"]
# What to build on, by what the name holds; the first that fits. None: the U1 has nothing like it.
LIKE = ((r"Support For PLA", "Generic PLA"), (r"PVA", "Snapmaker PVA"), (r"BVOH|HIPS|PHA|\bPP\b|PP-|\bPC\b|PC-|PET[- ]CF", None), (r"PCTG", "Generic PETG"), (r"PETG-r?[CG]F", "Generic PETG-CF"), (r"PPA|\bPA|NYLEX", "Snapmaker PA-CF"), (r"PLA-CF", "Generic PLA-CF"),
        (r"(Rapid|Hyper) PETG|PETG HF", "Generic PETG HF"), (r"PETG", "Generic PETG"), (r"(Rapid|HF).*TPU|TPU.*HF", "Snapmaker TPU 95A HF"), (r"TPU", "Generic TPU"), (r"ASA", "Snapmaker ASA"), (r"ABS", "Snapmaker ABS"),
        (r"Silk", "Generic PLA Silk"), (r"Rapid|Hyper|High Speed|HS\b", "Generic PLA High Speed"), (r"PLA|Wood|3D-Fuel Tough", "Generic PLA"))
FILLED = r"Glow|Luminous|Marble|Wood|Sparkle|Galaxy|Stardust|Rock|Metal|Dual|Refuel|[CG]F\b|Air|LW|Aero" # would block a 0.2 mm nozzle, or foams
CAREFUL, BED_MOST, NOZZLE_MOST = 8, 100, 300 # mm³/s; what the U1 reaches

offered = {}
for n in every["filament"]:
    if every["filament"][n].get("instantiation") == "true" and n.endswith("@System") and re.match(BRANDS, n) and not re.search(UNFIT, n[:-8]): offered[n[:-8].replace("Translucent2", "Translucent")] = (n, every["filament"], PLASTIC)
for maker, which in ELSEWHERE:
    theirs = {d["name"]: d for kind, d in shipped(maker) if kind == "filament"}
    for n in theirs:
        if theirs[n].get("instantiation") != "true" or not re.match(which, n): continue
        plain = re.sub(r"\s*@.*$", "", n); plain = plain if maker != "Creality" or plain.startswith("Creality") else f"Creality {plain}"
        d = full(theirs, n); low, t, high = (float(one(d[k])) for k in ("nozzle_temperature_range_low", "nozzle_temperature", "nozzle_temperature_range_high"))
        if low <= t <= high: offered.setdefault(plain, (n, theirs, HEAT)) # a few are plainly unfinished

def branded(have, size):
    for plain, (n, presets, keys) in offered.items():
        if plain in have or size == "0.2" and re.search(FILLED, plain): continue
        like = next((b for w, b in LIKE if re.search(w, plain)), "?"); assert like != "?", plain; d = full(presets, n)
        base = have.get(like) or (every04.get(like) if size != "0.2" else None)
        if like and not base or not like and (size == "0.2" or presets is not every["filament"]): continue
        own = {k: [str(one(d[k]))] for k in keys if k in d}
        if "nozzle_temperature_range_high" in own: own["nozzle_temperature_range_high"] = [f"{min(max(float(own[k][0]) for k in HEAT[:4] if k in own), NOZZLE_MOST):g}"]
        fiber = re.search(r"[CG]F\b", plain); kind = own["filament_type"][0]
        if fiber and not re.search(r"[CG]F", kind): own["filament_type"] = [f"{kind}-{fiber[0]}"] # Elegoo's say only "PETG"
        if not like or "PCTG" in plain:
            own.update({k: [f"{min(float(one(d[k])), BED_MOST):g}"] for k in BED if k in d})
        quick = have.get("Snapmaker PLA SnapSpeed") if like == "Generic PLA" else None # the U1's own PLA; its generic one is held back for the slowest
        most = float(one(full(every["filament"], quick or base)["filament_max_volumetric_speed"])) if like else CAREFUL
        own["filament_max_volumetric_speed"] = [f"{min(float(one(d['filament_max_volumetric_speed'])), most):g}"]
        if not like: own.update(filament_start_gcode=[""], filament_end_gcode=[""])
        yield {"name": plain, "inherits": base or n, "filament_settings_id": [plain], **own}

ready, wanted = [], {k: set() for k in KINDS}
for size in SIZES:
    printer = f"Snapmaker U1 ({size} nozzle)"
    def fits(kind):
        names = {}
        for n, d in every[kind].items():
            if d.get("instantiation") != "true" or printer not in (inherited(kind, n, "compatible_printers") or []): continue
            plain = re.sub(r"\s*@.*$", "", n); names[plain if plain not in names else n] = n
        return dict(sorted(names.items()))
    process, filament = fits("process"), fits("filament")
    if size == "0.4": every04 = filament
    more = list(branded(filament, size)); wanted["filament"].update(f["inherits"] for f in more)
    wanted["machine"].add(printer); wanted["process"].update(process.values()); wanted["filament"].update(filament.values())
    name = "Snapmaker U1" + ("" if size == "0.4" else f", {size} mm nozzles")
    first = every["machine"][printer].get("default_print_profile") or inherited("machine", printer, "default_print_profile")
    ready.append({
        "machine": {"name": name, "inherits": printer, "printer_settings_id": name},
        "process": [{"name": n, "inherits": p, "print_settings_id": n} for n, p in process.items()],
        "filament": [{"name": n, "inherits": p, "filament_settings_id": [n]} for n, p in filament.items()] + more,
        "first": {"process": next((n for n, p in process.items() if p == first), next(iter(process))), "filament": next(n for n in ("Generic PLA", *filament) if n in filament)},
    })
    print(name, len(process), "processes", len(filament), "filaments and", len(more), "of other brands, first", ready[-1]["first"])

kept = {k: {} for k in KINDS}; renamed = {k: {} for k in KINDS}
for kind in KINDS:
    todo = list(wanted[kind]) + ([n for n in every[kind] if "U1" in n] if kind != "filament" else list(every[kind]))
    while todo:
        n = todo.pop(); d = every[kind].get(n)
        if n in kept[kind] or d is None or kind == "filament" and "@Snapmaker" in n and "U1" not in n: continue
        kept[kind][n] = {k: v for k, v in d.items() if k not in ABOUT}
        if d.get("inherits"): todo.append(d["inherits"])
        old = d.get("renamed_from") or []
        for o in old if isinstance(old, list) else old.split(";"):
            if o.strip(): renamed[kind].setdefault(o.strip(), n)
for name, what in (("snapmaker", {**kept, "renamed": renamed}), ("ready", ready)):
    json.dump(what, open(f"{out}/{name}.json", "w", encoding="utf-8"), ensure_ascii=False, separators=(",", ":"), sort_keys=True)
print({k: len(v) for k, v in kept.items()})
