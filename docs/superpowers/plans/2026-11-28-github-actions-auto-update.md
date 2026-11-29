# Tavernite GitHub Actions 自动更新 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 打 `v*` tag 时由 GitHub Actions 构建并发布签名 APK；release 版应用能检查、下载、校验并安装新版本。

**Architecture:** CI 从 tag 推导 `versionName` / `versionCode`，用 GitHub Secrets 中的 keystore 签名并创建 Release。应用内新增 `core/update`：GitHub Releases API 检查更新 → 下载到缓存 → SHA-256 校验 → FileProvider 交给系统安装器。更新状态集中在单例 `UpdateManager`，由“连接”页“关于”区和全局弹窗消费。

**Tech Stack:** Kotlin 2.0.21、Compose Material 3、Hilt、OkHttp 4.12、kotlinx.serialization、DataStore、JUnit 4、MockWebServer、GitHub Actions。

**Spec:** `docs/superpowers/specs/2026-11-28-github-actions-auto-update-design.md`

## Global Constraints

- 工具链：JDK 17、AGP 8.7.3、`compileSdk 35`、`minSdk 26`、`targetSdk 35`。
- 不新增第三方依赖；使用已有的 OkHttp、kotlinx.serialization、DataStore、Hilt、Compose。
- 版本契约：tag 形如 `vMAJOR.MINOR.PATCH`；`versionName = MAJOR.MINOR.PATCH`；`versionCode = MAJOR*10000 + MINOR*100 + PATCH`；MINOR、PATCH 必须 < 100。
- 资产契约：`Tavernite-<versionName>-<versionCode>.apk` 与同名 `.sha256`。
- 仓库坐标固定：owner `Jackiechen259`、repo `tavernite`、公开仓库、应用内不存 token。
- 只接受 `https://` 且 host 为 `github.com` 或 `*.githubusercontent.com` 的资产地址。
- 升级要求：release APK 必须使用固定 keystore 签名；debug 构建（`applicationId` 带 `.debug`）不参与自动更新。
- 自动检查最多每 24h 一次；手动检查忽略节流。
- UI 文案使用中文，沿用 Material 3 / Ink & Ember 现有风格；不新增字符串资源文件条目（现有 UI 均为内联中文）。
- 不绕过系统安装器，不申请系统级安装权限，不做静默安装。
- keystore、密码、token 永不写入仓库或 APK。
- 工作区已有大量与本功能无关的未提交改动。提交时只 `git add` 本任务列出的文件，**禁止 `git add -A` / `git add .`**。README 已有未提交改动，编辑时只做定点追加，不要覆盖。
- 只有用户明确授权提交时才执行各任务的 Commit 步骤；否则保留工作区改动并在任务结束时说明。

## Review Focus

1. **GitHub 返回的 tag / 资产名无法解析**：必须给出明确错误，不能崩溃、不能把坏数据当成可用更新。由 Task 4 的 client 测试覆盖。
2. **HTTP 403 / 404 / 5xx 与网络中断**：手动检查显示可读错误，自动检查保持静默，任何路径都不能崩溃。由 Task 4 的 client 测试覆盖。
3. **下载被截断、内容损坏或 SHA-256 不匹配**：删除半成品并允许重试，绝不把坏文件交给安装器。由 Task 5 的 downloader 测试覆盖。
4. **远端版本等于/低于当前版本，或资产 versionCode 偏低**：不提示更新，绝不诱导降级。由 Task 3 的 metadata 测试与 Task 4 的 client 测试覆盖。
5. **弹窗关闭语义**：“稍后”“跳过”与进程重启后不能意外重复弹出；已下载但未安装时必须有重新进入的入口。由 Task 6 的 policy 测试与 Task 11 的手工验收覆盖。

## File Structure

```text
.github/workflows/release.yml                  # tag 驱动的发布流水线
scripts/generate-keystore.sh                   # 一次性 keystore 生成辅助
app/build.gradle.kts                           # 版本属性注入 + 条件 release 签名
app/src/main/AndroidManifest.xml               # REQUEST_INSTALL_PACKAGES + FileProvider
app/src/main/res/xml/file_paths.xml            # FileProvider cache 路径

app/src/main/java/com/stmobile/core/update/
├── UpdateConfig.kt                            # 仓库坐标、API URL、节流常量
├── UpdateModels.kt                            # UpdateInfo / UpdateState / 结果与异常
├── UpdateMetadata.kt                          # 纯版本函数（可单测）
├── UpdateDialogPolicy.kt                      # 弹窗显隐纯函数（可单测）
├── GitHubReleaseClient.kt                     # Releases API 客户端
├── UpdateDownloader.kt                        # APK 下载 + SHA-256
├── UpdateInstaller.kt                         # FileProvider + 系统安装器
└── UpdateManager.kt                           # 单例状态机与编排

app/src/main/java/com/stmobile/core/settings/SettingsStore.kt   # 自动检查/上次检查/跳过版本
app/src/main/java/com/stmobile/di/AppModule.kt                  # GitHubReleaseClient provider
app/src/main/java/com/stmobile/AppViewModel.kt                  # 启动检查 + 弹窗动作
app/src/main/java/com/stmobile/TaverniteApp.kt                  # 挂载全局弹窗
app/src/main/java/com/stmobile/feature/server/ServerViewModel.kt # 关于区状态与动作
app/src/main/java/com/stmobile/feature/server/ServerScreen.kt    # 关于区 UI
app/src/main/java/com/stmobile/feature/common/Format.kt          # 共享 formatBytes
app/src/main/java/com/stmobile/feature/update/UpdateDialog.kt    # 全局更新弹窗

app/src/test/java/com/stmobile/core/update/
├── UpdateMetadataTest.kt
├── GitHubReleaseClientTest.kt
├── UpdateDownloaderTest.kt
└── UpdateDialogPolicyTest.kt

README.md                                      # 发版与自动更新文档
```

---

### Task 1: Gradle 版本注入与条件签名

**Files:**
- Modify: `app/build.gradle.kts`
- Create: `scripts/generate-keystore.sh`
- Test: 无自动化测试，使用 Gradle 构建验证

**Interfaces:**
- Consumes: 无。
- Produces: 可用 `-PversionName=<name> -PversionCode=<code>` 覆盖版本；四项签名参数齐全时 release 变体自动签名。

- [ ] **Step 1: 在 `app/build.gradle.kts` 顶部加入签名参数解析**

在 `plugins { ... }` 之前加入：

```kotlin
import java.util.Properties

val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

fun signingValue(envName: String, propName: String): String? =
    System.getenv(envName)?.takeIf { it.isNotBlank() }
        ?: keystoreProperties.getProperty(propName)?.takeIf { it.isNotBlank() }

val releaseStoreFile = signingValue("RELEASE_STORE_FILE", "storeFile")
val releaseStorePassword = signingValue("RELEASE_STORE_PASSWORD", "storePassword")
val releaseKeyAlias = signingValue("RELEASE_KEY_ALIAS", "keyAlias")
val releaseKeyPassword = signingValue("RELEASE_KEY_PASSWORD", "keyPassword")
val hasReleaseSigning = listOf(
    releaseStoreFile,
    releaseStorePassword,
    releaseKeyAlias,
    releaseKeyPassword
).all { !it.isNullOrBlank() }
```

- [ ] **Step 2: 替换 `defaultConfig` 中写死的版本号**

把：

```kotlin
versionCode = 1
versionName = "0.1.0"
```

替换为：

```kotlin
versionCode = project.providers.gradleProperty("versionCode").orNull?.toIntOrNull() ?: 1
versionName = project.providers.gradleProperty("versionName").orNull ?: "0.1.0"
```

- [ ] **Step 3: 在 `android { ... }` 内加入 signingConfigs 并绑定 release**

在 `buildTypes { ... }` 之前加入：

```kotlin
signingConfigs {
    if (hasReleaseSigning) {
        create("release") {
            storeFile = rootProject.file(releaseStoreFile!!)
            storePassword = releaseStorePassword
            keyAlias = releaseKeyAlias
            keyPassword = releaseKeyPassword
        }
    }
}
```

并把 `release { ... }` 的第一行改为：

```kotlin
signingConfig = signingConfigs.findByName("release")
```

- [ ] **Step 4: 创建 `scripts/generate-keystore.sh`**

```bash
#!/usr/bin/env bash
set -euo pipefail

alias_name="${1:-tavernite}"
out="${2:-release.jks}"

if [[ -e "$out" ]]; then
    echo "Refusing to overwrite existing $out" >&2
    exit 1
fi

read -r -s -p "Keystore password: " store_pass
echo

# JDK 17 defaults to PKCS12, which requires the key password to equal the
# store password. Use one password for both; a distinct -keypass would be
# silently ignored and break CI signing.
keytool -genkeypair -v -keystore "$out" -alias "$alias_name" \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$store_pass" -keypass "$store_pass" \
    -dname "CN=Tavernite, OU=Mobile, O=Tavernite, C=CN"

echo
echo "Keystore: $out (alias: $alias_name)"
echo "Base64 for the RELEASE_KEYSTORE_BASE64 secret:"
base64 < "$out" | tr -d '\n'
echo
echo
echo "Add these GitHub secrets:"
echo "  RELEASE_KEYSTORE_BASE64=<base64 above>"
echo "  RELEASE_STORE_PASSWORD=<keystore password>"
echo "  RELEASE_KEY_ALIAS=$alias_name"
echo "  RELEASE_KEY_PASSWORD=<same keystore password>"
echo
echo "Back up $out and both passwords. Losing them prevents in-place updates."
```

- [ ] **Step 5: 赋予脚本执行权限**

Run: `chmod +x scripts/generate-keystore.sh`
Expected: 无输出，`test -x scripts/generate-keystore.sh` 返回 0。

- [ ] **Step 6: 验证默认版本与构建**

Run: `./gradlew :app:assembleDebug`
Expected: `BUILD SUCCESSFUL`。

Run: `grep -E 'VERSION_NAME|VERSION_CODE' app/build/generated/source/buildConfig/debug/com/stmobile/BuildConfig.java`
Expected: 包含 `VERSION_NAME = "0.1.0"` 和 `VERSION_CODE = 1`。

- [ ] **Step 7: 验证 -P 版本注入**

Run: `./gradlew :app:assembleDebug -PversionName=9.9.9 -PversionCode=999`
Expected: `BUILD SUCCESSFUL`。

Run: `grep -E 'VERSION_NAME|VERSION_CODE' app/build/generated/source/buildConfig/debug/com/stmobile/BuildConfig.java`
Expected: 包含 `VERSION_NAME = "9.9.9"` 和 `VERSION_CODE = 999`。

- [ ] **Step 8: 验证条件签名（本地临时 keystore）**

Run:

```bash
rm -f /tmp/tavernite-test.jks
keytool -genkeypair -keystore /tmp/tavernite-test.jks -alias test \
  -keyalg RSA -keysize 2048 -validity 1 \
  -storepass testpass -keypass testpass -dname "CN=Test"
printf 'storeFile=/tmp/tavernite-test.jks\nstorePassword=testpass\nkeyAlias=test\nkeyPassword=testpass\n' > keystore.properties
./gradlew :app:assembleRelease
ls -l app/build/outputs/apk/release/app-release.apk
rm keystore.properties
```

Expected: `BUILD SUCCESSFUL`，且存在已签名的 `app-release.apk`（不是 `app-release-unsigned.apk`）。

- [ ] **Step 9: 恢复默认构建并确认未签名 release 仍可构建**

Run: `./gradlew :app:assembleDebug`
Expected: `BUILD SUCCESSFUL`。

- [ ] **Step 10: 提交（仅在用户授权提交时）**

```bash
git add app/build.gradle.kts scripts/generate-keystore.sh
git commit -m "build: inject version from tag and add conditional release signing"
```

---

### Task 2: GitHub Actions 发布流水线

**Files:**
- Create: `.github/workflows/release.yml`
- Modify: `README.md`（追加“发版”小节）
- Test: YAML 语法解析 + 人工核对（真实运行需要 Secrets）

**Interfaces:**
- Consumes: Task 1 的 `-PversionName` / `-PversionCode` 与签名环境变量。
- Produces: tag `vX.Y.Z` 自动发布 `Tavernite-X.Y.Z-<code>.apk` 与 `.sha256`。

> 前置检查：仓库中 `gradlew` 的提交模式必须是 `100755`。当前 HEAD 为 `100644`（工作区是仅模式变更），本任务需要执行 `git update-index --chmod=+x gradlew` 并把该模式变更纳入提交；否则 CI 在全新 checkout 上无法执行 `./gradlew`。

- [ ] **Step 1: 创建 `.github/workflows/release.yml`**

```yaml
name: Release

on:
  push:
    tags:
      - 'v*'

permissions:
  contents: write

concurrency:
  group: release
  cancel-in-progress: false

jobs:
  release:
    runs-on: ubuntu-latest
    steps:
      - name: Checkout
        uses: actions/checkout@v4
        with:
          fetch-depth: 0

      - name: Validate tag and derive version
        id: version
        shell: bash
        run: |
          set -euo pipefail
          tag="${GITHUB_REF_NAME}"
          if [[ ! "$tag" =~ ^v([0-9]+)\.([0-9]+)\.([0-9]+)$ ]]; then
            echo "::error::Tag '$tag' must look like vMAJOR.MINOR.PATCH"
            exit 1
          fi
          major="${BASH_REMATCH[1]}"
          minor="${BASH_REMATCH[2]}"
          patch="${BASH_REMATCH[3]}"
          if (( minor >= 100 || patch >= 100 )); then
            echo "::error::Minor and patch must be < 100 for the versionCode scheme"
            exit 1
          fi
          if (( major >= 2147 )); then
            echo "::error::Major too large for Android versionCode"
            exit 1
          fi
          version_name="$major.$minor.$patch"
          version_code=$((major * 10000 + minor * 100 + patch))
          echo "name=$version_name" >> "$GITHUB_OUTPUT"
          echo "code=$version_code" >> "$GITHUB_OUTPUT"
          echo "Releasing $version_name (versionCode $version_code)"

      - name: Ensure tag is on main
        shell: bash
        run: |
          set -euo pipefail
          git fetch --no-tags origin main
          if ! git merge-base --is-ancestor "$GITHUB_SHA" FETCH_HEAD; then
            echo "::error::Tag must point to a commit on main"
            exit 1
          fi

      - name: Ensure versionCode increases
        shell: bash
        env:
          GH_TOKEN: ${{ github.token }}
          NEW_CODE: ${{ steps.version.outputs.code }}
        run: |
          set -euo pipefail
          if ! latest_tag="$(gh api "repos/${GITHUB_REPOSITORY}/releases/latest" --jq .tag_name 2>/tmp/gh-release-error)"; then
            if grep -q "HTTP 404" /tmp/gh-release-error; then
              echo "No existing release; skipping monotonic check."
              exit 0
            fi
            echo "::error::Failed to query the latest release"
            cat /tmp/gh-release-error >&2
            exit 1
          fi
          if [[ ! "$latest_tag" =~ ^v([0-9]+)\.([0-9]+)\.([0-9]+)$ ]]; then
            echo "::error::Latest release tag '$latest_tag' is not semver"
            exit 1
          fi
          latest_code=$((BASH_REMATCH[1] * 10000 + BASH_REMATCH[2] * 100 + BASH_REMATCH[3]))
          if (( NEW_CODE <= latest_code )); then
            echo "::error::versionCode $NEW_CODE must be greater than latest release $latest_tag ($latest_code)"
            exit 1
          fi

      - name: Set up JDK
        uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: '17'

      - name: Set up Android SDK
        uses: android-actions/setup-android@v3

      - name: Set up Gradle
        uses: gradle/actions/setup-gradle@v4

      - name: Validate signing secrets
        shell: bash
        env:
          KEYSTORE_BASE64: ${{ secrets.RELEASE_KEYSTORE_BASE64 }}
          STORE_PASSWORD: ${{ secrets.RELEASE_STORE_PASSWORD }}
          KEY_ALIAS: ${{ secrets.RELEASE_KEY_ALIAS }}
          KEY_PASSWORD: ${{ secrets.RELEASE_KEY_PASSWORD }}
        run: |
          set -euo pipefail
          for name in KEYSTORE_BASE64 STORE_PASSWORD KEY_ALIAS KEY_PASSWORD; do
            if [[ -z "${!name}" ]]; then
              echo "::error::Missing GitHub secret for $name"
              exit 1
            fi
          done
          echo "$KEYSTORE_BASE64" | base64 -d > "$RUNNER_TEMP/release.jks"

      - name: Run unit tests
        run: ./gradlew :app:testDebugUnitTest --no-daemon

      - name: Build signed release APK
        env:
          RELEASE_STORE_FILE: ${{ runner.temp }}/release.jks
          RELEASE_STORE_PASSWORD: ${{ secrets.RELEASE_STORE_PASSWORD }}
          RELEASE_KEY_ALIAS: ${{ secrets.RELEASE_KEY_ALIAS }}
          RELEASE_KEY_PASSWORD: ${{ secrets.RELEASE_KEY_PASSWORD }}
        run: >
          ./gradlew :app:assembleRelease --no-daemon
          -PversionName=${{ steps.version.outputs.name }}
          -PversionCode=${{ steps.version.outputs.code }}

      - name: Prepare release assets
        shell: bash
        run: |
          set -euo pipefail
          mkdir -p dist
          name="Tavernite-${{ steps.version.outputs.name }}-${{ steps.version.outputs.code }}"
          cp app/build/outputs/apk/release/app-release.apk "dist/${name}.apk"
          (cd dist && sha256sum "${name}.apk" > "${name}.apk.sha256")

      - name: Create GitHub Release
        env:
          GH_TOKEN: ${{ github.token }}
        shell: bash
        run: |
          set -euo pipefail
          gh release create "$GITHUB_REF_NAME" dist/* \
            --title "Tavernite ${{ steps.version.outputs.name }}" \
            --generate-notes \
            --verify-tag
```

- [ ] **Step 2: 校验 YAML 语法**

Run: `python3 -c "import yaml; yaml.safe_load(open('.github/workflows/release.yml')); print('yaml ok')"`
Expected: `yaml ok`。

- [ ] **Step 3: 在 `README.md` 末尾追加“发版”小节**

追加内容（保留现有全部内容）：

````markdown
## 发版

1. 首次发版前生成并备份 release keystore：

   ```bash
   ./scripts/generate-keystore.sh
   ```

2. 在 GitHub 仓库 Settings → Secrets and variables → Actions 中添加：

   - `RELEASE_KEYSTORE_BASE64`：脚本输出的 base64
   - `RELEASE_STORE_PASSWORD`
   - `RELEASE_KEY_ALIAS`
   - `RELEASE_KEY_PASSWORD`（与 `RELEASE_STORE_PASSWORD` 相同；JDK 17 的 PKCS12 不支持独立 key password）

3. 在 `main` 上打 tag 并推送：

   ```bash
   git tag v0.1.0
   git push origin v0.1.0
   ```

4. workflow 会运行单元测试、构建签名 APK，并创建 GitHub Release，资产为
   `Tavernite-<版本>-<versionCode>.apk` 与 `.sha256`。

> keystore 与密码必须备份。丢失后已安装用户无法覆盖升级，只能卸载重装。
> 本地 release 构建：在根目录创建被 gitignore 的 `keystore.properties`，然后
> `./gradlew :app:assembleRelease -PversionName=0.1.1 -PversionCode=101`。
````

- [ ] **Step 4: 提交（仅在用户授权提交时）**

```bash
git add .github/workflows/release.yml README.md
git commit -m "ci: add tag-driven signed release workflow"
```

---

### Task 3: 更新模型、常量与版本元数据

**Files:**
- Create: `app/src/main/java/com/stmobile/core/update/UpdateConfig.kt`
- Create: `app/src/main/java/com/stmobile/core/update/UpdateModels.kt`
- Create: `app/src/main/java/com/stmobile/core/update/UpdateMetadata.kt`
- Test: `app/src/test/java/com/stmobile/core/update/UpdateMetadataTest.kt`

**Interfaces:**
- Consumes: 无。
- Produces:
  - `object UpdateConfig`：`OWNER`、`REPO`、`API_URL`、`RELEASES_URL`、`ASSET_PREFIX`、`CHECK_INTERVAL_MS`。
  - `data class UpdateInfo(versionName: String, versionCode: Int, notes: String, apkUrl: String, apkSize: Long, sha256Url: String?, releaseUrl: String)`
  - `sealed interface UpdateState { Idle, Checking, UpToDate, Available(info), Downloading(info, bytes, total), ReadyToInstall(info, apkPath, needsPermission), Failed(message, info?) }`
  - `sealed interface UpdateCheckOutcome { Found(info), UpToDate, Failure(message) }`
  - `class UpdateCheckException(message: String, cause: Throwable? = null)`
  - `class UpdateDownloadException(message: String, cause: Throwable? = null)`
  - `object UpdateMetadata`：`versionNameFromTag`、`versionCodeOf`、`compareVersions`、`versionCodeFromAssetName`、`isNewer`。

- [ ] **Step 1: 写失败测试**

创建 `app/src/test/java/com/stmobile/core/update/UpdateMetadataTest.kt`：

```kotlin
package com.stmobile.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateMetadataTest {

    @Test
    fun `strips v prefix and validates tag`() {
        assertEquals("0.2.0", UpdateMetadata.versionNameFromTag("v0.2.0"))
        assertEquals("0.2.0", UpdateMetadata.versionNameFromTag("0.2.0"))
        assertNull(UpdateMetadata.versionNameFromTag("v0.2"))
        assertNull(UpdateMetadata.versionNameFromTag("v0.2.0-beta1"))
    }

    @Test
    fun `derives version code from semver`() {
        assertEquals(100, UpdateMetadata.versionCodeOf("0.1.0"))
        assertEquals(200, UpdateMetadata.versionCodeOf("0.2.0"))
        assertEquals(10203, UpdateMetadata.versionCodeOf("1.2.3"))
    }

    @Test
    fun `rejects version components at or above one hundred`() {
        assertNull(UpdateMetadata.versionCodeOf("1.100.0"))
        assertNull(UpdateMetadata.versionCodeOf("1.2.100"))
        assertNull(UpdateMetadata.versionCodeOf("nope"))
    }

    @Test
    fun `extracts version code from asset name`() {
        assertEquals(200, UpdateMetadata.versionCodeFromAssetName("Tavernite-0.2.0-200.apk"))
        assertNull(UpdateMetadata.versionCodeFromAssetName("Tavernite-0.2.0-200.apk.sha256"))
        assertNull(UpdateMetadata.versionCodeFromAssetName("app-release.apk"))
    }

    @Test
    fun `compares semantic versions numerically`() {
        assertEquals(1, UpdateMetadata.compareVersions("0.10.0", "0.9.9"))
        assertEquals(0, UpdateMetadata.compareVersions("1.2.3", "1.2.3"))
        assertEquals(-1, UpdateMetadata.compareVersions("1.2.2", "1.2.3"))
    }

    @Test
    fun `treats equal or older versions as not newer`() {
        assertFalse(UpdateMetadata.isNewer("0.2.0", 200, "0.2.0", 200))
        assertFalse(UpdateMetadata.isNewer("0.1.9", 199, "0.2.0", 200))
        assertTrue(UpdateMetadata.isNewer("0.2.1", 201, "0.2.0", 200))
    }

    @Test
    fun `falls back to semantic comparison without asset code`() {
        assertTrue(UpdateMetadata.isNewer("0.2.1", null, "0.2.0", 200))
        assertFalse(UpdateMetadata.isNewer("0.1.9", null, "0.2.0", 200))
    }
}
```

- [ ] **Step 2: 运行测试，确认失败**

Run: `./gradlew :app:testDebugUnitTest --tests com.stmobile.core.update.UpdateMetadataTest`
Expected: 编译失败，提示 `UpdateMetadata` 未定义。

- [ ] **Step 3: 实现常量与模型**

`UpdateConfig.kt`：

```kotlin
package com.stmobile.core.update

object UpdateConfig {
    const val OWNER = "Jackiechen259"
    const val REPO = "tavernite"
    const val API_URL = "https://api.github.com/repos/$OWNER/$REPO/releases/latest"
    const val RELEASES_URL = "https://github.com/$OWNER/$REPO/releases"
    const val ASSET_PREFIX = "Tavernite-"
    const val CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L
}
```

`UpdateModels.kt`：

```kotlin
package com.stmobile.core.update

data class UpdateInfo(
    val versionName: String,
    val versionCode: Int,
    val notes: String,
    val apkUrl: String,
    val apkSize: Long,
    val sha256Url: String?,
    val releaseUrl: String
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

sealed interface UpdateCheckOutcome {
    data class Found(val info: UpdateInfo) : UpdateCheckOutcome
    data object UpToDate : UpdateCheckOutcome
    data class Failure(val message: String) : UpdateCheckOutcome
}

class UpdateCheckException(message: String, cause: Throwable? = null) : Exception(message, cause)

class UpdateDownloadException(message: String, cause: Throwable? = null) : Exception(message, cause)
```

- [ ] **Step 4: 实现 `UpdateMetadata`**

`UpdateMetadata.kt` 的行为：

- `versionNameFromTag(tag)`：trim 后去掉一个 `v` / `V` 前缀，要求匹配 `^\d+\.\d+\.\d+$`，返回去掉前缀的字符串，否则 `null`。
- `versionCodeOf(versionName)`：匹配同样正则；`minor`、`patch` 任一 ≥ 100 返回 `null`；否则返回 `major * 10000 + minor * 100 + patch`。
- `compareVersions(a, b)`：两者都先经 `versionNameFromTag` 解析；任一无效返回 `0`；逐段比较 major/minor/patch，返回 -1 / 0 / 1。
- `versionCodeFromAssetName(assetName)`：用 `Regex("-([0-9]+)\\.apk$")` 提取并 `toIntOrNull()`，否则 `null`。
- `isNewer(remoteVersionName, remoteVersionCode, currentVersionName, currentVersionCode)`：`remoteVersionCode != null` 时返回 `remoteVersionCode > currentVersionCode`；否则 `compareVersions(remoteVersionName, currentVersionName) > 0`。

- [ ] **Step 5: 运行测试，确认通过**

Run: `./gradlew :app:testDebugUnitTest --tests com.stmobile.core.update.UpdateMetadataTest`
Expected: `BUILD SUCCESSFUL`，7 个测试通过。

- [ ] **Step 6: 提交（仅在用户授权提交时）**

```bash
git add app/src/main/java/com/stmobile/core/update/UpdateConfig.kt \
        app/src/main/java/com/stmobile/core/update/UpdateModels.kt \
        app/src/main/java/com/stmobile/core/update/UpdateMetadata.kt \
        app/src/test/java/com/stmobile/core/update/UpdateMetadataTest.kt
git commit -m "feat(update): add version metadata and update state models"
```

---

### Task 4: GitHub Releases 客户端

**Files:**
- Create: `app/src/main/java/com/stmobile/core/update/GitHubReleaseClient.kt`
- Test: `app/src/test/java/com/stmobile/core/update/GitHubReleaseClientTest.kt`

**Interfaces:**
- Consumes: Task 3 的 `UpdateInfo`、`UpdateMetadata`、`UpdateCheckException`、`UpdateConfig`。
- Produces: `class GitHubReleaseClient(private val client: OkHttpClient, private val apiUrl: String = UpdateConfig.API_URL)`，方法 `suspend fun checkForUpdate(currentVersionName: String, currentVersionCode: Int): UpdateInfo?`（无更新返回 `null`，失败抛 `UpdateCheckException`）。

- [ ] **Step 1: 写失败测试**

创建 `app/src/test/java/com/stmobile/core/update/GitHubReleaseClientTest.kt`：

```kotlin
package com.stmobile.core.update

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GitHubReleaseClientTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun client() = GitHubReleaseClient(
        OkHttpClient(),
        server.url("/releases/latest").toString()
    )

    private fun releaseJson(
        tag: String = "v0.2.0",
        apkName: String = "Tavernite-0.2.0-200.apk",
        apkUrl: String = "https://github.com/Jackiechen259/tavernite/releases/download/v0.2.0/$apkName"
    ) = """
        {
          "tag_name": "$tag",
          "body": "Changes in this release",
          "html_url": "https://github.com/Jackiechen259/tavernite/releases/tag/$tag",
          "draft": false,
          "prerelease": false,
          "assets": [
            {"name": "$apkName", "browser_download_url": "$apkUrl", "size": 23000000},
            {"name": "$apkName.sha256", "browser_download_url": "$apkUrl.sha256", "size": 80}
          ]
        }
    """.trimIndent()

    @Test
    fun `parses release and selects apk asset`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody(releaseJson()))
        val info = client().checkForUpdate("0.1.0", 100)!!
        assertEquals("0.2.0", info.versionName)
        assertEquals(200, info.versionCode)
        assertEquals("Changes in this release", info.notes)
        assertEquals(23000000L, info.apkSize)
        assertEquals(
            "https://github.com/Jackiechen259/tavernite/releases/download/v0.2.0/Tavernite-0.2.0-200.apk",
            info.apkUrl
        )
        assertEquals(info.apkUrl + ".sha256", info.sha256Url)
    }

    @Test
    fun `returns null when remote is not newer`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody(releaseJson()))
        assertNull(client().checkForUpdate("0.2.0", 200))
    }

    @Test
    fun `falls back to tag version code when asset name lacks code`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody(releaseJson(apkName = "Tavernite.apk"))
        )
        val info = client().checkForUpdate("0.1.0", 100)!!
        assertEquals(200, info.versionCode)
    }

    @Test
    fun `fails when release has no apk asset`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"tag_name":"v0.2.0","body":"","html_url":"https://github.com/x/y/releases/tag/v0.2.0","assets":[]}"""
            )
        )
        val error = runCatching { client().checkForUpdate("0.1.0", 100) }.exceptionOrNull()
        assertTrue(error is UpdateCheckException)
        assertTrue(error!!.message!!.contains("APK"))
    }

    @Test
    fun `fails on unparseable tag`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody(releaseJson(tag = "release-latest"))
        )
        val error = runCatching { client().checkForUpdate("0.1.0", 100) }.exceptionOrNull()
        assertTrue(error is UpdateCheckException)
    }

    @Test
    fun `maps rate limit to friendly error`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(403))
        val error = runCatching { client().checkForUpdate("0.1.0", 100) }.exceptionOrNull()
        assertEquals("GitHub API 限流，请稍后再试", error?.message)
    }

    @Test
    fun `rejects untrusted asset url`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody(releaseJson(apkUrl = "http://evil.example/app.apk"))
        )
        val error = runCatching { client().checkForUpdate("0.1.0", 100) }.exceptionOrNull()
        assertTrue(error is UpdateCheckException)
    }
}
```

- [ ] **Step 2: 运行测试，确认失败**

Run: `./gradlew :app:testDebugUnitTest --tests com.stmobile.core.update.GitHubReleaseClientTest`
Expected: 编译失败，提示 `GitHubReleaseClient` 未定义。

- [ ] **Step 3: 实现客户端**

`GitHubReleaseClient.kt` 要求：

- 构造函数签名：`class GitHubReleaseClient(private val client: OkHttpClient, private val apiUrl: String = UpdateConfig.API_URL)`。
- `checkForUpdate` 用 `withContext(Dispatchers.IO)` 执行同步 OkHttp 调用，`response.use { ... }`。
- 请求头：`Accept: application/vnd.github+json`、`X-GitHub-Api-Version: 2022-11-28`、`User-Agent: Tavernite/<BuildConfig.VERSION_NAME>`。
- `Json { ignoreUnknownKeys = true }`；DTO 至少包含 `tag_name`、`body`、`html_url`、`assets[].name/browser_download_url/size`；JSON 解析失败包装为 `UpdateCheckException("GitHub 返回了无法解析的数据", e)`。
- HTTP 非 2xx：403 → `GitHub API 限流，请稍后再试`；404 → `找不到 Release，请检查网络或仓库地址`；其他 → `GitHub API 请求失败（HTTP <code>）`。
- tag 经 `UpdateMetadata.versionNameFromTag` 解析失败 → `UpdateCheckException("无法解析版本号：<tag>")`。
- 资产选择：优先 `name.startsWith(UpdateConfig.ASSET_PREFIX) && name.endsWith(".apk")`，否则任一 `endsWith(".apk")` 的资产；没有则 `UpdateCheckException("该版本没有可用的 APK 安装包")`。
- `apkUrl` 与 `sha256Url` 必须通过 `https` 且 host 为 `github.com` 或 `*.githubusercontent.com`，否则 `UpdateCheckException("安装包地址不受信任")`。
- `versionCode`：资产名解析优先，失败则用 tag 的 `versionCodeOf`，仍失败抛异常。
- `sha256Url`：资产中名字等于 `<apkName>.sha256` 的 URL，没有则 `null`。
- 用 `UpdateMetadata.isNewer(...)` 判断；不新于当前返回 `null`。
- 返回 `UpdateInfo(...)`。

- [ ] **Step 4: 运行测试，确认通过**

Run: `./gradlew :app:testDebugUnitTest --tests com.stmobile.core.update.GitHubReleaseClientTest`
Expected: `BUILD SUCCESSFUL`，7 个测试通过。

- [ ] **Step 5: 提交（仅在用户授权提交时）**

```bash
git add app/src/main/java/com/stmobile/core/update/GitHubReleaseClient.kt \
        app/src/test/java/com/stmobile/core/update/GitHubReleaseClientTest.kt
git commit -m "feat(update): add GitHub release client"
```

---

### Task 5: APK 下载与 SHA-256 校验

**Files:**
- Create: `app/src/main/java/com/stmobile/core/update/UpdateDownloader.kt`
- Test: `app/src/test/java/com/stmobile/core/update/UpdateDownloaderTest.kt`

**Interfaces:**
- Consumes: Task 3 的 `UpdateInfo`、`UpdateDownloadException`。
- Produces: `class UpdateDownloader @Inject constructor(private val client: OkHttpClient)`，方法 `suspend fun download(info: UpdateInfo, targetDir: File, onProgress: (bytes: Long, total: Long) -> Unit = { _, _ -> }): File`；失败抛 `UpdateDownloadException`。

- [ ] **Step 1: 写失败测试**

创建 `app/src/test/java/com/stmobile/core/update/UpdateDownloaderTest.kt`：

```kotlin
package com.stmobile.core.update

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

class UpdateDownloaderTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private val apkBytes = ByteArray(4096) { (it % 251).toByte() }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    private fun info(shaUrl: String?): UpdateInfo = UpdateInfo(
        versionName = "0.2.0",
        versionCode = 200,
        notes = "",
        apkUrl = server.url("/apk").toString(),
        apkSize = apkBytes.size.toLong(),
        sha256Url = shaUrl,
        releaseUrl = "https://github.com/Jackiechen259/tavernite/releases/tag/v0.2.0"
    )

    @Test
    fun `downloads apk and verifies sha256`() = runBlocking {
        server.enqueue(MockResponse().setBody(Buffer().write(apkBytes)))
        server.enqueue(MockResponse().setBody("${sha256(apkBytes)}  Tavernite-0.2.0-200.apk\n"))
        val dir = temp.newFolder("updates")
        var lastRead = 0L
        var lastTotal = 0L
        val file = UpdateDownloader(OkHttpClient()).download(
            info(server.url("/sha").toString()),
            dir
        ) { read, total ->
            lastRead = read
            lastTotal = total
        }
        assertArrayEquals(apkBytes, file.readBytes())
        assertEquals(apkBytes.size.toLong(), lastRead)
        assertEquals(apkBytes.size.toLong(), lastTotal)
        assertFalse(File(dir, "${file.name}.part").exists())
    }

    @Test
    fun `deletes file on sha mismatch`() = runBlocking {
        server.enqueue(MockResponse().setBody(Buffer().write(apkBytes)))
        server.enqueue(MockResponse().setBody("${"0".repeat(64)}  x.apk\n"))
        val dir = temp.newFolder("updates")
        val error = runCatching {
            UpdateDownloader(OkHttpClient()).download(info(server.url("/sha").toString()), dir)
        }.exceptionOrNull()
        assertTrue(error is UpdateDownloadException)
        assertTrue(dir.listFiles().isNullOrEmpty())
    }

    @Test
    fun `skips verification when no sha asset`() = runBlocking {
        server.enqueue(MockResponse().setBody(Buffer().write(apkBytes)))
        val dir = temp.newFolder("updates")
        val file = UpdateDownloader(OkHttpClient()).download(info(null), dir)
        assertArrayEquals(apkBytes, file.readBytes())
    }

    @Test
    fun `fails on http error`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(500))
        val dir = temp.newFolder("updates")
        val error = runCatching {
            UpdateDownloader(OkHttpClient()).download(info(null), dir)
        }.exceptionOrNull()
        assertTrue(error is UpdateDownloadException)
    }
}
```

- [ ] **Step 2: 运行测试，确认失败**

Run: `./gradlew :app:testDebugUnitTest --tests com.stmobile.core.update.UpdateDownloaderTest`
Expected: 编译失败，提示 `UpdateDownloader` 未定义。

- [ ] **Step 3: 实现下载器**

`UpdateDownloader.kt` 的行为：

- `download` 用 `withContext(Dispatchers.IO)`。
- `targetDir.mkdirs()`；下载前删除 `targetDir` 下已有文件。
- 目标文件：`File(targetDir, "Tavernite-${info.versionName}-${info.versionCode}.apk")`；先写到 `<target>.part`，校验通过后再改名为目标文件。
- 请求带 `User-Agent: Tavernite/<BuildConfig.VERSION_NAME>`；非 2xx 抛 `UpdateDownloadException("下载失败（HTTP <code>）")`。
- `total = response.body?.contentLength()?.takeIf { it > 0 } ?: info.apkSize`。
- 逐块写入 `FileOutputStream(part)`，同时 `MessageDigest.getInstance("SHA-256")` 更新，并回调 `onProgress(written, total)`。
- 若 `info.sha256Url != null`：GET 该 URL，取正文中第一个 64 位十六进制串；与摘要比较（忽略大小写）。请求失败、正文无摘要或不匹配 → 删除 `.part` 并抛 `UpdateDownloadException("安装包校验失败")` 或 `UpdateDownloadException("无法获取安装包校验文件")`。
- 校验通过后把 `.part` 改名为目标文件；改名失败同样清理并抛异常。
- 所有失败路径删除 `.part` 与目标文件；`CancellationException` 删除 `.part` 后原样抛出。

- [ ] **Step 4: 运行测试，确认通过**

Run: `./gradlew :app:testDebugUnitTest --tests com.stmobile.core.update.UpdateDownloaderTest`
Expected: `BUILD SUCCESSFUL`，4 个测试通过。

- [ ] **Step 5: 提交（仅在用户授权提交时）**

```bash
git add app/src/main/java/com/stmobile/core/update/UpdateDownloader.kt \
        app/src/test/java/com/stmobile/core/update/UpdateDownloaderTest.kt
git commit -m "feat(update): download and verify release apks"
```

---

### Task 6: 弹窗显隐策略

**Files:**
- Create: `app/src/main/java/com/stmobile/core/update/UpdateDialogPolicy.kt`
- Test: `app/src/test/java/com/stmobile/core/update/UpdateDialogPolicyTest.kt`

**Interfaces:**
- Consumes: Task 3 的 `UpdateState` / `UpdateInfo`。
- Produces:
  - `object UpdateDialogPolicy`，`fun updateInfo(state: UpdateState): UpdateInfo?`
  - `fun shouldShow(state: UpdateState, dismissedVersion: String?): Boolean`

- [ ] **Step 1: 写失败测试**

创建 `app/src/test/java/com/stmobile/core/update/UpdateDialogPolicyTest.kt`：

```kotlin
package com.stmobile.core.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateDialogPolicyTest {

    private val info = UpdateInfo(
        versionName = "0.2.0",
        versionCode = 200,
        notes = "",
        apkUrl = "https://github.com/x/y/releases/download/v0.2.0/a.apk",
        apkSize = 1,
        sha256Url = null,
        releaseUrl = "https://github.com/x/y/releases/tag/v0.2.0"
    )

    @Test
    fun `shows available update until dismissed`() {
        assertTrue(UpdateDialogPolicy.shouldShow(UpdateState.Available(info), null))
        assertFalse(UpdateDialogPolicy.shouldShow(UpdateState.Available(info), "0.2.0"))
        assertTrue(UpdateDialogPolicy.shouldShow(UpdateState.Available(info), "0.1.9"))
    }

    @Test
    fun `downloading always shows`() {
        assertTrue(
            UpdateDialogPolicy.shouldShow(
                UpdateState.Downloading(info, 1, 2),
                "0.2.0"
            )
        )
    }

    @Test
    fun `ready to install respects dismissal`() {
        assertTrue(
            UpdateDialogPolicy.shouldShow(
                UpdateState.ReadyToInstall(info, "/tmp/a.apk", false),
                null
            )
        )
        assertFalse(
            UpdateDialogPolicy.shouldShow(
                UpdateState.ReadyToInstall(info, "/tmp/a.apk", true),
                "0.2.0"
            )
        )
    }

    @Test
    fun `failed without info never shows`() {
        assertFalse(UpdateDialogPolicy.shouldShow(UpdateState.Failed("boom"), null))
        assertTrue(UpdateDialogPolicy.shouldShow(UpdateState.Failed("boom", info), null))
        assertFalse(UpdateDialogPolicy.shouldShow(UpdateState.Failed("boom", info), "0.2.0"))
    }

    @Test
    fun `passive states never show`() {
        assertFalse(UpdateDialogPolicy.shouldShow(UpdateState.Idle, null))
        assertFalse(UpdateDialogPolicy.shouldShow(UpdateState.Checking, null))
        assertFalse(UpdateDialogPolicy.shouldShow(UpdateState.UpToDate, null))
    }
}
```

- [ ] **Step 2: 运行测试，确认失败**

Run: `./gradlew :app:testDebugUnitTest --tests com.stmobile.core.update.UpdateDialogPolicyTest`
Expected: 编译失败，提示 `UpdateDialogPolicy` 未定义。

- [ ] **Step 3: 实现策略**

`UpdateDialogPolicy.kt`：

- `updateInfo(state)`：`Available` / `Downloading` / `ReadyToInstall` 返回其 `info`；`Failed` 返回 `info`（可能为 `null`）；其余返回 `null`。
- `shouldShow(state, dismissedVersion)`：`updateInfo` 为 `null` 返回 `false`；`Downloading` 恒为 `true`；其余返回 `dismissedVersion != info.versionName`。

- [ ] **Step 4: 运行测试，确认通过**

Run: `./gradlew :app:testDebugUnitTest --tests com.stmobile.core.update.UpdateDialogPolicyTest`
Expected: `BUILD SUCCESSFUL`，5 个测试通过。

- [ ] **Step 5: 提交（仅在用户授权提交时）**

```bash
git add app/src/main/java/com/stmobile/core/update/UpdateDialogPolicy.kt \
        app/src/test/java/com/stmobile/core/update/UpdateDialogPolicyTest.kt
git commit -m "feat(update): define update dialog visibility policy"
```

---

### Task 7: 设置项、安装器、Manifest 与 DI

**Files:**
- Modify: `app/src/main/java/com/stmobile/core/settings/SettingsStore.kt`
- Create: `app/src/main/java/com/stmobile/core/update/UpdateInstaller.kt`
- Modify: `app/src/main/AndroidManifest.xml`
- Create: `app/src/main/res/xml/file_paths.xml`
- Modify: `app/src/main/java/com/stmobile/di/AppModule.kt`
- Test: 构建验证（安装器与 DataStore 无 JVM 单测）

**Interfaces:**
- Consumes: Task 4 的 `GitHubReleaseClient`。
- Produces:
  - `SettingsStore.autoUpdateCheck: Flow<Boolean>`、`lastUpdateCheckAt: Flow<Long>`、`skippedUpdateVersion: Flow<String?>`；`suspend setAutoUpdateCheck(Boolean)`、`suspend setLastUpdateCheckAt(Long)`、`suspend setSkippedUpdateVersion(String?)`。
  - `class UpdateInstaller @Inject constructor(@ApplicationContext context: Context)`：`canInstallPackages(): Boolean`、`openUnknownSourcesSettings()`、`install(apk: File): Boolean`。
  - Hilt 可注入 `GitHubReleaseClient`。

- [ ] **Step 1: 扩展 `SettingsStore`**

在 `Keys` 内加入：

```kotlin
val AUTO_UPDATE_CHECK = booleanPreferencesKey("auto_update_check")
val LAST_UPDATE_CHECK_AT = longPreferencesKey("last_update_check_at")
val SKIPPED_UPDATE_VERSION = stringPreferencesKey("skipped_update_version")
```

新增 import `androidx.datastore.preferences.core.longPreferencesKey`。

新增 Flow 与 setter：

```kotlin
val autoUpdateCheck: Flow<Boolean> = context.settingsDataStore.data.map {
    it[Keys.AUTO_UPDATE_CHECK] ?: true
}

val lastUpdateCheckAt: Flow<Long> = context.settingsDataStore.data.map {
    it[Keys.LAST_UPDATE_CHECK_AT] ?: 0L
}

val skippedUpdateVersion: Flow<String?> = context.settingsDataStore.data.map {
    it[Keys.SKIPPED_UPDATE_VERSION]
}

suspend fun setAutoUpdateCheck(enabled: Boolean) = context.settingsDataStore.edit {
    it[Keys.AUTO_UPDATE_CHECK] = enabled
}

suspend fun setLastUpdateCheckAt(value: Long) = context.settingsDataStore.edit {
    it[Keys.LAST_UPDATE_CHECK_AT] = value
}

suspend fun setSkippedUpdateVersion(version: String?) = context.settingsDataStore.edit { prefs ->
    if (version == null) prefs.remove(Keys.SKIPPED_UPDATE_VERSION)
    else prefs[Keys.SKIPPED_UPDATE_VERSION] = version
}
```

- [ ] **Step 2: 创建 `UpdateInstaller`**

要求：

- `@Singleton class UpdateInstaller @Inject constructor(@ApplicationContext private val context: Context)`。
- `canInstallPackages()`：`context.packageManager.canRequestPackageInstalls()`。
- `openUnknownSourcesSettings()`：先尝试 `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES` + `package:<packageName>`，`FLAG_ACTIVITY_NEW_TASK`；失败回退到 `Settings.ACTION_APPLICATION_DETAILS_SETTINGS` + 同样的 package URI；两者都失败则静默返回，由 UI 保持 `needsPermission = true`。
- `install(apk)`：文件不存在返回 `false`；用 `FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.fileprovider", apk)`；`Intent(ACTION_VIEW)`、MIME `application/vnd.android.package-archive`、`FLAG_GRANT_READ_URI_PERMISSION or FLAG_ACTIVITY_NEW_TASK`；`startActivity` 成功返回 `true`，`ActivityNotFoundException` 等返回 `false`。

- [ ] **Step 3: 更新 Manifest**

在 `<manifest>` 下加入：

```xml
<uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES" />
```

在 `<application>` 内加入：

```xml
<provider
    android:name="androidx.core.content.FileProvider"
    android:authorities="${applicationId}.fileprovider"
    android:exported="false"
    android:grantUriPermissions="true">
    <meta-data
        android:name="android.support.FILE_PROVIDER_PATHS"
        android:resource="@xml/file_paths" />
</provider>
```

创建 `app/src/main/res/xml/file_paths.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<paths>
    <cache-path name="updates" path="updates/" />
</paths>
```

- [ ] **Step 4: 在 `AppModule` 中提供客户端**

加入：

```kotlin
@Provides
@Singleton
fun provideGitHubReleaseClient(okHttpClient: OkHttpClient): GitHubReleaseClient =
    GitHubReleaseClient(okHttpClient)
```

并 import `com.stmobile.core.update.GitHubReleaseClient`。

- [ ] **Step 5: 构建验证**

Run: `./gradlew :app:assembleDebug`
Expected: `BUILD SUCCESSFUL`。

- [ ] **Step 6: 提交（仅在用户授权提交时）**

```bash
git add app/src/main/java/com/stmobile/core/settings/SettingsStore.kt \
        app/src/main/java/com/stmobile/core/update/UpdateInstaller.kt \
        app/src/main/AndroidManifest.xml \
        app/src/main/res/xml/file_paths.xml \
        app/src/main/java/com/stmobile/di/AppModule.kt
git commit -m "feat(update): add settings, installer permission flow and file provider"
```

---

### Task 8: `UpdateManager` 与启动检查

**Files:**
- Create: `app/src/main/java/com/stmobile/core/update/UpdateManager.kt`
- Modify: `app/src/main/java/com/stmobile/AppViewModel.kt`
- Test: 构建验证（Android 相关状态机由 Task 6 纯函数与 Task 11 手工验收覆盖）

**Interfaces:**
- Consumes: Task 4/5/6/7 的 `GitHubReleaseClient`、`UpdateDownloader`、`UpdateInstaller`、`SettingsStore`、`UpdateDialogPolicy`。
- Produces:
  - `@Singleton class UpdateManager @Inject constructor(...)`。
  - `val enabled: Boolean`、`val state: StateFlow<UpdateState>`、`val dismissedVersion: StateFlow<String?>`。
  - `suspend fun autoCheckIfDue()`、`suspend fun checkManually(): UpdateCheckOutcome`。
  - `fun download()`、`fun cancelDownload()`、`fun install()`、`fun skipVersion(versionName: String)`、`fun dismissDialog()`、`fun showDialog()`、`fun openReleasePage()`、`fun setAutoUpdateCheck(enabled: Boolean)`。
  - `AppViewModel` 暴露 `updateState`、`updateDismissedVersion` 及上述动作的委托方法。

- [ ] **Step 1: 实现 `UpdateManager`**

构造函数：

```kotlin
@Singleton
class UpdateManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: GitHubReleaseClient,
    private val downloader: UpdateDownloader,
    private val installer: UpdateInstaller,
    private val settings: SettingsStore
)
```

行为要求：

- `enabled = !BuildConfig.DEBUG`；`enabled == false` 时 `autoCheckIfDue()` 直接返回，`checkManually()` 返回 `UpdateCheckOutcome.Failure("调试构建不参与自动更新")`。
- 内部 `CoroutineScope(SupervisorJob() + Dispatchers.IO)` 用于下载与设置写入；`downloadJob: Job?` + `downloadLock` 保证同一时刻最多一个下载。
- `autoCheckIfDue()`：
  - 整个方法用 `runCatching` 包裹，DataStore 读取失败或网络异常都不得影响启动。
  - `settings.autoUpdateCheck.first()` 为 false → 返回。
  - `now - settings.lastUpdateCheckAt.first() < UpdateConfig.CHECK_INTERVAL_MS` → 返回。
  - 调 `checkInternal(manual = false)`；异常静默。
- `checkManually()`：调 `checkInternal(manual = true)` 并返回结果。
- `checkInternal(manual)`：用 `Mutex` 串行化。记录 `previous = state.value` 后设 `Checking`；调 `client.checkForUpdate(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)`：
  - `null` → `UpToDate`，返回 `UpdateCheckOutcome.UpToDate`。
  - 非空且 `!manual` 且 `settings.skippedUpdateVersion.first() == info.versionName` → `Idle`，返回 `UpToDate`。
  - 非空 → `dismissedVersion = null`，`Available(info)`，返回 `Found(info)`。
  - 捕获 `CancellationException`：若当前状态仍是 `Checking`，恢复 `previous`，再原样抛出；其他异常 → `Failed(message)`，返回 `Failure(message)`。
  - `finally` 中用 `runCatching` 写 `settings.setLastUpdateCheckAt(System.currentTimeMillis())`。
- `download()`：从 `UpdateDialogPolicy.updateInfo(state.value)` 取 `info`，无则返回。在 `downloadLock` 内检查 `downloadJob == null`（不能只看 `isActive`，取消中的旧 job 仍未结束），然后创建 job、保存引用并启动：
  - job 内捕获自身 `Job`（`coroutineContext[Job]`）；所有状态写入和进度回调先确认 `downloadJob === self`。
  - 设 `Downloading(info, 0, info.apkSize)`。
  - 调 `downloader.download(info, File(context.cacheDir, "updates"))`，进度回调更新 `Downloading`。
  - 成功 → `ReadyToInstall(info, apk.absolutePath, needsPermission = !installer.canInstallPackages())`。
  - `CancellationException` → 若仍是当前 job，`Available(info)` 后重新抛出。
  - 其他异常 → 若仍是当前 job，`Failed(message, info)`。
  - `finally` 在 `downloadLock` 内仅当 `downloadJob === self` 时清空。
- `cancelDownload()`：在锁内取 `downloadJob` 并 `cancel()`；不要在此处清空引用或直接改状态，由 job 的取消分支复位。
- `install()`：仅在 `ReadyToInstall` 时执行；APK 不存在 → `Available(info)`；`!installer.canInstallPackages()` → 更新为 `needsPermission = true` 并调 `openUnknownSourcesSettings()`；否则调 `installer.install(apk)`，失败 → `Failed("无法启动系统安装器", info)`。
- `skipVersion(versionName)`：`scope.launch { runCatching { settings.setSkippedUpdateVersion(versionName) } }`；`state = Idle`；`dismissedVersion = null`。
- `dismissDialog()`：`dismissedVersion = UpdateDialogPolicy.updateInfo(state.value)?.versionName`。
- `showDialog()`：`dismissedVersion = null`。
- `openReleasePage()`：`Intent(ACTION_VIEW, Uri.parse(UpdateConfig.RELEASES_URL))` + `FLAG_ACTIVITY_NEW_TASK`，`runCatching` 包裹。
- `setAutoUpdateCheck(enabled)`：`scope.launch { runCatching { settings.setAutoUpdateCheck(enabled) } }`。

- [ ] **Step 2: 扩展 `AppViewModel`**

- 构造函数注入 `private val updates: UpdateManager`。
- `init` 中新增 `viewModelScope.launch { updates.autoCheckIfDue() }`。
- 暴露：

```kotlin
val updateState: StateFlow<UpdateState> = updates.state
val updateDismissedVersion: StateFlow<String?> = updates.dismissedVersion

fun dismissUpdateDialog() = updates.dismissDialog()
fun downloadUpdate() = updates.download()
fun cancelUpdateDownload() = updates.cancelDownload()
fun installUpdate() = updates.install()
fun skipUpdateVersion(versionName: String) = updates.skipVersion(versionName)
fun openUpdateReleasePage() = updates.openReleasePage()
```

- 增加对应 import（`UpdateManager`、`UpdateState`）。

- [ ] **Step 3: 构建验证**

Run: `./gradlew :app:assembleDebug`
Expected: `BUILD SUCCESSFUL`。

- [ ] **Step 4: 提交（仅在用户授权提交时）**

```bash
git add app/src/main/java/com/stmobile/core/update/UpdateManager.kt \
        app/src/main/java/com/stmobile/AppViewModel.kt
git commit -m "feat(update): orchestrate update checks, downloads and installs"
```

---

### Task 9: “连接”页“关于”区

**Files:**
- Create: `app/src/main/java/com/stmobile/feature/common/Format.kt`
- Modify: `app/src/main/java/com/stmobile/feature/server/ServerViewModel.kt`
- Modify: `app/src/main/java/com/stmobile/feature/server/ServerScreen.kt`
- Test: 构建验证 + Task 11 手工验收

**Interfaces:**
- Consumes: Task 8 的 `UpdateManager`、Task 3 的 `UpdateState` / `UpdateCheckOutcome`。
- Produces:
  - `fun formatBytes(bytes: Long): String`（`feature/common/Format.kt`，供 Task 10 复用）。
  - `ServerUiState.updateState: UpdateState`、`ServerUiState.autoUpdateCheck: Boolean`。
  - `ServerViewModel` 方法：`checkForUpdate()`、`setAutoUpdateCheck(Boolean)`、`openUpdateDialog()`、`downloadUpdate()`、`installUpdate()`、`retryUpdateDownload()`、`openUpdateReleasePage()`。

- [ ] **Step 1: 扩展 `ServerUiState` 与 `ServerViewModel`**

- `ServerUiState` 增加 `val updateState: UpdateState = UpdateState.Idle`、`val autoUpdateCheck: Boolean = true`。
- 构造函数注入 `private val updates: UpdateManager`。
- `init` 增加两个收集器：`updates.state` → `updateState`；`settings.autoUpdateCheck` → `autoUpdateCheck`。
- 新增方法：

```kotlin
fun checkForUpdate() {
    viewModelScope.launch {
        when (val outcome = updates.checkManually()) {
            is UpdateCheckOutcome.UpToDate ->
                _state.update { it.copy(message = "已是最新版本") }
            is UpdateCheckOutcome.Failure ->
                _state.update { it.copy(message = outcome.message) }
            is UpdateCheckOutcome.Found -> Unit
        }
    }
}

fun setAutoUpdateCheck(enabled: Boolean) {
    viewModelScope.launch { settings.setAutoUpdateCheck(enabled) }
}

fun openUpdateDialog() = updates.showDialog()
fun downloadUpdate() = updates.download()
fun retryUpdateDownload() = updates.download()
fun installUpdate() = updates.install()
fun openUpdateReleasePage() = updates.openReleasePage()
```

- [ ] **Step 2: 提取共享 `formatBytes` 并加入“关于”区**

把 `ServerScreen.kt` 底部的 private `formatBytes` 移到 `feature/common/Format.kt`，改为顶层函数：

```kotlin
package com.stmobile.feature.common

fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> "${bytes / (1024L * 1024L)} MB"
    bytes >= 1024L -> "${bytes / 1024L} KB"
    else -> "$bytes B"
}
```

`ServerScreen.kt` 删除原 private 函数并 import `com.stmobile.feature.common.formatBytes`。

把“关于”区插入到 `HorizontalDivider(...)` 与页脚 `Text("Tavernite ...")` 之前。要求：

- 标题：`SectionTitle("关于")`。
- 卡片内第一行：`Tavernite ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})`。
- 根据 `state.updateState` 显示状态与动作：
  - `Idle` / `UpToDate`：说明文字 + `OutlinedButton("检查更新")` → `viewModel::checkForUpdate`。
  - `Checking`：`CircularProgressIndicator`（小尺寸）+ 禁用按钮。
  - `Available`：`新版本 v<versionName> 可用` + `TextButton("查看")` → `viewModel::openUpdateDialog`。
  - `Downloading`：`LinearProgressIndicator` + `下载中 <percent>%`。
  - `ReadyToInstall`：`v<versionName> 已下载` + `Button("安装")` → `viewModel::installUpdate`。
  - `Failed` 且 `info != null`：错误文字 + `TextButton("重试")` → `viewModel::retryUpdateDownload`。
  - `Failed` 且 `info == null`（检查失败）：与 `Idle`/`UpToDate` 相同的行（提示 + 可用的“检查更新”），不常驻错误文字；手动检查失败由 Snackbar 反馈，自动检查失败保持静默。
- debug 构建（`BuildConfig.DEBUG`）：显示“调试构建不参与自动更新”，不显示自动检查开关。
- release 构建：使用现有 `SwitchRow`：
  - 标题“启动时自动检查更新”，副标题“每天最多检查一次”，绑定 `state.autoUpdateCheck` 与 `viewModel::setAutoUpdateCheck`。
- 卡片底部：`TextButton("在 GitHub 查看 Releases")` → `viewModel::openUpdateReleasePage`。
- 百分比计算：`total > 0` 时 `(bytes * 100 / total).toInt().coerceIn(0, 100)`，否则显示不确定进度。

- [ ] **Step 3: 构建验证**

Run: `./gradlew :app:assembleDebug`
Expected: `BUILD SUCCESSFUL`。

- [ ] **Step 4: 提交（仅在用户授权提交时）**

```bash
git add app/src/main/java/com/stmobile/feature/common/Format.kt \
        app/src/main/java/com/stmobile/feature/server/ServerViewModel.kt \
        app/src/main/java/com/stmobile/feature/server/ServerScreen.kt
git commit -m "feat(update): add update section to connection settings"
```

---

### Task 10: 全局更新弹窗

**Files:**
- Create: `app/src/main/java/com/stmobile/feature/update/UpdateDialog.kt`
- Modify: `app/src/main/java/com/stmobile/TaverniteApp.kt`
- Test: 构建验证 + Task 11 手工验收

**Interfaces:**
- Consumes: Task 3 的 `UpdateState`、Task 6 的 `UpdateDialogPolicy`、Task 8 的 `AppViewModel` 动作、Task 9 的 `com.stmobile.feature.common.formatBytes`。
- Produces: `@Composable fun UpdateDialog(state: UpdateState, dismissedVersion: String?, onDismiss, onDownload, onCancelDownload, onInstall, onSkip: (String) -> Unit, onRetry, onOpenReleasePage)`。

- [ ] **Step 1: 实现 `UpdateDialog`**

签名：

```kotlin
@Composable
fun UpdateDialog(
    state: UpdateState,
    dismissedVersion: String?,
    onDismiss: () -> Unit,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstall: () -> Unit,
    onSkip: (String) -> Unit,
    onRetry: () -> Unit,
    onOpenReleasePage: () -> Unit
)
```

要求：

- 第一行：`if (!UpdateDialogPolicy.shouldShow(state, dismissedVersion)) return`。
- 全部状态使用 Material 3 `AlertDialog`。
- `Available`：
  - 标题 `发现新版本 v${info.versionName}`。
  - 正文：更新日志（`info.notes.ifBlank { "该版本没有附带更新说明。" }`，限高 `heightIn(max = 240.dp)` + `verticalScroll`）+ `安装包 ${formatBytes(info.apkSize)}`。
  - confirm：`下载并安装` → `onDownload`。
  - dismiss：`稍后` → `onDismiss`。
  - 额外 `TextButton("跳过此版本")` → `onSkip(info.versionName)`；`TextButton("在 GitHub 查看")` → `onOpenReleasePage`。
- `Downloading`：
  - 标题 `正在下载 v${info.versionName}`；`LinearProgressIndicator`，`total > 0` 时传进度，否则不传；显示百分比。
  - dismiss：`取消` → `onCancelDownload`；`onDismissRequest = {}`，禁止点击外部/返回关闭。
- `ReadyToInstall`：
  - 标题 `v${info.versionName} 已下载`。
  - `needsPermission` 为 true 时正文提示“需要允许 Tavernite 安装未知应用”，confirm 按钮 `去允许安装`；否则正文提示“点击安装完成升级”，confirm 按钮 `安装`。两者都调 `onInstall`。
  - dismiss：`稍后` → `onDismiss`。
- `Failed` 且 `info != null`：
  - 标题 `更新失败`；正文为错误信息。
  - confirm：`重试` → `onRetry`；dismiss：`关闭` → `onDismiss`；额外 `TextButton("在 GitHub 打开")` → `onOpenReleasePage`。
- 使用 Task 9 的 `com.stmobile.feature.common.formatBytes`，不要在本文件重复实现。

- [ ] **Step 2: 在 `TaverniteApp` 挂载弹窗**

在 `TaverniteApp` 内收集：

```kotlin
val updateState by appViewModel.updateState.collectAsStateWithLifecycle()
val updateDismissedVersion by appViewModel.updateDismissedVersion.collectAsStateWithLifecycle()
```

在 `if (showExtensions) { ... }` 之后加入：

```kotlin
UpdateDialog(
    state = updateState,
    dismissedVersion = updateDismissedVersion,
    onDismiss = appViewModel::dismissUpdateDialog,
    onDownload = appViewModel::downloadUpdate,
    onCancelDownload = appViewModel::cancelUpdateDownload,
    onInstall = appViewModel::installUpdate,
    onSkip = appViewModel::skipUpdateVersion,
    onRetry = appViewModel::downloadUpdate,
    onOpenReleasePage = appViewModel::openUpdateReleasePage
)
```

- [ ] **Step 3: 构建验证**

Run: `./gradlew :app:assembleDebug`
Expected: `BUILD SUCCESSFUL`。

- [ ] **Step 4: 提交（仅在用户授权提交时）**

```bash
git add app/src/main/java/com/stmobile/feature/update/UpdateDialog.kt \
        app/src/main/java/com/stmobile/TaverniteApp.kt
git commit -m "feat(update): show global update dialog"
```

---

### Task 11: 文档、全量验证与手工验收

**Files:**
- Modify: `README.md`
- Test: 全量 Gradle 校验 + 手工验收清单

**Interfaces:**
- Consumes: 前 10 个任务的全部产物。
- Produces: 可执行的使用文档与验收记录；无代码接口。

- [ ] **Step 1: 在 `README.md` 追加“自动更新”小节**

内容至少覆盖：

- 检查时机：启动时每天最多一次 + “连接”页手动检查。
- 行为：显示更新日志 → 下载 → SHA-256 校验 → 系统安装器；首次安装需允许“安装未知应用”。
- “稍后”仅当前进程生效；“跳过此版本”持久化。
- release 与 debug 包名不同（`com.stmobile` vs `com.stmobile.debug`），debug 不参与更新。
- GitHub API 无需 token；若仓库转私有或改名，需要同步 `UpdateConfig`。
- 手工验收步骤：按 spec §16 的 0–6 步（首版无历史安装基础、v0.1.0 手动安装、v0.1.1 验证应用内升级、数据保留、跳过/稍后/开关行为）。
- 提醒：keystore 丢失会导致无法覆盖升级。

- [ ] **Step 2: 运行全量单元测试**

Run: `./gradlew :app:testDebugUnitTest`
Expected: `BUILD SUCCESSFUL`；原有 45 项 + 新增 metadata 7、client 13、downloader 5、policy 5，共 75 项通过（最终复审后 client/downloader 测试已补齐）。

- [ ] **Step 3: 构建 debug APK**

Run: `./gradlew :app:assembleDebug`
Expected: `BUILD SUCCESSFUL`，`app/build/outputs/apk/debug/app-debug.apk` 存在。

- [ ] **Step 4: 运行 lint**

Run: `./gradlew :app:lintDebug`
Expected: `BUILD SUCCESSFUL`，无 error。

- [ ] **Step 5: 校验 release 构建仍可配置（无 keystore 时未签名）**

Run: `./gradlew :app:assembleRelease`
Expected: `BUILD SUCCESSFUL`，产出 `app-release-unsigned.apk`；`keystore.properties` 不存在。

- [ ] **Step 6: 手工验收（需要用户配置 Secrets 并推送 tag，无法在本地完成）**

逐项确认：

1. 生成 keystore，添加 4 个 GitHub Secrets。
2. push `v0.1.0`，Release 含 `Tavernite-0.1.0-100.apk` 与 `.sha256`。
3. 手机手动安装 release APK。
4. push `v0.1.1`，确认 workflow 的 main 祖先检查与 versionCode 递增检查通过。
5. 应用内检查 → 下载 → 校验 → 系统安装器 → 覆盖安装成功，数据保留。
6. 验证“稍后”“跳过此版本”“自动检查开关”与“已下载未安装”的重进入口。

- [ ] **Step 7: 提交（仅在用户授权提交时）**

```bash
git add README.md
git commit -m "docs: document release pipeline and in-app updates"
```

---

## 自检记录

- **Spec 覆盖**：§8 发布流水线 → Task 2；§9 Gradle 签名/版本 → Task 1；§10 更新架构 → Task 3–8；§11 安装 → Task 7–8；§12 UI → Task 9–10；§13 启动检查 → Task 8；§14 错误边界 → Task 4–6 + Task 11；§15 安全 → Task 4（URL 白名单）、Task 5（SHA-256）、Global Constraints；§16 测试 → Task 3–6 + Task 11；§17 文档/脚本 → Task 1–2 + Task 11。
- **类型一致性**：`UpdateInfo`、`UpdateState`、`UpdateCheckOutcome`、`UpdateMetadata`、`UpdateDialogPolicy`、`UpdateManager` 的命名与签名在各任务间一致。
- **Review Focus 对应测试**：1、2、4 → Task 4；3 → Task 5；4 的版本比较 → Task 3；5 → Task 6 + Task 11 手工验收。
- **比例**：计划中的代码块以测试、签名/版本配置与 workflow 为主；UI 只给状态映射和接口，具体排版留给实现者。
