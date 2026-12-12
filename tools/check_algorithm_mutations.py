"""Check that the independent algorithm oracle detects four specific implementation regressions."""
import argparse
import json
from pathlib import Path
import shutil
import subprocess
import xml.etree.ElementTree as ET

ROOT=Path(__file__).resolve().parents[1]
MUTATIONS=[
    ("state-key-used-to-discard-branches","ModelSearch.java",
     "for (var action : actions) {","if (frequency > 1) continue;\n            for (var action : actions) {"),
    ("reducer-retains-all-actions","ModelSearch.java",
     "while (!current.actions().isEmpty()) {","while (current.actions().size() > 512) {"),
    ("accept-order-without-same-failure","OrderAnalysis.java",
     "if (ModelSearch.replay(model,candidate).verdict() != FAIL) return false;",
     "ModelSearch.replay(model,candidate);"),
    ("keep-unverified-order-at-budget","OrderAnalysis.java",
     "edges.add(edge);\n                if (search.outOfBudget) break;",
     "if (search.outOfBudget) break;\n                edges.add(edge);")
]


def assess(directory,maven):
    directory.mkdir(parents=True,exist_ok=False)
    project=directory/"source"
    for name in ("engine","src",".mvn"):
        shutil.copytree(ROOT/name,project/name)
    shutil.copyfile(ROOT/"pom.xml",project/"pom.xml")
    rows=[]
    for label,filename,original,changed in MUTATIONS:
        source=project/"engine/src/main/java/io/aether/model"/filename
        text=source.read_text(encoding="utf-8")
        if text.count(original)!=1: raise RuntimeError("Mutation anchor changed: "+label)
        source.write_text(text.replace(original,changed),encoding="utf-8")
        try:
            shutil.rmtree(project/"target",ignore_errors=True)
            with (directory/(label+".log")).open("w",encoding="utf-8") as log:
                proc=subprocess.run([maven,"-B","-ntp","test","-Dtest=AlgorithmOracleTest"],cwd=project,
                                    stdout=log,stderr=subprocess.STDOUT,timeout=120)
            suite=ET.parse(project/"target/surefire-reports/TEST-io.aether.model.AlgorithmOracleTest.xml").getroot()
            failed=[case.get("name") for case in suite.findall("testcase") if case.find("failure") is not None]
            if proc.returncode!=1 or not failed or int(suite.get("errors")):
                raise RuntimeError("Mutation was not caught by an assertion: "+label)
            rows.append(dict(mutation=label,detectedBy=failed))
        finally:
            source.write_text(text,encoding="utf-8")
    (directory/"summary.json").write_text(json.dumps(rows,indent=2)+"\n",encoding="utf-8")


if __name__=="__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("new_directory",type=Path)
    parser.add_argument("--maven",default=shutil.which("mvn") or "mvn")
    args=parser.parse_args()
    assess(args.new_directory.resolve(),args.maven)
