"""Makes the sample prints of the pretend printer from files that the app's own engine sliced: python3 samples.py <folder with ball, boats, blocks and boat .gcode>.
The .bin files are gzip: of each print only what the 3D view reads stays: where the nozzle goes, what it prints there and with which filament."""
import gzip, json, re, sys
OUT = 'src/wasmJsMain/resources/prints/'
LOADED = ['#1E1E20', '#F2F2F0', '#D6262B', '#1D3FC4']; KINDS = ['PETG', 'PLA', 'PLA', 'PLA']
#        name                  file      which filament goes to which nozzle
WHAT = [('Patchwork_ball', 'ball', {0: 0, 1: 1, 2: 2, 3: 3}, 1), ('Two_boats', 'boats', {0: 2, 1: 0, 2: 1, 3: 3}, 2), ('Four_color_block', 'blocks', {0: 0, 1: 1, 2: 2, 3: 3}, 4), ('3DBenchy', 'boat', {0: 3, 1: 0, 2: 1, 3: 2}, 9)]

def num(s, places): return ('%.*f' % (places, float(s))).rstrip('0').rstrip('.') or '0'
all = []
for name, file, to, days in WHAT:
    raw = open(f'{sys.argv[1]}/{file}.gcode', errors='replace').read().replace('Test.stl', name + '.3mf'); out = ['M83']; on = False; top = 0; layers = 0; size = len(raw)
    for l in raw.split('\n'):
        if l.startswith(';LAYER_CHANGE'): on = True; layers += 1
        m = re.match(r'T(\d)\s*$', l)
        if m: out.append(f'T{to[int(m[1])]}'); continue
        if l.startswith('T') and not m: continue
        if not on: continue
        if l.startswith((';LAYER_CHANGE', ';TYPE:')): out.append(l)
        elif l.startswith((';WIDTH:', ';HEIGHT:')): k, v = l.split(':'); out.append(f'{k}:{num(v, 2)}')
        elif l.startswith(('EXCLUDE_OBJECT_START', 'EXCLUDE_OBJECT_END')): out.append(l.strip())
        elif re.match(r'G[0-3] ', l):
            w = {p[0]: p[1:] for p in l.split(';')[0].split()[1:] if len(p) > 1}; keep = [f'{c}{num(w[c], 2)}' for c in 'XYZIJ' if c in w]
            if 'Z' in w: top = max(top, float(w['Z']))
            if keep: out.append(' '.join([l[:2]] + keep + (['E1'] if float(w.get('E', 0)) > 0 else [])))
    line = lambda k: re.search(rf'; {k} = (.*)', raw)[1]
    used = [float(v) for v in line(r'filament used \[g\]').split(',')]; grams = [0.0] * 4
    for i, v in enumerate(used): grams[to.get(i, i)] = v
    t = dict((u, int(n)) for n, u in re.findall(r'(\d+)([dhms])', line(r'estimated printing time \(normal mode\)'))); parts = []
    for n, p in re.findall(r'^EXCLUDE_OBJECT_DEFINE NAME=(\S+) .*?POLYGON=(\[\[.*?\]\])', raw, re.M):
        p = json.loads(p); parts.append([n, p[::max(1, len(p) // 24)]])
    heights = [float(v) for v in re.findall(r'^;Z:([\d.]+)', raw, re.M)]
    text = '\n'.join(out) + '\n'; open(OUT + file + '.bin', 'wb').write(gzip.compress(text.encode(), 9, mtime=0))
    all.append(dict(path=name + '.gcode', file='prints/' + file, seconds=t.get('h', 0) * 3600 + t.get('m', 0) * 60 + t.get('s', 0), layers=layers, height=max(heights) if heights else layers * .2, grams=grams, types=KINDS, colours=LOADED, parts=parts, days=days, size=size))
    print(name, layers, all[-1]['height'], all[-1]['seconds'], grams, [p[0] for p in parts], len(text), len(gzip.compress(text.encode(), 9)))
json.dump(all, open(OUT + 'samples.json', 'w'), separators=(',', ':'))
