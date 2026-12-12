"""Run two search policies on the identical local document fixture and retain every trial."""
import argparse,csv,json,pathlib,subprocess,time
cli=argparse.ArgumentParser()
cli.add_argument("jar",type=pathlib.Path);cli.add_argument("out",type=pathlib.Path)
args=cli.parse_args();args.out.mkdir(parents=True,exist_ok=False)
with (args.out/"summary.csv").open("w",newline="") as out:
    writer=csv.writer(out);writer.writerow(["strategy","seed","elapsed_s","exit","trials","actions","found"])
    for seed in range(10):
        for strategy in ("random","guided"):
            case=args.out/(strategy+"-"+str(seed));tic=time.monotonic()
            r=subprocess.run(["java","-XX:ActiveProcessorCount=2","-jar",str(args.jar),"explore","--out",str(case),"--seed",str(seed),"--strategy",strategy,"--max","6","--budget","60s"],capture_output=True,text=True)
            case.mkdir(exist_ok=True)
            (case/"console.log").write_text(r.stdout+r.stderr)
            found=(case/"finding/recipe.json").is_file()
            size=len(json.loads((case/"finding/recipe.json").read_text())["steps"]) if found else 0
            writer.writerow([strategy,seed,round(time.monotonic()-tic,3),r.returncode,len(list(case.glob("trial-*"))),size,found]);out.flush()
