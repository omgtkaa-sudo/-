"""Verify the exact Git index used for a RuStore commit, including binary assets.

Run with Python 3.10+ and Git from the repository after staging the intended files.
No network access or signing credentials required.
"""
import hashlib
import io
import json
from pathlib import Path, PurePosixPath
import re
import subprocess
import sys
import zipfile

ROOT = Path(__file__).resolve().parents[1]
ASSETS = "app/src/main/assets/"
PACKAGE = "ru.omgtka.keyboard.rustore"
WRAPPER = "498495120a03b9a6ab5d155f5de3c8f0d986a449153702fb80fc80e134484f17"
# Pin both copies while main has a larger chat vocabulary than the 0.16 APK.
# The release is immutable. No other changes to packaged resources are allowed.
CHAT_DICTIONARY = ("0.16", "assets/supplement-ru.txt",
                   "b05e02c8d9573432085d228d3db510f7d9e2d48ebc44dd0fc2eeb8245112e2cd",
                   "47bbc49013fdf65080daed91d3d9876d611842995122c52bf8073e5641508c9b")
ALLOWED = re.compile(
    r"(?:\.gitattributes|\.gitignore|README\.md|NOTICE\.md|gradlew(?:\.bat)?|"
    r"gradle\.properties|settings\.gradle\.kts|(?:app/|deviceqa/)?build\.gradle\.kts|"
    r"gradle/wrapper/gradle-wrapper\.(?:jar|properties)|"
    r"app/src/(?:main|androidTest|test)/java/ru/omgtka/keyboard/[\w/]+\.kt|"
    r"app/src/main/(?:AndroidManifest\.xml|res/[\w/-]+\.xml)|"
    r"app/src/test/resources/holdout-(?:ru|en)\.json|"
    r"deviceqa/src/main/(?:AndroidManifest\.xml|java/ru/omgtka/keyboard/qa/[\w/]+\.kt)|"
    r"reference/fluent/(?:manifest|tree)\.json|"
    r"tools/(?:[\w-]+\.py|t9-inputs\.json)|"
    r"docs/(?:[\w/-]+\.md|privacy/index\.html|rustore/(?:icon-512|screenshots/[\w-]+)\.png)|"
    r"releases/\d+\.\d+(?:\.\d+)?/(?:SHA256SUMS|fluent\.json|t9\.json|README\.md|"
    r"Keyboard-omg_tka-\d+\.\d+(?:\.\d+)?-RuStore\.apk))"
)
ASSET = re.compile(
    r"(?:fluent/[0-9a-f-]+\.webp|(?:fluent-index|emoji)\.json|"
    r"context-(?:ru|en)\.tsv|(?:supplement-)?(?:ru|en)\.txt|"
    r"fonts/NotoColorEmoji\.ttf|licenses/(?:androidx-autofill|fluent-emoji|"
    r"frequencywords|noto-emoji|t9|tatoeba|unicode)\.txt|"
    r"t9/(?:common-(?:ru|en)\.tsv|extra-(?:ru|en)\.txt|"
    r"(?:targets|valid)-(?:ru|en)\.bin)|privacy-ru\.txt)"
)
DENY = re.compile(
    rb"-----BEGIN (?:[A-Z0-9 ]+ )?PRIVATE KEY-----|"
    rb"(?:gh[pousr]_|github_pat_)[a-zA-Z0-9_]{24,}|"
    rb"AKIA[A-Z0-9]{16}|AIza[0-9A-Za-z_-]{35}|"
    rb"(?:https?|ssh)://[^/\s:]+:[^/\s]+@|"
    rb"(?i:[A-Z]:[\\/]+Users[\\/]|[/](?:Users|home)[/][^/\s]+[/]|"
    rb"(?:storePassword|keyPassword|client_secret|api[_-]?key)\s*[:=]\s*['\"][^'\"]{4,}|"
    rb"password\.dpapi|keyboard-release\.p12|ssh-ed25519[ ]AAAA|"
    rb"console\.rustore\.ru/apps/[0-9]+|Instagram:\s*omg\.tka)"
)


def check(condition, message):
    if not condition:
        raise ValueError(message)


def digest(data):
    return hashlib.sha256(data).hexdigest()


def allowed(name):
    if ".." in PurePosixPath(name).parts or "apple" in name.lower():
        return False
    if name.startswith(ASSETS):
        return bool(ASSET.fullmatch(name[len(ASSETS):]))
    return bool(ALLOWED.fullmatch(name))


def index_files():
    raw = subprocess.check_output(["git", "ls-files", "-s", "-z"], cwd=ROOT)
    blobs = {}
    for entry in raw.rstrip(b"\0").split(b"\0"):
        check(entry, "The index is empty")
        meta, name = entry.split(b"\t", 1)
        mode, oid, stage = meta.decode().split()
        name = name.decode("utf8")
        check(stage == "0" and mode == ("100755" if name == "gradlew" else "100644"),
              "Unexpected mode, conflict or link: " + name)
        check(allowed(name), "Review excluded file: " + name)
        blobs[name] = oid
    # Reading staged objects avoids checking a different copy in the working tree.
    with subprocess.Popen(["git", "cat-file", "--batch"], cwd=ROOT,
                          stdin=subprocess.PIPE, stdout=subprocess.PIPE) as git:
        for name, oid in blobs.items():
            git.stdin.write((oid + "\n").encode())
            git.stdin.flush()
            received, typ, size = git.stdout.readline().split()
            check(received.decode() == oid and typ == b"blob", "Invalid object: " + name)
            data = git.stdout.read(int(size))
            check(len(data) == int(size) and git.stdout.read(1) == b"\n", "Truncated: " + name)
            if not name.endswith((".apk", ".webp", ".png", ".bin", ".jar", ".ttf")):
                check(not DENY.search(data), "Review sensitive content: " + name)
            yield name, data
        git.stdin.close()
        check(git.wait() == 0, "Cannot read all staged objects")


def verify_apk(data, files, version, current):
    folder = "releases/" + version + "/"
    filename = "Keyboard-omg_tka-" + version + "-RuStore.apk"
    sha = digest(data)
    check(files[folder + "SHA256SUMS"].decode().strip() == sha + "  " + filename, "APK checksum")
    for report in ("fluent.json", "t9.json"):
        check(json.loads(files[folder + report])["apkSha256"] == sha, "Incorrect report: " + report)
    with zipfile.ZipFile(io.BytesIO(data)) as apk:
        names = apk.namelist()
        check(len(names) == len(set(names)) and apk.testzip() is None, "Damaged APK")
        contained = set()
        for name in names:
            check("apple" not in name.lower() and ".." not in PurePosixPath(name).parts
                  and not name.startswith("/") and not re.search(
                      r"(?i)\.(apk|aab|p12|jks|keystore|pem|dpapi|key|zip|ps1|exe|env|bak|sqlite|db)$", name),
                  "Unexpected APK entry: " + name)
            if name.startswith("assets/"):
                key = ASSETS + name[7:]
                check(allowed(key), "Unexpected asset: " + name)
                contained.add(key)
                if current:
                    original = apk.read(name)
                    if (version, name) == CHAT_DICTIONARY[:2]:
                        check((digest(original), digest(files[key])) == CHAT_DICTIONARY[2:]
                              and files[key].startswith(original), "Unexpected chat dictionary")
                    else:
                        check(files[key] == original, "Changed release asset: " + name)
            if re.fullmatch(r"classes\d*\.dex", name):
                dex = apk.read(name)
                check(PACKAGE.encode() in dex or name != "classes.dex", "Wrong APK package")
                for marker in (b"apple-index.json", b"Apple Emoji", b"apple-emoji.txt",
                               b"DeviceTestRunner", b"QaRunner"):
                    check(marker not in dex, "Unexpected APK component")
                check(not DENY.search(dex), "Review executable metadata")
        if current:
            check(contained == {k for k in files if k.startswith(ASSETS)}, "Unmatched assets")
    print("APK", version, sha)


def main():
    files = dict(index_files())
    config = files["app/build.gradle.kts"].decode()
    check('applicationId = "' + PACKAGE + '"' in config and "signingConfigs" not in config,
          "Review store application ID or signing settings")
    ver = re.search(r'versionName\s*=\s*"([\d.]+)"', config).group(1)
    check(digest(files["gradle/wrapper/gradle-wrapper.jar"]) == WRAPPER, "Unexpected wrapper")
    manifest = json.loads(files["reference/fluent/manifest.json"])
    hashes = manifest["sha256"]
    check(len(hashes) == manifest["count"] and set(hashes) == set(json.loads(
          files[ASSETS + "fluent-index.json"])), "Fluent index mismatch")
    for name, value in hashes.items():
        check(digest(files[ASSETS + "fluent/" + name + ".webp"]) == value, "Bad image: " + name)
    releases = [n for n in files if n.endswith(".apk")]
    check(any(n.startswith("releases/" + ver + "/") for n in releases), "Missing current APK")
    for n in releases:
        version = n.split("/")[1]
        check(n.endswith("/Keyboard-omg_tka-" + version + "-RuStore.apk"), "Wrong filename")
        verify_apk(files[n], files, version, version == ver)
    print("OK:", len(files), "indexed files,", len(hashes), "Fluent images,", len(releases), "APK(s)")


if __name__ == "__main__":
    try:
        main()
    except (ValueError, KeyError, zipfile.BadZipFile, subprocess.CalledProcessError) as error:
        print("Check failed:", error, file=sys.stderr)
        sys.exit(1)
