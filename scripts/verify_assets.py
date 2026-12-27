#!/usr/bin/env python3
"""Check that the Android package retains the exact uploaded V18 assets."""
import argparse
import hashlib
import json
import re
import struct
import zipfile
from pathlib import Path

root = Path(__file__).resolve().parents[1]
assets = root / "app/src/main/assets"
expected = json.loads((root / "v18-integrity.json").read_text(encoding="utf-8"))
parser = argparse.ArgumentParser()
parser.add_argument("--apk", type=Path)
args = parser.parse_args()
sha = lambda v: hashlib.sha256(v).hexdigest()
model = (assets / "character.glb").read_bytes()
assert sha(model) == expected["model_sha256"], "V18 model modified"
magic, version, total, length, typ = struct.unpack_from("<4sIIII", model)
assert magic == b"glTF" and version == 2 and total == len(model) and typ == 0x4E4F534A
doc = json.loads(model[20:20 + length])
assert len(doc["animations"]) == expected["animations"] == 16
assert len(doc["skins"][0]["joints"]) == expected["bones"] == 50
assert doc["meshes"][0]["extras"]["targetNames"] == expected["morphs"]
html = (assets / "index.html").read_text(encoding="utf-8")
def payload(id):
    return re.search(r'<script id="' + id + r'"[^>]*>(.*?)</script>', html, re.S).group(1)
phrases, voices = payload("phrases"), payload("voiceBank")
assert sha(phrases.encode()) == expected["phrases_sha256"]
assert sha(voices.encode()) == expected["voice_bank_sha256"]
assert len(json.loads(phrases)) == expected["phrases"] == 300
assert len(json.loads(voices)) == expected["voice_recordings"] == 31
assert 'src="engine.js"' in html and 'src="android-bridge.js"' in html
assert 'id="model"' not in html
assert all(p.stat().st_size < 25_000_000 for p in assets.iterdir()), "GitHub web upload: file too large"
if args.apk:
    with zipfile.ZipFile(args.apk) as z:
        assert z.testzip() is None
        assert "AndroidManifest.xml" in z.namelist() and "classes.dex" in z.namelist()
        for f in assets.iterdir():
            assert sha(z.read("assets/" + f.name)) == sha(f.read_bytes()), "APK asset differs: " + f.name
    print("APK: ZIP, DEX and all local assets verified")
print("V18 OK: exact GLB, 50 bones, 16 animations, 300 phrases, 31 voice recordings")
