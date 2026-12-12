"""Package Aether with its integrity manifest. Output is always outside the source tree."""
import hashlib,os,pathlib,sys,zipfile
root=pathlib.Path(__file__).resolve().parents[1]
out=pathlib.Path(sys.argv[1]).resolve()
if root in out.parents:raise ValueError("Output must live outside the project")
files=[]
for p in sorted(root.rglob('*')):
    rel=p.relative_to(root)
    if any(k in {'.git','target','__pycache__'} for k in rel.parts) or p.name=='SHA256SUMS' or p.is_symlink() or not p.is_file():continue
    files.append((p,rel.as_posix()))
sums=''.join(hashlib.sha256(p.read_bytes()).hexdigest()+'  '+name+'\n' for p,name in files)
with zipfile.ZipFile(out,'x',compression=zipfile.ZIP_DEFLATED,compresslevel=6) as z:
    for p,name in files:z.write(p,'Aether/'+name)
    z.writestr('Aether/SHA256SUMS',sums)
with zipfile.ZipFile(out) as z:
    assert z.testzip() is None
    for line in z.read('Aether/SHA256SUMS').decode().splitlines():
        want,name=line.split('  ',1)
        assert hashlib.sha256(z.read('Aether/'+name)).hexdigest()==want,name
print(out,out.stat().st_size,len(files))
