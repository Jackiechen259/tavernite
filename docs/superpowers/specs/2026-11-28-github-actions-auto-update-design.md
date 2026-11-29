# Tavernite 基于 GitHub Actions 的自动更新 — 设计

日期：2026-11-28
状态：已选定路线 A（Tag 正式版），待实现

## 1. 意图与原因

Tavernite 通过 GitHub Release 分发 APK。当前每次发版都要手动构建、手动传 APK，用户也要手动下载重装。目标是：

- 打一个 `v*` tag，GitHub Actions 自动产出**已签名**的 release APK 并创建 GitHub Release。
- 已安装的 Tavernite 能发现新版本，在应用内展示更新日志、下载并调起系统安装器完成升级，不需要用户去找 Release 页面。

为什么是现在：项目已经到 Phase 4，构建稳定、有真机安装需求，继续手动分发会越来越费事。

## 2. 目标

1. **发布流水线**：push `vMAJOR.MINOR.PATCH` tag → CI 校验版本、签名构建、生成 SHA-256、创建 GitHub Release、上传 APK 与校验文件。
2. **版本唯一来源**：`versionName` 来自 tag，`versionCode` 由 tag 推导且严格递增，避免“新包装不上”的降级问题。
3. **应用内更新**：启动时（每 24h 最多一次）静默检查 + “连接”页手动检查；发现新版本弹窗展示版本、更新日志、安装包大小；应用内下载、SHA-256 校验、调起系统安装器；支持“稍后”“跳过此版本”“自动检查”开关。
4. **零新增运行时依赖**：OkHttp、kotlinx.serialization、DataStore、Hilt、Compose 均已在用。
5. **可验证**：版本解析/比较、GitHub JSON 解析、资产选择有单元测试；发版与真实升级流程有文档化的验收步骤。

## 3. 非目标

- 不做 nightly / beta / 灰度频道（后续可加，不影响本次结构）。
- 不做强制更新、最低支持版本、分阶段推送。
- 不做后台静默下载或静默安装（后者需要系统权限，也接近恶意软件行为）。
- 不接入 Google Play / F-Droid / Play Core In-App Updates。
- 不做增量更新（delta patch）、断点续传。
- 不新增每次 push 的 CI 校验 workflow（可后续单独加）。

## 4. 反目标（即使功能能用也算失败）

- 把 keystore、密码或 GitHub token 写进仓库或 APK。
- 绕过系统安装器、诱导用户关闭安全设置、或申请系统级安装权限。
- 信任任意下载地址：只接受 GitHub Releases API 返回的 HTTPS 资产，并校验 SHA-256。
- 让没有 keystore 的开发者在本地无法构建 debug / 跑测试。

## 5. 约束

- 仓库公开：`Jackiechen259/tavernite`，应用内直接调 GitHub REST API，无需 token。
- `minSdk 26`、`targetSdk 35`、AGP 8.7.3、JDK 17；GitHub 托管 `ubuntu-latest` 可满足。
- 覆盖安装要求：新 APK 与已安装应用**签名一致**且 `versionCode` 不小于当前值。因此必须有固定 release keystore。
- 现有 release build 未配置签名；`applicationId = com.stmobile`，debug 变体带 `.debug` 后缀，两者可共存。
- 应用 UI 文案为中文，新增界面保持一致。
- 仓库已有 `.gitignore` 覆盖 `*.jks`、`*.keystore`、`/keystore.properties`。

## 6. 方案对比

### A. Tag 正式版 + 应用内检查（已选）

打 tag 触发正式 Release，应用查 `releases/latest`。版本稳定、Release 列表干净、版本号可预期，是 OSS Android 应用的标准做法。

### B. main 每次 push 出滚动预发布

改一行代码即可装机，但每次提交都可能弹更新、Release 噪音大、容易装到半成品；versionCode 只能用 run number，与正式版混在一起后不好管理。

### C. A + B 双频道

最灵活，但需要频道开关、两套版本序列和额外 UI，当前没有明确需求。

**结论**：选 A。以后要 nightly，只需新增一个 workflow 与一个频道开关，本次结构不返工。

## 7. 版本与资产契约

- Tag 形如 `v1.2.3`（仅正式版，不带 `-beta` 后缀；workflow 拒绝其他格式）。
- `versionName = 1.2.3`。
- `versionCode = major * 10000 + minor * 100 + patch`（`v0.1.0` → 100，`v0.2.0` → 200）。限制 minor、patch < 100，major < 2147。
- APK 资产名：`Tavernite-<versionName>-<versionCode>.apk`，例如 `Tavernite-0.2.0-200.apk`。
- 校验文件资产名：`<apk 名>.sha256`，内容为 `sha256sum` 格式（`<hex>  <filename>`）。
- Release tag 名：`v<versionName>`；Release 标题：`Tavernite <versionName>`；正文由 `gh release create --generate-notes` 生成。
- 应用优先从资产名解析 `versionCode`，解析失败时回退到 tag 的语义化版本比较。

## 8. 发布流水线

新增 `.github/workflows/release.yml`：

- 触发：`push.tags: ['v*']`。
- 权限：`contents: write`；并发组使用全局 `release` 串行所有 tag 发布。按 ref 分组会让不同 tag 并发通过 versionCode 递增检查，低版本可能抢占 `latest`；全局串行的代价是 3 个以上 tag 同时推送时，中间排队任务可能被 GitHub 取消，需要手动重跑。
- 步骤：
  1. `actions/checkout@v4`（`fetch-depth: 0`，用于祖先检查）。
  2. 校验 tag 正则、计算 `VERSION_NAME` / `VERSION_CODE`，写入 `GITHUB_OUTPUT`；格式不对直接失败并给出明确错误。
  3. 发布门禁：
     - `git fetch origin main` 后用 `git merge-base --is-ancestor "$GITHUB_SHA" FETCH_HEAD` 确认 tag 指向 `main` 历史；仓库只有 main，禁止从任意分支直接发版。
     - 用 `gh api repos/$GITHUB_REPOSITORY/releases/latest --jq .tag_name` 读取当前 latest；若存在且新 `versionCode` 不大于它则失败。`releases/latest` 按创建时间排序，这道检查防止晚到的低版本 tag 抢占 latest、让客户端错过真正的更新。没有任何 Release 时跳过比较。
  4. `actions/setup-java@v5`（temurin 17）、`gradle/actions/setup-gradle@v4`。GitHub 托管的 `ubuntu-latest` 已自带 Android SDK，不需要 `android-actions/setup-android@v3`；该 action 会尝试安装已从 SDK 仓库移除的 `tools` 包并导致构建失败。
  5. 读取 4 个 secrets；任一缺失则报错退出。把 `RELEASE_KEYSTORE_BASE64` 解码到 `$RUNNER_TEMP/release.jks`。
  6. `./gradlew :app:testDebugUnitTest`（发版前的回归门禁）。
  7. `./gradlew :app:assembleRelease -PversionName=... -PversionCode=...`，签名参数通过环境变量传入（见 §9）。
  8. 整理产物：复制为契约文件名，生成 `.sha256`。
  9. `gh release create "v$VERSION_NAME" dist/* --title "Tavernite $VERSION_NAME" --generate-notes --verify-tag`，使用 `GH_TOKEN: ${{ github.token }}`。

所需 GitHub Secrets：

| Secret | 含义 |
| --- | --- |
| `RELEASE_KEYSTORE_BASE64` | release keystore 的 base64 |
| `RELEASE_STORE_PASSWORD` | keystore 密码 |
| `RELEASE_KEY_ALIAS` | key alias |
| `RELEASE_KEY_PASSWORD` | key 密码 |

## 9. Gradle 签名与版本注入

修改 `app/build.gradle.kts`：

- `versionCode` / `versionName` 从 Gradle property 读取，未传时保留默认值（当前 `1` / `"0.1.0"`）。CI 始终显式传 `-PversionName` / `-PversionCode`。
- 签名参数解析顺序：环境变量（CI）→ 根目录 `keystore.properties`（本地，已被 gitignore）→ 无。
  - 环境变量：`RELEASE_STORE_FILE`、`RELEASE_STORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`。
  - `keystore.properties` 键：`storeFile`、`storePassword`、`keyAlias`、`keyPassword`。
- 只有四项齐全时才创建 `release` signingConfig 并赋给 release buildType；否则 release 变体保持未签名，**不能因此让 debug 构建或单元测试失败**。
- `isMinifyEnabled` 维持现状（false），避免把 R8 问题混进这次改动。

## 10. 应用内更新架构

新增包 `core/update/`：

### 10.1 数据模型与纯函数（可单测）

`UpdateModels.kt`：

```kotlin
data class UpdateInfo(
    val versionName: String,       // 0.2.0
    val versionCode: Int,          // 200
    val notes: String,             // Release body，纯文本展示
    val apkUrl: String,
    val apkSize: Long,
    val sha256Url: String?,
    val releaseUrl: String         // html_url，浏览器兜底
)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val info: UpdateInfo) : UpdateState
    data class Downloading(val info: UpdateInfo, val bytes: Long, val total: Long) : UpdateState
    data class ReadyToInstall(
        val info: UpdateInfo,
        val apkPath: String,
        val needsPermission: Boolean
    ) : UpdateState
    data class Failed(val message: String, val info: UpdateInfo? = null) : UpdateState
}
```

`UpdateMetadata.kt`（纯函数）：

- `parseTagVersion(tag: String): String?`：接受 `v1.2.3` / `1.2.3`。
- `versionCodeOf(versionName: String): Int?`：按 §7 公式。
- `compareVersions(a: String, b: String): Int`：语义化比较，作为回退。
- `parseVersionCodeFromAsset(name: String): Int?`：匹配 `-(\d+)\.apk$`。
- `isNewer(remote: UpdateInfo, currentCode: Int, currentName: String): Boolean`。

### 10.2 检查客户端

`GitHubReleaseClient.kt`：

- `GET https://api.github.com/repos/Jackiechen259/tavernite/releases/latest`。
- Header：`Accept: application/vnd.github+json`、`X-GitHub-Api-Version: 2022-11-28`、`User-Agent: Tavernite/<BuildConfig.VERSION_NAME>`。
- `kotlinx.serialization` 解析 `tag_name`、`body`、`html_url`、`assets[].name/browser_download_url/size`；`Json { ignoreUnknownKeys = true }`。
- 选择资产：名字以 `.apk` 结尾且不是 `.apk.sha256`，优先 `Tavernite-` 前缀；`sha256Url` 为同名 `.sha256` 资产（可选）。
- 只接受 `https://` 且 host 为 `github.com` / `*.githubusercontent.com` 的资产地址，否则报错。
- 非 2xx：403 提示“GitHub API 限流”，404 提示“找不到 Release”，其他给出状态码。
- 返回 `UpdateInfo?`；不新于当前版本时返回 `null`。

### 10.3 管理器

`UpdateManager.kt`（`@Singleton`，Hilt 注入 `Context`、`OkHttpClient`、`SettingsStore`）：

- `state: StateFlow<UpdateState>`，全应用唯一更新状态。
- `enabled = !BuildConfig.DEBUG`：debug 构建不检查、不下载、不安装，UI 显示说明。
- `autoCheckIfDue()`：仅在 `enabled`、自动检查开关开启、距上次检查 ≥ 24h 时执行；命中“跳过此版本”则静默；失败不打扰用户；每次尝试后都写入 `lastCheckAt`，避免离线时每次启动都打网络。
- `checkManually(): UpdateCheckOutcome`（suspend）：忽略 24h 节流与“跳过”，更新共享状态并返回结果，供“连接”页即时反馈：
  - 有更新 → `Available`，返回 `Found`
  - 无更新 → `UpToDate`，返回 `UpToDate`（“连接”页 Snackbar 提示，不弹窗）
  - 检查异常 → `Failed(info = null)`，返回 `Failure(message)`；Snackbar 提示，根弹窗不渲染
  - 下载/校验失败属于 `Failed(info != null)`，由根弹窗或“关于”区展示
- `download()`：下载到 `cacheDir/updates/`；先清理旧文件；流式写盘并计算 SHA-256；若存在 `.sha256` 资法则下载并比对，大小写不敏感；不匹配则删除并 `Failed("安装包校验失败")`；进度写入 `Downloading`；协程取消时删除半成品。
- `install()`：见 §11。
- `skipVersion(versionName)`：写入 DataStore，关闭弹窗并把状态复位为 `Idle`；下次自动检查不再提示该版本，手动检查仍可发现。
- `dismissDialog()` / `showDialog()`：用仅存在于内存的 `dismissedVersion` 控制根弹窗显隐。“稍后”调用前者，“关于”区的“查看”调用后者；进程重启后自动检查会再次提示，除非该版本已被跳过。
- `openReleasePage()`：浏览器打开 `UpdateConfig.RELEASES_URL`（仓库 Releases 页），作为检查失败或无 APK 资产时的兜底，不依赖 `UpdateInfo`。
- 进程被杀后下载状态不持久化：重新启动后视为 `Idle`，用户可重新检查下载（缓存文件残留由下次下载前清理）。

### 10.4 设置持久化

`SettingsStore` 新增：

- `autoUpdateCheck: Flow<Boolean>`，默认 `true`。
- `lastUpdateCheckAt: Flow<Long>`，默认 `0`。
- `skippedUpdateVersion: Flow<String?>`。
- 对应 setter；跳过版本传 `null` 时删除键。

### 10.5 依赖注入

- `AppModule` 增加 `@Provides`：`GitHubReleaseClient(okHttpClient)`。
- `UpdateManager` 用 `@Singleton @Inject constructor(...)` 直接注入。
- 不新增第三方库。

## 11. 安装

- Manifest 增加 `<uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES" />`。
- 使用 `FileProvider`（`androidx.core`，已在依赖中）：
  - `app/src/main/res/xml/file_paths.xml`：`<cache-path name="updates" path="updates/" />`。
  - provider authority：`${applicationId}.fileprovider`，`exported=false`，`grantUriPermissions=true`。
- 安装前检查 `packageManager.canRequestPackageInstalls()`（Android 8+）：
  - 未授权 → `ReadyToInstall(needsPermission = true)`，UI 说明原因并提供“去设置允许安装”，跳转 `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES`（带 `package:` URI）；若 OEM 不支持，回退到应用详情设置。
  - 已授权 → `Intent(ACTION_VIEW)` + `FileProvider` content URI + MIME `application/vnd.android.package-archive`，附加 `FLAG_GRANT_READ_URI_PERMISSION` 与 `FLAG_ACTIVITY_NEW_TASK`。
- 安装 APK 不存在（缓存被清）→ 回到 `Available`/提示重新下载。
- 系统安装器负责签名与 versionCode 校验；应用侧不尝试绕过。
- 安装通常会导致当前进程被终止，属预期行为。

## 12. UI

### 12.1 “连接”页新增“关于”区

位置：现有“缓存”区之后、页脚之前（`ServerScreen.kt`）。

- 版本行：`Tavernite <VERSION_NAME> (<VERSION_CODE>)`。
- 更新状态行（由 `UpdateManager.state` 派生）：
  - `Idle` / `UpToDate`：说明文字 + “检查更新”按钮（检查中显示进度圈并禁用）。
  - `Available`：`新版本 v0.2.0 可用` + “查看”按钮（调用 `showDialog()`）。
  - `Downloading`：百分比进度，按钮禁用。
  - `ReadyToInstall`：`v0.2.0 已下载` + “安装”按钮。
  - `Failed(info != null)`：错误摘要 + “重试”按钮。
- `SwitchRow`：“启动时自动检查更新”，绑定 `SettingsStore.autoUpdateCheck`；debug 构建下禁用并显示“调试构建不参与自动更新”。
- 文字按钮：“在 GitHub 查看 Releases”（始终可用，打开 `UpdateConfig.RELEASES_URL`）。
- 手动检查结果为 `UpToDate` 或 `Failure`（`Failed(info == null)`）时，用本页 Snackbar 提示，不弹全局弹窗；自动检查失败保持静默。

`ServerViewModel` 注入 `UpdateManager`，暴露状态与操作；`AppViewModel` 负责启动时触发 `autoCheckIfDue()`。

### 12.2 全局更新弹窗

新增 `feature/update/UpdateDialog.kt`，挂在 `TaverniteApp` 根部（所有 Tab 都能看到）：

- 显示条件：`Available` / `Downloading` / `ReadyToInstall` / `Failed(info != null)`。
- `Available`：标题“发现新版本 vX.Y.Z”，可滚动更新日志（纯文本），格式化大小；按钮“稍后”“跳过此版本”“下载并安装”。
- `Downloading`：`LinearProgressIndicator` + 百分比 + “取消”。
- `ReadyToInstall`：已下载提示；需要授权时按钮为“去允许安装”，否则“安装”。
- `Failed`：错误信息 + “重试”/“在 GitHub 打开”/“关闭”。
- “稍后”由 `UpdateManager.dismissedVersion`（仅内存）控制，只在当前进程内隐藏；下次启动仍会提示，除非“跳过此版本”。不使用 `rememberSaveable`。
- “跳过此版本”写入 DataStore 并把状态复位为 `Idle`；手动检查仍会显示该版本。
- `ReadyToInstall` / `Failed(info != null)` 被关闭后不自动重弹；APK 仍留在缓存中，“关于”区保留“安装”/“重试”入口。
- 下载中不可通过点外部/返回键关闭。

## 13. 启动检查

`AppViewModel.init` 在 `sync.ensureStarted()` 之后调用 `updateManager.autoCheckIfDue()`。仅 release 构建、自动检查开启、距上次 ≥ 24h 时执行；结果通过单例 `StateFlow` 驱动根弹窗。

## 14. 错误与边界情况

| 情况 | 行为 |
| --- | --- |
| 自动检查网络失败 | 静默，不改变界面；记录本次尝试时间 |
| 手动检查失败（网络/403/404/无 APK） | “连接”页 Snackbar 提示 + 常驻 GitHub Releases 入口；不弹全局弹窗 |
| Release 无 APK 资产 | 手动检查报错；自动检查静默 |
| SHA-256 不匹配 | 删除下载文件，报“安装包校验失败” |
| 用户拒绝未知来源安装 | 弹窗保持，提供设置入口；再次点安装时重新检查权限 |
| 下载完成前退出应用 | 半成品在下次下载前清理 |
| 已是最新 | 手动检查 Snackbar 提示；自动检查无提示 |
| 新版本被“跳过” | 自动检查不再提示；手动检查仍会显示 |
| 关闭“已下载/下载失败”弹窗 | 不自动重弹；“关于”区保留安装/重试入口 |
| tag 不在 main 历史上 | workflow 失败，不创建 Release |
| 新 versionCode 不高于 latest | workflow 失败，避免低版本抢占 latest |
| debug 构建 | 整个更新功能禁用并说明 |
| 仓库改名/转私有 | API 404，手动检查给出错误与浏览器入口；文档注明需同步常量 |

## 15. 安全

- 应用不内置任何 token；仓库公开。
- 只信任 GitHub API 返回的 HTTPS 资产地址，并限制 host 白名单。
- SHA-256 校验 + Android 安装器签名校验双重保障。
- 不记录 URL 之外的敏感信息。
- keystore 只存在于本地与 GitHub Secrets；丢失后无法覆盖升级，必须在文档中强调备份。

## 16. 测试计划

单元测试（`app/src/test/...`）：

- `UpdateMetadataTest`：tag 解析、versionCode 推导、资产名解析、语义化比较、非法输入。
- `GitHubReleaseClientTest`（MockWebServer，已有依赖）：正常 JSON → `UpdateInfo`；忽略非 APK 资产；无 APK 资产；403/404；资产 host 非法；字段缺失。
- 现有 45 项测试保持通过。

手工验收（写入 README）：

0. 已核实：仓库当前 0 个 tag、0 个 Release，且现有构建均为 debug（`com.stmobile.debug`，与 release 包名不同），因此首次 CI Release 不需要覆盖任何历史 release 安装，v0.1.0 从零开始即可。
1. 生成 keystore，配置 4 个 GitHub Secrets。
2. push tag `v0.1.0`，确认 Release 含 `Tavernite-0.1.0-100.apk` 与 `.sha256`。
3. 手机手动安装该 APK。
4. 再 push `v0.1.1`（同时验证 tag 必须在 main 上、versionCode 必须递增这两道门禁）。
5. 打开应用，确认自动/手动检查发现更新 → 下载 → 校验 → 系统安装器 → 覆盖安装成功且数据保留。
6. 确认“跳过此版本”“稍后”“自动检查开关”行为符合预期。

## 17. 文档与辅助脚本

- README 增加“发版与自动更新”一节：keystore 生成、`base64` 命令、secret 配置、打 tag 流程、本地 release 构建参数、签名/备份警告、debug 与 release 包名差异。
- 新增 `scripts/generate-keystore.sh`：交互式生成 `release.jks`、输出 base64 与下一步提示；脚本不写入仓库（`*.jks` 已忽略）。JDK 17 默认 PKCS12，keystore 密码与 key 密码必须相同，脚本只询问一次密码并同时用于 `-storepass` 与 `-keypass`。

## 18. 实施顺序

1. Gradle 版本注入 + 条件签名。
2. `release.yml` + keystore 脚本 + README 发版文档。
3. `core/update` 纯函数与单元测试（TDD）。
4. GitHub 客户端 + MockWebServer 测试。
5. `UpdateManager`、SettingsStore 扩展、DI。
6. Manifest / FileProvider / file_paths。
7. “连接”页“关于”区 + 全局更新弹窗 + 启动检查。
8. 全量 `:app:testDebugUnitTest`、`:app:assembleDebug`、`:app:lintDebug`。
9. 用户配置 secrets 后按 §16 做真机验收。

## 19. 留给实现者的决定

- 弹窗与“关于”区的具体排版、间距、文案微调（保持现有 Material 3 / Ink & Ember 风格）。
- 更新日志按纯文本渲染还是支持极简 Markdown（默认纯文本）。
- `formatBytes` 等小工具放在 `feature/common` 还是各自文件内。
- 具体错误文案与是否展示 HTTP 状态码。
- 单元测试 JSON 样例的具体构造方式。

## 20. 设计审查后敲定的决定

- 发布门禁：tag 必须指向 `main` 历史；新 `versionCode` 必须高于现有 latest 的版本号。
- 手动检查失败只在“连接”页 Snackbar 反馈；自动检查失败静默。根弹窗只渲染与具体更新包相关的状态。
- “稍后”只存在于内存，“跳过”持久化；“关于”区始终是已下载/失败状态的重进入口。
- 兜底链接使用仓库级 Releases 页常量，不依赖 `UpdateInfo`。
- 首次发布没有历史 release 安装基础（已核实 0 tag / 0 Release；debug 与 release 包名不同）。
