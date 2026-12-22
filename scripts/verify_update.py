#!/usr/bin/env python3
"""校验 app/build.gradle 的更新配置与 update/update.json 是否一致。
本地与 CI 都可运行： python3 scripts/verify_update.py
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
        errors.append(f"build.gradle 缺少 buildConfigField {k}")

def vt(v):
    return tuple(int(x) if x.isdigit() else 0 for x in str(v).lstrip("v").split("."))

app_v, srv_v = vt(cfg["UPDATE_VERSION"]), vt(manifest.get("version"))
app_c, srv_c = cfg["UPDATE_VERSION_CODE"] or 0, manifest.get("versionCode") or 0
if srv_v < app_v or srv_c < app_c:
    errors.append(f"服务端版本倒退：构建 v{cfg['UPDATE_VERSION']}({app_c}) > 清单 v{manifest.get('version')}({srv_c})")
state = "一致（同版本发布）"
if srv_v > app_v or srv_c > app_c:
    state = f"服务端较新：构建产物 v{cfg['UPDATE_VERSION']} 可作为旧版测试包，App 会提示更新"

owner, repo = cfg["UPDATE_OWNER"], cfg["UPDATE_REPO"]
apk = manifest.get("apk", "")
if owner and repo and f"github.com/{owner}/{repo}/releases/download/" not in apk:
    errors.append(f"apk 地址未指向 {owner}/{repo} 的 Releases：{apk}")
if f"/releases/download/v{manifest.get('version')}/" not in apk:
    errors.append(f"apk 的 release tag 应为 v{manifest.get('version')}：{apk}")
if not apk.startswith("https://"):
    errors.append("apk 必须是 https 链接")
if cfg["UPDATE_BRANCH"] not in ("main", "master"):
    errors.append(f"UPDATE_BRANCH 必须是实际默认分支（main/master）：{cfg['UPDATE_BRANCH']}")

for m in manifest.get("mirrors", []):
    if not m.startswith("https://"):
        errors.append(f"镜像必须是 https：{m}")

# 可下载的清理规则：与 CleanRules.valid 的安全口径保持一致
rules_file = ROOT / "update/clean-rules.json"
if not rules_file.exists():
    errors.append("缺少 update/clean-rules.json（清理规则下载源）")
else:
    try:
        cr = json.loads(rules_file.read_text(encoding="utf-8"))
        rs = cr.get("rules", [])
        if not rs:
            errors.append("clean-rules.json 的 rules 为空")
        forbidden = ("/system", "/vendor", "/product", "/boot", "/data/data", "/data/app",
                     "/sdcard/DCIM", "/sdcard/Pictures", "/sdcard/Movies", "/sdcard/Music",
                     "/sdcard/Download")
        for r in rs:
            dirs, suffix = r.get("dirs", []), r.get("suffix", [])
            if not dirs or not suffix:
                errors.append(f"规则 {r.get('id')} 缺 dirs / suffix")
            for d in dirs:
                low = str(d).lower()
                if not (str(d).startswith("@") or low.startswith("/data/local/tmp")):
                    errors.append(f"规则 {r.get('id')} 的目录越界：{d}")
                for f in forbidden:
                    if low.startswith(f):
                        errors.append(f"规则 {r.get('id')} 指向禁用目录：{d}")
    except Exception as e:
        errors.append(f"clean-rules.json 解析失败：{e}")

# CI 与 Cloudflare 托管配置：缺任何一项都会让「先编译、再托管」断链
wf = ROOT / ".github/workflows/android.yml"
if not wf.exists():
    errors.append("缺少 .github/workflows/android.yml")
else:
    w = wf.read_text(encoding="utf-8")
    for token in ["setup-java@v4", "java-version: '17'", "gradle/actions/setup-gradle@v4",
                  "platforms;android-35", "build-tools;35.0.0", "gradle assembleDebug",
                  "upload-artifact@v4", "Verify APK artifact", "wrangler r2 object put",
                  "wrangler pages deploy", "deploy-cloudflare", "scripts/verify_repo.py",
                  "concurrency:", "timeout-minutes:", "permissions:"]:
        if token not in w:
            errors.append(f"CI 缺少关键步骤/配置：{token}")
for f in ["cloudflare/index.html", "cloudflare/simulator.html", "docs/CLOUDFLARE.md"]:
    if not (ROOT / f).exists():
        errors.append(f"缺少 Cloudflare 托管文件：{f}")
if "__VERSION__" not in (ROOT / "cloudflare/index.html").read_text(encoding="utf-8"):
    errors.append("cloudflare/index.html 缺少 __VERSION__ 占位符（CI 无法注入版本）")
# 应用侧 Cloudflare 源开关
bg = (ROOT / "app/build.gradle").read_text(encoding="utf-8")
if "UPDATE_CF_BASE" not in bg:
    errors.append("app/build.gradle 缺少 UPDATE_CF_BASE（App 无法优先走 Cloudflare 源）")

# GitHub 官方社区标准文件（远端 yueshen-app 的 Initial commit 是 MIT，协议必须一致）
for f in ["CONTRIBUTING.md", "CODE_OF_CONDUCT.md", "SECURITY.md", ".gitattributes",
          ".github/PULL_REQUEST_TEMPLATE.md", ".github/ISSUE_TEMPLATE/config.yml",
          ".github/ISSUE_TEMPLATE/bug_report.yml", ".github/ISSUE_TEMPLATE/feature_request.yml",
          ".github/dependabot.yml"]:
    if not (ROOT / f).exists():
        errors.append("缺少 GitHub 标准社区文件：" + f)
lic = (ROOT / "LICENSE").read_text(encoding="utf-8")
if "MIT License" not in lic or "Copyright (c) 2026 Linyutian742" not in lic:
    errors.append("LICENSE 不是 MIT（远端 yueshen-app 为 MIT，强推会静默改协议）")
readme = (ROOT / "README.md").read_text(encoding="utf-8")
if "SPDX-License-Identifier: MIT" not in readme:
    errors.append("README.md 的 License 章节未与 MIT 对齐")

# 仓库地址一致性：换仓库时最容易漏改的是散落在 README / Issue 模板 / 下载页 / 脚本里的域名。
# 全仓扫描所有出现的 Linyutian742/<repo>，必须收敛到同一个仓库名（本校验脚本自身除外）。
import re as _re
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
    for m in _re.finditer(r"Linyutian742/([A-Za-z0-9_.-]+)", txt):
        # clone 地址常见 .git 后缀，不算另一个仓库名
        _repo_names.add(m.group(1).removesuffix(".git"))
if _repo_names != {"yueshen-app"}:
    errors.append("仓库地址不统一，出现了 " + ", ".join(sorted(_repo_names))
                  + "；应全部为 Linyutian742/yueshen-app")
for f in ["README.md", "CONTRIBUTING.md", "SECURITY.md",
          ".github/ISSUE_TEMPLATE/config.yml", "cloudflare/index.html",
          "app/src/main/assets/logic.js", "update/update.json", "app/build.gradle"]:
    t = (ROOT / f).read_text(encoding="utf-8")
    if "yueshen-app" not in t:
        errors.append("该文件未指向目标仓库 yueshen-app：" + f)

if "YOUR_GITHUB_ID" in str(owner) or repo == "YueShenKernel":
    errors.append("UPDATE_OWNER / UPDATE_REPO 仍是占位值，请改成真实仓库")

if errors:
    print("❌ 更新配置校验失败：")
    for e in errors:
        print("   -", e)
    sys.exit(1)
print(f"✅ 更新配置校验通过：{owner}/{repo}｜构建 v{cfg['UPDATE_VERSION']} (code {app_c}) → "
      f"服务端 v{manifest.get('version')} (code {srv_c})｜{state}｜"
      f"{len(manifest.get('mirrors', []))} 个镜像")
