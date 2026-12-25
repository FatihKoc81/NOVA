#!/usr/bin/env python3
import hashlib, json, re, subprocess, sys
from pathlib import Path

apk, aapt, expected_package = Path(sys.argv[1]), sys.argv[2], sys.argv[3]
line = subprocess.check_output([aapt, "dump", "badging", str(apk)], text=True).splitlines()[0]
match = re.search(r"name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'", line)
assert match and match[1] == expected_package and int(match[2]) > 0, "Unexpected APK identity"
with apk.open("rb") as f:
    sha = hashlib.file_digest(f, "sha256").hexdigest()
apk.with_name("update.json").write_text(json.dumps({
    "packageName": match[1], "versionCode": int(match[2]), "versionName": match[3],
    "asset": apk.name, "sha256": sha, "bytes": apk.stat().st_size
}, indent=2) + "\n")
