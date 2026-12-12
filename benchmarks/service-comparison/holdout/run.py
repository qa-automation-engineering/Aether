"""Apply a new adapter and new data to the frozen runtime; store each seed and its corrected replay."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import subprocess
import sys
import time

ROOT=Path(__file__).resolve().parents[3]
sys.path.insert(0,str(ROOT/"tools"))
from build_services import compile_jar
from verify_services import command,read,save,sha

def run(runtime,services,out):
    plan=read(out/"plan.json")
    if sha(runtime)!=plan["runtime"]:raise ValueError("Frozen runtime changed")
    root=out/"fixture";root.mkdir()
    declarations=root/"resources/META-INF/services"
    declarations.mkdir(parents=True)
    (declarations/"io.aether.sdk.ServiceAdapter").write_text("holdout.HeldoutCatalog\n")
    compile_jar([Path(__file__).with_name("HeldoutCatalog.java")],root/"adapter.jar",services/"aether-service-sdk-0.3.0.jar",root/"resources")
    for n in ["baseline.jar","durable.jar"]:shutil.copyfile(services/"catalog"/n,root/n)
    cfg=read(services/"catalog/service.json")
    cfg.update(id="catalog-holdout",rule="holdout-canonical-title")
    save(root/"service.json",cfg);rows=[]
    for seed in plan["seed"]:
        dest=out/str(seed)
        command(["java","-jar",runtime,"explore","--config",root/"service.json","--seed",seed,"--out",dest],10,out/f"seed-{seed}.log")
        command(["java","-jar",runtime,"replay","--config",root/"service.json","--case",dest/"finding","--mode","durable","--out",dest/"fixed"],0,out/f"fixed-{seed}.log")
        if not rows:save(out/"onboarding.json",dict(secondsFromPlanToFirstVerifiedPair=round(time.time()-plan["started"],3),
                      scope="one separate adapter on an existing service; elapsed wall time"))
        rows.append(dict(seed=seed,before=read(dest/"finding/result.json"),after=read(dest/"fixed/result.json")))
        save(out/"results.json",rows)
if __name__=="__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    for n in ["runtime","services","out"]:parser.add_argument(n,type=Path)
    a=parser.parse_args();run(a.runtime.resolve(),a.services.resolve(),a.out.resolve())
