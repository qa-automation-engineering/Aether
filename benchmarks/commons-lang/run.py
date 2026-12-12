"""Held-out acceptance on upstream Apache Commons Lang artifacts, retaining exact inputs and outcomes."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import zipfile
import xml.etree.ElementTree as ET

HERE=Path(__file__).resolve().parent
VERSIONS=("3.12.0","3.14.0")


def sha(file):
    return hashlib.sha256(file.read_bytes()).hexdigest()


def verify(runtime,work,repository,maven):
    def jdk(tool):
        return str(Path(os.environ["JAVA_HOME"])/"bin"/tool) if os.getenv("JAVA_HOME") else tool
    work.mkdir(parents=True,exist_ok=False)
    libraries=[repository/"org/apache/commons/commons-lang3"/v/("commons-lang3-"+v+".jar") for v in VERSIONS]
    checksums=json.loads((HERE/"upstream-sha256.json").read_text())
    for path in libraries:
        if sha(path)!=checksums[path.name]:
            raise RuntimeError(f"Unexpected upstream artifact: {path.name}")
    classes=work/"adapter"
    classes.mkdir()
    subprocess.run([jdk("javac"),"--release","21","-cp",os.pathsep.join(map(str,[runtime,libraries[0]])),
                    "-d",str(classes),str(HERE/"HexNumberModel.java")],check=True)
    service=classes/"META-INF/services/io.aether.model.ValueModel"
    service.parent.mkdir(parents=True)
    service.write_text("example.HexNumberModel\n",encoding="utf-8")
    for version,lib in zip(VERSIONS,libraries):
        dest=work/(version+".jar")
        shutil.copyfile(lib,dest)
        with zipfile.ZipFile(dest,"a",zipfile.ZIP_DEFLATED) as package:
            for file in sorted(classes.rglob("*")):
                if file.is_file():
                    package.write(file,file.relative_to(classes).as_posix())
        with zipfile.ZipFile(lib) as original, zipfile.ZipFile(dest) as shipped:
            for name in original.namelist():
                if name.endswith(".class") and original.read(name)!=shipped.read(name):
                    raise AssertionError(name)
    def run(expected,*args):
        proc=subprocess.run([jdk("java"),"-jar",str(runtime),"model",*args],cwd=work,capture_output=True,text=True,timeout=60)
        if proc.returncode!=expected: raise AssertionError(f"{args}: {proc.returncode} {proc.stdout[-600:]} {proc.stderr[-400:]}")
        return proc.stdout
    def read(name):
        return json.loads((work/name).read_text(encoding="utf-8"))
    old,new=(v+".jar" for v in VERSIONS)
    trials=[]
    for seed in range(10):
        out="seed-"+str(seed)
        run(10,"find","--plugin",old,"--seed",str(seed),"--out",out)
        report=read(out+"/report.json")
        trials.append(dict(seed=seed,input="".join(report["recipe"]["actions"]),executions=report["executions"],
                           expected=report["observation"]["expected"],actual=report["observation"]["actual"]))
    run(0,"shrink","--plugin",old,"--recipe","seed-0/recipe.json","--out","reduced")
    recipe="reduced/recipe.json"
    run(0,"find","--plugin",new,"--out","fixed")
    fixed=read("fixed/report.json")
    assert fixed["stop"]=="EXHAUSTED" and fixed["checked"]==180 and fixed["unknown"]==12, fixed
    run(0,"export","--plugin",old,"--recipe",recipe,"--out","regression")
    exported=work/"regression"
    witnesses=[]
    for version,code in zip(VERSIONS,[1,0]):
        shutil.copyfile(work/(version+".jar"),exported/"lib/model.jar")
        shutil.rmtree(exported/"target",ignore_errors=True)
        with (work/("maven-"+version+".log")).open("w",encoding="utf-8") as log:
            proc=subprocess.run([maven,"-B","-ntp","verify"],cwd=exported,stdout=log,stderr=subprocess.STDOUT,timeout=180)
        suite=ET.parse(exported/"target/surefire-reports/TEST-ModelRegressionTest.xml").getroot()
        obs=read("regression/target/model-result.json")
        assert proc.returncode==code and int(suite.get("failures"))==code and int(suite.get("errors"))==0
        assert obs["verdict"]==("FAIL" if code else "PASS")
        witnesses.append(dict(version=version,mavenExit=proc.returncode,evidence=obs))
    shutil.copyfile(work / old,exported/"lib/model.jar")
    summary=dict(upstream=checksums,adapterClass=sha(classes/"example/HexNumberModel.class"),runtime=sha(runtime),
                 discoveries=trials,reduced=read(recipe),fixedCoverage=fixed,junit=witnesses)
    (work/"summary.json").write_text(json.dumps(summary,indent=2)+"\n",encoding="utf-8")


if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("runtime",type=Path)
    p.add_argument("new_dir",type=Path)
    p.add_argument("--repository",type=Path,default=Path.home()/".m2/repository")
    p.add_argument("--maven",default=shutil.which("mvn") or "mvn")
    a=p.parse_args()
    verify(a.runtime.resolve(),a.new_dir.resolve(),a.repository.resolve(),a.maven)
