"""Repeat the same exported Maven test in fresh directories, swapping only the application JAR."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import platform
import shutil
import subprocess
import time
import uuid
import xml.etree.ElementTree as ET


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def verify(exported, fixed, output, maven, count):
    if not 1 <= count <= 100:
        raise ValueError("count must be in 1..100")
    output.mkdir(parents=True,exist_ok=False)
    pinned = {}
    for line in (exported / "SHA256SUMS").read_text().splitlines():
        checksum,name=line.split("  ",1)
        candidate=(exported / name).resolve()
        if exported.resolve() not in candidate.parents or sha(candidate)!=checksum:
            raise RuntimeError("Export integrity verification failed")
        pinned[name]=checksum
    trials=[]
    for phase, application, code, verdict in (("before",exported/"lib/model.jar",1,"FAIL"),("after",fixed,0,"PASS")):
        for index in range(1,count+1):
            run_id=str(uuid.uuid4())
            work=output / (phase + "-" + str(index))
            shutil.copytree(exported,work,ignore=shutil.ignore_patterns("target"))
            shutil.copyfile(application,work/"lib/model.jar")
            for name,checksum in pinned.items():
                expected=sha(application) if name=="lib/model.jar" else checksum
                if sha(work/name)!=expected:
                    raise RuntimeError("Export changed in transit")
            start=time.monotonic()
            with (work/"build.log").open("w",encoding="utf-8") as log:
                result=subprocess.run([maven,"-o","-B","-ntp","verify"],cwd=work,
                                      stdout=log,stderr=subprocess.STDOUT,timeout=180)
            suite=ET.parse(work/"target/surefire-reports/TEST-ModelRegressionTest.xml").getroot()
            witness=json.loads((work/"target/model-result.json").read_text())
            if (result.returncode!=code or witness["verdict"]!=verdict or int(suite.get("tests"))!=1
                    or int(suite.get("failures"))!=code or int(suite.get("errors")) or int(suite.get("skipped"))):
                raise RuntimeError(f"Unconfirmed trial {phase}-{index}")
            trials.append(dict(runId=run_id,index=index,phase=phase,exit=result.returncode,
                               elapsedSeconds=round(time.monotonic()-start,3),observation=witness))
            (output/"progress.json").write_text(json.dumps(trials,indent=2),encoding="utf-8")
    (output/"summary.json").write_text(json.dumps(dict(os=platform.platform(),files=pinned,
        baselineJar=sha(exported/"lib/model.jar"),fixedJar=sha(fixed),trials=trials),indent=2),encoding="utf-8")


if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("export",type=Path)
    p.add_argument("fixed_jar",type=Path)
    p.add_argument("new_output",type=Path)
    p.add_argument("--count",type=int,default=20)
    p.add_argument("--maven",default=shutil.which("mvn") or "mvn")
    args=p.parse_args()
    verify(args.export,args.fixed_jar,args.new_output,args.maven,args.count)
