"""Build the public SDK, isolated adapters and the baseline/corrected sample services."""
import argparse
import json
from pathlib import Path
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
SERVICES = ROOT / "examples/services"

def compile_jar(sources, output, classpath=None, resources=None):
    with tempfile.TemporaryDirectory() as temp:
        classes = Path(temp) / "classes"
        classes.mkdir()
        command = ["javac", "-encoding", "UTF-8", "--release", "21", "-d", str(classes)]
        if classpath:
            command += ["-classpath", str(classpath)]
        subprocess.run(command + [str(s) for s in sources], check=True)
        if resources:
            shutil.copytree(resources, classes, dirs_exist_ok=True)
        subprocess.run(["jar", "--create", "--date=2026-01-01T00:00:00Z", "--file", str(output), "-C", str(classes), "."], check=True)

def build(engine, destination):
    destination.mkdir(parents=True, exist_ok=True)
    sdk = destination / "aether-service-sdk-0.3.0.jar"
    compile_jar(sorted((ROOT / "engine/src/main/java/io/aether/sdk").glob("*.java")), sdk)
    for name, rule in [("document", "published-title-survives-restart"), ("catalog", "read-title-in-nfc")]:
        base = SERVICES / name
        output = destination / name
        output.mkdir(exist_ok=True)
        sources = base / "src/main/java/example"
        compile_jar(sorted(sources.glob("*Adapter.java")), output / "adapter.jar",sdk,base / "src/main/resources")
        for revision in ["baseline","durable"]:
            compile_jar(sorted(sources.glob("*Application.java"))+sorted((base/"variants"/revision).glob("*.java")),
                        output / (revision+".jar"), engine)
        settings = dict(schemaVersion=2,fixture="service",id=name,version=1,rule=rule,
                        adapter="adapter.jar",baseline="baseline.jar",durable="durable.jar")
        (output/"service.json").write_text(json.dumps(settings,indent=2)+"\n")
if __name__ == "__main__":
    args=argparse.ArgumentParser(description=__doc__)
    args.add_argument("runtime",type=Path)
    args.add_argument("destination",type=Path)
    opts=args.parse_args()
    build(opts.runtime.resolve(),opts.destination.resolve())
