"""Restore a verified checkpoint into a new directory; fall back from damaged latest."""
import argparse, hashlib, json, os, pathlib, shutil, tempfile, zipfile

def restore(source, destination):
    if destination.exists():
        raise ValueError("Destination must be new")
    choices = sorted(source.glob("Aether_*.zip"), reverse=True)
    candidates = []
    if (source/"LATEST").is_file():
        name = (source/"LATEST").read_text(encoding="utf-8").strip()
        if pathlib.Path(name).name==name and source/name in choices:
            candidates.append(source/name)
    for path in dict.fromkeys(candidates+choices):
        stage=pathlib.Path(tempfile.mkdtemp(dir=destination.parent))
        try:
            with zipfile.ZipFile(path) as z:
                manifest=json.loads(z.read("CHECKPOINT.json"))
                names=set(z.namelist())
                if len(names)!=len(z.namelist()) or names!=set(manifest["files"])|{"CHECKPOINT.json"}:
                    raise ValueError("Incomplete checkpoint")
                for name,digest in manifest["files"].items():
                    target=(stage/name).resolve()
                    if stage.resolve() not in target.parents: raise ValueError("Invalid archive path")
                    data=z.read(name)
                    if hashlib.sha256(data).hexdigest()!=digest: raise ValueError("Checksum mismatch")
                    target.parent.mkdir(parents=True,exist_ok=True)
                    target.write_bytes(data)
                    if name.endswith("mvnw"):target.chmod(0o755)
            stage.rename(destination)
            return path,manifest["next"]
        except (ValueError,KeyError,zipfile.BadZipFile) as ex:
            print(f"Rejected {path.name}: {ex}")
        finally:
            if stage.exists():shutil.rmtree(stage)
    raise ValueError("No intact checkpoint")

if __name__=="__main__":
    cli=argparse.ArgumentParser();cli.add_argument("source",type=pathlib.Path);cli.add_argument("destination",type=pathlib.Path)
    args=cli.parse_args();print(*restore(args.source,args.destination),sep="\n")
