#!/usr/bin/env python3
"""校验仓库是否符合 GitHub 官方标准布局，能在 push 前发现「上传后缺文件 / 格式不对」的问题。

对照 GitHub Docs 的 community standards 与仓库配置文件约定：
  README / LICENSE / CONTRIBUTING / CODE_OF_CONDUCT / SECURITY / CHANGELOG
  .gitignore / .gitattributes
  .github/ISSUE_TEMPLATE/*、PULL_REQUEST_TEMPLATE.md、dependabot.yml、workflows/*
以及本工程特有的：更新清单、清理规则、构建配置，且仓库内不得含上传脚本/批处理文件。
"""
import pathlib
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
        errors.append("缺少 GitHub 标准/工程必需文件：" + f)

# 绝不能被提交的东西
FORBIDDEN_SUFFIX = (".apk", ".aab", ".jks", ".keystore", ".bat")
for p in ROOT.rglob("*"):
    if not p.is_file() or ".git" in p.parts:
        continue
    n = p.name.lower()
    rel = str(p.relative_to(ROOT))
    if n.endswith(FORBIDDEN_SUFFIX):
        errors.append("不应出现在仓库中：" + rel)
    if n in ("local.properties", "gradle-wrapper.jar"):
        warnings.append("构建产物/本机配置（应被 .gitignore 排除）：" + str(p.relative_to(ROOT)))

# 内容规范
readme = (ROOT / "README.md").read_text(encoding="utf-8")
for token in ["## License", "MIT", "git clone", "assembleDebug"]:
    if token not in readme:
        errors.append("README.md 缺少标准章节/内容：" + token)

lic = (ROOT / "LICENSE").read_text(encoding="utf-8")
if "MIT License" not in lic or "Copyright (c) 2026 Linyutian742" not in lic:
    errors.append("LICENSE 不是远端 yueshen-app 的 MIT 全文（含 2026 Linyutian742 版权行）")
if len(lic) < 900:
    errors.append("LICENSE 内容过短，疑似截断（MIT 全文约 1KB）")

gi = (ROOT / ".gitignore").read_text(encoding="utf-8")
for token in ["*.apk", "*.jks", "local.properties", "*.bat", "build/"]:
    if token not in gi:
        errors.append(".gitignore 缺少：" + token)

ga = (ROOT / ".gitattributes").read_text(encoding="utf-8")
for token in ["* text=auto eol=lf", "*.png binary", "*.jar binary"]:
    if token not in ga:
        errors.append(".gitattributes 缺少：" + token)

# Issue Forms 必须是合法 YAML 且含 GitHub 必需字段
try:
    import yaml
except ImportError:
    yaml = None
    warnings.append("未安装 PyYAML，跳过 Issue Form YAML 解析（CI 环境已具备）")
if yaml:
    for f in ["bug_report.yml", "feature_request.yml"]:
        d = yaml.safe_load((ROOT / ".github/ISSUE_TEMPLATE" / f).read_text(encoding="utf-8"))
        if not isinstance(d, dict) or not d.get("name") or not d.get("description") or not d.get("body"):
            errors.append("Issue Form 缺少 GitHub 必需字段：" + f)
    cfg = yaml.safe_load((ROOT / ".github/ISSUE_TEMPLATE/config.yml").read_text(encoding="utf-8"))
    if not isinstance(cfg, dict) or "blank_issues_enabled" not in cfg:
        errors.append("ISSUE_TEMPLATE/config.yml 缺少 blank_issues_enabled")
    dep = yaml.safe_load((ROOT / ".github/dependabot.yml").read_text(encoding="utf-8"))
    if dep.get("version") != 2 or not dep.get("updates"):
        errors.append("dependabot.yml 需 version: 2 且含 updates")
    # PyYAML 遵循 YAML 1.1，会把裸键 on 解析成布尔 True；GitHub Actions 用 YAML 1.2 视其为字符串。
    # 这是校验器的解析差异，不是 workflow 有问题，两种键名都接受。
    wf = yaml.safe_load((ROOT / ".github/workflows/android.yml").read_text(encoding="utf-8"))
    has_on = "on" in wf or True in wf
    if not has_on or "jobs" not in wf:
        errors.append("android.yml 缺少 on / jobs")
    if not wf.get("permissions"):
        errors.append("workflow 缺少顶层 permissions（GitHub 官方最小权限建议）")
    for name, job in wf["jobs"].items():
        if "runs-on" not in job or "steps" not in job:
            errors.append(f"job {name} 缺少 runs-on / steps")
        if "timeout-minutes" not in job:
            warnings.append(f"job {name} 未设 timeout-minutes")

# 换行符：文本文件不应含 CRLF（.gitattributes 已在仓库侧归一）
for p in ROOT.rglob("*"):
    if p.is_file() and p.suffix in (".md", ".java", ".gradle", ".xml", ".json", ".js", ".css", ".html", ".yml", ".py"):
        b = p.read_bytes()
        if b"\r\n" in b:
            errors.append("文本文件含 CRLF（应由 .gitattributes 归一）：" + str(p.relative_to(ROOT)))

print("仓库文件数：", len([p for p in ROOT.rglob("*") if p.is_file()]))
if warnings:
    print("⚠️ 提示：")
    for w in warnings:
        print("  -", w)
if errors:
    print("❌ 仓库标准校验未通过：")
    for e in errors:
        print("  -", e)
    sys.exit(1)
print("✅ 仓库标准校验通过：GitHub 官方社区文件、Issue Forms、Dependabot、workflow、.gitattributes、协议与忽略规则齐备")
