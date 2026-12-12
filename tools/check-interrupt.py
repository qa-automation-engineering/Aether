"""Exercise Ctrl-C against a packaged document search in its own process group (POSIX)."""
import argparse
import json
import os
from pathlib import Path
import signal
import subprocess
import time


def verify(jar,out):
    out.mkdir(parents=True,exist_ok=False)
    out=out.resolve()
    env=dict(os.environ)
    env.pop("AETHER_PG_URL",None)
    search=out/"search"
    with (out/"process.log").open("w") as log:
        proc=subprocess.Popen(["java","-jar",str(jar.resolve()),"explore","--out",str(search),"--mode","durable"],
                               start_new_session=True,env=env,stdout=log,stderr=log)
        try:
            deadline=time.monotonic()+45
            while not list(search.glob("*.progress.jsonl")):
                if proc.poll() is not None or time.monotonic()>deadline:
                    raise RuntimeError("Runner did not open the progress journal")
                time.sleep(.025)
            proc.send_signal(signal.SIGINT)
            code=proc.wait(timeout=40)
        finally:
            if proc.poll() is None:
                os.killpg(proc.pid,signal.SIGKILL)
                proc.wait()
    summary=json.loads((search/"search.json").read_text())
    result=json.loads((search/"trial-1/result.json").read_text())
    if code!=130 or summary["exit"]!=130 or result["execution"]!="INTERRUPTED" or result["verdict"]!="UNKNOWN":
        raise RuntimeError("Interrupt could not be confirmed")
    (out/"evidence.json").write_text(json.dumps(dict(exit=code,search=summary,result=result),indent=2)+"\n")


if __name__=="__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("jar",type=Path)
    parser.add_argument("output",type=Path)
    args=parser.parse_args()
    verify(args.jar,args.output)
