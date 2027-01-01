# 悦神内核 · YueShen Kernel

[![Android CI](https://github.com/Linyutian742/yueshen-app/actions/workflows/android.yml/badge.svg)](https://github.com/Linyutian742/yueshen-app/actions/workflows/android.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B-green.svg)

零第三方依赖的本地原生 Android 安全工具：界面由本地 HTML/CSS/JS 渲染，能力全部通过 `AndroidBridge` 桥接到系统 API。无 AndroidX、无 Kotlin、无统计与网络 SDK。

## 直接下载安装包

- **最新版**：<https://github.com/Linyutian742/yueshen-app/releases/latest>
- **固定版 v1.0.2 直链**：<https://github.com/Linyutian742/yueshen-app/releases/download/v1.0.2/yueshen-kernel-v1.0.2.apk>

这个直链同时写在 `update/update.json` 的 `apk` 字段里，App 检查更新、官网同步拉取都用它。

## 部署到 GitHub 后多久出包

把本仓库的文件原样推到 `Linyutian742/yueshen-app` 的 `main`，`.github/workflows/android.yml` 会自动跑：

1. `python3 scripts/verify.py` 校验仓库结构
2. `./gradlew assembleDebug` 编译 APK（JDK 17 + Gradle 8.9 + Android SDK 35）
3. 校验 APK 内含 `classes.dex` 与 `AndroidManifest.xml`
4. `publish` 任务用 `GITHUB_TOKEN` 创建 `v1.0.2` Release 并上传 `yueshen-kernel-v1.0.2.apk`

通常 **3～6 分钟**完成，之后就能从上面的 Release 页面下载。不需要手动打 tag、不需要 PAT、不需要在网页上点发布。

> **唯一前置条件**：仓库 `Settings → Actions → General → Workflow permissions` 选择 **Read and write permissions**，否则 `publish` 任务拿不到 `contents: write`。`publish` 里的 `Preflight publish permission` 步骤会主动检查，权限不足时直接报错并打印这句指引，不会静默跳过。

也可手动触发：Actions → Android CI → Run workflow。

## 以后发新版，不用再叫任何人

版本号只有一处真相源：`update/update.json`。在本地跑一条命令即可把 gradle、原生桥、界面、README、CHANGELOG、`shell.html` 全部同步，然后正常 push：

```bash
python3 scripts/bump_version.py 1.0.3     # 改版本并校验一致性
git add -A && git commit -m "release: v1.0.3" && git push origin main
```

push 后 Actions 自动编译、自动用新版本号创建 Release 并上传对应 APK；同一版本重复 push 会 `--clobber` 覆盖资产，不会重复建 Release。`scripts/bump_version.py --check` 也是 CI 的第一步之一，任何一处版本号没同步就直接红灯。

## 本地构建

```bash
git clone https://github.com/Linyutian742/yueshen-app.git
cd yueshen-app
./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

要求 JDK 17、Android SDK 35（platform + build-tools 35.0.0）。Gradle 版本由 `gradle/wrapper/gradle-wrapper.properties` 固定为 8.9，`gradlew` 与 `gradle-wrapper.jar` 已随仓库提交，无需本机预装 Gradle。

## 仓库结构

```text
yueshen-app/                        仓库根（= zip 解压后的内容）
├── .github/
│   ├── workflows/android.yml       CI：编译 + 自动发布 Release
│   └── *.md                        CONTRIBUTING / SECURITY / CHANGELOG / CODE_OF_CONDUCT
├── app/                            Android 模块
│   ├── build.gradle
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── assets/                 界面：index.html / style.css / 3 个 js / 预构建 shell.html
│       ├── java/cn/yueshen/kernel/
│       │   ├── (10 个)             组件与门面：MainActivity / KernelBridge / 各 Receiver / ScanEngine
│       │   ├── core/               状态、通知、调度、诊断、保险箱
│       │   ├── probe/              设备、WiFi、风险、Root、su、JSON 工具
│       │   ├── guard/              安全屋守卫、反勒索、快照、脚本扫描、清理规则
│       │   └── update/             更新检查与配置
│       └── res/                    图标、颜色、字符串、主题、无障碍配置
├── gradle/wrapper/                 标准 Gradle Wrapper（jar + properties）
├── scripts/verify.py               出包前校验（CI 第一步）
├── update/                         update.json（版本清单 + APK 直链 + 镜像）、clean-rules.json
├── .gitattributes / .gitignore     换行规范 / 忽略规则
├── build.gradle / settings.gradle / gradle.properties
├── gradlew                         标准启动脚本（可执行）
└── LICENSE / README.md
```

**根目录那些散文件不是乱放，是 GitHub 与 Gradle 的官方标准**：`README.md`、`LICENSE`、`.gitignore`、`.gitattributes` 只有放在根才会被 GitHub 识别；`settings.gradle`、`build.gradle`、`gradle.properties`、`gradlew`、`gradle/wrapper/` 是 Gradle 规定的固定位置，挪进子目录就等于构建不了。`update/update.json` 也是固定路径——APP 的 raw 更新源和官网同步都按这个路径读，不能改。所以"不乱"的做法是把**代码**分层，而不是动根目录：Java 源码按职责分成 `core / probe / guard / update` 四个子包，Android 组件与统一门面 `ScanEngine` 留在根包（Manifest 类名不变），一打开源码目录就能看懂。

`app/src/main/assets/shell.html` 是由 `index.html` + `style.css` + `icons.js` + `app.js` + `logic.js` 预构建的单文件界面外壳，冷启动只读一个文件；`scripts/verify.py` 会检查它与源文件是否一致。

## 版本与更新链路

`update/update.json` 的 `version` 是发布版本号，CI 用它拼出 tag 和资产名。App 依次探测官网 `https://yueshen.dpdns.org`、GitHub 官方源与国内镜像；官网会把 Release 里的 APK 拉到自己这边存一份，之后用户都从本站下载。

## 许可

MIT，见 [LICENSE](LICENSE)。
