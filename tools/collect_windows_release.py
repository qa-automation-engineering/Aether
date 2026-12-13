"""Collect a completed independent verification into a new ZIP, retaining the original Windows reports."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import platform
import subprocess
import tempfile
import zipfile
from xml.etree import ElementTree as ET


def load(path):
    return json.loads(path.read_text(encoding="utf-8-sig"))


def public_xml(path):
    suite = ET.parse(path).getroot()
    for parent in suite.iter():
        for node in list(parent):
            if node.tag in {"properties", "system-out", "system-err"}:
                parent.remove(node)
    return suite


def collect(source, transfer, results, timeout_record, interruption, output):
    if output.exists():
        raise FileExistsError(output)
    records = {}
    def put(name, value):
        records[name] = (json.dumps(value, ensure_ascii=False, indent=2) + "\n").encode()
    sums = {}
    run_ids = set()
    runtime = hashlib.sha256((transfer / "runtime.jar").read_bytes()).hexdigest()
    for app in ("catalog", "document"):
        folder = results / (app + "-series")
        packet = load(folder / "observations.json")
        if not packet["postgres"] or packet["runtime"] != runtime:
            raise ValueError(f"{app} requires PostgreSQL and the transferred release runtime")
        sums[app] = hashlib.sha256((transfer / app / "SHA256SUMS").read_bytes()).hexdigest()
        if [g["phase"] for g in packet["series"]] != ["baseline","durable"]:
            raise ValueError(f"{app} has incomplete phases")
        for group in packet["series"]:
            mode = group["phase"]
            suite = public_xml(folder / mode / "target/surefire-reports/TEST-ServiceRegressionTest.xml")
            counts = tuple(int(suite.get(k)) for k in ("tests","failures","errors","skipped"))
            ids = {run["runId"] for run in group["runs"]}
            if counts != (20, 20 * (mode == "baseline"), 0, 0) or len(ids) != 20 or ids & run_ids:
                raise ValueError(f"Incomplete or duplicated series: {app}/{mode}")
            run_ids.update(ids)
            # This exported @TestFactory is sequential. Each replay writes its record before returning.
            files = sorted((folder / mode / "target/runs").glob("*.json"), key=lambda f:f.stat().st_mtime_ns)
            if len({f.stat().st_mtime_ns for f in files}) != 20 or {f.stem for f in files} != ids:
                raise ValueError("Cannot establish a unique record order for the JUnit executions")
            group["testcaseRunIds"] = {f"serviceContract()[{i}]":file.stem for i,file in enumerate(files,1)}
            if set(group["testcaseRunIds"]) != {case.get("name") for case in suite.findall("testcase")}:
                raise ValueError("Unexpected JUnit dynamic test names")
            group["process"]["command"][0] = "mvnw.cmd"
            records[f"{app}-{mode}.xml"] = ET.tostring(suite, encoding="utf-8", xml_declaration=True)
        put(f"{app}-40.json", packet)
    native = []
    for path in sorted((source / "target/surefire-reports").glob("TEST-*.xml")):
        suite = public_xml(path)
        native.append(dict(name=suite.get("name"), **{k:int(suite.get(k)) for k in
                                                      ("tests","failures","errors","skipped")}))
        records["native-xml/" + path.name] = ET.tostring(suite, encoding="utf-8", xml_declaration=True)
    if tuple(sum(row[k] for row in native) for k in ("tests","failures","errors","skipped")) != (43,0,0,0):
        raise ValueError("Incomplete native JUnit suite")
    put("native-suite.json", dict(os=platform.platform(), command="mvnw.cmd -B -ntp verify", suites=native))
    commands = load(source / "target/own-cli/commands.json")
    for row in commands:
        row["command"] = [arg.replace(str(source), "$PROJECT").replace(str(transfer), "$EXPORT") for arg in row["command"]]
    put("native-cli.json", commands)
    cmd = ["java","-jar","runtime.jar","doctor","--config","catalog/fixture/service.json"]
    probe = subprocess.run(cmd, cwd=transfer, capture_output=True, timeout=30,
                           env={**os.environ,"AETHER_PG_URL":"jdbc:postgresql://127.0.0.1:1/catalog"})
    if probe.returncode != 30:
        raise ValueError("Unreachable database not classified")
    put("unreachable.json", dict(command=cmd, exit=probe.returncode, port=1))
    put("timeout-retest.json", dict(previousJob=load(timeout_record), fixCommit="60e5c4d",
                                    newEvidence=["stalled-resource.json","stalled.json"]))
    put("budget-interruption.json", load(interruption))
    for name, path in {
        "budget": results / "budget/search/search.json", "resource-group": results / "budget-group.json",
        "budget-cleanup": results / "budget/cleanup.json", "stalled": transfer / "stalled-fixture/receipt.json",
        "stalled-resource": transfer / "stalled-group.json"
    }.items():
        put(name+".json", load(path))
    put("environment.json", dict(os=platform.platform(), python=platform.python_version(), runtime=runtime,
        java=subprocess.check_output(["java","-version"],stderr=subprocess.STDOUT,text=True).splitlines()[0],
        manifestSha256=sums, database="PostgreSQL 16", distinctRuns=len(run_ids)))
    with tempfile.TemporaryDirectory(dir=output.parent) as tmp:
        stage = Path(tmp) / "evidence.zip"
        with zipfile.ZipFile(stage, "x", zipfile.ZIP_DEFLATED) as z:
            for name, data in sorted(records.items()):
                z.writestr(name,data)
        with zipfile.ZipFile(stage) as z:
            if z.testzip() is not None or any(z.read(n) != v for n,v in records.items()):
                raise IOError("Evidence ZIP verification failed")
        os.link(stage, output)
    print(output.stat().st_size, hashlib.sha256(output.read_bytes()).hexdigest())


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    for name in ("source","transfer","results","timeout_record","interruption","output"):
        p.add_argument(name, type=Path)
    args = p.parse_args()
    collect(*(v.resolve() for v in vars(args).values()))
