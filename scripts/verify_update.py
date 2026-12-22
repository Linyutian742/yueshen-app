#!/usr/bin/env python3
"""Verify that app/build.gradle update config, update/update.json and the
official Cloudflare Pages / GitHub Actions pipeline stay consistent.

    python3 scripts/verify_update.py
"""
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
gradle = (ROOT / "app/build.gradle").read_text(encoding="utf-8")
manifest = json.loads((ROOT / "update/update.json").read_text(encoding="utf-8"))


def field(name, cast=str):
    m = re.search(r"buildConfigField\s+'\w+',\s*'" + name + r"',\s*'([^']*)'", gradle)
    if not m:
        return None
    return cast(m.group(1).strip('"'))


cfg = {
    "UPDATE_OWNER": field("UPDATE_OWNER"),
    "UPDATE_REPO": field("UPDATE_REPO"),
    "UPDATE_BRANCH": field("UPDATE_BRANCH"),
    "UPDATE_VERSION": field("UPDATE_VERSION"),
    "UPDATE_VERSION_CODE": field("UPDATE_VERSION_CODE", int),
}

errors = []
for k, v in cfg.items():
    if v is None:
        errors.append(f"build.gradle is missing buildConfigField {k}")

def vt(v):
    return tuple(int(x) if x.isdigit() else 0 for x in str(v).lstrip("v").split("."))

app_v, srv_v = vt(cfg["UPDATE_VERSION"]), vt(manifest.get("version"))
app_c, srv_c = cfg["UPDATE_VERSION_CODE"] or 0, manifest.get("versionCode") or 0
if srv_v < app_v or srv_c < app_c:
    errors.append(f"Server version regression: build v{cfg['UPDATE_VERSION']}({app_c}) > manifest v{manifest.get('version')}({srv_c})")
state = "aligned (same version)"
if srv_v > app_v or srv_c > app_c:
    state = f"server newer: v{cfg['UPDATE_VERSION']} build works as the old test package, APP will prompt to update"

owner, repo = cfg["UPDATE_OWNER"], cfg["UPDATE_REPO"]
apk = manifest.get("apk", "")
if owner and repo and f"github.com/{owner}/{repo}/releases/download/" not in apk:
    errors.append(f"apk does not point at Releases of {owner}/{repo}: {apk}")
if f"/releases/download/v{manifest.get('version')}/" not in apk:
    errors.append(f"apk release tag should be v{manifest.get('version')}: {apk}")
if not apk.startswith("https://"):
    errors.append("apk must be an https URL")
if cfg["UPDATE_BRANCH"] not in ("main", "master"):
    errors.append(f"UPDATE_BRANCH must be the real default branch: {cfg['UPDATE_BRANCH']}")

for m in manifest.get("mirrors", []):
    if not m.startswith("https://"):
        errors.append(f"Mirror must be https: {m}")

# Downloadable clean rules: match the safety rules of CleanRules.valid
rules_file = ROOT / "update/clean-rules.json"
if not rules_file.exists():
    errors.append("Missing update/clean-rules.json (clean rule download source)")
else:
    try:
        cr = json.loads(rules_file.read_text(encoding="utf-8"))
        rs = cr.get("rules", [])
        if not rs:
            errors.append("clean-rules.json has no rules")
        forbidden = ("/system", "/vendor", "/product", "/boot", "/data/data", "/data/app",
                     "/sdcard/DCIM", "/sdcard/Pictures", "/sdcard/Movies", "/sdcard/Music",
                     "/sdcard/Download")
        for r in rs:
            dirs, suffix = r.get("dirs", []), r.get("suffix", [])
            if not dirs or not suffix:
                errors.append(f"Rule {r.get('id')} is missing dirs / suffix")
            for d in dirs:
                low = str(d).lower()
                if not (str(d).startswith("@") or low.startswith("/data/local/tmp")):
                    errors.append(f"Rule {r.get('id')} directory out of bounds: {d}")
                for f in forbidden:
                    if low.startswith(f):
                        errors.append(f"Rule {r.get('id')} points at a forbidden path: {d}")
    except Exception as e:
        errors.append(f"clean-rules.json parse failed: {e}")

# CI and official Cloudflare deployment config
wf = ROOT / ".github/workflows/android.yml"
if not wf.exists():
    errors.append("Missing .github/workflows/android.yml")
else:
    w = wf.read_text(encoding="utf-8")
    for token in ["setup-java@v4", "java-version: '17'", "gradle/actions/setup-gradle@v4",
                  "platforms;android-35", "build-tools;35.0.0", "gradle assembleDebug",
                  "upload-artifact@v4", "Verify APK artifact",
                  "publish-release", "gh release create", "gh release upload",
                  "Trigger mirror sync",
                  "contents: write", "scripts/verify_repo.py", "concurrency:", "timeout-minutes:", "permissions:"]:
        if token not in w:
            errors.append(f"CI is missing a key step / config: {token}")
# Release asset name must match the apk field, or the mirror pull returns 404.
tag = "v" + str(manifest.get("version", "")).lstrip("v")
expected_apk = f"yueshen-kernel-{tag}.apk"
if not apk.endswith("/" + expected_apk):
    errors.append(f"update.json apk filename should be {expected_apk}, got {apk.split('/')[-1]}")
_wf_text = wf.read_text(encoding="utf-8") if wf.exists() else ""
if "yueshen-kernel-${TAG}.apk" not in _wf_text:
    errors.append("workflow Release asset name is not aligned with update.json")

if "UPDATE_CF_BASE" not in gradle:
    errors.append("app/build.gradle is missing UPDATE_CF_BASE (APP preferred Cloudflare source)")

# GitHub community standard files (remote yueshen-app Initial commit is MIT).
for f in ["CONTRIBUTING.md", "CODE_OF_CONDUCT.md", "SECURITY.md", ".gitattributes",
          ".github/PULL_REQUEST_TEMPLATE.md", ".github/ISSUE_TEMPLATE/config.yml",
          ".github/ISSUE_TEMPLATE/bug_report.yml", ".github/ISSUE_TEMPLATE/feature_request.yml",
          ".github/dependabot.yml"]:
    if not (ROOT / f).exists():
        errors.append("Missing GitHub community file: " + f)
lic = (ROOT / "LICENSE").read_text(encoding="utf-8")
if "MIT License" not in lic or "Copyright (c) 2026 Linyutian742" not in lic:
    errors.append("LICENSE is not MIT (remote yueshen-app is MIT; a force push would silently change it)")
readme = (ROOT / "README.md").read_text(encoding="utf-8")
if "SPDX-License-Identifier: MIT" not in readme:
    errors.append("README.md License section is not aligned with MIT")

# Repo address consistency: scan every Linyutian742/<repo> in the tree.
_repo_names = set()
for p in ROOT.rglob("*"):
    if not p.is_file() or p.name in ("verify_update.py", "verify_repo.py"):
        continue
    if ".git" in p.parts:
        continue
    try:
        txt = p.read_bytes().decode("utf-8", errors="ignore")
    except Exception:
        continue
    for m in re.finditer(r"Linyutian742/([A-Za-z0-9_.-]+)", txt):
        _repo_names.add(m.group(1).removesuffix(".git"))
if _repo_names != {"yueshen-app"}:
    errors.append("Repo address is inconsistent, found " + ", ".join(sorted(_repo_names))
                  + "; all must be Linyutian742/yueshen-app")
for f in ["README.md", "CONTRIBUTING.md", "SECURITY.md",
          ".github/ISSUE_TEMPLATE/config.yml",
          "app/src/main/assets/logic.js", "update/update.json", "app/build.gradle"]:
    t = (ROOT / f).read_text(encoding="utf-8")
    if "yueshen-app" not in t:
        errors.append("File does not point at the target repo yueshen-app: " + f)

if "YOUR_GITHUB_ID" in str(owner) or repo == "YueShenKernel":
    errors.append("UPDATE_OWNER / UPDATE_REPO still hold placeholder values")

if errors:
    print("Update configuration check FAILED:")
    for e in errors:
        print("   -", e)
    sys.exit(1)
print(f"Update configuration check passed: {owner}/{repo} | build v{cfg['UPDATE_VERSION']} (code {app_c}) -> "
      f"server v{manifest.get('version')} (code {srv_c}) | {state} | "
      f"{len(manifest.get('mirrors', []))} mirrors")
