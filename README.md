# JianWen

**Local-first AI-powered RSS and news reader for Android.**

[简体中文](./README.zh-CN.md) · [License](./LICENSE) · [Privacy](./PRIVACY.md) · [Contributing](./CONTRIBUTING.md)

---

## Download

Download the latest Android APK from [GitHub Releases](https://github.com/linjt0724-cloud/JianWen/releases/latest).

## What is JianWen

JianWen (简闻) is an Android news reader that treats your device as the primary
place your data lives. It subscribes to RSS and Atom feeds, keeps the articles
on the phone, and lets an AI model you configure yourself summarise, translate
and rate what you have fetched.

There is no JianWen account, no JianWen backend and no JianWen cloud sync. If you
never configure an AI provider, JianWen still works as a fully usable RSS
reader. If you do configure one, the app talks directly to that provider using
your own key.

JianWen ships with **70 built-in sources** across tech, world, AI, finance,
sports, energy and Chinese-language news, and you can add any RSS or Atom feed by
URL or import subscriptions from an OPML file.

## Features

### Reading

- **RSS / Atom / RDF** — standard feed parsing, plus 70 curated built-in
  sources. Most built-in sources are fetched through RSS / Atom / RDF; a small
  number of public sources use dedicated adapters, and the Weibo / Zhihu hot
  lists are separate trending lists rather than RSS.
- **Today Curated** — a ranked "Today's picks" view layered on top of the
  chronological "All news" feed.
- **Important only** — a filter that surfaces the stories the scorer considers
  significant, without hiding the rest permanently.
- **Trending events** — articles covering the same story are clustered into a
  single event, so you read one summary instead of ten duplicates.
- **Hot lists** — Weibo Trending and Zhihu Hot List, refreshed on demand.
- **Reader** — a cleaned-up article view, with the original source one tap away.
- **Bookmarks and history** — saved articles and read history, both local.

### Following

- **Topic follow** — follow a subject and collect articles across all your feeds.
- **Source follow** — subscribe and unsubscribe per feed; no global account state.
- **OPML import / export** — move your subscriptions in and out of the app.

### Search

- **Full-text search** over title, translation, source, summary and body,
  backed by a SQLite FTS4 index. Search runs entirely on the device, over
  articles already fetched.

### AI (optional, BYOK)

- Article summary, event summary, key points, full translation, title
  translation, batch rating, daily brief and weekly brief.
- See [AI / BYOK](#ai--byok) below.

### Language

- **Chinese and English UI.** Follows the system language, or pin
  简体中文 / English explicitly in Settings. Switching the UI language never
  rewrites stored data.

## AI / BYOK

JianWen has no AI service of its own. AI is **BYOK — bring your own key**.

- You enter a base URL, a model name and an API key in Settings.
- The app calls the provider's **OpenAI-compatible `/chat/completions`**
  endpoint directly from your device. There is no JianWen server in between.
- If no provider is configured, every AI feature is simply unavailable and the
  rest of the app keeps working. JianWen never falls back to a hidden shared key.

Presets are provided for convenience (you still supply your own key):

| Preset | Default model |
|---|---|
| Zhipu GLM | `glm-4.7-flash` |
| DeepSeek | `deepseek-chat` |
| SiliconFlow | `Qwen/Qwen2.5-7B-Instruct` |
| Moonshot Kimi | `moonshot-v1-8k` |
| Qwen (DashScope) | `qwen-plus` |
| Google Gemini | `gemini-2.0-flash` |
| OpenRouter | `meta-llama/llama-3.3-70b-instruct:free` |

Any other OpenAI-compatible endpoint can be added as a custom provider.

**Key handling.** The API key is encrypted at rest using a key held in the
Android Keystore, and is sent only to the base URL you configured. It is never
logged and never transmitted to anywhere else.

## Privacy

Short version: JianWen is local-first and has no account of its own. Network
traffic is limited to the categories described in [PRIVACY.md](./PRIVACY.md):
fetching the feeds you subscribed to, trending hot lists, article-related
access for the articles you open, and — only if you configured one — calling
your AI provider.

This is *not* an app that never touches the network. Reading RSS requires
network access by definition. See [PRIVACY.md](./PRIVACY.md) for the precise
list of what leaves the device and when.

## Screenshots

Screenshots coming soon.

## Build from source

Requirements:

- JDK 17
- Android SDK (compile against API 35; the SDK path is read from
  `ANDROID_HOME` / `ANDROID_SDK_ROOT`, or from a local, git-ignored
  `local.properties`)

```bash
git clone https://github.com/linjt0724-cloud/JianWen.git
cd JianWen

./gradlew :app:assembleDebug        # debug APK
./gradlew :app:testDebugUnitTest    # unit tests
./gradlew :app:lintDebug            # static analysis
```

On Windows use `gradlew.bat` instead of `./gradlew`.

Notes:

- The build embeds the current short git commit into `BuildConfig.GIT_HASH` so
  any installed build can be identified. If `git` is unavailable at build time
  the value falls back to `unknown`; the build still succeeds.
- Debug and release builds are both signed with the local debug keystore, so a
  release build from a fresh clone is installable but not upgrade-compatible
  with binaries from elsewhere.

## Supported Android version

| | |
|---|---|
| **Minimum** | Android 8.0 (API 26) |
| **Target** | Android 15 (API 35) |
| **Compile SDK** | API 35 |

## Tech stack

| Area | Choice |
|---|---|
| Language | Kotlin 2.0.20 |
| UI | Jetpack Compose, Material 3 |
| Navigation | androidx.navigation-compose |
| Storage | Room 2.6.1 (SQLite, FTS4 for search) |
| Background work | WorkManager |
| Preferences | Jetpack DataStore |
| Networking | OkHttp, Retrofit, kotlinx.serialization |
| Feed parsing | rssparser |
| HTML | jsoup |
| Images | Coil |
| Build | Gradle 8.10.2, Android Gradle Plugin 8.5.2, KSP |

Third-party licence information is listed in
[THIRD_PARTY_NOTICES.md](./THIRD_PARTY_NOTICES.md).

## Contributing

Bug fixes, RSS compatibility fixes, translations and documentation are welcome.
Please read [CONTRIBUTING.md](./CONTRIBUTING.md) first — the project keeps a
deliberately small scope, and the local-first design is not negotiable.

## License

Licensed under the Apache License, Version 2.0. See [LICENSE](./LICENSE).

Third-party dependencies carry their own licences; see
[THIRD_PARTY_NOTICES.md](./THIRD_PARTY_NOTICES.md).
