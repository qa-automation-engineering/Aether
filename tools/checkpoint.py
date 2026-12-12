"""Snapshot this project into a separate directory. Use a durable destination."""
import argparse, datetime, hashlib, json, os, pathlib, subprocess, tempfile, time, zipfile

def snapshot(root, dest, next_step):
    root, dest = root.resolve(), dest.resolve()
    if dest == root or root in dest.parents:
        raise ValueError("Destination must be outside the work tree")
    dest.mkdir(parents=True, exist_ok=True)
    stamp = datetime.datetime.now(datetime.timezone.utc).strftime("%Y%m%dT%H%M%S%fZ")
    out = dest / ("Aether_" + stamp + ".zip")
    def git(*args):
        try:
            result = subprocess.run(["git", "-C", str(root), *args], capture_output=True,
                                    text=True, encoding="utf-8", errors="replace", timeout=10)
        except (FileNotFoundError, subprocess.TimeoutExpired):
            return None
        return result.stdout.strip() if result.returncode == 0 else None

    revision = git("rev-parse", "HEAD")
    changes = git("status", "--porcelain=v1", "--untracked-files=all")
    fd, filename = tempfile.mkstemp(dir=dest, suffix=".partial")
    os.close(fd)
    stage = pathlib.Path(filename)
    try:
        with zipfile.ZipFile(stage, "w", zipfile.ZIP_DEFLATED) as z:
            sums = {}
            executable = []
            for p in sorted(root.rglob("*")):
                rel = p.relative_to(root)
                if any(k in {".git","target","__pycache__",".env","pgdata"} for k in rel.parts):
                    continue
                if p.is_symlink() or not p.is_file() or p.suffix in {".tmp",".key"}:
                    continue
                if p.stat().st_mode & 0o111 or rel.as_posix() in {"mvnw", "aether"}:
                    executable.append(rel.as_posix())
                data = p.read_bytes()
                z.writestr(str(rel.as_posix()), data)
                sums[rel.as_posix()] = hashlib.sha256(data).hexdigest()
            z.writestr("CHECKPOINT.json", json.dumps(dict(format=2,utc=stamp,files=sums,executable=executable,
                      revision=revision,changes=changes,next=next_step),indent=2))
        with zipfile.ZipFile(stage) as z:
            saved = json.loads(z.read("CHECKPOINT.json"))
            for name, digest in saved["files"].items():
                if hashlib.sha256(z.read(name)).hexdigest() != digest:
                    raise IOError(name)
        with stage.open("rb+") as stream:
            os.fsync(stream.fileno())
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
