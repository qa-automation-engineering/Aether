"""Package a source tree and its checksum manifest. Optionally include portable Git history."""
import argparse
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]


def package(destination, include_history):
    destination = destination.resolve()
    if ROOT in destination.parents:
        raise ValueError("Output must live outside the project")
    if destination.exists():
        raise FileExistsError(destination)
    destination.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=destination.parent) as tmp:
        staging = Path(tmp)
        archive = staging / "package.zip"
        files = []
        for path in sorted(ROOT.rglob("*")):
            rel = path.relative_to(ROOT)
            if any(name in {".git","target","__pycache__"} for name in rel.parts):
                continue
            if rel.as_posix() == "SHA256SUMS" or path.is_symlink() or not path.is_file():
                continue
            files.append((path,rel.as_posix()))
        if include_history:
            branch = subprocess.check_output(["git","symbolic-ref","HEAD"],cwd=ROOT,text=True).strip()
            bundle = staging / "source.bundle"
            subprocess.run(["git","bundle","create",str(bundle),"HEAD",branch],cwd=ROOT,check=True)
            subprocess.run(["git","bundle","verify",str(bundle)],cwd=ROOT,check=True,capture_output=True)
            files.append((bundle,"source.bundle"))
        with zipfile.ZipFile(archive,"x",zipfile.ZIP_DEFLATED,compresslevel=6) as zip_file:
            checksums = []
            for path,name in files:
                data = path.read_bytes()
                zip_file.write(path,"Aether/"+name)
                checksums.append(hashlib.sha256(data).hexdigest()+"  "+name)
            zip_file.writestr("Aether/SHA256SUMS","\n".join(checksums)+"\n")
        with zipfile.ZipFile(archive) as zip_file:
            for line in zip_file.read("Aether/SHA256SUMS").decode().splitlines():
                expected,name = line.split("  ",1)
                if hashlib.sha256(zip_file.read("Aether/"+name)).hexdigest()!=expected:
                    raise IOError("Checksum mismatch: "+name)
        # Link the verified file atomically without replacing another concurrent build.
        os.link(archive,destination)
    print(destination,destination.stat().st_size,len(files))


if __name__ == "__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("destination",type=Path)
    parser.add_argument("--git-bundle",action="store_true")
    args=parser.parse_args()
    package(args.destination,args.git_bundle)
