"""Verify confirmation, integrity and failure isolation through the packaged CLI."""
import argparse
import concurrent.futures
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0,str(ROOT/"examples"))
from build_model import build


def verify(runtime, work, maven):
    work.mkdir(parents=True,exist_ok=False)
    rows = []
    def jdk(program):
        return str(Path(os.environ["JAVA_HOME"])/"bin"/program) if os.getenv("JAVA_HOME") else program

    def cli(*args):
        return subprocess.run([jdk("java"),"-jar",str(runtime),"model",*map(str,args)],cwd=work,
                              capture_output=True,text=True,timeout=35)

    def check(name,expected,*args):
        start=time.monotonic()
        result=cli(*args)
        if result.returncode!=expected:
            raise AssertionError(f"{name}: expected {expected}, got {result.returncode}\n{result.stderr}")
        rows.append(dict(case=name,exit=expected,seconds=round(time.monotonic()-start,3)))
        return result

    def read(name):
        return json.loads((work/name).read_text(encoding="utf-8"))

    classes=work/"classes"
    classes.mkdir()
    subprocess.run([jdk("javac"),"--release","21","-cp",str(runtime),"-d",str(classes),
                    str(ROOT/"engine/src/test/providers/LifecycleProbe.java")],check=True)
    service=classes/"META-INF/services/io.aether.model.ValueModel"
    service.parent.mkdir(parents=True)
    service.write_text("LifecycleProbe\n",encoding="utf-8")
    for provider in ("once","stall","identity","abort","early"):
        if provider!="once": (classes/provider).touch()
        subprocess.run([jdk("jar"),"cf",str(work/(provider+".jar")),"-C",str(classes),"."],check=True)
        (classes/provider).unlink(missing_ok=True)
    check("provider constructor changes evidence",40,"find","--plugin","identity.jar","--out","identity")
    assert read("identity/report.json")["stop"]=="UNSTABLE"
    check("abnormal worker exit",30,"find","--plugin","abort.jar","--out","aborted")
    assert not (work/"aborted").exists()
    check("one-time violation",40,"find","--plugin","once.jar","--out","unstable")
    assert read("unstable/report.json")["stop"]=="UNSTABLE"
    assert (work/"unstable/unconfirmed-recipe.json").is_file() and not (work/"unstable/recipe.json").exists()
    check("premature success exit",30,"replay","--plugin","early.jar","--recipe","unstable/unconfirmed-recipe.json")
    check("inconsistent replay",40,"replay","--plugin","once.jar","--recipe","unstable/unconfirmed-recipe.json")
    check("inconsistent export",40,"export","--plugin","once.jar","--recipe","unstable/unconfirmed-recipe.json","--out","refused")
    assert not (work/"refused").exists()
    check("stalled model",30,"find","--plugin","stall.jar","--timeout-seconds","2","--out","deadline")
    assert rows[-1]["seconds"]<12 and not (work/"deadline").exists()
    assert not list(work.glob(".aether-worker-*"))
    build("editor",runtime,work/"editor.jar")
    build("editor",runtime,work/"fixed.jar",True)
    check("retry after timeout",10,"find","--plugin","editor.jar","--out","deadline")
    recipe=work/"deadline/recipe.json"
    original=recipe.read_bytes()
    altered=read("deadline/recipe.json")
    altered["actions"]=[]
    recipe.write_text(json.dumps(altered),encoding="utf-8")
    check("changed bundled recipe",20,"replay","--plugin","editor.jar","--recipe",recipe)
    recipe.write_bytes(original)
    manifest=work/"deadline/SHA256SUMS"
    saved=manifest.read_bytes()
    manifest.unlink()
    check("missing receipt",20,"replay","--plugin","editor.jar","--recipe",recipe)
    manifest.write_bytes(saved+saved)
    check("duplicate receipt",20,"replay","--plugin","editor.jar","--recipe",recipe)
    manifest.write_bytes(saved)
    loose=work/"standalone.json"
    loose.write_bytes(original)
    check("loose recipe compatibility",10,"replay","--plugin","editor.jar","--recipe",loose)
    for label,invalid in [
        ("duplicate key",b'{"version":13,'+original[1:]),("trailing object",original+b' {}'),
        ("numeric action",json.dumps(dict(altered,actions=[1])).encode())]:
        loose.write_bytes(invalid)
        check(label,20,"replay","--plugin","editor.jar","--recipe",loose)
    with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
        tasks=[pool.submit(cli,"find","--plugin","editor.jar","--out","shared") for _ in range(2)]
        codes=sorted(task.result().returncode for task in tasks)
    assert codes==[10,20],codes
    rows.append(dict(case="two publishers",exits=codes))
    check("winner is reproducible",10,"replay","--plugin","editor.jar","--recipe","shared/recipe.json")
    check("export",0,"export","--plugin","editor.jar","--recipe",recipe,"--out","export")
    project=work/"export"
    shutil.copyfile(work/"fixed.jar",project/"lib/model.jar")
    resource=project/"src/test/resources/recipe.json"
    resource.write_text(json.dumps(altered),encoding="utf-8")
    result=subprocess.run([maven,"-B","-ntp","verify"],cwd=project,capture_output=True,text=True,timeout=150)
    suite=ET.parse(project/"target/surefire-reports/TEST-ModelRegressionTest.xml").getroot()
    failure=suite.find(".//failure")
    assert result.returncode==1 and failure is not None and "Exported recipe changed" in failure.get("message","")
    rows.append(dict(case="modified exported recipe with fixed application",mavenExit=1,assertion="Exported recipe changed"))
    assert not list(work.glob(".aether-worker-*"))
    (work/"checks.json").write_text(json.dumps(dict(runtimeSha256=hashlib.sha256(runtime.read_bytes()).hexdigest(),
                       checks=rows),indent=2)+"\n",encoding="utf-8")


if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("jar",type=Path)
    p.add_argument("new_directory",type=Path)
    p.add_argument("--maven",default=shutil.which("mvn") or "mvn")
    args=p.parse_args()
    verify(args.jar.resolve(),args.new_directory.resolve(),args.maven)
