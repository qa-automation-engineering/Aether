"""Confirm that a service provider hung inside an action is killed and its owned storage is recoverable."""
from pathlib import Path
import argparse
import hashlib
import json
import os
import shutil
import subprocess
import time
from build_services import compile_jar

SOURCE="""import io.aether.sdk.ServiceAdapter;
import java.util.List;
import java.util.Set;
import java.nio.file.*;
public final class StalledAdapter implements ServiceAdapter {
    public Contract contract(){return new Contract("stall-control",1,"test-deadline","example.CatalogApplication",Set.of("http"));}
    public Session prepare(Environment env){
        return new Session(){
            public List<String> enabled(){return List.of("wait");}
            public Observation apply(String action) throws Exception {
                Files.writeString(Path.of(System.getenv("AETHER_TEST_STALLED_MARKER")),env.runId(),StandardOpenOption.CREATE_NEW);
                Thread.sleep(300000);
                throw new IllegalStateException("Expected watchdog to stop this trial");
            }
        };
    }
}
"""
def verify(runtime,fixture,sdk,out,deadline):
    out.mkdir(parents=True,exist_ok=False)
    source=out/"StalledAdapter.java";source.write_text(SOURCE)
    services=out/"resources/META-INF/services";services.mkdir(parents=True)
    (services/"io.aether.sdk.ServiceAdapter").write_text("StalledAdapter\n")
    compile_jar([source],out/"adapter.jar",sdk,out/"resources")
    for app in ["baseline.jar","durable.jar"]:shutil.copyfile(fixture/app,out/app)
    config=json.loads((fixture/"service.json").read_text());config.update(id="stall-control",rule="test-deadline")
    cfg=out/"service.json";cfg.write_text(json.dumps(config));marker=out/"entered"
    env={**os.environ,"AETHER_TEST_STALLED_MARKER":str(marker),"AETHER_STATE_DIR":str(out/"owned")}
    base=["java","-jar",str(runtime)]
    now=time.monotonic()
    with (out/"cli.log").open("w") as log:
        proc=subprocess.run(base+["explore","--config",str(cfg),"--timeout-seconds",str(deadline),"--out",str(out/"experiment")],
                            env=env,stdout=log,stderr=log,timeout=deadline+31)
    elapsed=time.monotonic()-now
    if proc.returncode!=30 or not marker.is_file() or (out/"experiment").exists() or elapsed>=deadline+30:
        raise RuntimeError("Expected a confirmed provider stall, a bounded exit and no completed experiment")
    def cli(*args):
        p=subprocess.run(base+list(args),env=env,capture_output=True,text=True,check=True,timeout=20)
        return p.stdout
    owned=json.loads(cli("fixtures"))
    for item in owned:
        if item["status"]!="RELEASED":raise RuntimeError("Child retained live ownership")
        cli("cleanup-fixture","--id",item["schema"])
    assert not json.loads(cli("fixtures"))
    (out/"receipt.json").write_text(json.dumps(dict(runtime=hashlib.sha256(runtime.read_bytes()).hexdigest(),exit=proc.returncode,
            enteredRun=marker.read_text(),deadlineSeconds=deadline,elapsedSeconds=round(elapsed,3),recovered=len(owned),remaining=[]),indent=2))
if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    for n in ["runtime","fixture","sdk","output"]:p.add_argument(n,type=Path)
    p.add_argument("--deadline",type=int,default=15,choices=range(5,121),metavar="5..120")
    a=p.parse_args();verify(a.runtime.resolve(),a.fixture.resolve(),a.sdk.resolve(),a.output.resolve(),a.deadline)
