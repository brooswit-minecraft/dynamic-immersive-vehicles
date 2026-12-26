"""THROWAWAY: the size of each ground vehicle's hull and wheels in some content pack jars. Numbers and names only."""
import json, re, statistics, sys, zipfile
from list_loose import load, pos

vehicles, parts = [], {}
for jar in sys.argv[1:]:
    z = zipfile.ZipFile(jar)
    for n in z.namelist():
        if not n.endswith('.json') or 'jsondefs' not in n or '/vehicles/' not in n and '/parts/' not in n: continue
        try: d = load(z, n)
        except Exception as e: print('SKIP', n, type(e).__name__); continue
        pack = n.split('/')[1] if n.startswith('assets/') else n.split('/')[0]
        base = n.rsplit('/', 1)[1][:-5]
        if '/vehicles/' in n: vehicles.append((pack, base, d))
        else: parts[pack + ':' + base] = d
ground = [(d['generic'].get('type') or '', (d.get('ground') or {}).get('height') or 0) for d in parts.values() if (d.get('generic') or {}).get('type', '').startswith('ground')]
def bounds(groups):
    boxes = [(pos(c.get('pos')), c['width'], c['height']) for g in groups for c in g.get('collisions', [])]
    if not boxes: return None
    return [min(p[i] - (h if i == 1 else w) / 2 for p, w, h in boxes) for i in range(3)], [max(p[i] + (h if i == 1 else w) / 2 for p, w, h in boxes) for i in range(3)]
for pack, name, d in sorted(vehicles, key=lambda v: v[:2]):
    m = d.get('motorized', {})
    if m.get('isAircraft') or m.get('isBlimp') or m.get('isTrailer'): continue
    groups = d.get('collisionGroups') or []
    still = bounds([g for g in groups if not g.get('animations')])
    every = bounds(groups)
    wheels, guessed = [], 0
    for p in d.get('parts') or []:
        types = p.get('types') or []
        if p.get('isSpare') or not any(t.startswith('ground') for t in types): continue
        default = p.get('defaultPart') or next(iter((p.get('conditionalDefaultParts') or {}).values()), None)
        height = ((parts.get(default) or {}).get('ground') or {}).get('height') if default else None
        if not height:
            guessed += 1
            low, high = p.get('minValue') or 0, p.get('maxValue') or 99
            fits = [h for t, h in ground if t in types and low <= h <= high]
            height = statistics.median(fits) if fits else 0
        q = pos(p.get('pos')); wheels.append((q[1], q[2], height))
    if not wheels or not (still or every): print('HULL', pack, name, 'nothing'); continue
    lo, hi = still or every
    print('HULL', pack, name, *(f'{x:.3f}' for x in (lo[2], hi[2], lo[1], hi[1], hi[0] - lo[0])), 'all', *(f'{x:.3f}' for x in (every[0][2], every[1][2], every[0][1], every[1][1])),
          'mass', m.get('emptyMass', 0), 'guessed', guessed, 'wheels', ' '.join(f'{y:.3f},{z:.3f},{h:.3f}' for y, z, h in wheels))
