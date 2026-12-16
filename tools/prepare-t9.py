"""Build the offline keyboard dictionaries from pinned, integrity-checked inputs.

Run from this project after populating outputs/KeyboardAndroid-0.16-rustore/reference,
or pass --download to retrieve the dictionaries. Never reads a user's input.
"""
from pathlib import Path
import argparse, hashlib, json, re, struct, urllib.request
from array import array
import sys

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / 'outputs/KeyboardAndroid-0.16-rustore'
REF = OUT / 'reference'
ASSETS = ROOT / 'app/src/main/assets'
T9 = ASSETS / 't9'
MANIFEST = json.loads((ROOT/'tools/t9-inputs.json').read_text('utf8'))
URL = MANIFEST['dictionaries']
SOURCE = {**{k:URL['ru']+k for k in ('russian.txt','russian_surnames.txt','LICENSE')},
          **{k:URL['en']+k for k in ('words_alpha.txt','LICENSE.md','word_list_moby_credits.txt')},
          **{k+'_full.txt':URL['frequency']+k+'/'+k+'_full.txt' for k in ('ru','en')}}
assert array('I').itemsize == 4

def digest(file):
    return hashlib.sha256(file.read_bytes()).hexdigest()

def validate_inputs(download, tests):
    REF.mkdir(parents=True,exist_ok=True)
    if tests:
        for i,key in enumerate(('dev','test')):
            SOURCE['ru-'+key+'.json']=MANIFEST['evaluation']['ru']+('train','test')[i]+'.json'
            SOURCE['en-'+key+'.txt']=MANIFEST['evaluation']['en']+'spell-testset'+str(i+1)+'.txt'
    for name,url in SOURCE.items():
        local=REF/name
        if not local.exists() and download:
            data=urllib.request.urlopen(url,timeout=90).read()
            if hashlib.sha256(data).hexdigest()!=MANIFEST['sha256'][name]:
                raise ValueError(f'Unexpected download digest: {name}')
            local.write_bytes(data)
        if digest(local)!=MANIFEST['sha256'][name]:
            raise ValueError(f'Unexpected input digest: {name}')

def write_automaton(data,lang,path):
    # Minimize sorted suffixes bottom-up. A state is its terminal weight and
    # sorted outgoing character/offset pairs. Offsets refer to 32-bit words.
    # This representation needs no per-word objects in the IME.
    states={}
    buf=array('I',[0x31444B54,0])
    pending=[[] for _ in range(26)]
    values=[0]*26
    previous=''
    def freeze(depth):
        children=pending[depth]
        key=(values[depth],*children)
        offset=states.get(key)
        if offset is None:
            offset=len(buf)
            assert offset<1<<24 and len(children)<256
            states[key]=offset
            buf.append(min(0xffffff,values[depth])<<8 | len(children))
            buf.extend(children)
        pending[depth]=[]
        values[depth]=0
        if depth:
            letter=previous[depth-1]
            code=33 if letter=='ё' else ord(letter)-ord('а' if lang=='ru' else 'a')+1
            assert 0<code<=33
            pending[depth-1].append((offset<<8)|code)
        return offset

    for word in sorted(data):
        cut=0
        while cut<min(len(word),len(previous)) and previous[cut]==word[cut]:
            cut+=1
        for depth in range(len(previous),cut,-1):
            freeze(depth)
        values[len(word)]=data[word]
        previous=word
    for depth in range(len(previous),0,-1):
        freeze(depth)
    buf[1]=freeze(0)
    if sys.byteorder!='little':buf.byteswap()
    with path.open('wb') as out:buf.tofile(out)
    info={'words':len(data),'states':len(states),'bytes':path.stat().st_size,'sha256':digest(path)}
    print(path.name,info,flush=True)
    return info

def read_local(file):
    return [s.strip() for s in file.read_text('utf8').splitlines() if s.strip() and not s.startswith('#')]

def generate(lang):
    alphabet=re.compile(('^[а-яё]' if lang=='ru' else '^[a-z]')+r'{3,24}$')
    def word_list(name):
        with (REF/name).open(encoding='cp1251' if lang=='ru' else 'utf8') as src:
            for line in src:
                word=line.strip().lower()
                if alphabet.fullmatch(word):
                    yield word
    forms=dict.fromkeys(word_list('russian.txt' if lang=='ru' else 'words_alpha.txt'),1)
    if lang=='ru':
        # The surname file is only for avoiding replacements. Never suggest from it.
        for w in word_list('russian_surnames.txt'):
            forms[w]=forms.get(w,0)|2
    extra=set(read_local(T9/f'extra-{lang}.txt'))|set(read_local(ASSETS/f'supplement-{lang}.txt'))
    common=read_local(T9/f'common-{lang}.tsv')
    exceptions=dict(s.split('\t') for s in common)
    assert len(exceptions)==len(common)
    assert all(alphabet.fullmatch(k) and v!=k and v not in exceptions for k,v in exceptions.items())
    trusted={}
    with (REF/f'{lang}_full.txt').open(encoding='utf8') as src:
        for row in src:
            try:word,freq=row.strip().rsplit(' ',1);freq=int(freq)
            except ValueError:continue
            if freq<12 or not alphabet.fullmatch(word) or word in exceptions:continue
            if forms.get(word,0)&1 or word in extra:
                trusted[word]=max(trusted.get(word,0),freq)
    for word in extra:
        if alphabet.fullmatch(word):
            assert word not in exceptions
            forms[word]=forms.get(word,0)|1
            # Weight for phone vocabulary, not a measured frequency.
            trusted[word]=max(trusted.get(word,0),1000)
    result={'guards':write_automaton(forms,lang,T9/f'valid-{lang}.bin'),
            'targets':write_automaton(trusted,lang,T9/f'targets-{lang}.bin'),
            'common':len(exceptions)}
    return result

if __name__=='__main__':
    parser=argparse.ArgumentParser()
    parser.add_argument('--download',action='store_true')
    parser.add_argument('--evaluation',action='store_true')
    args=parser.parse_args()
    validate_inputs(args.download,args.evaluation)
    T9.mkdir(exist_ok=True,parents=True)
    results={lang:generate(lang) for lang in ('ru','en')}
    (ASSETS/'licenses'/'t9.txt').write_text(
        "Keyboard dictionaries · filtered and indexed locally\n\n"+
        "Russian word forms and surnames · danakt/russian-words\n"+URL['ru']+"\n"+
        (REF/'LICENSE').read_text('utf8')+"\n\nEnglish word forms · dwyl/english-words\n"+
        URL['en']+"\nMoby word lists by Grady Ward · https://www.gutenberg.org/ebooks/3201\n"+
        (REF/'LICENSE.md').read_text('utf8')+
        "\n\nWeighted target lists (targets-ru.bin, targets-en.bin) use filtered frequency data from FrequencyWords / Hermit Dave / OpenSubtitles 2018.\n"+
        URL['frequency']+"\nAdapted lists distributed under CC BY-SA 4.0, https://creativecommons.org/licenses/by-sa/4.0/\n"+
        "Weights for authored additional vocabulary were adjusted. Upper counts are capped at 16777215.\n",
        encoding='utf8')
    (OUT/'vocabulary.json').write_text(json.dumps(results,indent=2),encoding='utf8')
