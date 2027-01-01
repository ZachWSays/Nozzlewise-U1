# Writes the names and materials of the U1 edition's filaments for the demo's list. Run it again when those change.
import json, os
at = os.path.dirname(os.path.abspath(__file__)); a = at + '/../android/app/src/u1/assets/slicing/'
all = json.load(open(a + 'snapmaker.json'))['filament']; own = json.load(open(a + 'ready.json'))[0]['filament']
def kind(f):
    while f:
        t = f.get('filament_type')
        if t: return t[0] if isinstance(t, list) else t
        f = all.get(f.get('inherits'))
    return ''
open(at + '/src/wasmJsMain/resources/prints/filaments.txt', 'w').write(''.join(f"{f['name']}\t{kind(f)}\n" for f in own))
