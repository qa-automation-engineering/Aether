"""Verify that Ctrl-C preserves a readable journal and that recovery removes only owned resources."""
import argparse
import json
import os
from pathlib import Path
import signal
import subprocess
import time

def check(jar, config, out):
    out.mkdir(parents=True,exist_ok=False)
    dest=out/"experiment"
    env=dict(os.environ)
    env.pop("AETHER_PG_URL",None)
    env["AETHER_STATE_DIR"]=str(out/"owners")
    with (out/"process.log").open("w") as log:
        proc=subprocess.Popen(["java","-jar",str(jar),"explore","--config",str(config),"--out",str(dest),"--mode","durable","--max","1000"],
            env=env,stdout=log,stderr=log,start_new_session=True)
        try:
            deadline=time.monotonic()+60
            while not any(f.stat().st_size for f in out.glob(".aether-worker-*/result/*.progress.jsonl")):
                if proc.poll() is not None or time.monotonic()>deadline:raise RuntimeError("No completed events before interrupt")
                time.sleep(.03)
            proc.send_signal(signal.SIGINT)
            code=proc.wait(timeout=35)
        finally:
            if proc.poll() is None:os.killpg(proc.pid,signal.SIGKILL);proc.wait()
    assert code==130 and not dest.exists()
    partial=list(out.glob("experiment.incomplete-*"))
    assert len(partial)==1 and not (partial[0]/"finding").exists()
    events=[json.loads(line) for f in partial[0].glob("*.progress.jsonl") for line in f.read_text().splitlines()]
    assert events and all(e["ordinal"]>=1 for e in events)
    def cli(*args):
        result=subprocess.run(["java","-jar",str(jar),*args],env=env,capture_output=True,text=True,check=True)
        return result.stdout
    valid=next(f for f in partial[0].glob("*.progress.jsonl") if f.stat().st_size)
    tail=out/"partial-tail.jsonl";tail.write_bytes(valid.read_bytes()+b'{"ord')
    recovered=json.loads(cli("recover","--journal",str(tail)))
    assert recovered["incompleteTailBytes"]==5 and recovered["completed"]
    broken=out/"invalid-complete.jsonl";broken.write_bytes(valid.read_bytes()+b'{}\n')
    bad=subprocess.run(["java","-jar",str(jar),"recover","--journal",str(broken)],env=env,capture_output=True)
    assert bad.returncode==20
    items=json.loads(cli("fixtures"))
    for item in items:
        assert item["status"]=="RELEASED",item
        cli("cleanup-fixture","--id",item["schema"])
        cli("cleanup-fixture","--id",item["schema"])
    assert not json.loads(cli("fixtures"))
    (out/"evidence.json").write_text(json.dumps(dict(exit=code,completeEvents=events,incompleteTailBytes=5,invalidCompleteCode=bad.returncode,released=items,remaining=[]),indent=2))
if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    for n in ["jar","config","out"]:p.add_argument(n,type=Path)
    a=p.parse_args();check(a.jar.resolve(),a.config.resolve(),a.out.resolve())
