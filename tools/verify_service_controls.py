"""Failure, compatibility and integrity controls against the shipped Java CLI."""
import argparse
import concurrent.futures
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import time
import uuid
import zipfile

def verify(runtime, fixtures, cases, out):
    out.mkdir(parents=True,exist_ok=False)
    env=os.environ.copy()
    http_marker="synthetic-header-"+uuid.uuid4().hex
    jdbc_marker="synthetic-password-"+uuid.uuid4().hex
    env.update(AETHER_FIXTURE_AUTHORIZATION=http_marker)
    # A live PostgreSQL password may be required. Exercise the synthetic JDBC marker through invalid input below.
    rows=[]
    def check(label,cmd,expect,over=None):
        start=time.monotonic()
        proc=subprocess.run(["java","-jar",str(runtime),*map(str,cmd)],capture_output=True,timeout=120,
                            env={**env,**(over or {})})
        log=proc.stdout+proc.stderr
        (out/(label+".log")).write_bytes(log)
        if proc.returncode!=expect:raise AssertionError(f"{label} expected {expect}, got {proc.returncode}: {log[-300:]}")
        return dict(case=label,exit=expect,seconds=round(time.monotonic()-start,3))
    for name in ["document","catalog"]:
        config=fixtures/name/"service.json"
        case=cases/name/"reduced"
        def cli(cmd,*args):return [cmd,"--config",config,*args]
        rows.append(check(name+"-healthy",cli("replay","--case",case,"--mode","durable"),0))
        rows.append(check(name+"-baseline",cli("replay","--case",case,"--mode","baseline"),10))
        rows.append(check(name+"-worker-deadline",cli("contract","--timeout-seconds","1","--out",out/(name+"-unfinished")),30))
        assert not (out/(name+"-unfinished")).exists()
        rows.append(check(name+"-environment",cli("replay","--case",case),30,{"AETHER_PG_URL":"jdbc:postgresql://127.0.0.1:1/absent"}))
        incomplete=out/(name+"-missing-observation")
        shutil.copytree(case,incomplete)
        r=json.loads((incomplete/"recipe.json").read_text());r["actions"]=["read"]
        (incomplete/"recipe.json").write_text(json.dumps(r))
        manifest=json.loads((incomplete/"manifest.json").read_text())
        manifest["files"]["recipe.json"]=hashlib.sha256((incomplete/"recipe.json").read_bytes()).hexdigest()
        (incomplete/"manifest.json").write_text(json.dumps(manifest))
        rows.append(check(name+"-incomplete",cli("replay","--case",incomplete),40))
        for failure in ["changed-file","unknown-version","missing-field","missing-manifest"]:
            d=out/(name+"-"+failure);shutil.copytree(case,d)
            m=json.loads((d/"manifest.json").read_text())
            if failure=="changed-file":(d/"recipe.json").write_text("{}")
            elif failure=="unknown-version":m["schemaVersion"]=88
            elif failure=="missing-field":del m["rule"]
            if failure=="missing-manifest":(d/"manifest.json").unlink()
            else:(d/"manifest.json").write_text(json.dumps(m))
            rows.append(check(name+"-"+failure,cli("replay","--case",d),20))
        for tag,mode in [("ascii","baseline"),("composed","baseline"),("ascii","durable"),("composed","durable")]:
            if name!="catalog":continue
            d=out/(tag+"-"+mode);shutil.copytree(case,d)
            r=json.loads((d/"recipe.json").read_text());r["actions"]=[tag,"read"]
            (d/"recipe.json").write_text(json.dumps(r));m=json.loads((d/"manifest.json").read_text())
            m["files"]["recipe.json"]=hashlib.sha256((d/"recipe.json").read_bytes()).hexdigest()
            (d/"manifest.json").write_text(json.dumps(m))
            rows.append(check(tag+"-"+mode,cli("replay","--case",d,"--mode",mode),0))
    config=fixtures/"catalog/service.json";case=cases/"catalog/reduced";dest=out/"published"
    args=["export-junit","--config",config,"--case",case,"--out",dest]
    with concurrent.futures.ThreadPoolExecutor(2) as pool:
        procs=[pool.submit(subprocess.run,["java","-jar",str(runtime),*map(str,args)],env=env,capture_output=True,timeout=50) for _ in range(2)]
        codes=sorted(f.result().returncode for f in procs)
    assert codes==[0,20],codes
    rows.append(dict(case="concurrent-publication",exit=codes))
    rows.append(check("existing-bundle",args,20))
    rows.append(check("private-jdbc",["doctor"],20,{"AETHER_PG_URL":"jdbc:postgresql://127.0.0.1:1/test?password="+jdbc_marker}))
    bad=out/"invalid-config.json"
    s=json.loads(config.read_text());s["adapter"]="../outside.jar";bad.write_text(json.dumps(s))
    rows.append(check("config-outside",["doctor","--config",bad],20))
    scans=0
    def inspect(data):
        nonlocal scans
        scans+=1
        if any(marker.encode() in data for marker in [http_marker,jdbc_marker]):
            raise AssertionError("Synthetic secret entered a public artifact")
    for path in out.rglob("*"):
        if path.is_file():
            inspect(path.read_bytes())
            if zipfile.is_zipfile(path):
                with zipfile.ZipFile(path) as contents:
                    for entry in contents.infolist():
                        if not entry.is_dir():inspect(contents.read(entry))
    (out/"controls.json").write_text(json.dumps(dict(checks=rows,scanned=scans,secretMatches=0,
             runtime=hashlib.sha256(runtime.read_bytes()).hexdigest()),indent=2))
if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    for n in ["runtime","fixtures","cases","out"]:p.add_argument(n,type=Path)
    a=p.parse_args();verify(*(getattr(a,n).resolve() for n in ["runtime","fixtures","cases","out"]))
