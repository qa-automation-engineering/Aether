"""Build a reproducible Aether release from a clean revision, runtime and two verified exported projects."""
import argparse
import hashlib
from pathlib import Path
import stat
import subprocess
import tempfile
import zipfile

ROOT=Path(__file__).resolve().parents[1]
VERSION="0.3.0"

def digest(data):
    return hashlib.sha256(data).hexdigest()

def entry(archive, name, data, executable=False):
    info=zipfile.ZipInfo(name, date_time=(2026,1,1,0,0,0))
    info.create_system=3
    info.external_attr=((stat.S_IFREG | (0o755 if executable else 0o644)) << 16)
    archive.writestr(info,data,compress_type=zipfile.ZIP_DEFLATED,compresslevel=6)

def standalone(source,destination):
    entries={}
    for line in (source/"SHA256SUMS").read_text(encoding="utf-8").splitlines():
        checksum,name=line.split("  ",1)
        file=(source/name).resolve()
        if source.resolve() not in file.parents or name in entries:raise ValueError("Invalid export manifest")
        data=file.read_bytes()
        if digest(data)!=checksum:raise ValueError("Export digest differs: "+name)
        entries[name]=data
    entries["SHA256SUMS"]=(source/"SHA256SUMS").read_bytes()
    with zipfile.ZipFile(destination,"w") as archive:
        for name in sorted(entries):entry(archive,name,entries[name],name=="mvnw")

def package(runtime,examples,destination):
    if destination.exists():raise FileExistsError(destination)
    entries=subprocess.check_output(["git","ls-files","-s","-z"],cwd=ROOT).decode().split("\0")
    if subprocess.run(["git","diff","--quiet","HEAD","--"],cwd=ROOT).returncode:
        raise ValueError("A release requires clean tracked source files")
    destination.parent.mkdir(parents=True,exist_ok=True)
    with tempfile.TemporaryDirectory(dir=destination.parent) as temp:
        stage=Path(temp)
        files={}
        for record in entries:
            if not record:continue
            metadata,name=record.split("\t",1)
            files[name]=(ROOT/name,metadata.startswith("100755 "))
        files[f"distribution/aether-{VERSION}.jar"]=(runtime,False)
        for name in ["catalog","document"]:
            project=examples/name
            if (project/"export").is_dir():project=project/"export"
            if digest((project/"lib/aether.jar").read_bytes())!=digest(runtime.read_bytes()):
                raise ValueError("Export embeds a different runtime")
            inner=stage/(name+".zip")
            standalone(project,inner)
            files[f"examples/services/{name}/portable-regression.zip"]=(inner,False)
        output=stage/"release.zip"
        sums=[]
        with zipfile.ZipFile(output,"w") as archive:
            for name,(file,executable) in sorted(files.items()):
                data=file.read_bytes()
                entry(archive,"Aether/"+name,data,executable)
                sums.append(digest(data)+"  "+name)
            entry(archive,"Aether/SHA256SUMS",("\n".join(sums)+"\n").encode())
        with zipfile.ZipFile(output) as archive:
            for line in sums:
                expect,name=line.split("  ",1)
                if digest(archive.read("Aether/"+name))!=expect:raise IOError(name)
        import os
        os.link(output,destination)
    print(f"{destination.name} {destination.stat().st_size} bytes {digest(destination.read_bytes())}")
if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    for n in ["runtime","examples","output"]:p.add_argument(n,type=Path)
    a=p.parse_args();package(a.runtime.resolve(),a.examples.resolve(),a.output.resolve())
