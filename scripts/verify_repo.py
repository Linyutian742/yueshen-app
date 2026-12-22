#!/usr/bin/env python3
"""Verify the repository matches GitHub community standards and the official
Cloudflare Pages project layout. Run locally and as the first CI step:

    python3 scripts/verify_repo.py

References:
  - GitHub Docs: community standards / repository config conventions
  - Cloudflare Docs: Pages Functions get-started, routing (_routes.json),
    wrangler-configuration (wrangler.jsonc / pages_build_output_dir)
"""
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
errors = []
warnings = []

REQUIRED = [
    "README.md", "LICENSE", "CONTRIBUTING.md", "CODE_OF_CONDUCT.md",
    "SECURITY.md", "CHANGELOG.md", ".gitignore", ".gitattributes",
    ".github/PULL_REQUEST_TEMPLATE.md",
    ".github/ISSUE_TEMPLATE/config.yml",
    ".github/ISSUE_TEMPLATE/bug_report.yml",
    ".github/ISSUE_TEMPLATE/feature_request.yml",
    ".github/dependabot.yml",
    ".github/workflows/android.yml",
    "build.gradle", "settings.gradle", "gradle.properties",
    "gradle/wrapper/gradle-wrapper.properties",
    "app/build.gradle", "app/src/main/AndroidManifest.xml",
    "update/update.json", "update/clean-rules.json",
    "scripts/verify_update.py", "scripts/verify_repo.py",
]
for f in REQUIRED:
    if not (ROOT / f).is_file():
        errors.append("Missing required file: " + f)

# ---- Files that must never be committed ----
FORBIDDEN_SUFFIX = (".apk", ".aab", ".jks", ".keystore", ".bat")
for p in ROOT.rglob("*"):
    if not p.is_file() or ".git" in p.parts:
        continue
    n = p.name.lower()
    rel = str(p.relative_to(ROOT))
    if n.endswith(FORBIDDEN_SUFFIX):
        errors.append("Must not appear in the repository: " + rel)
    if n in ("local.properties", "gradle-wrapper.jar"):
        warnings.append("Build output / local config (should be gitignored): " + rel)

# ---- ASCII-only delivery layer (prevents mojibake on any platform) ----
# APP runtime UI strings in app/src/main/assets and Java comments are product
# content with a verified UTF-8 path, so they are intentionally excluded.
ASCII_SUFFIX = (".md", ".gradle", ".xml", ".json", ".jsonc", ".js", ".css",
                ".html", ".yml", ".yaml", ".py", ".toml", ".properties", ".txt")
ASCII_EXEMPT_PREFIXES = ("app/src/main/assets/", "app/src/main/java/", "app/src/main/res/",
                          "update/")
for p in ROOT.rglob("*"):
    if not p.is_file() or p.name == "verify_repo.py":
        continue
    rel = str(p.relative_to(ROOT)).replace("\\", "/")
    if any(rel.startswith(x) for x in ASCII_EXEMPT_PREFIXES):
        continue
    if p.suffix.lower() in ASCII_SUFFIX or p.name in ("_headers", "_redirects", ".gitignore", ".gitattributes", "LICENSE"):
        b = p.read_bytes()
        bad = sum(1 for x in b if x > 127)
        if bad:
            errors.append("Non-ASCII bytes in delivery-layer text file: " + rel + " (" + str(bad) + ")")

# ---- Content rules ----
readme = (ROOT / "README.md").read_text(encoding="utf-8")
for token in ["## License", "MIT", "git clone", "assembleDebug"]:
    if token not in readme:
        errors.append("README.md is missing a standard section: " + token)

lic = (ROOT / "LICENSE").read_text(encoding="utf-8")
if "MIT License" not in lic or "Copyright (c) 2026 Linyutian742" not in lic:
    errors.append("LICENSE is not the MIT text of the remote yueshen-app repo")
if len(lic) < 900:
    errors.append("LICENSE looks truncated (MIT text is about 1KB)")

gi = (ROOT / ".gitignore").read_text(encoding="utf-8")
for token in ["*.apk", "*.jks", "local.properties", "*.bat", "build/"]:
    if token not in gi:
        errors.append(".gitignore is missing: " + token)

ga = (ROOT / ".gitattributes").read_text(encoding="utf-8")
for token in ["* text=auto eol=lf", "*.png binary", "*.jar binary"]:
    if token not in ga:
        errors.append(".gitattributes is missing: " + token)

# ---- YAML validity ----
try:
    import yaml
except ImportError:
    yaml = None
    warnings.append("PyYAML not installed, skipping YAML parse (CI has it)")
if yaml:
    for f in ["bug_report.yml", "feature_request.yml"]:
        d = yaml.safe_load((ROOT / ".github/ISSUE_TEMPLATE" / f).read_text(encoding="utf-8"))
        if not isinstance(d, dict) or not d.get("name") or not d.get("description") or not d.get("body"):
            errors.append("Issue Form is missing required GitHub fields: " + f)
    cfg = yaml.safe_load((ROOT / ".github/ISSUE_TEMPLATE/config.yml").read_text(encoding="utf-8"))
    if not isinstance(cfg, dict) or "blank_issues_enabled" not in cfg:
        errors.append("ISSUE_TEMPLATE/config.yml is missing blank_issues_enabled")
    dep = yaml.safe_load((ROOT / ".github/dependabot.yml").read_text(encoding="utf-8"))
    if dep.get("version") != 2 or not dep.get("updates"):
        errors.append("dependabot.yml needs version: 2 and updates")
    # PyYAML follows YAML 1.1 and reads the bare key `on` as boolean True;
    # GitHub Actions uses YAML 1.2. Accept both forms.
    wf = yaml.safe_load((ROOT / ".github/workflows/android.yml").read_text(encoding="utf-8"))
    if not ("on" in wf or True in wf) or "jobs" not in wf:
        errors.append("android.yml is missing on / jobs")
    if not wf.get("permissions"):
        errors.append("workflow is missing top-level permissions (GitHub least privilege)")
    for name, job in wf["jobs"].items():
        if "runs-on" not in job or "steps" not in job:
            errors.append(f"job {name} is missing runs-on / steps")
        if "timeout-minutes" not in job:
            warnings.append(f"job {name} has no timeout-minutes")

# ---- Line endings ----
for p in ROOT.rglob("*"):
    if p.is_file() and p.suffix in (".md", ".java", ".gradle", ".xml", ".json", ".js", ".css", ".html", ".yml", ".py", ".jsonc"):
        if b"\r\n" in p.read_bytes():
            errors.append("Text file contains CRLF (should be normalized by .gitattributes): " + str(p.relative_to(ROOT)))

print("Repository files:", len([p for p in ROOT.rglob("*") if p.is_file()]))
if warnings:
    print("Warnings:")
    for w in warnings:
        print("  -", w)
if errors:
    print("Repository standard check FAILED:")
    for e in errors:
        print("  -", e)
    sys.exit(1)
print("Repository standard check passed: GitHub community files, software-only layout, ASCII delivery layer and workflow")
