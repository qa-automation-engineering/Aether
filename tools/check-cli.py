"""Exercise the shipped Java CLI using disposable, synthetic fixture data."""
from pathlib import Path
import hashlib,json,os,shutil,subprocess,sys,tempfile
root=Path(__file__).resolve().parents[1]
out=root/'acceptance'/'hardening'/'document-cli.json'
with tempfile.TemporaryDirectory() as work:
    base=Path(work);rows=[]
    jar=root/'distribution/aether-0.2.1.jar'
    template=root/'examples/document/reduced'
    def call(label,expected,*args,overrides=None):
        env=os.environ.copy()
        env.pop('AETHER_PG_URL',None)
        env.update(overrides or {})
        r=subprocess.run(['java','-jar',str(jar),*map(str,args)],env=env,capture_output=True,text=True,timeout=80)
        if 'AETHER_SECRET_SENTINEL_42' in r.stdout+r.stderr:raise AssertionError('Marker in diagnostics')
        rows.append(dict(name=label,expected=expected,actual=r.returncode,stdout=r.stdout,stderr=r.stderr))
        if expected!=r.returncode:raise AssertionError((label,r.returncode,r.stderr))
    call('healthy',0,'doctor')
    call('inaccessible-local-db',30,'doctor',overrides={'AETHER_PG_URL':'jdbc:postgresql://127.0.0.1:1/postgres','AETHER_PG_PASSWORD':'AETHER_SECRET_SENTINEL_42'})
    call('invalid-option',20,'replay','--oops','1')
    call('confirmed',10,'replay','--case',template,'--mode','baseline')
    call('satisfied',0,'replay','--case',template,'--mode','durable')
    for name in ['missing-restart','changed-digest','path-outside','unsupported-version']:
        case=base/name;shutil.copytree(template,case);m=json.loads((case/'manifest.json').read_text())
        if name=='missing-restart':
            recipe=json.loads((case/'recipe.json').read_text());recipe['steps']=['PUBLISH','READ'];(case/'recipe.json').write_text(json.dumps(recipe));m['files']['recipe.json']=hashlib.sha256((case/'recipe.json').read_bytes()).hexdigest()
        elif name=='changed-digest':m['files']['recipe.json']='0'*64
        elif name=='path-outside':m['files']['../outside']='0'*64
        else:m['schemaVersion']=2
        (case/'manifest.json').write_text(json.dumps(m))
        call(name,40 if name=='missing-restart' else 20,'replay','--case',case)
    out.write_text(json.dumps(rows,indent=2),encoding='utf-8')
    print('PASS',len(rows))
