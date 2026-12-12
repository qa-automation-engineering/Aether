"""Validate the published acceptance index and both transferred JUnit series from a release checkout."""
import hashlib
import json
from pathlib import Path
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[1]
BASE = ROOT / "acceptance/services"

def read(relative):
    return json.loads((BASE / relative).read_text(encoding="utf-8"))

def require(condition, message):
    if not condition:
        raise ValueError(message)

def verify_index():
    index = read("index.json")
    requirements = set()
    observed = set()
    for row in index["tests"]:
        require(row["id"] not in observed, "Duplicate test " + row["id"])
        observed.add(row["id"])
        requirements.update(row["requirements"])
        require(row["status"] == "PASS", "Unresolved " + row["id"])
        for item in row["evidence"]:
            require((ROOT / item).is_file(), "Missing " + item)
    require(observed == {f"Q{i:02}" for i in range(1, 15)}, "Incomplete acceptance suite")
    require(requirements == {f"R{i:02}" for i in range(1, 19)}, "Incomplete requirements mapping")
    return index

def verify_application(app, runtime, run_ids):
    packet = read(f"windows/{app}-40.json")
    exported = (BASE/"cases"/app/"export-sha256.txt").read_text(encoding="utf-8").splitlines()
    local_files = {name: digest for digest, name in (line.split("  ", 1) for line in exported)}
    require(packet["postgres"] and packet["runtime"] == runtime, f"{app} runtime or database differs")
    require(packet["files"] == local_files, f"{app} transfer changed bytes")
    require([group["phase"] for group in packet["series"]] == ["baseline", "durable"], f"{app} missing series")
    for group in packet["series"]:
        mode = group["phase"]
        expected = "SATISFIED" if mode == "durable" else "VIOLATED"
        suite = ET.parse(BASE/"windows"/f"{app}-{mode}.xml").getroot()
        want = (20, 0 if mode == "durable" else 20, 0, 0)
        counts = tuple(int(suite.get(key)) for key in ("tests","failures","errors","skipped"))
        require(counts == want and len(group["runs"]) == 20, f"{app}/{mode} JUnit totals differ")
        require(len(suite.findall("testcase")) == 20, f"{app}/{mode} missing XML cases")
        for run in group["runs"]:
            require(run["execution"] == "COMPLETED" and run["verdict"] == expected, f"{app}/{mode} inconclusive")
            require(run["runId"] not in run_ids, "Reused trial identifier")
            run_ids.add(run["runId"])
            events = run["events"]
            observed = events[-1]["observed"]
            require(observed["outcome"] == expected, "Missing business observation")
            require((observed["actual"] == observed["expected"]) == (mode == "durable"), "Incorrect assertion")
            if app == "document":
                restart = next(e["observed"] for e in events if e["action"] == "replace")
                require(restart["expected"] != restart["actual"], "Application process did not change")
            else:
                require(observed["object"] == events[0]["observed"]["object"], "Read of a different title")
    for filename in ["adapter.jar", "baseline.jar", "durable.jar", "service.json"]:
        file = ROOT/"distribution/services"/app/filename
        require(hashlib.sha256(file.read_bytes()).hexdigest() == local_files["fixture/"+filename], "Changed "+filename)

def audit():
    index = verify_index()
    runtime = index["runtimeSha256"]
    packaged = ROOT/"distribution/aether-0.3.0.jar"
    if packaged.is_file():
        require(hashlib.sha256(packaged.read_bytes()).hexdigest() == runtime, "Changed release runtime")
    ids = set()
    for app in ["catalog","document"]:
        verify_application(app,runtime,ids)
    require(len(ids) == 80, "Missing independent runs")
    for region, skip in [("linux/postgresql-suite",0), ("linux/sqlite-suite",1), ("windows/native-suite",0)]:
        rows = read(region+".json")["suites"]
        got = tuple(sum(r[k] for r in rows) for k in ["tests","failures","errors","skipped"])
        require(got == (43,0,0,skip), region+" totals differ")
    comparison = read("comparison/results.json")
    combinations = {(r["fixture"], r["strategy"], r["seed"]) for r in comparison}
    require(len(comparison) == 60 and len(combinations) == 60, "Missing seeded comparisons")
    with zipfile.ZipFile(BASE/"comparison/trial-evidence.zip") as z:
        for row in comparison:
            path = f'{row["fixture"]}-{row["strategy"]}-{row["seed"]}/metrics.json'
            require(json.loads(z.read(path)) == row, "Comparison raw result differs: " + path)
    for fixture in ["catalog","document"]:
        rows = [r for r in read("comparison/reduction.json")["rows"] if r["fixture"] == fixture]
        require({r["status"] for r in rows} == {"ACTIONS_MINIMIZED","PARTIAL_MINIMIZATION","MINIMIZED"}, fixture+" order controls")
    clocks = read("linux/checkpoints.json")
    require(clocks["observedSeconds"] >= 3900 and clocks["maxGapSeconds"] <= 1800, "Checkpoint timing outside bounds")
    resource = read("windows/resource-group.json")
    budget = read("windows/budget.json")
    require(len(resource["cpuIndices"]) == 2 and resource["jobMemoryLimitBytes"] == 4*1024**3, "Unbounded group")
    require(resource["peakJobCommitBytes"] <= resource["jobMemoryLimitBytes"] and resource["exit"] == 0, "Process group failed")
    require(budget["lastStartMillis"] <= budget["budgetMillis"] and budget["elapsedMillis"] <= 630000, "Late scheduling")
    require(budget["stop"] == "deadline" and budget["checked"] > 0, "Budget was not actually exhausted")
    for region in ["linux","windows"]:
        st = read(region+"/stalled.json")
        require(st["runtime"] == runtime and st["exit"] == 30 and st["enteredRun"] and not st["remaining"], "Stall: "+region)
        require(st["elapsedSeconds"] < st["deadlineSeconds"]+30, "Slow shutdown: "+region)
    require(read("linux/service-controls.json")["secretMatches"] == 0, "Synthetic marker leakage")
    print("Verified fourteen acceptance records, 80 independent JUnit runs, 60 benchmark runs and checkpoint timing.")

if __name__ == "__main__":
    audit()
