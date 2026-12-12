"""Acceptance of the packaged SPI, including an exported Maven regression in a fresh directory."""
import argparse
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
sys.path.insert(0, str(ROOT / "examples"))
from build_model import build


def run(args, expected, cwd, log):
    start = time.monotonic()
    result = subprocess.run([str(item) for item in args], cwd=cwd, stdout=subprocess.PIPE,
                            stderr=subprocess.STDOUT, text=True, errors="replace", timeout=240)
    log.write_text(result.stdout, encoding="utf-8")
    if result.returncode != expected:
        raise RuntimeError(f"{log.name}: expected exit {expected}, got {result.returncode}\n{result.stdout[-1400:]}")
    return round(time.monotonic() - start, 3)


def read(path):
    return json.loads(path.read_text(encoding="utf-8"))


def fingerprint(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def verify(runtime, dest, maven):
    java_home = os.environ.get("JAVA_HOME")
    java = Path(java_home) / "bin" / "java" if java_home else "java"
    dest.mkdir(parents=True, exist_ok=False)
    runtime = runtime.resolve(strict=True)
    dest = dest.resolve()
    commands = [java, "-jar", runtime, "model"]
    for name, fixed in (("editor", False), ("editor", True), ("calendar", False)):
        stem = name + ("-fixed" if fixed else "")
        build(name, runtime, dest / (stem + ".jar"), fixed)

    rows = []
    for strategy in ["random", "coverage"]:
        for seed in range(10):
            prefix = f"{strategy}-{seed}"
            start = time.monotonic()
            result = subprocess.run([str(x) for x in commands] + [
                "find", "--plugin", "editor.jar", "--seed", str(seed), "--steps", "1000",
                "--depth", "12", "--frontier", "4096", "--strategy", strategy, "--out", prefix],
                cwd=dest, capture_output=True, text=True, timeout=60)
            if result.returncode not in (0,10):
                raise RuntimeError(result.stderr)
            report = read(dest / prefix / "report.json")
            if (result.returncode == 10) != (report["stop"] == "FOUND"):
                raise RuntimeError("Search exit disagrees with report")
            rows.append(dict(strategy=strategy,seed=seed,exit=result.returncode,stop=report["stop"],
                             executions=report["executions"],checked=report["checked"],
                             length=len((report["recipe"] or {}).get("actions",[])),
                             seconds=round(time.monotonic()-start,3)))

    recipe = "working/recipe.json"
    def cli(label, args, expected):
        return run(commands + args, expected, dest, dest / (label + ".log"))
    cli("find", ["find","--plugin","editor.jar","--out","working","--seed","17"],10)
    cli("shrink", ["shrink","--plugin","editor.jar","--recipe",recipe,"--out","reduced"],0)
    recipe = "reduced/recipe.json"
    cli("order", ["order","--plugin","editor.jar","--recipe",recipe,"--out","precedence"],0)
    cli("replay-before", ["replay","--plugin","editor.jar","--recipe",recipe],10)
    cli("replay-after", ["replay","--plugin","editor-fixed.jar","--recipe",recipe],0)
    cli("fixed", ["find","--plugin","editor-fixed.jar","--out","fixed"],0)
    cli("calendar", ["find","--plugin","calendar.jar","--out","calendar"],0)
    cli("refuse-overwrite", ["find","--plugin","calendar.jar","--out","calendar"],20)
    cli("model-mismatch", ["replay","--plugin","calendar.jar","--recipe",recipe],20)
    cli("export", ["export","--plugin","editor.jar","--recipe",recipe,"--out","export"],0)

    exported = dest / "export"
    witnesses = []
    required = ["src/test/resources/recipe.json","src/test/java/ModelRegressionTest.java","lib/model-runtime.jar","pom.xml"]
    hashes = {name:fingerprint(exported / name) for name in required}
    for variant, expected in (("before",1),("after",0)):
        if variant == "after":
            shutil.copyfile(dest / "editor-fixed.jar",exported / "lib/model.jar")
            shutil.rmtree(exported / "target")
        elapsed = run([maven,"-B","-ntp","verify"],expected,exported,dest / ("maven-"+variant+".log"))
        evidence = read(exported / "target/model-result.json")
        tests = list((exported / "target/surefire-reports").glob("TEST-*.xml"))
        suite = ET.parse(tests[0]).getroot()
        want = "FAIL" if variant == "before" else "PASS"
        if (len(tests) != 1 or int(suite.attrib["tests"]) != 1 or int(suite.attrib["failures"]) != expected
                or int(suite.attrib["errors"]) or int(suite.attrib["skipped"]) or evidence["verdict"] != want):
            raise RuntimeError("Exported test did not observe the intended outcome")
        if hashes != {name:fingerprint(exported / name) for name in required}:
            raise RuntimeError("The exported regression changed")
        witnesses.append(dict(variant=variant,mavenExit=expected,seconds=elapsed,evidence=evidence))
    shutil.copyfile(dest / "editor.jar",exported/"lib/model.jar")
    summary = dict(runtime=fingerprint(runtime),exportFiles=hashes,benchmark=rows,
                   found=read(dest/"working/report.json"),reduction=read(dest/"reduced/reduction.json"),
                   order=read(dest/"precedence/order.json"),fixed=read(dest/"fixed/report.json"),
                   calendar=read(dest/"calendar/report.json"),exported=witnesses)
    (dest / "summary.json").write_text(json.dumps(summary,indent=2)+"\n",encoding="utf-8")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("runtime",type=Path)
    parser.add_argument("new_directory",type=Path)
    parser.add_argument("--maven",default=shutil.which("mvn") or "mvn")
    args = parser.parse_args()
    verify(args.runtime,args.new_directory,args.maven)
