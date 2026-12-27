#!/usr/bin/env python3
"""Collects the presets that come with "Nozzlewise for U1": OrcaSlicer's own for the Snapmaker U1, ready to use without an export.

    git clone --depth 1 -b v2.5.4 https://github.com/OrcaSlicer/OrcaSlicer orca
    python3 tools/u1-presets.py orca android/app/src/u1/assets/slicing

It writes snapmaker.json, the presets and what they build on, in the form tools/bundle-presets.py describes, and ready.json, one
printer for each nozzle size with the processes and filaments made for it, in the form the app keeps an import in.
"""
import glob, json, re, sys

orca, out = sys.argv[1:]
KINDS = ("machine", "process", "filament")
ABOUT = {"type", "name", "from", "instantiation", "setting_id", "filament_id", "description", "version", "is_custom_defined", "renamed_from",
         "compatible_printers", "compatible_printers_condition", "compatible_prints", "compatible_prints_condition", "machine_model_list"}
SIZES = ("0.4", "0.2", "0.6", "0.8")

every = {k: {} for k in KINDS}
for maker in ("Snapmaker", "OrcaFilamentLibrary"):
    for path in sorted(glob.glob(f"{orca}/resources/profiles/{maker}/**/*.json", recursive=True)):
        d = json.load(open(path, encoding="utf-8-sig")); kind = next((k for k in KINDS if f"/{k}/" in path), None)
        if kind and "name" in d and d.get("type") != "machine_model": every[kind].setdefault(d["name"], d)

def inherited(kind, name, key):
    while name:
        d = every[kind][name]
        if d.get(key): return d[key]
        name = d.get("inherits")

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
    wanted["machine"].add(printer); wanted["process"].update(process.values()); wanted["filament"].update(filament.values())
    name = "Snapmaker U1" + ("" if size == "0.4" else f", {size} mm nozzles")
    first = every["machine"][printer].get("default_print_profile") or inherited("machine", printer, "default_print_profile")
    ready.append({
        "machine": {"name": name, "inherits": printer, "printer_settings_id": name},
        "process": [{"name": n, "inherits": p, "print_settings_id": n} for n, p in process.items()],
        "filament": [{"name": n, "inherits": p, "filament_settings_id": [n]} for n, p in filament.items()],
        "first": {"process": next((n for n, p in process.items() if p == first), next(iter(process))), "filament": next(n for n in ("Generic PLA", *filament) if n in filament)},
    })
    print(name, len(process), "processes", len(filament), "filaments, first", ready[-1]["first"])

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
