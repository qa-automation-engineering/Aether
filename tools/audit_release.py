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

def verify_index(index):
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
        cases = suite.findall("testcase")
        require(len(cases) == 20, f"{app}/{mode} missing XML cases")
        mapping = group["testcaseRunIds"]
        require({case.get("name") for case in cases} == set(mapping) and
                set(mapping.values()) == {r["runId"] for r in group["runs"]}, "XML to runId mapping differs")
        for case in cases:
            failures = case.findall("failure")
            require(not case.findall("error") and not case.findall("skipped"), "Unexpected JUnit outcome")
            require(len(failures) == int(mode == "baseline"), "Wrong assertion count")
            if failures:
                require(failures[0].get("type") == "org.opentest4j.AssertionFailedError",
                        "A technical failure cannot qualify a regression")
        for run in group["runs"]:
            require(run["execution"] == "COMPLETED" and run["verdict"] == expected, f"{app}/{mode} inconclusive")
            require(run["runId"] and run["runId"] not in run_ids, "Reused trial identifier")
            run_ids.add(run["runId"])
            events = run["events"]
            observed = events[-1]["observed"]
            require(events[-1]["action"] == "read" and observed["phase"] == "read-back", "Missing business read")
            require(observed["outcome"] == expected, "Missing business observation")
            require((observed["actual"] == observed["expected"]) == (mode == "durable"), "Incorrect assertion")
            if app == "document":
                require([e["action"] for e in events] == ["publish","replace","read"], "Wrong document recipe")
                require(observed["expected"] == "Published" and
                        observed["actual"] == ("Draft" if mode == "baseline" else "Published"), "Wrong document value")
                require(observed["object"] == events[0]["observed"]["object"], "Wrong document ID")
                restart = next(e["observed"] for e in events if e["action"] == "replace")
                require(restart["expected"] != restart["actual"], "Application process did not change")
            else:
                require([e["action"] for e in events] == ["decomposed","read"], "Wrong catalog recipe")
                require(observed["expected"] == "U+00E9" and
                        observed["actual"] == ("U+0065 U+0301" if mode == "baseline" else "U+00E9"), "Wrong title")
                require(observed["object"] == events[0]["observed"]["object"], "Read of a different title")
    for filename in ["adapter.jar", "baseline.jar", "durable.jar"]:
        file = ROOT/"distribution/services"/app/filename
        require(hashlib.sha256(file.read_bytes()).hexdigest() == local_files["fixture/"+filename], "Changed "+filename)
    exported_config = BASE / "cases" / app / "export-service.json"
    require(hashlib.sha256(exported_config.read_bytes()).hexdigest() == local_files["fixture/service.json"],
            "Changed exported service configuration")
    require(json.loads(exported_config.read_bytes()) ==
            json.loads((ROOT / "distribution/services" / app / "service.json").read_bytes()),
            "Distributed and exported service configurations differ")

def audit(index=None, require_runtime=False):
    index = verify_index(read("index.json") if index is None else index)
    runtime = index["runtimeSha256"]
    packaged = ROOT/"distribution/aether-0.3.0.jar"
    if require_runtime:
        require(packaged.is_file(), "Missing release runtime")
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
        names = {row["name"].rsplit(".",1)[-1] for row in rows}
        require({"IntegrityTest","HttpBoundaryTest","EventualTest","FixtureOwnershipTest",
                 "ReservationSnapshotTest","LedgerSnapshotIntegrationTest","HistoryTest"} <= names, "Missing suite")
        if skip == 0:
            actual = {}
            for path in (BASE / region.split("/")[0] / "native-xml").glob("TEST-*.xml"):
                suite = ET.parse(path).getroot()
                name = suite.get("name")
                require(name not in actual, "Duplicated native suite")
                actual[name] = tuple(int(suite.get(k)) for k in ("tests","failures","errors","skipped"))
                require(len(suite.findall("testcase")) == actual[name][0], "Missing native XML cases")
            require(actual == {r["name"]:tuple(r[k] for k in ("tests","failures","errors","skipped"))
                               for r in rows}, "Native suite summary differs from primary XML: "+region)
    for region in ("linux/cli", "windows/native-cli"):
        expected = [("doctor",0),("explore",10),("minimize",0),("replay",0),("export-junit",0)] * 2
        require([(row["command"][3],row["exit"]) for row in read(region+".json")] == expected, "CLI: "+region)
    require(read("windows/unreachable.json")["exit"] == 30, "Unavailable database not diagnosed")
    for app in ("catalog","document"):
        contract = read("linux/"+app+"-contract.json")
        require(contract["adapter"] == app and all(contract[k] is True for k in
                ("isolated","reset","repeatClose","expiredDeadlineRejected")), "Adapter contract: "+app)
        require(contract["adapterSha256"] == read("cases/"+app+"/identity.json")["application"]["adapterSha256"],
                "Contract used different adapter")
    controls = read("linux/service-controls.json")
    outcomes = {r["case"]:r["exit"] for r in controls["checks"]}
    for app in ("catalog","document"):
        for suffix, code in (("healthy",0),("baseline",10),("incomplete",40),("environment",30),("worker-deadline",30),
                             ("changed-file",20),("unknown-version",20),("missing-field",20)):
            require(outcomes[app+"-"+suffix] == code, "Control: "+app+"-"+suffix)
    require(all(outcomes[k] == 0 for k in ("ascii-baseline","ascii-durable","composed-baseline","composed-durable")),
            "Unicode positive controls failed")
    require(sorted(outcomes["concurrent-publication"]) == [0,20], "Concurrent publication check failed")
    recovery = read("linux/service-interrupt.json")
    require(recovery["exit"] == 130 and recovery["invalidCompleteCode"] == 20 and recovery["completeEvents"] and
            recovery["incompleteTailBytes"] > 0 and not recovery["remaining"], "Interrupt recovery failed")
    mutations = read("linux/mutations.json")
    require(len({m["mutation"] for m in mutations if m["detectedBy"]}) == 4, "Undetected algorithm mutation")
    apache = read("linux/apache.json")["junit"]
    require([(r["version"], r["mavenExit"], r["evidence"]["actual"]) for r in apache] ==
            [("3.12.0",1,"NumberFormatException"),("3.14.0",0,"15")], "Apache compatibility control failed")
    comparison = read("comparison/results.json")
    combinations = {(r["fixture"], r["strategy"], r["seed"]) for r in comparison}
    require(len(comparison) == 60 and combinations ==
            {(app,strategy,seed) for app in ("catalog","document") for strategy in ("guided","random","jqwik")
             for seed in range(10)}, "Missing seeded comparisons")
    with zipfile.ZipFile(BASE/"comparison/trial-evidence.zip") as z:
        for row in comparison:
            path = f'{row["fixture"]}-{row["strategy"]}-{row["seed"]}/metrics.json'
            require(json.loads(z.read(path)) == row, "Comparison raw result differs: " + path)
    for fixture in ["catalog","document"]:
        rows = [r for r in read("comparison/reduction.json")["rows"] if r["fixture"] == fixture]
        require({r["status"] for r in rows} == {"ACTIONS_MINIMIZED","PARTIAL_MINIMIZATION","MINIMIZED"}, fixture+" order controls")
        identity = read("cases/"+fixture+"/identity.json")["application"]
        search = read("cases/"+fixture+"/search/search.json")
        confirmation = read("cases/"+fixture+"/search/confirmation.json")
        require(search["stop"] == "finding" and search["checked"] >= 1 and search["exit"] == 10 and
                confirmation["execution"] == "COMPLETED" and confirmation["verdict"] == "VIOLATED" and
                confirmation["rule"] == identity["rule"], fixture+" independent discovery")
        require({r["orderBudget"] for r in rows} == {0,1,64} and all(
            r["signature"] == identity["signature"] and r["retained"] == identity["actions"] for r in rows),
            fixture+" minimization lost the signature")
        for r in rows:
            if r["orderBudget"]:
                require(r["order"]["complete"] == (r["orderBudget"] == 64) and r["order"]["constraints"],
                        fixture+" missing order evidence")
            if fixture == "document":
                require("note" in r["original"] and "note" not in r["retained"], "Unnecessary action survived")
    clocks = read("linux/checkpoints.json")
    require(clocks["observedSeconds"] >= 3900 and clocks["maxGapSeconds"] <= 1800, "Checkpoint timing outside bounds")
    restored = read("linux/recovery.json")
    require(restored["cleanBuild"] and restored["restoredAdapterContract"] and restored["rejectedTruncatedCopy"]
            and restored["sourceEdits"] and restored["newFiles"], "Checkpoint was not restored and built")
    resource = read("windows/resource-group.json")
    budget = read("windows/budget.json")
    require(len(set(resource["cpuIndices"])) == 2 and resource["jobMemoryLimitBytes"] == 4*1024**3, "Unbounded group")
    require(0 < resource["peakJobCommitBytes"] <= resource["jobMemoryLimitBytes"] and resource["exit"] == 0
            and not resource["timeout"] and resource["seconds"] <= 630, "Process group failed")
    require(595000 <= budget["budgetMillis"] <= 600000 and budget["lastStartMillis"] <= budget["budgetMillis"]
            <= budget["elapsedMillis"] <= 630000, "Late scheduling or short budget")
    require(budget["stop"] == "deadline" and budget["checked"] > 0, "Budget was not actually exhausted")
    cleanup = read("windows/budget-cleanup.json")
    require(cleanup["runtime"] == runtime and cleanup["database"] == "PostgreSQL" and
            not cleanup["remaining"] and cleanup["remainingSchemas"] == 0 and
            595 <= cleanup["searchAndCleanupSeconds"] <= 630, "Resource cleanup outside agreed bounds")
    for region in ["linux","windows"]:
        st = read(region+"/stalled.json")
        require(st["runtime"] == runtime and st["exit"] == 30 and st["enteredRun"] and not st["remaining"], "Stall: "+region)
        require(st["elapsedSeconds"] < st["deadlineSeconds"]+30, "Slow shutdown: "+region)
    require(read("linux/service-controls.json")["secretMatches"] == 0, "Synthetic marker leakage")
    print("Verified fourteen acceptance records, 80 independent JUnit runs, 60 benchmark runs and checkpoint timing.")

if __name__ == "__main__":
    import argparse
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--require-runtime", action="store_true", help="Require the binary included in the release ZIP.")
    audit(require_runtime=parser.parse_args().require_runtime)
