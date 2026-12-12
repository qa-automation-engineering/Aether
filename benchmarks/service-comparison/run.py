"""Run a fixed seeded comparison on the two HTTP/SQL fixtures. First install the jqwik jars in a local cache."""
import argparse
import json
import os
from pathlib import Path
import subprocess
import shutil

def run(runtime,fixtures,jqwik,output):
    output.mkdir(parents=True,exist_ok=True)
    jdk=Path(os.environ["JAVA_HOME"])/"bin"
    jars=[runtime, *sorted(jqwik.glob("jqwik-*-1.8.5.jar"))]
    if len(jars)<3:raise RuntimeError("Supply jqwik-api and jqwik-engine 1.8.5")
    deps=Path.home()/".m2/repository"
    for group,art,ver in [("org/junit/platform","junit-platform-launcher","1.11.4"),("org/junit/platform","junit-platform-engine","1.11.4"),
            ("org/junit/platform","junit-platform-commons","1.11.4"),("org/opentest4j","opentest4j","1.3.0"),("org/apiguardian","apiguardian-api","1.1.2")]:
        jars.append(deps/group/art/ver/f"{art}-{ver}.jar")
    cp=os.pathsep.join(map(str,jars));classes=output/"classes";classes.mkdir(exist_ok=True)
    subprocess.run([str(jdk/"javac"),"-encoding","UTF-8","-cp",cp,"-d",str(classes),str(Path(__file__).with_name("ServiceComparison.java"))],check=True)
    plan=dict(seeds=list(range(10)),strategies=["guided","random","jqwik"],fixtures=["document","catalog"],
              maxTrials=12,depth=12,seconds=600,jqwik="1.8.5",database="PostgreSQL 16" if os.getenv("AETHER_PG_URL") else "SQLite")
    if (output/"plan.json").exists() and json.loads((output/"plan.json").read_text())!=plan:raise ValueError("Plan changed")
    (output/"plan.json").write_text(json.dumps(plan,indent=2))
    rows=[]
    for seed in plan["seeds"]:
        for name in plan["fixtures"]:
            for strategy in plan["strategies"]:
                work=output/f"{name}-{strategy}-{seed}"
                if not (work/"metrics.json").exists():
                    work.mkdir(exist_ok=False)
                    with (work/"run.log").open("w") as log:
                        subprocess.run([str(jdk/"java"),"-XX:ActiveProcessorCount=2","-cp",str(classes)+os.pathsep+cp,"io.aether.ServiceComparison",
                            str(fixtures/name/"service.json"),str(work),str(seed),strategy],stdout=log,stderr=subprocess.STDOUT,check=True,timeout=640,cwd=work)
                rows.append(json.loads((work/"metrics.json").read_text()))
                (output/"results.json").write_text(json.dumps(rows,indent=2))
if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    for name in ["runtime","fixtures","jqwik","output"]:p.add_argument(name,type=Path)
    a=p.parse_args();run(*(getattr(a,n).resolve() for n in ["runtime","fixtures","jqwik","output"]))
