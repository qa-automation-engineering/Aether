"""Verify the zip's complete checksum manifest, launch both revisions, and test an embedded Maven export."""
import argparse
from pathlib import Path
import hashlib
import io
import json
import re
import os
import subprocess
import tempfile
import zipfile
from verify_services import command, repeat_one

def scan_public_entries(archive):
    marker = re.compile(rb"synthetic-(?:header|password)-[0-9a-f]{32}")
    count = 0
    with zipfile.ZipFile(archive) as entries:
        for item in entries.infolist():
            if item.is_dir():
                continue
            data = entries.read(item)
            count += 1
            if marker.search(data):
                raise ValueError("Synthetic diagnostic marker inside " + item.filename)
            if data.startswith(b"PK\x03\x04"):
                nested = io.BytesIO(data)
                if zipfile.is_zipfile(nested):
                    count += scan_public_entries(nested)
    return count


def verify(archive,out,maven):
    out.mkdir(parents=True,exist_ok=False)
    results=[]
    checked_commands=[]
    scanned=scan_public_entries(archive)
    with tempfile.TemporaryDirectory(prefix="aether clean install ") as tmp:
        root=Path(tmp)/"Aether"
        with zipfile.ZipFile(archive) as z:
            members=[item.filename for item in z.infolist()]
            assert len(set(members))==len(members)
            for name in members:
                relative=Path(name)
                if relative.is_absolute() or ".." in relative.parts:raise ValueError("External archive path")
            z.extractall(tmp)
        lines=(root/"SHA256SUMS").read_text().splitlines()
        expected=set()
        for line in lines:
            sha,name=line.split("  ",1);expected.add("Aether/"+name)
            if hashlib.sha256((root/name).read_bytes()).hexdigest()!=sha:raise ValueError("Wrong bytes: "+name)
        assert set(members)==expected|{"Aether/SHA256SUMS"}
        jar=root/"distribution/aether-0.3.0.jar"
        for app in ["catalog","document"]:
            for mode,code in [("baseline",10),("durable",0)]:
                args=["java","-jar",str(jar),"replay","--config",str(root/"distribution/services"/app/"service.json"),
                      "--case",str(root/"examples/services"/app/"confirmed"),"--mode",mode]
                run=subprocess.run(args,stdout=subprocess.PIPE,stderr=subprocess.PIPE,text=True,timeout=120,check=False)
                if run.returncode!=code:raise AssertionError(run.stderr)
                payload=json.loads(run.stdout[run.stdout.index("{"):])
                results.append(dict(app=app,mode=mode,exit=run.returncode,verdict=payload["verdict"],last=payload["events"][-1]["observed"]))
            sample=root/"examples/services"/app/"portable-regression.zip"
            with zipfile.ZipFile(sample) as z:z.extractall(Path(tmp)/(app+" exported"))
            repeat_one(Path(tmp)/(app+" exported"),out/(app+"-standalone"),1,maven)

        launcher=root/("aether.cmd" if os.name=="nt" else "aether")
        if os.name!="nt":
            with zipfile.ZipFile(archive) as source:
                mode=source.getinfo("Aether/aether").external_attr >> 16
            if not mode & 0o111:
                raise ValueError("Published launcher has no executable permission")
            launcher.chmod(mode & 0o777)
        cfg="distribution/services/catalog/service.json"
        for args,code in [
            (["doctor","--config",cfg],0),
            (["explore","--config",cfg,"--seed","17","--max","12","--out","run"],10),
            (["minimize","--config",cfg,"--case","run/finding","--out","reduced"],0),
            (["export-junit","--config",cfg,"--case","reduced","--out","exported"],0),
        ]:
            row=command([launcher,*args],code,out/(args[0]+".log"),cwd=root)
            row["command"]=[launcher.name,*args]
            checked_commands.append(row)
        repeat_one(root/"exported",out/"readme-export",1,maven)
    result=dict(archive=archive.name,sha256=hashlib.sha256(archive.read_bytes()).hexdigest(),
                filesVerified=len(lines),scannedIncludingNested=scanned,syntheticSecretMatches=0,
                pathWithSpaces=True,verifiedStandalone=["catalog","document"],readme=checked_commands,runs=results)
    (out/"receipt.json").write_text(json.dumps(result,ensure_ascii=False,indent=2)+"\n",encoding="utf-8")
if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("archive",type=Path);p.add_argument("output",type=Path);p.add_argument("--maven",required=True)
    a=p.parse_args();verify(a.archive.resolve(),a.output.resolve(),a.maven)
