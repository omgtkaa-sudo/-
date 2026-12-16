"""Verify the shipped dictionaries, their graph structure and labels, offline."""
from pathlib import Path
import hashlib, json, re, sys, zipfile
from array import array

root = Path(__file__).resolve().parents[1]
apk = Path(sys.argv[1])
dest = Path(sys.argv[2])
assets = root / 'app/src/main/assets'
def digest(data):
    return hashlib.sha256(data).hexdigest()

def validate_graph(data, lang):
    values = array("I", data)
    if sys.byteorder != "little":
        values.byteswap()
    assert values[0] == 0x31444B54
    counts = {}
    pos = 2
    while pos < len(values):
        header = values[pos]
        count = int((header >> 8) != 0)
        edges = header & 255
        last = 0
        for edge in values[pos+1:pos+1+edges]:
            label = edge & 255
            child = edge >> 8
            assert last < label <= (33 if lang=="ru" else 26)
            assert child < pos and child in counts
            count += counts[child]
            last = label
        counts[pos] = count
        pos += edges + 1
    assert pos == len(values) and values[1] == max(counts)
    return {"words":counts[values[1]],"states":len(counts),"bytes":len(data),"sha256":digest(data)}

report = {"apkSha256":digest(apk.read_bytes()),"bytes":apk.stat().st_size,"languages":{}}
with zipfile.ZipFile(apk) as archive:
    assert not archive.testzip()
    files = archive.namelist()
    assert len(set(files)) == len(files)
    assert not any(n.lower().endswith((".jks",".p12",".dpapi",".pem",".keystore",".ps1")) or
                   "/quality-" in n or "/reference/" in n or "/verification/" in n for n in files)
    def shipped(name):
        data = archive.read("assets/"+name)
        assert data == (assets/name).read_bytes(), name
        return data
    for lang in ("ru","en"):
        graph = {kind:validate_graph(shipped("t9/"+file+"-"+lang+".bin"),lang)
                 for kind,file in (("guards","valid"),("targets","targets"))}
        raw = shipped("t9/common-"+lang+".tsv").decode("utf8")
        rows = [line.split("\t") for line in raw.splitlines() if line and not line.startswith("#")]
        table = dict(rows)
        assert len(table) == len(rows)
        for word, result in rows:
            assert re.fullmatch(("[а-яё]" if lang=="ru" else "[a-z]")+r"{3,24}",word), word
            assert result and result.strip() == result and result not in table and word != result
        shipped("t9/extra-"+lang+".txt")
        graph["common"] = len(rows)
        report["languages"][lang] = graph
        for name in (lang+".txt","context-"+lang+".tsv","supplement-"+lang+".txt"):
            shipped(name)
    art = "fluent"
    expected = (root/"app/src/main/assets/privacy-ru.txt").read_bytes()
    assert archive.read("assets/privacy-ru.txt") == expected
    assert b"omg.tka@yandex.ru" in expected
    assert not any('apple' in n.lower() for n in files)
    assert not any(n.lower().endswith(('.test.apk','.apk','.aab','.zip','.tar','.bat','.keystore','.key','.dpapi')) for n in files)
    for n in files:
        if re.fullmatch(r'classes\d*\.dex',n):
            dex = archive.read(n)
            for marker in (b"apple-index.json", b"Apple Emoji", b"apple-emoji.txt", b"DeviceTestRunner", b"QaRunner"):
                assert marker not in dex, marker
    report.update({"storeEdition":True,"offlinePolicy":digest(expected),"privateAssetsAbsent":True})
    for file in ("emoji.json",art+"-index.json","fonts/NotoColorEmoji.ttf","licenses/t9.txt","licenses/"+art+"-emoji.txt","licenses/noto-emoji.txt","licenses/tatoeba.txt","licenses/unicode.txt","licenses/frequencywords.txt","licenses/androidx-autofill.txt"):
        shipped(file)
    report["integrityChecksPassed"] = True
dest.parent.mkdir(exist_ok=True,parents=True)
dest.write_text(json.dumps(report,indent=2,ensure_ascii=False)+"\n", encoding="utf8")
print(json.dumps(report,ensure_ascii=False))
