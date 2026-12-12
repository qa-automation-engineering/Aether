"""Snapshot this project into a separate directory. Use a durable destination."""
import argparse, datetime, hashlib, json, os, pathlib, tempfile, time, zipfile

def snapshot(root, dest, next_step):
    root, dest = root.resolve(), dest.resolve()
    if dest == root or root in dest.parents:
        raise ValueError("Destination must be outside the work tree")
    dest.mkdir(parents=True, exist_ok=True)
    stamp = datetime.datetime.now(datetime.timezone.utc).strftime("%Y%m%dT%H%M%S%fZ")
    out = dest / ("Aether_" + stamp + ".zip")
    fd, filename = tempfile.mkstemp(dir=dest, suffix=".partial")
    os.close(fd)
    stage = pathlib.Path(filename)
    try:
        with zipfile.ZipFile(stage, "w", zipfile.ZIP_DEFLATED) as z:
            sums = {}
            for p in sorted(root.rglob("*")):
                rel = p.relative_to(root)
                if any(k in {".git","target","__pycache__",".env","pgdata"} for k in rel.parts):
                    continue
                if p.is_symlink() or not p.is_file() or p.suffix in {".tmp",".key"}:
                    continue
                data = p.read_bytes()
                z.writestr(str(rel.as_posix()), data)
                sums[rel.as_posix()] = hashlib.sha256(data).hexdigest()
            z.writestr("CHECKPOINT.json", json.dumps(dict(utc=stamp,files=sums,next=next_step),indent=2))
        with zipfile.ZipFile(stage) as z:
            saved = json.loads(z.read("CHECKPOINT.json"))
            for name, digest in saved["files"].items():
                if hashlib.sha256(z.read(name)).hexdigest() != digest:
                    raise IOError(name)
        stage.replace(out)
        latest = dest / (stamp + ".tmp")
        latest.write_text(out.name,encoding="utf-8")
        os.replace(latest,dest/"LATEST")
        print(out,flush=True)
    finally:
        stage.unlink(missing_ok=True)

if __name__ == "__main__":
    cli=argparse.ArgumentParser()
    cli.add_argument("destination", type=pathlib.Path)
    cli.add_argument("--next",required=True)
    cli.add_argument("--watch",action="store_true")
    args=cli.parse_args()
    while True:
        snapshot(pathlib.Path(__file__).resolve().parents[1],args.destination,args.next)
        if not args.watch: break
        time.sleep(25*60)
