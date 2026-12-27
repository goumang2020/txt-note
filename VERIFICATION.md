# 本地验证记录

日期：2026-10-03。构建主机：Apple Silicon macOS，JDK 21，Xcode 26.5。

| 检查 | 结果 |
| --- | --- |
| 原版文件 SHA-256 校验 | 79 / 79 一致 |
| 笔记仓库测试 | 15 项通过（含自动命名、稳定身份、主题持久化、备份恢复与旧数据兼容） |
| TXT / TSV 交换测试 | 5 项通过 |
| 文件存储与损坏恢复测试 | 2 项通过 |
| Compose 界面测试 | 10 项通过（含 Android 自动保存、两种返回、后台保存、重叠写入及失败保留） |
| 主题对比度测试 | 1 项通过（六种预设和自定义极端颜色） |
| macOS ARM64 DMG | 本机打包成功 |
| Android debug APK | 构建成功 |
| Android Release APK | 固定证书签名，R8 优化和资源压缩，签名验证通过且不可调试 |
| macOS `.app`（ARM64） | 构建成功，已启动并确认界面显示 |
| iOS 模拟器整包（ARM64） | Kotlin 框架、SwiftUI 入口及整包构建成功 |

界面测试覆盖中文和多行正文输入、通过编辑界面保存、全文搜索，以及桌面未保存修改的离开确认。Android 模式覆盖空白新建页返回、留空名称生成首句标题、编辑时自动保存、后台立即保存、保存失败保留正文和重叠写入不会丢失最新内容，以及恢复未命名草稿后连续保存保持单个笔记。

实际使用的构建命令：

```bash
source scripts/java-env.sh
./gradlew :androidApp:assembleDebug :composeApp:desktopTest :composeApp:createDistributable
./scripts/build-android-release.sh :composeApp:desktopTest
./scripts/verify-release-apk.sh androidApp/build/outputs/apk/release/androidApp-release.apk
./scripts/build-ios.sh
./gradlew -PdesktopOnly=true :composeApp:packageDmg
```

测试报告：`composeApp/build/reports/tests/desktopTest/index.html`。

共 33 项测试通过。原版 79 个文件的备份校验保持一致。

Android / iOS 尚未连接真机运行。本机没有可用的 iOS 模拟器运行时，iOS 验证为编译和链接整包，不包括模拟器启动。Windows / Linux 的本地运行未验证。

远端构建记录：[GitHub Actions](https://github.com/goumang2020/txt-note/actions)。标签触发的发布产物在 [GitHub Releases](https://github.com/goumang2020/txt-note/releases) 中提供 APK、ARM64 / Intel DMG 和 SHA-256 校验值。

## Markdown 工作台开发分支（2026-12-26）

使用 Linux、JDK 21、Gradle 8.14.3、Compose 的 Skia 离屏测试环境运行：

```sh
./gradlew -PdesktopOnly=true :composeApp:desktopTest
cd browser-extension && npm ci && npm test
```

| 检查 | 结果 |
| --- | --- |
| 桌面 Kotlin 编译、测试 | 42/42 通过 |
| 其中 Markdown 核心测试 | 4/4 通过 |
| 其中 Markdown UI（Ctrl 点击与返回、目录与反向引用、实际渲染图） | 3/3 通过 |
| 浏览器扩展自动化测试（真实 Readability/Turndown、模拟 Chrome API） | 9/9 通过 |

旧 TXT/TSV、恢复备份、文件存储、主题对比度及既有 Android 模式的 Compose 编辑测试全部通过。新增测试也验证导入重名、稳定内部引用恢复重映射，且不覆盖已有笔记。

真实 Chrome 工具栏端到端尚未通过环境验证：取得了 Chrome for Testing 159.0.8154.112，但启动进程创建所需 socket 被执行环境拒绝。扩展仅进行了 JSDOM + 模拟 API 验证。macOS 打包、Android/iOS 实机与跨平台文件选择器行为尚未在此分支验证。没有在真实笔记数据上运行。

### 紧凑界面反馈修订（2026-12-26）

全量桌面回归重新运行，42/42 项通过。实际 1440 × 900 Compose 离屏渲染确认左侧两栏宽度 144/218 dp；新增笔记行高度 ≤60 dp、搜索框高度 ≤36 dp 的断言通过。保持既有的 Markdown Ctrl/Command 点击、返回、目录、反向引用、TXT 和保存回归测试。网页剪藏源码未更改，沿用上一轮 9/9 测试结果。

### Android 模拟器发布门禁（开发中）

GitHub Actions 使用独立 .ci applicationId、API 35 x86_64、KVM 和实际 MainActivity，执行 Markdown 阅读/互链、系统返回、自动保存与 Activity 重建、Android ContentResolver 导入（只模拟外部文件选择器返回结果）。两项测试、三张截图及 XML 报告必须具备才通过；正式发布还需所有已有桌面、Android 构建、iOS 构建和剪藏测试通过。此处不预先声称云端设备测试成功，实际结果以本次 workflow 为准。

## Voice input v2.2.0 (2026-12-28)

Remote Linux / verified Temurin JDK 21 / Gradle 8.14.3: `./gradlew -PdesktopOnly=true :composeApp:desktopTest` passed 47/47 tests (including three voice core and two new Compose editor tests). Android ActivityResult and isolated autosave acceptance is gated by the CI emulator job; system speech accuracy and physical-device dictation have not been tested.
