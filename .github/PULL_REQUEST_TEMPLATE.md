## 改动说明

<!-- 简述改了什么、为什么改。遵循 Conventional Commits 风格 -->

关联 Issue：<!-- 如 Closes #12 -->

## 类型

- [ ] `feat` 新能力
- [ ] `fix` 修复
- [ ] `docs` 文档
- [ ] `ci` 工作流
- [ ] `chore` 版本 / 配置

## 核查清单

- [ ] `python3 scripts/verify_update.py` 通过
- [ ] `python3 scripts/verify_repo.py` 通过
- [ ] `gradle assembleDebug --no-daemon` 能产出 APK
- [ ] 新增/改动的桥接方法在 `logic.js` 演示分支里有对应项
- [ ] 涉及 Root 的命令统一走 `SuShell`，且为只读
- [ ] 未提交 `*.apk` / `*.jks` / `local.properties` / `*.bat`
- [ ] 真机 WebView 中文无乱码
- [ ] CI（`android.yml`）全绿；Cloudflare job 未配 secrets 跳过属正常

## 测试方式

<!-- 在哪个 Android 版本 / 是否 Root / 具体操作步骤 -->

## 安全边界确认

- [ ] 快照仍只读，未写回 boot / 基带 / 动态分区
- [ ] 未引入静默安装、未引入上传用户数据的网络请求

> 首次贡献请阅读 [CONTRIBUTING.md](../CONTRIBUTING.md) 与 [行为准则](../CODE_OF_CONDUCT.md)。提交 PR 即表示同意贡献以 [MIT](../LICENSE) 发布。
