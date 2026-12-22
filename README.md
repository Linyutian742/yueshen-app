# 悦神内核 YueShenKernel

[![Android CI](https://github.com/Linyutian742/yueshen-app/actions/workflows/android.yml/badge.svg)](https://github.com/Linyutian742/yueshen-app/actions/workflows/android.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B-3DDC84)](app/build.gradle)

一个**零第三方依赖**的 Android 原生安全防护 App 工程：界面由本地 HTML/CSS/JS 高保真渲染，权限、扫描、网络、Root、无障碍等能力全部通过 Android 原生 API 桥接实现。

- `compileSdk 35` / `minSdk 26` / AGP `8.7.3` / Gradle `8.9` / JDK 17
- 无 AndroidX、无 Kotlin、无网络 SDK、无广告与统计
- 更新源为 **GitHub Releases + 仓库内 `update/update.json`**；官方源连不上会自动切换国内镜像
- 所有数据只存本机；除更新检测、ICMP 时延探测外不发起网络请求，不上传任何数据

## 快速开始

```bash
# 1. 克隆
git clone https://github.com/Linyutian742/yueshen-app.git
cd yueshen-app

# 2. 校验更新配置（版本/仓库名/镜像是否一致）
python3 scripts/verify_update.py

# 3. 构建
gradle assembleDebug --no-daemon
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

也可以用 **Android Studio（Ladybug+，JDK 17）** 直接打开本目录，Sync 后点 Run 装机。

> 仓库**不含 `gradle-wrapper.jar`**（避免提交二进制）。需要 `./gradlew` 时执行一次 `gradle wrapper --gradle-version 8.9` 生成；Android Studio 打开工程也会自动补齐。CI 里用 `gradle/actions/setup-gradle@v4` 按 `gradle-wrapper.properties` 安装 Gradle 并用 `gradle` 命令构建，不依赖 wrapper jar。

## 更新源配置

已配置好指向 `Linyutian742/yueshen-app`，**无需再改**。涉及 3 处：

1. `app/build.gradle` 的 `defaultConfig`：

```groovy
buildConfigField 'String', 'UPDATE_OWNER',  '"Linyutian742"'
buildConfigField 'String', 'UPDATE_REPO',   '"yueshen-app"'
buildConfigField 'String', 'UPDATE_BRANCH', '"main"'
buildConfigField 'String', 'UPDATE_VERSION', '"1.0.0"'
buildConfigField 'int',    'UPDATE_VERSION_CODE', '1'
```

2. `update/update.json` —— 版本清单（App 实际读取的就是这份文件）：

```json
{
  "version": "1.0.1",
  "versionCode": 2,
  "publishedAt": "2026-12-13",
  "apk": "https://github.com/Linyutian742/yueshen-app/releases/download/v1.0.1/yueshen-kernel-v1.0.1.apk",
  "sha256": "",
  "changelog": ["更新内容 1", "更新内容 2"],
  "mirrors": ["https://gh-proxy.com/"]
}
```

3. 在 GitHub 上建一个 Release（tag 用 `v1.0.1`），把构建出的 APK 作为附件上传，文件名 `yueshen-kernel-v1.0.1.apk` 与 `apk` 字段一致。

任何时候可用 `python3 scripts/verify_update.py` 复核，它会核对 `build.gradle` 与 `update.json` 的版本、versionCode、仓库归属、release tag、默认分支、apk 链接与镜像格式，CI 也会跑这一步。若以后要换仓库，改上面 3 处即可，校验脚本会拦下不一致。

**版本关系（测试更新的关键）**：App 里的「当前版本」来自 `build.gradle` 的 `UPDATE_VERSION`，**编译进 APK，改仓库文件不会影响已装的包**；服务端版本来自 `update/update.json`，推上去立刻生效。当前刻意留成 **构建 v1.0.0 / 服务端 v1.0.1**，所以装上构建产物后点「检查更新」一定会提示发现 v1.0.1，正好用来验证整条更新链路。

**正式发新版时**：先把 `changelog`、`apk`（tag 用 `v新版本`）、`version`/`versionCode` 推上去发 Release，再把 `UPDATE_VERSION`/`UPDATE_VERSION_CODE` 一并加、构建新 APK 发布。可选填 `sha256`（填了会在安装前校验，强烈建议填）。

## 检测时机

| 时机 | 触发方式 | 表现 |
|---|---|---|
| 每次打开 App | 前端 `A.boot()` 静默全量检测一次；从后台回到前台由 `MainActivity.onResume` 补一次 | 「我的 → 检查更新」行显示「有新版本 vX」红标，发现新版本时轻提示 |
| App 在后台 | `Scheduler.applyHourlyUpdateCheck` 注册系统闹钟，**每 1 小时**一次（`UpdateCheckReceiver`） | 有新版本时发系统通知；前台时闹钟跳过，避免重复 |
| 手动 | 我的 / 关于 → 检查更新、弹窗内「重新检测」「切换镜像重试」 | 打开弹窗并显示完整探测记录 |

自动与手动走的是**同一个 `checkUpdate`**，逻辑完全一致。

## 国内镜像全量探测与自动切换

检测逻辑在 `UpdateChecker.java`，每次都会真实联网把**每一个镜像站都检测一遍**：

1. 探测顺序：**上次成功的源 → GitHub 官方直连**（`raw.githubusercontent.com/.../update/update.json`）**→ 内置 6 个国内镜像 + 服务端下发的额外镜像**
2. 官方/上次成功源超时 6000ms，镜像逐个超时 4000ms；任一源超时 / 非 2xx / 返回内容不是含 `version` 的 JSON 即判失败，**不会中途停止**
3. 全部探测完后，从所有可用源里选**响应最快**的那个（界面标「最快，本次选用」），记录到本机供下次优先
4. 有新版本时，「下载更新」用**这个最快源**拼出 APK 地址，交给系统下载管理器；下载完打开系统安装确认页（不会静默安装）
5. 界面显示「已检测 N 个源 · 可用 M 个 · 总耗时」与每个源的耗时/失败原因；「切换镜像重试」跳过官方源，但仍把全部镜像测一遍

界面里能看到完整探测记录（每个源的耗时与失败原因）、是否用了镜像，以及「切换镜像重试」按钮。

镜像列表有两处，按需维护：

| 位置 | 作用 |
|---|---|
| `UpdateConfig.MIRRORS` | App 内置兜底，官方源挂了也能找到镜像（改这里要发版） |
| `update.json` 的 `mirrors` | 服务端下发，检测到后与内置列表合并持久化，改仓库文件即可生效，无需发版 |

默认值参考 2026-12 实测可用的前缀代理（如 `https://gh-proxy.com/`）。镜像站随时可能失效，建议按自己网络实测调整顺序；第三方代理属于不可信链路，务必用 `sha256` 字段校验下载包。

> 安全检查只读取版本清单、下载 APK，不执行云端下发的任何代码或命令。

## 目录结构

```
.
├── .github/workflows/android.yml     CI：配置校验 + 构建 + 上传 APK 产物
├── app/
│   ├── build.gradle                  更新源配置（buildConfigField）
│   └── src/main/
│       ├── AndroidManifest.xml       权限、无障碍/前台服务、广播接收器
│       ├── assets/                  界面（运行时 UTF-8 内联加载，避免 WebView 乱码）
│       ├── java/cn/yueshen/kernel/
│       │   ├── MainActivity / KernelBridge        WebView 壳与能力桥
│       │   ├── UpdateConfig / UpdateChecker       GitHub 更新源与镜像切换
│       │   ├── UpdateDownloadReceiver             下载完成 → 系统安装页
│       │   ├── ScanEngine / GuardAccessibilityService / SafeHouseService
│       │   ├── VaultManager / Scheduler / Notify / Store
│       └── res/
├── update/update.json               版本清单与镜像列表
├── scripts/verify_update.py         更新配置一致性校验
├── docs/BUILD.md                    详细构建与功能对照
└── LICENSE                          MIT
```

## 权限用途

| 权限 | 用途 |
|---|---|
| `POST_NOTIFICATIONS` | 风险拦截、扫描结果、更新提醒 |
| `QUERY_ALL_PACKAGES` + `queries` | 读取已安装应用做本地规则扫描 |
| `SYSTEM_ALERT_WINDOW` | 悬浮拦截提示（可在系统设置开启） |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | 后台防护不被回收 |
| `BIND_ACCESSIBILITY_SERVICE` | 识别恶意弹窗、自动跳过广告（只点明确「跳过/关闭广告」文案） |
| `NEARBY_WIFI_DEVICES` / `ACCESS_FINE_LOCATION` | 扫描周边热点并评估加密方式 |
| `REQUEST_INSTALL_PACKAGES` | 更新包下载后打开系统安装页 |
| `INTERNET` | 更新检测、下载、ICMP 时延探测 |

上架应用商店时，无障碍、`QUERY_ALL_PACKAGES`、悬浮窗通常需要单独提交用途声明。

## SH 查杀 · 清理规则 · 安全屋守卫

| 能力 | 实现 |
|---|---|
| 应用图标 | 使用用户提供的黑白剪影图，生成 5 档 mipmap + adaptive foreground/round |
| SH 脚本查杀 | `ShScanner` 扫描可访问的 `.sh`，静态匹配 `rm -rf` / `dd if=` / `mkfs` / `mount -o remount,rw /system` / `setenforce 0` / 锁机常见指令等 26 条规则；命中即弹 `sh-danger`，不做任何执行 |
| 可下载清理规则 | `CleanRules` 按「分类规则 + 路径白名单 + 逐项确认」工作，规则从 `update/clean-rules.json`（本工程自有 JSON 格式）下载，复用更新检测出的最快镜像；落盘前做安全校验，删除前必须勾选 |
| 安全屋 SH 守卫 | `SafeHouseGuard` 每 10s 巡检，发现涉及系统文件写入的 SH 脚本弹 `sh-guard`，可选「放行」或「阻止执行」 |
| 锁机病毒应对 | 列出可疑无障碍/通知监听器服务，保留摇一摇紧急制动，紧急制动页可跳系统设置关闭可疑权限 |
| 反勒索 | `RansomGuard` 统计一个观察周期内的文件改写/新增/消失数，≥25 即触发 `ransom` 弹窗与通知 |
| 系统快照 | `SystemSnapshot` 每次进入安全屋只读采集内核版本、基带版本、构建指纹、关键系统文件 SHA-256，以及 boot 分区镜像（复制到应用私有目录）并比对基线 |

### 这些能力的硬边界（务必知悉）

- **不能下载第三方 App 的私有清理规则库**。规则是本工程自带的 JSON 配置，只是产品形态上参考了「分类规则 + 白名单 + 二次确认」这类公开思路；文件路径也全部限定在本应用私有缓存/临时目录与 `/data/local/tmp`，指向 `/system`、用户媒体目录的下载规则会被直接拒绝。
- **无法做内核级「阻止执行」**。「阻止执行」实现为：Root 下 `pkill -f` 终止匹配进程 + 记入黑名单 + 引导至系统无障碍设置；脚本若由系统服务或其它应用拉起，仍需用户在系统里关闭其权限。普通 App 拿不到 hook / SELinux 策略能力。
- **绝不自动还原 boot / 基带分区**。检测到变更只做「阻止 + 通知 + 给出备份文件位置」，由本人在 fastboot / recovery 下决定。Root 下写回 boot 或 modem 一旦出错会直接变砖，源码里唯一的 `dd` 是 `if=boot分区 → of=应用私有目录`，没有任何写回调用。
- 反勒索是启发式统计（文件 lastModified + size 变化），不读取文件内容，也无法阻断内核级加密行为；SH 扫描在非 Root 下只能覆盖外部存储与应用私有目录。

## 能力边界（请勿误解）

- 查杀是**本机应用列表/权限的本地规则检测**，没有商业病毒库，也不存在「内核级防护」；普通 App 无法获得内核能力。
- Root 相关功能只做**只读检测**（`su -c id -u`、`ps`、`mount`），**不提权、不写 `/system`、不改分区**；「超强模式」「Root 深度扫描」需设备已 Root 且 su 授权。
- 不能静默卸载其他应用、清其他应用缓存、隐藏其他应用；卸载一律走系统卸载确认页。
- 无障碍服务不采集或上传界面内容，不点击授权/安装/支付类按钮。
- 各 ROM 对无障碍、悬浮窗、前台服务、后台启动的限制不同，状态异常时先看系统设置。

## CI

Push 到 `main`/`master`、PR、或手动 `workflow_dispatch` 都会触发 `android.yml`：校验更新配置 → JDK 17 → `gradle/actions/setup-gradle@v4` → 接受 SDK licenses → `gradle assembleDebug` → 上传 `app-debug.apk` 为 Actions Artifact。

## 底层重构与自检

- `SuShell`：统一的 su 执行层。真正执行 `id -u` 判定 Root（不靠 su 文件路径猜）；5s/10s/30s 分级超时；Future 保证结果可见；合并 stderr 防死锁；超时 `destroyForcibly` 回收进程。
- `Diagnostics`：**「我的 → 底层自检」**逐项列出 su 输出、Root 授权、设备信息、权限、网络、安全屋、快照、中文编码链路的真实读数与失败原因。
- 重活移出主线程（快照进子线程、UI 操作切主线程）；守卫与反勒索节流；更新源并发全量探测；原生异常回传具体原因。
- 安全红线不变：快照只读，绝不写回 boot / 基带 / 动态分区。

Root 授权后功能异常，先看自检那一页，按失败原因对照修复；详见 `docs/` 与上传指南第十节。

## 编译保障与 Cloudflare 托管

`.github/workflows/android.yml` 把「保证编译」和「托管」串成一条流水线：

1. `verify-and-build`：配置校验 → JDK 17 → Gradle 8.9 → **显式安装 `platforms;android-35` + `build-tools;35.0.0`** → `gradle assembleDebug` → 校验 APK 非空且含 `classes.dex` / `AndroidManifest.xml` → 上传 Artifact。
2. `deploy-cloudflare`（`needs: verify-and-build`，**没配 secrets 自动跳过**）：下载 Artifact → 上传 APK、`update.json`、`clean-rules.json` 到 **R2** → 注入版本的下载页部署到 **Pages**。
3. 构建时用 `-PcfBase=$CF_R2_PUBLIC_BASE` 把 Cloudflare 公开域名编进 `BuildConfig.UPDATE_CF_BASE`；App 把它作为**首选直连源**，其余源（GitHub 官方 + 全部国内镜像）仍逐个探测并选最快。未填域名时链路与原来完全一致。

完整 secrets 清单与 R2 域名绑定、验收步骤见 [docs/CLOUDFLARE.md](docs/CLOUDFLARE.md)。

## 安装包从哪里来

仓库是**源码**，`.gitignore` 明确排除 `*.apk`，所以代码树里永远不会有安装包（这是刻意设计：避免提交二进制与签名材料）。拿到 APK 有三条路：

1. **GitHub Actions**：push 后打开仓库的 **Actions → 最新一次运行 → Artifacts → `yueshen-kernel-debug`**，下载得到 `app-debug.apk`。它不在代码树里。
2. **本地构建**：Android Studio 打开工程点 Run，或 `gradle assembleDebug`，产物在 `app/build/outputs/apk/debug/`。
3. **发给别人 / 供 App 内更新**：在 Releases 里建 tag 并**把 APK 作为附件上传**，文件名与 `update/update.json` 的 `apk` 字段一致。这才是对外可见的「安装包下载页」。

## 社区标准文件

本仓库按 GitHub 官方约定的布局组织，这些文件会被 GitHub 自动识别并出现在对应入口：

| 文件 | GitHub 入口 |
|---|---|
| [README.md](README.md) | 仓库首页 |
| [LICENSE](LICENSE) | 许可证识别 / About |
| [CONTRIBUTING.md](CONTRIBUTING.md) | 新建 Issue / PR 时的链接 |
| [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md) | 行为准则入口 |
| [SECURITY.md](SECURITY.md) | Security 标签页 / 私下报告漏洞 |
| [.github/ISSUE_TEMPLATE/](.github/ISSUE_TEMPLATE/) | 新建 Issue 时的表单 |
| [.github/PULL_REQUEST_TEMPLATE.md](.github/PULL_REQUEST_TEMPLATE.md) | PR 描述模板 |
| [.github/dependabot.yml](.github/dependabot.yml) | Actions 依赖更新 |
| [.github/workflows/android.yml](.github/workflows/android.yml) | Actions CI |

根目录另有 [.gitattributes](.gitattributes) 统一换行符与二进制资源声明；[.gitignore](.gitignore) 排除构建产物、签名材料与本地批处理工具。**仓库本身是纯源码，解压后即为仓库根目录，可直接 push，不含任何上传脚本。**

## License

[MIT](LICENSE)（`SPDX-License-Identifier: MIT`），与远端仓库 `Linyutian742/yueshen-app` 的 Initial commit 协议一致，版权行为 `Copyright (c) 2026 Linyutian742`。完整全文见 [LICENSE](LICENSE)。

提交贡献即表示同意以同一协议发布，详见 [CONTRIBUTING.md](CONTRIBUTING.md)。
