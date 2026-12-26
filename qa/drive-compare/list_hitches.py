"""THROWAWAY: names and numbers of couplings between vehicles in content pack jars, no content."""
import re, sys, zipfile
src = open('qa/drive-compare/list_packs.py').read().split('parts, cars = {}, []')[0]
exec(src)
parts, cars = {}, []
for jar in sys.argv[1:]:
    z = zipfile.ZipFile(jar)
    for n in z.namelist():
        if not n.endswith('.json') or 'jsondefs' not in n or not ('/vehicles/' in n or '/parts/' in n): continue
        try: d = load(z, n)
        except Exception: continue
        pack, base = n.split('/')[1], n.rsplit('/', 1)[1][:-5]
        if '/vehicles/' in n: cars.append((pack, base, d))
        else: parts[pack + ':' + base] = d
for pack, name, d in cars:
    m = d.get('motorized') or {}
    if m.get('isAircraft') or m.get('isBlimp'): continue
    links = []
    for g in d.get('connectionGroups') or []:
        for c in g.get('connections') or []:
            links.append(('hitch' if g.get('isHitch') else 'hook' if g.get('isHookup') else '?', c.get('type'), pos(c.get('pos')), 'mounted' if c.get('mounted') else ''))
    if not links and not m.get('isTrailer'): continue
    boxes = [(pos(c.get('pos')), c.get('width', 1), c.get('height', 1)) for k in d.get('collisionGroups') or [] for c in k.get('collisions') or []]
    mid = [(min(p[i] - (h if i == 1 else w) / 2 for p, w, h in boxes) + max(p[i] + (h if i == 1 else w) / 2 for p, w, h in boxes)) / 2 for i in range(3)] if boxes else [0, 0, 0]
    z = sorted({round(pos(p.get('pos'))[2], 2) for p in d.get('parts') or [] if not p.get('isSpare') and any(t.startswith('ground') for t in p.get('types') or [])})
    print('TOW', 'TRAILER' if m.get('isTrailer') else 'TRUCK', f'{pack}:{name}', 'mass', m.get('emptyMass'), 'mid', [round(v, 2) for v in mid], 'axles', z, links)
