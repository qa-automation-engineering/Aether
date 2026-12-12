"""Run real jqwik generation on the same shipped application and independent observation rule."""
from pathlib import Path
import argparse
import csv
import json
import shutil
import subprocess
import time
import zipfile
import xml.etree.ElementTree as ET


def measure(bundle, dest, maven):
    template = Path(__file__).resolve().parent
    dest.mkdir(parents=True,exist_ok=False)
    results = []
    with zipfile.ZipFile(bundle) as package:
        for seed in range(10):
            work = dest / ("seed-"+str(seed))
            src = work / "src/test/java"
            src.mkdir(parents=True)
            lib = work / "lib"
            lib.mkdir()
            for name in ("model.jar","model-runtime.jar"):
                (lib/name).write_bytes(package.read("regression/lib/"+name))
            (src/"EditorPropertiesTest.java").write_text(
                (template/"EditorProperties.java.in").read_text().replace("@@SEED@@",str(seed)),encoding="utf-8")
            shutil.copyfile(template/"pom.xml",work/"pom.xml")
            start = time.monotonic()
            with (work/"build.log").open("w",encoding="utf-8") as log:
                completed = subprocess.run([maven,"-B","-ntp","test"],cwd=work,stdout=log,stderr=subprocess.STDOUT,timeout=180)
            witness = work/"target/first-result.csv"
            if not witness.is_file():
                raise RuntimeError(f"Seed {seed} produced no witness; inspect {work/'build.log'}")
            fields = next(csv.reader([witness.read_text().strip()]))
            report = ET.parse(work/"target/surefire-reports/TEST-EditorPropertiesTest.xml").getroot()
            is_failure = fields[4] == "FOUND"
            if (int(fields[0]) != seed or completed.returncode != int(is_failure) or int(report.get("errors"))
                    or int(report.get("failures")) != int(is_failure) or int(report.get("tests")) != 1):
                raise RuntimeError(f"Seed {seed}: invalid property-run outcome")
            results.append(dict(seed=seed,trials=int(fields[1]),transitions=int(fields[2]),length=int(fields[3]),
                                stop=fields[4],exit=completed.returncode,seconds=round(time.monotonic()-start,3)))
            (dest/"summary.json").write_text(json.dumps(results,indent=2),encoding="utf-8")


if __name__ == "__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("export_zip",type=Path)
    parser.add_argument("new_directory",type=Path)
    parser.add_argument("--maven",default=shutil.which("mvn") or "mvn")
    args=parser.parse_args()
    measure(args.export_zip,args.new_directory,args.maven)
