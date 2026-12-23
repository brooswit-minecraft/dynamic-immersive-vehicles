"""THROWAWAY: names and numbers of the ground vehicles in a content pack jar, no content."""
import json, re, sys, zipfile
G = 11.0
def load(z, n):
    t = z.read(n).decode('utf-8-sig')
    t = re.sub(r'("(?:\\.|[^"\\])*")|//[^\n]*|/\*.*?\*/', lambda m: m.group(1) or '', t, flags=re.S)
    t = re.sub(r',(\s*[}\]])', r'\1', t)
    for _ in range(200):
        try: return json.loads(t, strict=False)
        except json.JSONDecodeError as e:
            if 'delimiter' not in e.msg: raise
            if _ == 0: print('NOTE', n, repr(t[e.pos-60:e.pos+20]))
            t = t[:e.pos] + ',' + t[e.pos + (t[e.pos] in ';='):]
    raise ValueError('too loose')
def pos(p):
    p = p or [0, 0, 0]
    return p if isinstance(p, list) else [p.get(k, 0) for k in 'xyz']
z = zipfile.ZipFile(sys.argv[1]); parts, cars = {}, []
for n in z.namelist():
    if not n.endswith('.json') or 'jsondefs' not in n: continue
    if '/vehicles/' not in n and '/parts/' not in n: continue
    try: d = load(z, n)
    except Exception as e: print('SKIP', n, type(e).__name__, str(e)[:120]); continue
    base = n.rsplit('/', 1)[1][:-5]
    if '/vehicles/' in n: cars.append((base, d))
    elif '/parts/' in n: parts[base] = d
print('LIST', len(cars), 'vehicles', len(parts), 'parts')
for name, d in sorted(cars, key=lambda c: c[1].get('motorized', {}).get('emptyMass', 0)):
    m = d.get('motorized', {})
    if m.get('isAircraft') or m.get('isBlimp'): kind = 'AIR'
    elif m.get('isTrailer'): kind = 'TRAILER'
    else: kind = 'GROUND'
    boxes = [(pos(c.get('pos')), c['width'], c['height']) for g in d.get('collisionGroups') or [] for c in g.get('collisions', [])]
    lo = [min(p[i] - (h if i == 1 else w) / 2 for p, w, h in boxes) for i in range(3)]
    hi = [max(p[i] + (h if i == 1 else w) / 2 for p, w, h in boxes) for i in range(3)]
    c = [(a + b) / 2 for a, b in zip(lo, hi)]
    wheels, defaults = [], []
    for p in d.get('parts') or []:
        default = p.get('defaultPart') or next(iter((p.get('conditionalDefaultParts') or {}).values()), None)
        if default: defaults.append(default.split(':')[-1])
        ty = p.get('types') or []
        if p.get('isSpare') or not any('ground' in t for t in ty): continue
        part = parts.get((default or '').split(':')[-1], {}) if default else {}
        gd = part.get('ground') or {}
        h = gd.get('height') or p.get('minValue') or 0
        q = pos(p.get('pos')); wheels.append((q[1], q[2], h, ty[0]))
    mass = m.get('emptyMass', 0) + sum((parts.get(x, {}).get('generic') or {}).get('mass', 0) for x in defaults)
    out = 'no wheels'
    if wheels:
        f = max(w[1] for w in wheels) - c[2]; r = c[2] - min(w[1] for w in wheels)
        ht = sum(c[1] - w[0] + w[2] / 2 for w in wheels) / len(wheels)
        lim = mass * G * max(.25, .65 * min(f, r) / ht) if min(f, r) > 0 and ht > 0 else float('inf')
        out = f'wheels={len(wheels)} {wheels[0][3]} r={wheels[0][2]/2:.2f} front={f:.2f} rear={r:.2f} height={ht:.2f} limit={lim:.0f}{" LOWERED" if lim < 12000 else ""}'
    subs = [(s.get('subName') or '') for s in d.get('definitions') or []]
    print(f'LIST {kind} {name} mass={mass} size={hi[0]-lo[0]:.1f}x{hi[1]-lo[1]:.1f}x{hi[2]-lo[2]:.1f} {out} incremental={m.get("hasIncrementalThrottle", False)} first={subs[:1]} defaults={len(defaults)} missing={[x for x in defaults if x not in parts][:3]}')
for name, d in cars:
    if name not in ('quad', 'scout', 'merc230', 'fordmustang69', 'firetruck', 'gmcbrig', 'ft17'): continue
    print('SLOTS', name, 'subs', [s.get('subName') for s in d.get('definitions') or []][:3], 'auto', d['motorized'].get('overrideAutoStart'), 'litVars', d['motorized'].get('litVariable'))
    for i, p in enumerate(d.get('parts') or []):
        ty = p.get('types') or []
        if any(t.startswith(('ground', 'engine')) for t in ty) or p.get('isController'):
            print('SLOTS   ', i, ty, 'default', p.get('defaultPart'), 'cond', list((p.get('conditionalDefaultParts') or {}).items())[:2], 'min', p.get('minValue'), 'max', p.get('maxValue'), 'controller', p.get('isController'), 'spare', p.get('isSpare'), 'custom', p.get('customTypes'))
for n, d in sorted(parts.items()):
    g = d.get('generic') or {}
    if g.get('type', '').startswith(('ground', 'engine')):
        print('PART', n, g.get('type'), g.get('customType'), 'mass', g.get('mass'), 'h', (d.get('ground') or {}).get('height'), 'w', (d.get('ground') or {}).get('width'), 'fuel', (d.get('engine') or {}).get('fuelConsumption'), 'subs', [s.get('subName') for s in d.get('definitions') or []][:2])
