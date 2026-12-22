# 安全政策

遵循 GitHub 官方 [SECURITY.md 约定](https://docs.github.com/en/code-security/getting-started/adding-a-security-policy-to-your-repository)，放在仓库根目录后会出现在 Security 标签页与提交漏洞报告的入口。

## 支持版本

| 版本 | 是否支持 |
|---|---|
| `main` / 最新 Release | ✅ 支持 |
| 更早的 tag | ❌ 不再支持 |

本仓库目前处于 v1.0.x 阶段，安全修复只落在最新分支上。

## 报告漏洞

**请不要为安全漏洞开公开 Issue、PR 或 Discussion。** 请通过以下任一方式私下报告：

- GitHub 的 [Private vulnerability reporting](https://github.com/Linyutian742/yueshen-app/security/advisories/new)（推荐）
- 或在仓库 Issues 中仅说明「有安全问题需要私下沟通」，等待维护者提供联系方式

请尽量提供：

- 受影响版本 / commit
- 复现步骤与最小环境（Android 版本、是否 Root、Magisk/KernelSU/APatch 类型）
- 影响面与可能的利用方式
- 「我的 → 底层自检」的结果（如与信息读取相关）

**响应时间目标**：7 天内确认收到，30 天内给出修复或缓解方案；修复发布后会在 [CHANGELOG.md](CHANGELOG.md) 中说明并公开致谢（除非你要求匿名）。

## 本项目自身的安全边界

这不是漏洞，而是设计上的明确边界，报告前请先确认：

- App 不具备内核级拦截能力；「阻止执行」是尽力终止相关进程并引导关闭权限
- 快照**只读**，绝不写回 boot / 基带 / 动态分区（写错会变砖）
- 不会静默安装 APK，下载完成后一律打开系统安装确认页
- 更新包可配 `sha256`，走第三方镜像下载时会校验以防篡改
- 除更新检测与 ICMP 时延探测外不发起网络请求，不上传任何数据

## 使用 Root 的提醒

授予 Root 后，本应用会以 `su -c` 执行只读命令（`id -u`、`getprop`、`ps`、`mount`、`sha256sum`、`find`、`dd if=...` 读取 boot 到应用私有目录）。全部命令可在 `SuShell`、`ScanEngine`、`ShScanner`、`SystemSnapshot` 中审阅。请在 Root 管理器中确认授权对象确实是本应用。
