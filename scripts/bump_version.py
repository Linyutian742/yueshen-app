#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Single source of truth for releases: update/update.json.

    python3 scripts/bump_version.py --check          # CI / pre-push: consistency only
    python3 scripts/bump_version.py 1.0.3           # prepare the next release locally

Bumping rewrites every version occurrence in the repo (gradle, native bridge,
browser demo data, README, changelog) and regenerates assets/shell.html.
The CI workflow reads the version from update/update.json to build the tag,
asset name and download URL -- so publishing never needs a manual tag, a PAT
or a web click.
"""
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
UP = ROOT / "update/update.json"
ASSETS = ROOT / "app/src/main/assets"
GRADLE = ROOT / "app/build.gradle"
BRIDGE = ROOT / "app/src/main/java/cn/yueshen/kernel/KernelBridge.java"
README = ROOT / "README.md"
CHANGELOG = ROOT / ".github/CHANGELOG.md"
OWNER, REPO = "Linyutian742", "yueshen-app"


def manifest():
    return json.loads(UP.read_text(encoding="utf-8"))


def ver():
    return str(manifest()["version"])


def code():
    return int(manifest()["versionCode"])


def tag():
    return "v" + ver()


def asset():
    return "yueshen-kernel-" + tag() + ".apk"


def url():
    return f"https://github.com/{OWNER}/{REPO}/releases/download/{tag()}/{asset()}"


def inline_shell():
    """Rebuild the pre-inlined WebView shell from its 5 sources."""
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


def check():
    """Everything that would make a published Release inconsistent."""
    errs = []
    u = manifest()
    v, c, t, a, link = ver(), code(), tag(), asset(), url()
    if not re.fullmatch(r"\d+\.\d+\.\d+", v):
        errs.append("version must be x.y.z")
    if u.get("apk") != link:
        errs.append("update.json apk must be " + link)
    g = GRADLE.read_text(encoding="utf-8")
    for key, pat, want in [
        ("versionCode", r"versionCode\s+(\d+)", str(c)),
        ("versionName", r"versionName\s+'([^']+)'", v),
        ("UPDATE_VERSION", r"UPDATE_VERSION',\s*'\"([^\"]+)\"'", v),
        ("UPDATE_VERSION_CODE", r"UPDATE_VERSION_CODE',\s*'(\d+)'", str(c)),
    ]:
        m = re.search(pat, g)
        if not m or m.group(1) != want:
            errs.append(f"app/build.gradle {key} must be {want}")
    if f'"version", "v{v}"' not in BRIDGE.read_text(encoding="utf-8"):
        errs.append("KernelBridge getMe version must be v" + v)
    shell = ASSETS / "shell.html"
    if shell.is_file() and shell.read_text(encoding="utf-8") != inline_shell():
        errs.append("shell.html stale (run bump_version.py again)")
    if link not in README.read_text(encoding="utf-8"):
        errs.append("README must expose the direct download link " + link)
    if f"## [{t}]" not in CHANGELOG.read_text(encoding="utf-8"):
        errs.append("CHANGELOG missing entry for " + t)
    if errs:
        print("VERSION_CHECK_FAILED:")
        for e in errs:
            print("  -", e)
        return 1
    print(f"VERSION_OK {t} / code {c} / {a} / all occurrences consistent")
    return 0


def bump(new):
    if not re.fullmatch(r"\d+\.\d+\.\d+", new):
        print("Usage: bump_version.py <x.y.z> | --check")
        return 2
    old_v, old_t, old_a, old_link, old_c = ver(), tag(), asset(), url(), code()
    u = manifest()
    u["version"] = new
    u["versionCode"] = code() + 1
    u["apk"] = f"https://github.com/{OWNER}/{REPO}/releases/download/v{new}/yueshen-kernel-v{new}.apk"
    u["publishedAt"] = __import__("datetime").date.today().isoformat()
    u["changelog"] = [f"发布 v{new}：自动编译、自动发布 Release、更新链路自洽"] + [
        x for x in u.get("changelog", []) if not x.startswith("发布 v")
    ][:3]
    UP.write_text(json.dumps(u, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    g = GRADLE.read_text(encoding="utf-8")
    g = re.sub(r"versionCode\s+\d+", f"versionCode {u['versionCode']}", g)
    g = re.sub(r"versionName\s+'[^']+'", f"versionName '{new}'", g)
    g = re.sub(r"UPDATE_VERSION',\s*'\"[^\"]+\"'", f"UPDATE_VERSION', '\"{new}\"'", g)
    g = re.sub(r"UPDATE_VERSION_CODE',\s*'\d+'", f"UPDATE_VERSION_CODE', '{u['versionCode']}'", g)
    GRADLE.write_text(g, encoding="utf-8")

    b = BRIDGE.read_text(encoding="utf-8")
    b = re.sub(r'o\.put\("version", "v[\d.]+"\)', f'o.put("version", "v{new}")', b)
    BRIDGE.write_text(b, encoding="utf-8")

    # Browser demo data (not the real device): "current" stays one release
    # behind so the update-available UI still makes sense; latest / apkUrl /
    # message point at the newly published Release.
    for name in ("logic.js",):
        p = ASSETS / name
        s = p.read_text(encoding="utf-8")
        s = s.replace(f"current:'{old_v}'", f"current:'{old_v}'")  # keep previous version as "current"
        s = re.sub(r"currentCode:\d+", f"currentCode:{old_c}", s)
        s = re.sub(r"repo:'yueshen-app',version:'[\d.]+'", f"repo:'yueshen-app',version:'{new}'", s)
        s = re.sub(r"r\.current\)\s*\|\|\s*'[\d.]+'", f"r.current) || '{new}'", s)
        s = s.replace(f"latest:'{old_v}'", f"latest:'{new}'")
        s = s.replace(f"version:'{old_v}'", f"version:'{new}'")
        s = s.replace(old_t, f"v{new}")
        s = s.replace("v1.0.0", f"v{new}")
        s = s.replace(old_a, f"yueshen-kernel-v{new}.apk")
        s = s.replace("publishedAt:'2026-12-13'", f"publishedAt:'{u['publishedAt']}'")
        p.write_text(s, encoding="utf-8")
    for name in ("app.js",):
        p = ASSETS / name
        s = p.read_text(encoding="utf-8").replace("v1.0.0", f"v{new}")
        p.write_text(s, encoding="utf-8")
    (ASSETS / "shell.html").write_text(inline_shell(), encoding="utf-8", newline="\n")

    r = README.read_text(encoding="utf-8").replace(old_t, f"v{new}").replace(old_a, f"yueshen-kernel-v{new}.apk")
    README.write_text(r, encoding="utf-8")
    ch = CHANGELOG.read_text(encoding="utf-8")
    if f"## [v{new}]" not in ch:
        head, rest = ch.split("\n", 1) if "\n" in ch else (ch, "")
        entry = f"\n## [v{new}] - {u['publishedAt']}\n### Changed\n- Automatic Release publishing on every push to `main`.\n- Single version source (`update/update.json`) synced across gradle, native bridge, UI and docs.\n"
        marker = "\n## ["
        i = rest.find(marker)
        ch = head + "\n" + (rest[:i] + entry + rest[i:] if i >= 0 else rest + entry)
    ch = ch.replace("CI publishes a Release automatically on a `v*` tag and notifies the Cloudflare mirror.",
                    "CI publishes a Release automatically on every push to `main` and notifies the Cloudflare mirror.")
    CHANGELOG.write_text(ch, encoding="utf-8")
    return check()


if __name__ == "__main__":
    args = sys.argv[1:]
    if not args or args[0] == "--check":
        raise SystemExit(check())
    raise SystemExit(bump(args[0]))
