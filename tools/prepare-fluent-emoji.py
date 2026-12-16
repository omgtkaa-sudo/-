"""Reproducible, offline-at-runtime Fluent 3D assets from Microsoft's MIT repository."""
from pathlib import Path
import concurrent.futures as cf
import hashlib, io, json, time, urllib.request, urllib.parse
from PIL import Image

ROOT=Path(__file__).resolve().parents[1]
CACHE=ROOT/'reference'/'fluent'
TREE=json.loads((CACHE/'tree.json').read_text(encoding='utf-8-sig'))
COMMIT=TREE['sha']
BASE=f'https://raw.githubusercontent.com/microsoft/fluentui-emoji/{COMMIT}/'
OUT=ROOT/'app/src/main/assets/fluent'
OUT.mkdir(parents=True,exist_ok=True)
META=CACHE/'metadata';META.mkdir(exist_ok=True)
TONES=['Default','Light','Medium-Light','Medium','Medium-Dark','Dark']
def fetch(path):
    for attempt in range(4):
        try:
            req=urllib.request.Request(BASE+urllib.parse.quote(path,safe='/'),headers={'User-Agent':'KeyboardAndroid-asset-preparation'})
            with urllib.request.urlopen(req,timeout=35) as response:return response.read()
        except Exception:
            if attempt==3:raise
            time.sleep(1+attempt)
def metadata(entry):
    path=entry['path'];name=hashlib.sha256(path.encode()).hexdigest()+'.json';saved=META/name
    if not saved.exists():saved.write_bytes(fetch(path))
    return path.removesuffix('/metadata.json'),json.loads(saved.read_bytes())
metadata_entries=[e for e in TREE['tree'] if e['path'].startswith('assets/') and e['path'].endswith('/metadata.json')]
lookup={}
with cf.ThreadPoolExecutor(max_workers=16) as pool:
    for i,(folder,data) in enumerate(pool.map(metadata,metadata_entries),1):
        lookup[folder]=data
        if i%200==0:print(f'Metadata {i}/{len(metadata_entries)}',flush=True)
def canonical(value):return '-'.join(p.lower().removeprefix('u+') for p in value.replace('-',' ').split() if p.lower()!='fe0f')
jobs={}
for entry in TREE['tree']:
    path=entry['path']
    if '/3D/' not in path or not path.endswith('.png'):continue
    parent=path.split('/3D/')[0];tone=parent.rsplit('/',1)[-1]
    folder=parent.rsplit('/',1)[0] if tone in TONES else parent
    data=lookup.get(folder)
    if not data:continue
    if tone in TONES:
        sequences=data.get('unicodeSkintones',[])
        if len(sequences)!=6:raise ValueError(f'Unexpected skin-tone map: {folder}')
        code=canonical(sequences[TONES.index(tone)])
    else:code=canonical(data['unicode'])
    if code in jobs and jobs[code]!=path:raise ValueError(f'Duplicate {code}: {path}')
    jobs[code]=path
def image(job):
    code,path=job;target=OUT/(code+'.webp')
    if not target.exists():
        data=fetch(path)
        im=Image.open(io.BytesIO(data)).convert('RGBA');im.thumbnail((96,96),Image.Resampling.LANCZOS)
        im.save(target,'WEBP',quality=91,method=6)
    return code,hashlib.sha256(target.read_bytes()).hexdigest()
checks={}
with cf.ThreadPoolExecutor(max_workers=16) as pool:
    for i,(code,digest) in enumerate(pool.map(image,jobs.items()),1):
        checks[code]=digest
        if i%200==0:print(f'3D emoji {i}/{len(jobs)}',flush=True)
license_file=ROOT/'app/src/main/assets/licenses/fluent-emoji.txt'
license_file.write_bytes(fetch('LICENSE'))
manifest={'source':'https://github.com/microsoft/fluentui-emoji','commit':COMMIT,'license':'MIT','size':96,'count':len(checks),'sha256':checks}
(CACHE/'manifest.json').write_text(json.dumps(manifest,indent=2),encoding='utf-8')
(ROOT/'app/src/main/assets/fluent-index.json').write_text(json.dumps(sorted(checks)),encoding='utf-8')
print(json.dumps({'count':len(checks),'bytes':sum(p.stat().st_size for p in OUT.glob('*.webp')),'commit':COMMIT}),flush=True)
