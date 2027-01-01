#!/usr/bin/env python3
"""Pre-build verification for the app repository.

Run locally or as the first CI step:

    python3 scripts/verify.py

Checks exactly what "push to GitHub -> APK in a few minutes" needs:
standard Gradle wrapper layout, required sources, an up-to-date prebuilt
WebView shell, update manifest / release asset naming consistency, and a
publish-capable workflow. Keep it dependency-free (stdlib only).
"""
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
OWNER, REPO = "Linyutian742", "yueshen-app"
errors = []


def fail(msg):
    errors.append(msg)


def need(rel):
    if not (ROOT / rel).is_file():
        fail("missing required file: " + rel)


# ---- 1. Standard Android / Gradle wrapper layout ----
for f in [
    "README.md", "LICENSE", ".gitignore", ".gitattributes",
    "settings.gradle", "build.gradle", "gradle.properties", "gradlew",
    "gradle/wrapper/gradle-wrapper.jar",
    "gradle/wrapper/gradle-wrapper.properties",
    "app/build.gradle", "app/src/main/AndroidManifest.xml",
    ".github/workflows/android.yml",
    "update/update.json", "update/clean-rules.json",
    "scripts/verify.py", "scripts/bump_version.py",
    "app/src/main/assets/shell.html",
]:
    need(f)

wrapper = ROOT / "gradle/wrapper/gradle-wrapper.properties"
if wrapper.is_file():
    props = wrapper.read_text(encoding="utf-8")
    if "gradle-8.9-bin.zip" not in props:
        fail("wrapper must pin the same Gradle version CI caches (8.9)")
gradlew = ROOT / "gradlew"
if gradlew.is_file() and not (gradlew.stat().st_mode & 0o111):
    fail("gradlew must be executable (chmod +x gradlew)")
jar = ROOT / "gradle/wrapper/gradle-wrapper.jar"
if jar.is_file():
    if jar.read_bytes()[:2] != b"PK":
        fail("gradle-wrapper.jar is not a valid jar/zip")
    if jar.stat().st_size < 30000:
        fail("gradle-wrapper.jar looks truncated")

# ---- 1b. Java sources are grouped by responsibility (no flat 28-file dump) ----
JAVA = ROOT / "app/src/main/java/cn/yueshen/kernel"
EXPECTED_LAYOUT = {
    "": 10,  # Android components + ScanEngine facade (Manifest refers to these)
    "core": 5, "probe": 6, "guard": 5, "update": 2,
}
for sub, minimum in EXPECTED_LAYOUT.items():
    d = JAVA / sub if sub else JAVA
    n = len(list(d.glob("*.java")))
    if n < minimum:
        fail(f"java layout broken: {sub or 'root package'} has {n} classes, expected >= {minimum}")
for pth in JAVA.rglob("*.java"):
    declared = "cn.yueshen.kernel" + ("." + pth.parent.name if pth.parent != JAVA else "")
    text = pth.read_text(encoding="utf-8")
    if f"package {declared};" not in text:
        fail("package declaration does not match folder: " + str(pth.relative_to(ROOT)))
    for l in text.splitlines():
        q = l[len("import "):-1] if l.startswith("import ") and l.endswith(";") else ""
        if q in ("cn.yueshen.kernel", "cn.yueshen.kernel.core", "cn.yueshen.kernel.probe",
                 "cn.yueshen.kernel.guard", "cn.yueshen.kernel.update"):
            fail("invalid package-level import in " + str(pth.relative_to(ROOT)) + ": " + q)

# ---- 2. Files that must never be committed ----
FORBIDDEN_SUFFIX = (".apk", ".aab", ".jks", ".keystore", ".bat", ".pyc", ".class")
for p in ROOT.rglob("*"):
    if not p.is_file() or ".git" in p.parts:
        continue
    if p.name.lower().endswith(FORBIDDEN_SUFFIX) or "__pycache__" in p.parts:
        fail("build artifact / junk committed: " + str(p.relative_to(ROOT)))
    if any(ord(c) > 127 for c in str(p.relative_to(ROOT))):
        fail("non-ASCII path breaks GitHub uploads: " + str(p.relative_to(ROOT)))

# ---- 3. Line endings (LF only, see .gitattributes) ----
TEXT_SUFFIX = (".md", ".java", ".gradle", ".xml", ".json", ".js", ".css",
               ".html", ".yml", ".yaml", ".py", ".properties", ".txt")
for p in ROOT.rglob("*"):
    if p.is_file() and (p.suffix in TEXT_SUFFIX or p.name == "gradlew"):
        if b"\r\n" in p.read_bytes():
            fail("CRLF line ending: " + str(p.relative_to(ROOT)))

# ---- 4. Prebuilt WebView shell must match its 5 sources ----
ASSETS = ROOT / "app/src/main/assets"


def inline_shell():
    html = (ASSETS / "index.html").read_text(encoding="utf-8")
    html = html.replace(
        '<link rel="stylesheet" href="style.css">',
        "<style>\n" + (ASSETS / "style.css").read_text(encoding="utf-8") + "\n</style>",
    )
    for name in ("icons.js", "app.js", "logic.js"):
        html = html.replace(
            '<script src="' + name + '"></script>',
            "<script>\n" + (ASSETS / name).read_text(encoding="utf-8") + "\n</script>",
        )
    return html


shell = ASSETS / "shell.html"
if shell.is_file() and shell.read_text(encoding="utf-8") != inline_shell():
    fail("shell.html is stale; regenerate it from index.html/style.css/icons.js/app.js/logic.js")
if shell.is_file():
    s = shell.read_text(encoding="utf-8")
    for name in ("style.css", "icons.js", "app.js", "logic.js"):
        if ('src="' + name + '"') in s or ('href="' + name + '"') in s:
            fail("shell.html still references an un-inlined asset: " + name)

# ---- 5. Update manifest <-> Release asset naming ----
up = ROOT / "update/update.json"
if up.is_file():
    try:
        u = json.loads(up.read_text(encoding="utf-8"))
        v = str(u.get("version", ""))
        if not re.fullmatch(r"\d+\.\d+\.\d+", v):
            fail("update.json version must be x.y.z")
        tag = "v" + v
        asset = "yueshen-kernel-" + tag + ".apk"
        expected = f"https://github.com/{OWNER}/{REPO}/releases/download/{tag}/{asset}"
        if u.get("apk") != expected:
            fail("update.json apk must be " + expected)
        if not isinstance(u.get("mirrors"), list) or not u["mirrors"]:
            fail("update.json mirrors must be a non-empty list")
    except Exception as e:
        fail("update.json invalid: " + str(e))

bg = ROOT / "app/build.gradle"
if bg.is_file():
    s = bg.read_text(encoding="utf-8")
    for key, val in [("UPDATE_OWNER", OWNER), ("UPDATE_REPO", REPO), ("UPDATE_BRANCH", "main")]:
        if f'"{val}"' not in s:
            fail(f"app/build.gradle {key} must be {val}")
    if not re.search(r"versionCode\s+\d+", s) or not re.search(r"versionName\s+'[^']+'", s):
        fail("app/build.gradle must declare versionCode / versionName")

# ---- 5b. Publishing is part of the package, never a manual step ----
# bump_version.py --check owns the detailed cross-file version consistency.
sys.dont_write_bytecode = True
sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import bump_version  # noqa: E402
if bump_version.check() != 0:
    fail("version consistency check failed (see above)")

# ---- 6. Workflow must build with ./gradlew and publish a Release ----
wf = ROOT / ".github/workflows/android.yml"
if wf.is_file():
    s = wf.read_text(encoding="utf-8")
    for token in ["actions/checkout@v4", "actions/setup-java@v4", "gradle/actions/setup-gradle@v4",
                  "./gradlew assembleDebug", "actions/upload-artifact@v4",
                  "actions/download-artifact@v4", "gh release create", "contents: write",
                  "refs/heads/main", "workflow_dispatch", "Preflight publish permission",
                  "scripts/bump_version.py --check", "gh release upload"]:
        if token not in s:
            fail("workflow missing standard step: " + token)
    if "yueshen-kernel-${TAG}.apk" not in s:
        fail("workflow release asset name must match update.json")
    if "needs: build" not in s or "publish:" not in s:
        fail("workflow must have a publish job that depends on the build")
    if "pull_request" in s.split("jobs:")[1]:
        fail("publish job must not be conditioned on pull_request")

# ---- Result ----
count = len([p for p in ROOT.rglob("*") if p.is_file()])
print(f"APP repo files: {count}")
if errors:
    print("APP repo verification FAILED:")
    for e in errors:
        print("  -", e)
    sys.exit(1)
print("APP_REPO_OK: standard wrapper layout, sources, shell, manifest and publish workflow")
