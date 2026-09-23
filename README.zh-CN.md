# 简闻 JianWen

**本地优先的 Android AI 资讯阅读器。**

[English](./README.md) · [许可证](./LICENSE) · [隐私说明](./PRIVACY.md) · [贡献指南](./CONTRIBUTING.md)

---

## 下载

可在 [GitHub Releases](https://github.com/linjt0724-cloud/JianWen/releases/latest) 下载最新版 Android APK。

## 简闻是什么

简闻（JianWen）是一款 Android 资讯阅读器，把「数据留在本机」作为默认前提。它订阅
RSS / Atom 源，把文章存在手机里，并由**你自己配置的** AI 模型对已抓取的内容做摘要、
翻译和评分。

简闻没有账号体系，没有自建后端，也没有云同步。即使不配置 AI，简闻仍然是一个
完整可用的 RSS 阅读器；如果你配置了，应用会用你自己的密钥，直接访问你指定的
服务商。

简闻内置 **70 个资讯源**，覆盖科技、国际、AI、财经、体育、能源以及中文资讯；你也可以
通过 URL 添加任意 RSS / Atom 源，或用 OPML 文件导入订阅。

## 功能

### 阅读

- **RSS / Atom / RDF** — 标准源解析，另附 70 个精选内置源。大多数内置来源通过
  RSS / Atom / RDF 获取；少量公开来源由专用 Adapter 处理；微博 / 知乎热榜属于
  独立的热榜，不是 RSS。
- **今日精选** — 在时间流「全部资讯」之上，提供按重要度排序的「今日精选」视图。
- **只看重要** — 筛出评分认为重要的报道，其余内容不会被永久隐藏。
- **热点事件** — 报道同一事件的文章会被聚合成一个事件，读一份摘要，而不是十篇重复。
- **热榜** — 微博热搜、知乎热榜，按需刷新。
- **阅读页** — 净化后的正文视图，一键跳转原始来源。
- **收藏与历史** — 收藏夹与阅读历史，全部保存在本机。

### 关注

- **关注主题** — 订阅某个主题，跨所有资讯源收集相关文章。
- **关注来源** — 按源粒度订阅 / 退订，不依赖任何账号状态。
- **OPML 导入 / 导出** — 自由迁入迁出订阅列表。

### 搜索

- **全文搜索**，覆盖标题、译文、来源、摘要与正文，底层为 SQLite FTS4 索引。搜索完全
  在本机进行，只检索已经抓取到设备的文章。

### AI（可选，BYOK 自带密钥）

- 文章摘要、事件摘要、要点提炼、全文翻译、标题翻译、批量评分、每日简报、每周简报。
- 详见下方 [AI / BYOK](#ai--byok)。

### 语言

- **中英双语界面。** 默认跟随系统语言，也可以在设置中显式锁定「简体中文」或
  「English」。切换界面语言**不会**改写任何已存储的数据。

## AI / BYOK

简闻不提供任何自有 AI 服务。AI 能力采用 **BYOK（自带密钥）** 模式：

- 你在设置中填写 Base URL、模型名称与 API Key。
- 应用从你的设备**直接**请求该服务商的 **OpenAI 兼容 `/chat/completions`** 接口，
  中间没有简闻的服务器。
- 未配置服务商时，所有 AI 功能不可用，其余功能不受影响。简闻绝不会悄悄回退到某个
  内置的共享密钥。

为方便起见内置了以下预设（密钥仍需你自己填写）：

| 预设 | 默认模型 |
|---|---|
| 智谱 GLM | `glm-4.7-flash` |
| DeepSeek | `deepseek-chat` |
| SiliconFlow | `Qwen/Qwen2.5-7B-Instruct` |
| Moonshot Kimi | `moonshot-v1-8k` |
| 通义千问（DashScope） | `qwen-plus` |
| Google Gemini | `gemini-2.0-flash` |
| OpenRouter | `meta-llama/llama-3.3-70b-instruct:free` |

也可以添加任意其他 OpenAI 兼容端点作为自定义服务商。

**密钥处理。** API Key 使用 Android Keystore 中保存的密钥加密后存储在本地，只发送给你
自己配置的 Base URL。密钥不会被写入日志，也不会发送到其他任何地方。

## 隐私

简而言之：简闻本地优先，没有自己的账号。网络请求仅限于 [PRIVACY.md](./PRIVACY.md)
中描述的几类：抓取你订阅的源、热榜数据、你打开文章时的相关访问，以及——仅在你配置了
AI 的情况下——调用你的 AI 服务商。

它**不是**一个「完全不联网」的应用：读 RSS 本身就离不开网络。关于什么数据会在什么时机
离开设备，请在 [PRIVACY.md](./PRIVACY.md) 中查看准确描述。

## 截图

Screenshots coming soon.（截图即将补充。）

## 从源码构建

前置条件：

- JDK 17
- Android SDK（基于 API 35 编译；SDK 路径从 `ANDROID_HOME` / `ANDROID_SDK_ROOT`
  读取，或由本地、已被 git 忽略的 `local.properties` 提供）

```bash
git clone https://github.com/linjt0724-cloud/JianWen.git
cd JianWen

./gradlew :app:assembleDebug        # 构建 debug APK
./gradlew :app:testDebugUnitTest    # 单元测试
./gradlew :app:lintDebug            # 静态检查
```

Windows 下请使用 `gradlew.bat` 代替 `./gradlew`。

说明：

- 构建会把当前 git 短哈希写入 `BuildConfig.GIT_HASH`，便于识别任何一个已安装的包。若
  构建时 `git` 不可用，该值回退为 `unknown`，构建依然成功。
- debug 与 release 构建均使用本地 debug 签名，因此从全新克隆构建出的 release 包可以
  安装，但与别处获取的安装包之间不保证可覆盖升级。

## 支持的 Android 版本

| | |
|---|---|
| **最低支持** | Android 8.0（API 26） |
| **目标版本** | Android 15（API 35） |
| **编译 SDK** | API 35 |

## 技术栈

| 领域 | 选型 |
|---|---|
| 语言 | Kotlin 2.0.20 |
| 界面 | Jetpack Compose、Material 3 |
| 导航 | androidx.navigation-compose |
| 存储 | Room 2.6.1（SQLite，搜索使用 FTS4） |
| 后台任务 | WorkManager |
| 偏好设置 | Jetpack DataStore |
| 网络 | OkHttp、Retrofit、kotlinx.serialization |
| 源解析 | rssparser |
| HTML | jsoup |
| 图片 | Coil |
| 构建 | Gradle 8.10.2、Android Gradle Plugin 8.5.2、KSP |

第三方许可证信息见 [THIRD_PARTY_NOTICES.md](./THIRD_PARTY_NOTICES.md)。

## 参与贡献

欢迎提交缺陷修复、RSS 兼容性修复、翻译与文档改进。请先阅读
[CONTRIBUTING.md](./CONTRIBUTING.md)。本项目刻意保持较小范围，且「本地优先」的设计
原则不可妥协。

## 许可证

采用 Apache License 2.0，详见 [LICENSE](./LICENSE)。

第三方依赖各自遵循其许可证，见 [THIRD_PARTY_NOTICES.md](./THIRD_PARTY_NOTICES.md)。
