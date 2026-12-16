from pathlib import Path
import hashlib,json,sys,zipfile
root=Path(__file__).resolve().parents[1]
apk=Path(sys.argv[1])
manifest=json.loads((root/'reference/fluent/manifest.json').read_text())
with zipfile.ZipFile(apk) as archive:
    index=json.loads(archive.read('assets/fluent-index.json'))
    assert set(index)==set(manifest['sha256']), 'Asset index mismatch'
    assert len(index) == len(set(index)) == manifest['count']
    assert {n for n in archive.namelist() if n.startswith('assets/fluent/')} == {f'assets/fluent/{code}.webp' for code in index}
    for code,digest in manifest['sha256'].items():
        data=archive.read(f'assets/fluent/{code}.webp')
        assert data[:4]==b'RIFF' and data[8:12]==b'WEBP',code
        assert hashlib.sha256(data).hexdigest()==digest,code
    assert b'MIT License' in archive.read('assets/licenses/fluent-emoji.txt')
    assert 'assets/fonts/NotoColorEmoji.ttf' in archive.namelist()
report={'apkSha256':hashlib.sha256(apk.read_bytes()).hexdigest(),'fluentImagesVerified':len(index),'allImageHashesMatch':True,'fallbackFontPresent':True,'licensePresent':True,'sourceCommit':manifest['commit']}
out=Path(sys.argv[2]) if len(sys.argv)>2 else root/'outputs/validation/fluent.json';out.parent.mkdir(parents=True,exist_ok=True);out.write_text(json.dumps(report,indent=2),encoding='utf-8')
print(json.dumps(report))
