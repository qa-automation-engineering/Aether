"""Normalize ZIP metadata so an independently transferred runtime can be verified byte for byte."""
from pathlib import Path
import argparse
import zipfile
import tempfile
import os

def normalize(source, destination):
    destination=Path(destination).resolve()
    destination.parent.mkdir(parents=True,exist_ok=True)
    with tempfile.TemporaryDirectory(dir=destination.parent) as temp:
        staged=Path(temp)/"runtime.jar"
        write(source,staged)
        os.replace(staged,destination)

def write(source,destination):
    with zipfile.ZipFile(source) as original, zipfile.ZipFile(destination,"w") as clean:
        for name in sorted(original.namelist(),key=lambda n:(n!="META-INF/MANIFEST.MF",n)):
            if name.endswith("/"):
                continue
            entry=zipfile.ZipInfo(name,date_time=(2026,1,1,0,0,0))
            entry.create_system=3
            entry.external_attr=0o100644 << 16
            entry.compress_type=zipfile.ZIP_DEFLATED
            clean.writestr(entry,original.read(name),compresslevel=6)

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("input",type=Path)
    p.add_argument("output",type=Path)
    a=p.parse_args()
    normalize(a.input,a.output)
