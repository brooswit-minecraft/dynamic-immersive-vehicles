"""THROWAWAY: reads a pack's loose json."""
import json, re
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
