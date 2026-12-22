# 悦神内核 · 原型一比一复刻 Android App

把 `悦神内核 - APP 外壳原型` 的界面与文字描述的能力，做成了一个**可编译安装的原生 Android 工程**。
界面由 `assets/` 内的本地 HTML/CSS/JS 高保真还原（Material 线性图标、卡片布局、底部四栏导航、全部页面与弹窗），
所有「网页读不到、需在 App 内打开」的能力由 Java 层通过 Android 原生 API 真实实现，不经网络、不上传数据。

## 一、构建 APK

1. 解压 `悦神内核APP_源码工程.zip`
2. 用 **Android Studio（Ladybug 或更新版本，JDK 17）** 打开 `yueshen-kernel-app` 目录，等待 Gradle Sync
3. 手机开启 USB 调试 → 点 **Run** 直接安装；或菜单 `Build → Build App Bundle(s)/APK(s) → Build APK(s)`
4. 生成的 APK 在 `app/build/outputs/apk/debug/app-debug.apk`
5. 命令行方式：`cd yueshen-kernel-app && ./gradlew assembleDebug`（若提示缺 `gradle-wrapper.jar`，用 Android Studio 打开一次会自动补齐，或直接用本机 Gradle 8.9+ 执行 `gradle assembleDebug`）

> 界面资源在运行时以 UTF-8 精确读取并内联成单文件加载，避免 Android WebView 对 `file://` 外部 JS/CSS 按 Latin-1 解码导致中文乱码。
>
> 工程**零第三方依赖**，不需要下载 AndroidX / Kotlin / Compose 库，只需 Android SDK Platform 35 + Build-Tools。
> 本仓库交付的是可一键构建的完整工程；界面可用 Android Studio 直接预览，也可从 assets 生成单文件 HTML 在浏览器查看。

## 二、原型文字 → 真实实现对照

| 原型描述 | App 内实现 |
|---|---|
| 权限初始化 6 项真实检测 | 通知 `NotificationManager.areNotificationsEnabled()` + Android 13 运行时申请；应用列表由 `queries / QUERY_ALL_PACKAGES` 声明并真实读取第三方应用；安装未知应用 `canRequestPackageInstalls()`；悬浮窗 `Settings.canDrawOverlays()`；电池白名单 `isIgnoringBatteryOptimizations()`；无障碍读 `ENABLED_ACCESSIBILITY_SERVICES`。每项按钮直达系统设置/运行时权限框 |
| 86 分 · 设备整体安全 · 立即扫描 | `PackageManager` 遍历已安装应用，按广告 SDK 包名、通讯录+自启权限组合、高危权限、未知安装来源等本地规则生成风险，结合权限完成度动态算分 |
| 最近扫描 / 卸载 / 一键清理全部风险 | 风险项来自真实扫描；卸载走系统 `ACTION_DELETE` 卸载确认页；一键处理做本地隔离记录 + 清本应用缓存 |
| Root 权限 未获取 / 获取 | 只读执行 `su -c id -u` 真实验证 uid 0（60 秒缓存、2 秒超时）；test-keys 仅提示不误判；**只检测不提权** |
| 安全护盾 普通模式 | `AccessibilityService` 真实识别可疑弹窗文案并自动点击「跳过广告」，护盾模式（普通/简单/超强）真实控制拦截强度；超强模式需 Root |
| 垃圾清理 / 实时设备信息 | `ActivityManager.MemoryInfo` 读总/已用/剩余内存；CPU 核数、分辨率、电池、网络、机型、语言均系统真实值；一键清理只清本应用缓存 |
| 网络检测 / 附近 WiFi | `ConnectivityManager` + `NetworkCapabilities` 实测带宽、ICMP 往返时延、在线状态；`WifiManager.startScan()` 真实扫描 SSID 与加密方式并评级，需 `NEARBY_WIFI_DEVICES` / 精确位置 |
| 安全屋工作中 / 累计拦截 | 前台服务持续守护并计时，通知常驻；拦截次数由无障碍服务真实累计 |
| 摇一摇紧急制动 / 自爆 | 加速度计检测剧烈晃动 → 全屏紧急制动页；自爆停止前台服务并清空本次运行记录 |
| 插件中心 | 5 个内部功能模块开关，状态本地持久化；「隐私保险箱」插件启用后可用 Keystore AES-256-GCM 加密导入文件、解密导出，桌面不生成独立应用 |
| 安全日志 / 扫描设置 | 本机持久化日志（拦截/清理/权限分类、清空）；定时扫描、提醒开关真实生效（`AlarmManager` + 通知）；**Root 深度扫描**开关在 su 已授权时真实读取系统进程与 /system 挂载状态 |
| 安装未知应用：校验签名 | 广播监听 `PACKAGE_ADDED`，计算签名 SHA-256，来源不明时发风险提醒 |
| 全部弹窗 / 底部四栏导航 | 确认卸载、获取 Root、护盾模式、申请 WiFi 权限、确认自爆、清空日志、关于、检查更新、更多工具等全部复刻 |

## 三、系统限制（诚实说明）

- **没有商业病毒库 / 内核级防护**：查杀是本机应用列表与权限的本地规则检测；Android 普通应用无法获得「内核级」能力。
- **Root 深度扫描、超强模式**：需设备已 Root；应用不会提权。
- **不能静默卸载其他应用、清其他应用缓存、隐藏其他应用**：前者必须走系统卸载页，后两者需设备管理器 / Device Owner 或系统签名权限。安装拦截只能做到「检测 + 提醒」，不能阻止系统安装流程。
- **无障碍服务**：自动点击仅限明确的「跳过 / 关闭广告」文案，不触碰授权、安装、支付类按钮，不采集或上传界面内容。上架应用商店时对无障碍、悬浮窗、`QUERY_ALL_PACKAGES` 有用途声明审核要求。
- **附近 WiFi**：Android 12+ 需「附近设备」权限，部分系统还强制要求精确位置与定位开关；无权限时列表为空。
- **前台服务**：Android 14+ 以 `specialUse` 类型声明，部分国产 ROM 可能需在电池设置中允许后台运行。
- 所有数据仅存本机 SharedPreferences / 应用私有目录；除 ICMP 时延探测外不发起网络请求，不上传任何数据。

## 四、目录速览

```
yueshen-kernel-app/
├── app/src/main/AndroidManifest.xml      权限、无障碍服务、前台服务、广播
├── app/src/main/java/cn/yueshen/kernel/
│   ├── MainActivity.java                WebView 壳 + 权限/文件选择/摇一摇事件
│   ├── KernelBridge.java                界面 ↔ 原生能力统一桥接
│   ├── ScanEngine.java                  权限/设备/网络/WiFi/风险/Root 真实检测
│   ├── GuardAccessibilityService.java   护盾拦截与跳过广告
│   ├── SafeHouseService.java            安全屋前台服务 + 加速度计
│   ├── VaultManager.java                Keystore 加密保险箱
│   ├── Scheduler.java / AlarmReceiver.java / BootReceiver.java / PackageEventReceiver.java
│   ├── ShScanner.java                SH 脚本危险指令静态扫描
│   ├── CleanRules.java               可下载清理规则（安全校验 + 逐项确认）
│   ├── SafeHouseGuard.java           安全屋守卫：脚本弹窗/放行/阻止、锁机风险
│   ├── RansomGuard.java              反勒索：文件变更计数阈值
│   ├── SystemSnapshot.java           内核/基带/boot 只读快照与变更比对
│   ├── UpdateChecker.java / UpdateConfig.java / UpdateDownloadReceiver.java
│   ├── UpdateCheckReceiver.java      后台每小时更新检测
│   ├── Notify.java / Store.java
├── app/src/main/assets/
│   ├── index.html / style.css           一比一界面
│   ├── app.js / logic.js / icons.js    路由、交互、弹窗、图标集
├── app/src/main/res/                   图标（黑白剪影）、主题、无障碍配置
├── update/update.json                 版本清单
├── update/clean-rules.json            可下载清理规则
└── scripts/verify_update.py           配置一致性校验
```

## 五、SH 查杀、清理规则与安全屋守卫

- 应用图标使用用户提供的黑白剪影图，生成 5 档 mipmap 与 adaptive foreground / round。
- 病毒查杀会同时扫描所有可访问的 `.sh`，静态匹配 `rm -rf`、`dd if=`、`mkfs`、`mount -o remount,rw /system`、`setenforce 0` 等危险指令，命中直接弹窗。Root 下额外枚举系统侧脚本（只列路径、只读内容，不执行）。
- 清理规则可从仓库 `update/clean-rules.json` 下载，复用更新检测探出的最快镜像。规则是本工程自有 JSON 格式，**不复制任何第三方 App 的私有规则库**；落盘前按目录白名单校验，删除前必须逐项勾选，绝不自动清理用户媒体或系统文件。
- 安全屋守卫每 10 秒巡检：SH 脚本涉及系统文件写入时弹出「放行 / 阻止执行」；Root 下「阻止执行」会 `pkill -f` 终止匹配进程并引导关闭无障碍权限，**做不到内核级拦截**。
- 反勒索按观察周期内文件改写/新增/消失数量（阈值 25）触发；这是启发式统计，不读文件内容。
- 每次进入安全屋只读采集内核版本、基带版本、构建指纹、关键系统文件 SHA-256 与 boot 分区镜像（存到应用私有目录），与基线比对。**绝不写回 boot / 基带 / 系统分区**：源码里唯一的 `dd` 是 `if=分区 → of=私有目录`，写回一旦出错会变砖，还原需用户在 fastboot / recovery 手动完成。
