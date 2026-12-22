# 贡献指南

感谢你愿意改进悦神内核。本文件遵循 GitHub 官方的 [CONTRIBUTING.md 约定](https://docs.github.com/en/communities/setting-up-your-project-for-healthy-contributions/setting-guidelines-for-repository-contributors)，放在仓库根目录后，会在打开 Issue 或 Pull Request 时自动显示链接。

## 开始之前

- 本工程**零第三方依赖**：无 AndroidX、无 Kotlin、无网络 SDK。请不要为了便利引入依赖。
- 界面是 `app/src/main/assets/` 下的本地 HTML/CSS/JS，能力由 `KernelBridge` 通过 Android 原生 API 桥接。新增功能请同时补齐三处：`case` 分支、JS 调用、`logic.js` 的演示分支。
- 涉及 Root 的能力统一走 `SuShell`，不要各自 `Runtime.exec("su ...")`。
- 安全红线：快照只读，**绝不写回 boot / 基带 / 动态分区**。任何绕过这条的 PR 都会被拒绝。

## 开发环境

- JDK 17、Gradle 8.9、Android SDK Platform 35 + Build Tools 35.0.0
- Android Studio Ladybug 或更新版本；命令行可直接 `gradle assembleDebug`

```bash
git clone https://github.com/Linyutian742/yueshen-app.git
cd yueshen-app
python3 scripts/verify_update.py     # 更新配置一致性
python3 scripts/verify_repo.py       # 仓库标准布局
gradle assembleDebug --no-daemon
```

## 提交规范

使用 [Conventional Commits](https://www.conventionalcommits.org/)：

```
feat: 新增 xxx 能力
fix: 修复 xxx 读取失败
docs: 补充说明
ci: 调整 workflow
chore: 版本号 / 配置调整
```

提交前请确认：

- [ ] `python3 scripts/verify_update.py` 与 `python3 scripts/verify_repo.py` 均通过
- [ ] `gradle assembleDebug` 能产出 APK
- [ ] 新增的桥接方法在 `logic.js` 的演示分支里有对应项（保证浏览器预览可用）
- [ ] 没有把 `*.apk`、`*.jks`、`local.properties`、`*.bat` 提交进仓库
- [ ] 中文文案在真机 WebView 下无乱码（回传走 `asciiQuote`）

## Pull Request 流程

1. Fork 仓库，从 `main` 切出分支，例如 `fix/device-info-read`
2. 提交改动并推送到你的 Fork
3. 打开 PR 到 `Linyutian742/yueshen-app:main`，按 [PR 模板](.github/PULL_REQUEST_TEMPLATE.md)填写
4. CI（`.github/workflows/android.yml`）必须全绿；Cloudflare 托管 job 未配 secrets 会自动跳过，不影响合并
5. 由维护者 review 后合并

## 报告问题

- Bug 请走 [Bug 报告模板](.github/ISSUE_TEMPLATE/bug_report.yml)，务必附上**「我的 → 底层自检」**的结果，能省掉大量来回
- 功能建议走 [功能建议模板](.github/ISSUE_TEMPLATE/feature_request.yml)
- 安全漏洞**不要开公开 Issue**，按 [SECURITY.md](SECURITY.md) 私下报告

## 行为准则

参与本项目即表示同意遵守 [行为准则](CODE_OF_CONDUCT.md)。

## 许可

本项目采用 [MIT](LICENSE)。提交 PR 即表示你同意你的贡献以同一协议发布。
