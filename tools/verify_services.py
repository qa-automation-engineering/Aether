"""Exercise both external adapters, produce transferable tests, and retain per-run observations."""
from pathlib import Path
import argparse
import hashlib
import json
import os
import platform
import shutil
import subprocess
import time
import xml.etree.ElementTree as ET
import zipfile

def sha(p):
    return hashlib.sha256(p.read_bytes()).hexdigest()

def read(p):
    return json.loads(p.read_text(encoding="utf-8"))

def save(p,data):
    p.write_text(json.dumps(data,ensure_ascii=False,indent=2)+"\n",encoding="utf-8")

def command(args,expected,log,cwd=None):
    start=time.monotonic()
    with log.open("w",encoding="utf-8") as out:
        proc=subprocess.run(list(map(str,args)),cwd=cwd,stdout=out,stderr=subprocess.STDOUT,timeout=720)
    if proc.returncode!=expected:
        raise AssertionError(f"{log}: expected {expected}, got {proc.returncode}: {log.read_text(errors='replace')[-600:]}")
    return dict(command=list(map(str,args)),exit=proc.returncode,seconds=round(time.monotonic()-start,3))

def generate(runtime,fixtures,out):
    out.mkdir(parents=True,exist_ok=False)
    rows=[]
    for name in ("document","catalog"):
        cfg=fixtures/name/"service.json"
        work=out/name
        work.mkdir()
        def run(cmd,code,*args):
            row=command(["java","-jar",runtime,cmd,"--config",cfg,*args],code,work/(cmd+"-"+str(len(rows))+".log"))
            rows.append(row)
        run("doctor",0)
        run("explore",10,"--seed",17,"--max",10,"--out",work/"search")
        run("minimize",0,"--case",work/"search/finding","--out",work/"reduced")
        run("replay",0,"--case",work/"reduced","--mode","durable","--out",work/"durable")
        run("export-junit",0,"--case",work/"reduced","--out",work/"export")
        before,after=(read(work/part/"result.json") for part in ["reduced","durable"])
        assert before["verdict"]=="VIOLATED" and after["verdict"]=="SATISFIED"
        assert read(work/"reduced/minimization.json")["status"]=="MINIMIZED"
        if name=="document":
            assert [e["action"] for e in before["events"]]==["publish","replace","read"]
            restart=before["events"][1]["observed"]
            assert restart["expected"]!=restart["actual"]
        else:
            last=before["events"][-1]["observed"]
            assert (last["expected"],last["actual"])==("U+00E9","U+0065 U+0301")
    save(out/"commands.json",rows)

def repeat_one(export, out, count, maven):
    out.mkdir(parents=True,exist_ok=False)
    pinned={}
    for line in (export/"SHA256SUMS").read_text().splitlines():
        digest,name=line.split("  ",1)
        assert sha(export/name)==digest
        pinned[name]=digest
    rows=[]
    for mode,want in [("baseline","VIOLATED"),("durable","SATISFIED")]:
        dest=out/mode
        shutil.copytree(export,dest,ignore=shutil.ignore_patterns("target"))
        assert all(sha(dest/name)==value for name,value in pinned.items())
        code=int(mode=="baseline")
        record=command([maven,"-B","-ntp","-o","verify",f"-Daether.mode={mode}",f"-Daether.repeats={count}"],
                       code,dest/"verify.log",cwd=dest)
        suite=ET.parse(dest/"target/surefire-reports/TEST-ServiceRegressionTest.xml").getroot()
        assert (int(suite.get("tests")),int(suite.get("failures")),int(suite.get("errors")),int(suite.get("skipped")))==(count,code*count,0,0)
        records=[read(p) for p in sorted((dest/"target/runs").glob("*.json"))]
        assert len(records)==count and len({r["runId"] for r in records})==count
        for r in records:
            assert r["execution"]=="COMPLETED" and r["verdict"]==want
            assert r["events"][-1]["observed"]["outcome"]==want
            if r["rule"]=="published-title-survives-restart":
                obs=next(e["observed"] for e in r["events"] if e["action"]=="replace")
                assert obs["expected"]!=obs["actual"]
            else:
                assert r["events"][0]["observed"]["object"]==r["events"][-1]["observed"]["object"]
        rows.append(dict(phase=mode,process=record,suite={k:suite.get(k) for k in ["tests","errors","failures","skipped"]},runs=records))
    save(out/"observations.json",dict(platform=platform.platform(),runtime=pinned["lib/aether.jar"],
                                      files=pinned,postgres=bool(os.getenv("AETHER_PG_URL")),series=rows))

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    sub=p.add_subparsers(dest="action",required=True)
    g=sub.add_parser("generate")
    for name in ["runtime","fixtures","out"]:g.add_argument(name,type=Path)
    r=sub.add_parser("repeat")
    for name in ["export","out"]:r.add_argument(name,type=Path)
    r.add_argument("--count",type=int,default=20)
    r.add_argument("--maven",default=shutil.which("mvn") or "mvn")
    a=p.parse_args()
    if a.action=="generate": generate(a.runtime.resolve(),a.fixtures.resolve(),a.out.resolve())
    else: repeat_one(a.export.resolve(),a.out.resolve(),a.count,a.maven)
