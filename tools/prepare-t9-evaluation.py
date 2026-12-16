"""Create word-level evaluation data outside APK resources. No user's text is involved."""
import difflib, hashlib, json, re
from pathlib import Path
from random import Random

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / 'outputs/KeyboardAndroid-0.16-rustore'
REF = OUT / 'reference'
INPUTS = json.loads((ROOT/'tools/t9-inputs.json').read_text('utf8'))['sha256']
WORDS = re.compile(r"[а-яёА-ЯЁ]+(?:[-'][а-яёА-ЯЁ]+)*")
ALPHA = re.compile(r"^[а-яёa-z]{3,24}$", re.I)
def read(name):
    data = (REF/name).read_bytes()
    assert hashlib.sha256(data).hexdigest() == INPUTS[name]
    return data.decode('utf-8-sig').splitlines()

def russian(split):
    for line in read('ru-'+split+'.json'):
        pair = json.loads(line)
        s, t = pair['source'], pair['correction']
        a, b = list(WORDS.finditer(s)), list(WORDS.finditer(t))
        l, r = [[w[0].lower() for w in seq] for seq in (a,b)]
        for op,i,j,p,q in difflib.SequenceMatcher(None,l,r,autojunk=False).get_opcodes():
            if op == 'equal':
                rows = ((k, a[k][0]) for k in range(i,j))
            elif op == 'replace' and j-i==1 and q-p==1:
                rows = [(i,b[p][0])]
            elif op=='replace' and j-i==1 and q-p==2 and l[i]==r[p]+r[p+1]:
                rows = [(i,b[p][0]+' '+b[p+1][0])]
            else:
                continue
            for k, target in rows:
                raw = a[k][0]
                if not ALPHA.fullmatch(raw) or any(c in target for c in '\n\t\r'):continue
                prefix = s[max(0,a[k].start()-90):a[k].start()].replace('\t',' ').replace('\n','. ').replace('\r',' ')
                if a[k].end()<len(s) and (s[a[k].end()].isalnum() or s[a[k].end()] in '#_/@'):continue
                yield 'ru',raw,target,prefix

def english(split):
    for line in read('en-'+split+'.txt'):
        if not line.strip():continue
        target,items = line.split(':',1)
        for word in items.split():yield 'en',word,target,''

def simulated():
    rng=Random(17042026)
    for lang in ('ru','en'):
        layout=['йцукенгшщзх','фывапролджэ','ячсмитьбю'] if lang=='ru' else ['qwertyuiop','asdfghjkl','zxcvbnm']
        pool=[s.split()[0] for s in (ROOT/f'app/src/main/assets/{lang}.txt').read_text('utf8').splitlines()[:9000] if 5<=len(s.split()[0])<=14 and all(c in ''.join(layout) for c in s.split()[0])]
        rng.shuffle(pool)
        for i,word in enumerate(pool[:1600]):
            index=rng.randrange(0,len(word)-1)
            letter=word[index]
            row=next(row for row in layout if letter in row)
            pos=row.index(letter)
            choices=[j for j in (pos-1,pos+1) if 0<=j<len(row)]
            replacement=[word[index+1]+letter, '',letter*2,row[rng.choice(choices)]][i%4]
            raw=word[:index]+replacement+word[index+(2 if i%4==0 else 1):]
            if raw==word:continue
            yield lang,(raw.capitalize() if (i//4)%2 else raw),word,''

for split in ('dev','test','synthetic'):
    rows=list(simulated()) if split=='synthetic' else [*russian(split),*english(split)]
    (OUT/f'quality-{split}.tsv').write_text(''.join('\t'.join(row)+'\n' for row in rows),encoding='utf8')
    print(split,len(rows),'unchanged',sum(w.lower()==t.lower() for _,w,t,_ in rows))
