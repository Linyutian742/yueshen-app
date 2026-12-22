# 托管到 Cloudflare

整套链路已经写进 `.github/workflows/android.yml`：

```
push → 配置校验 → JDK17 + Gradle 8.9 → 装 Android SDK 35 → assembleDebug
     → 校验 APK 内有 classes.dex → 上传 Actions Artifact
     → 上传到 Cloudflare R2（APK + update.json + clean-rules.json）
     → 生成下载页 → 部署到 Cloudflare Pages
```

**未配置 Cloudflare secrets 时，托管 job 自动跳过**，编译与 Artifact 照常工作，所以「先保证能编译出来」不依赖 Cloudflare。

## 一、Cloudflare 侧准备（一次性）

1. **R2 存储桶**：Cloudflare Dashboard → R2 → Create bucket，例如 `yueshen-kernel`。
2. **公开访问域名**（关键，决定国内能不能直连）：
   - 在桶的 Settings → Public Access 绑定你自己的域名，例如 `dl.example.com`（该域名需已接入 Cloudflare）；
   - 或开启 `r2.dev` 子域（国内连通性不保证，仅用于测试）。
   - 记下完整地址 `https://dl.example.com`，不要带尾斜杠。
3. **API Token**：My Profile → API Tokens → Create Token，权限至少包含
   `Account → Cloudflare R2:Edit` 与 `Account → Cloudflare Pages:Edit`（或用自定义 token 精确授权对应账户/桶）。
4. **Account ID**：Cloudflare 面板右侧边栏可复制。

## 二、GitHub 侧 Secrets

仓库 → Settings → Secrets and variables → Actions → New repository secret：

| Secret | 必填 | 说明 |
|---|---|---|
| `CF_API_TOKEN` | ✅ | 上一步的 API Token |
| `CF_ACCOUNT_ID` | ✅ | Account ID |
| `CF_R2_BUCKET` | ✅ | R2 桶名，如 `yueshen-kernel` |
| `CF_R2_PUBLIC_BASE` | 推荐 | 公开域名，如 `https://dl.example.com`。**不填的话 R2 版清单的 apk 仍指向 GitHub，Cloudflare 只当备份** |
| `CF_PAGES_PROJECT` | 可选 | Pages 项目名，默认 `yueshen-kernel` |
| `CF_PAGES_URL` | 可选 | 下载页自身地址，仅当没配 `CF_R2_PUBLIC_BASE` 时用作页面里显示的源 |

三者必填项齐了，`deploy-cloudflare` job 才会执行；缺任意一个就打印提示并跳过。

## 三、让 App 优先走 Cloudflare

`app/build.gradle` 新增了 `UPDATE_CF_BASE`：

```groovy
buildConfigField 'String', 'UPDATE_CF_BASE', '"' + (project.findProperty('cfBase') ?: '') + '"'
```

CI 构建时自动用 `-PcfBase="$CF_R2_PUBLIC_BASE"` 注入；本地也可以：

```bash
gradle assembleDebug -PcfBase=https://dl.example.com
```

规则（行为完全向后兼容）：

- **不填**：和之前一模一样，GitHub 官方源 + 6 个国内镜像全量探测，选最快的。
- **填了**：探测顺序变成 `Cloudflare 直连源 → 上次成功源 → GitHub 官方 → 全部国内镜像`，**每一个源仍都会测一遍**，最后从所有可用源里选最快的；Cloudflare 源在国内通常最快。
- Cloudflare 源读的是 R2 上 `update.json`，CI 已把其中的 `apk` 改写成 `https://dl.example.com/releases/vX.Y.Z/yueshen-kernel-vX.Y.Z.apk`，所以「下载更新」不会再绕回 GitHub 或镜像代理。
- 清理规则同理：Cloudflare 源命中时读 `CF_BASE/clean-rules.json`，其它源读 GitHub 版。

## 四、R2 上的目录结构

```
/update.json                      CF 版版本清单（apk 指向 R2 公开域）
/clean-rules.json                 清理规则
/releases/v1.0.1/yueshen-kernel-v1.0.1.apk
```

CI 每次 push 都会覆盖上传当前 `update.json` 里的版本；`update.json` 的 `version` 不变时，APK 会被同名覆盖（调试期够用；正式发版建议按版本号改文件名或开桶版本控制）。

## 五、Pages 下载页

`cloudflare/index.html` 是模板，CI 把 `__VERSION__` / `__APK_URL__` / `__BASE__` 替换后部署；同时把 `cloudflare/simulator.html`（更新流程模拟器）一起放到 `/simulator.html`。

页面显示版本号、下载按钮、更新源清单、模拟器入口。部署地址形如 `https://<project>.pages.dev`；也可在 Pages 项目里绑定自定义域名。

## 六、验收顺序

1. push 后先看 **Actions**：`Verify APK artifact` 必须是绿的，日志里能打印出 APK 大小，且 `classes.dex` 在包内。
2. 从 Artifacts 下载 `yueshen-kernel-debug` 装机，确认能打开、中文无乱码。
3. 配好 secrets 再 push 一次，确认 `Upload to Cloudflare R2` 与 `Deploy to Cloudflare Pages` 两步都绿。
4. 浏览器打开 `https://dl.example.com/update.json`，应为 JSON 且 `apk` 指向 `dl.example.com`。
5. App 里「检查更新」→ 探测记录首条应是「Cloudflare 直连源」，且显示「已检测 N 个源、可用 M 个、最快…」。
6. 断掉 Cloudflare 域名后再测，应能自动落到 GitHub 官方或国内镜像（原有兜底逻辑不变）。
