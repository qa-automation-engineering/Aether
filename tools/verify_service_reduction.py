"""Compare action-only and order-aware reduction on the same two live histories."""
import argparse
from pathlib import Path
import json
from verify_services import command,read,save,sha

def compare(runtime,fixtures,generated,out):
    out.mkdir(parents=True,exist_ok=False)
    rows=[]
    for name in ["document","catalog"]:
        for limit in [0,1,64]:
            dest=out/(name+"-"+str(limit))
            row=command(["java","-jar",runtime,"minimize","--config",fixtures/name/"service.json","--case",generated/name/"search/finding",
                         "--order-budget",str(limit),"--out",dest],0,out/(dest.name+".log"))
            report=read(dest/"minimization.json");recipe=read(dest/"recipe.json")
            assert recipe["signature"]==read(generated/name/"search/finding/recipe.json")["signature"]
            expected="ACTIONS_MINIMIZED" if limit==0 else "PARTIAL_MINIMIZATION" if limit==1 else "MINIMIZED"
            assert report["status"]==expected,(name,limit,report["status"])
            if limit==64:
                edges={(e["before"],e["after"]) for e in report["order"]["constraints"]}
                for i in range(len(recipe["actions"])-1):assert (i,i+1) in edges
            rows.append(dict(fixture=name,orderBudget=limit,seconds=row["seconds"],status=report["status"],
                             retained=recipe["actions"],original=read(generated/name/"search/finding/recipe.json")["actions"],
                             order=report.get("order"),signature=recipe["signature"]))
    save(out/"comparison.json",dict(runtime=sha(runtime),rows=rows))
if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    for n in ["runtime","fixtures","generated","output"]:p.add_argument(n,type=Path)
    a=p.parse_args();compare(a.runtime.resolve(),a.fixtures.resolve(),a.generated.resolve(),a.output.resolve())
