"""THROWAWAY: download files a packwiz folder pins (checked by its own hash) for this job only."""
import hashlib, sys, tomllib, urllib.request
from pathlib import Path
src, out, names = Path(sys.argv[1]), Path(sys.argv[2]), sys.argv[3:]
out.mkdir(parents=True, exist_ok=True)
for path in sorted(src.glob("*.pw.toml")):
    if not any(name in path.name for name in names):
        continue
    pin = tomllib.loads(path.read_text(encoding="utf-8"))
    down = pin["download"]
    data = urllib.request.urlopen(urllib.request.Request(down["url"], headers={"User-Agent": "ci"}), timeout=120).read()
    if hashlib.new(down["hash-format"], data).hexdigest() != down["hash"].lower():
        raise SystemExit(f"hash mismatch: {path.name}")
    (out / pin["filename"]).write_bytes(data)
    print("got", path.name, len(data))
