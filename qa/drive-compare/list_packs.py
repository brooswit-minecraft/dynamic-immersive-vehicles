"""THROWAWAY: names and numbers of the small ground vehicles in content pack jars, no content."""
import json, re, sys, zipfile
def load(z, n):
    t = z.read(n).decode('utf-8-sig')
    t = re.sub(r'("(?:\\.|[^"\\])*")|//[^\n]*|/\*.*?\*/', lambda m: m.group(1) or '', t, flags=re.S)
    t = re.sub(r',(\s*[}\]])', r'\1', t)
    for _ in range(200):
        try: return json.loads(t, strict=False)
        except json.JSONDecodeError as e:
            if 'delimiter' not in e.msg: raise
            t = t[:e.pos] + ',' + t[e.pos + (t[e.pos] in ';='):]
    raise ValueError('too loose')
def pos(p):
    p = p or [0, 0, 0]
    return p if isinstance(p, list) else [p.get(k, 0) for k in 'xyz']
parts, cars = {}, []
for jar in sys.argv[2:]:
    z = zipfile.ZipFile(jar)
    for n in z.namelist():
        if not n.endswith('.json') or 'jsondefs' not in n or not ('/vehicles/' in n or '/parts/' in n): continue
        try: d = load(z, n)
        except Exception as e: print('SKIP', n, type(e).__name__, str(e)[:80]); continue
        pack, base = n.split('/')[1] if n.startswith('assets/') else n.split('/')[0], n.rsplit('/', 1)[1][:-5]
        if '/vehicles/' in n: cars.append((pack, base, d))
        else: parts[pack + ':' + base] = d
print('LIST', len(cars), 'vehicles', len(parts), 'parts')
want = re.compile(sys.argv[1], re.I)
for pack, name, d in cars:
    m, g = d.get('motorized') or {}, []
    if m.get('isAircraft') or m.get('isBlimp') or m.get('isTrailer'): continue
    boxes = [(pos(c.get('pos')), c.get('width', 1), c.get('height', 1)) for k in d.get('collisionGroups') or [] for c in k.get('collisions') or []]
    lo = [min(p[i] - (h if i == 1 else w) / 2 for p, w, h in boxes) for i in range(3)] if boxes else [0, 0, 0]
    hi = [max(p[i] + (h if i == 1 else w) / 2 for p, w, h in boxes) for i in range(3)] if boxes else [0, 0, 0]
    for i, p in enumerate(d.get('parts') or []):
        if any(t.startswith('ground') for t in p.get('types') or []):
            g.append((i, pos(p.get('pos')), p.get('types'), 'SPARE' if p.get('isSpare') else '', 'steer' if p.get('turnsWithSteer') else ''))
    live = [w for w in g if not w[3]]
    half = max((abs(w[1][0]) for w in live), default=0)
    title = str((d.get('general') or {}).get('name'))
    print(f"CAR {pack}:{name} mass={m.get('emptyMass')} size={[round(b-a,2) for a,b in zip(lo,hi)]} mid={[round((a+b)/2,2) for a,b in zip(lo,hi)]} wheels={len(live)} spares={len(g)-len(live)} half={half} title={title}")
    if want.search(f'{pack}:{name} {title}') or (live and (half < .75 or len(live) in (2, 3))):
        print('  SUBS', [s.get('subName') for s in d.get('definitions') or []][:4], 'autostart', m.get('overrideAutoStart'), 'fuelCap', m.get('fuelCapacity'), 'defaultFuel', m.get('defaultFuelQty'))
        for w in g: print('  WHEEL', *w)
        for i, p in enumerate(d.get('parts') or []):
            de = p.get('defaultPart') or p.get('conditionalDefaultParts')
            ty = p.get('types') or []
            if p.get('isController') or any('engine' in t or t.startswith('ground') for t in ty):
                k = parts.get(de) if isinstance(de, str) else None
                print('  PART', i, ty, 'default', str(de)[:120], 'ctl', p.get('isController'), 'range', p.get('minValue'), p.get('maxValue'), 'ground', (k or {}).get('ground'), 'custom', p.get('customTypes'))
