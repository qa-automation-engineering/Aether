"""Install pinned PostgreSQL 16.6 test binaries from Maven Central into a new local directory."""
import argparse
import hashlib
from pathlib import Path
import platform
import tarfile
import tempfile
import urllib.request
import zipfile

PINS={"Linux":("linux-amd64","7d62e5987bcb735ba5105abf91ec7b7110e0c4afcaa9af2d913cdc1dc163472d"),
      "Windows":("windows-amd64","4ebc8aaa46bf7e5031fb1be17d2c1c842d5e05132c0899ddfad41a408ead5204")}

def install(dest):
    if platform.machine().lower() not in ("amd64","x86_64"):raise ValueError("Requires x86-64")
    label,pin=PINS[platform.system()]
    artifact="embedded-postgres-binaries-"+label
    url=f"https://repo.maven.apache.org/maven2/io/zonky/test/postgres/{artifact}/16.6.0/{artifact}-16.6.0.jar"
    dest.mkdir(parents=True,exist_ok=False)
    with tempfile.TemporaryDirectory() as tmp:
        archive=Path(tmp)/"binaries.jar"
        with urllib.request.urlopen(url,timeout=90) as response,archive.open("wb") as stream:
            import shutil
            shutil.copyfileobj(response,stream)
        if hashlib.sha256(archive.read_bytes()).hexdigest()!=pin:raise ValueError("PostgreSQL package digest differs")
        with zipfile.ZipFile(archive) as pkg:
            compressed=[n for n in pkg.namelist() if n.endswith(".txz")]
            if len(compressed)!=1:raise ValueError("Unexpected PostgreSQL archive")
            with pkg.open(compressed[0]) as content,tarfile.open(fileobj=content,mode="r|xz") as data:
                data.extractall(dest,filter="data")
    executable="postgres.exe" if platform.system()=="Windows" else "postgres"
    if not (dest/"bin"/executable).is_file():raise ValueError("Missing PostgreSQL executable")
if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("destination",type=Path)
    install(p.parse_args().destination)
