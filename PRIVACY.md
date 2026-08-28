# Privacy

JianWen is a **local-first** news reader. This document describes, precisely,
what data the app stores, what network requests it makes, and when.

**This document describes JianWen as built from this source repository. If you
obtained the app from somewhere else, that build may behave differently.**

## The short version

- **Local-first.** Articles, subscriptions, settings, bookmarks and search
  indexes live in the app's private storage on your device.
- **No JianWen account.** The app never asks you to register, sign in, or
  provide an e-mail address or phone number.
- **No JianWen backend.** There is no server operated by the JianWen project.
  The app does not "phone home" — it sends nothing to the developers.
- **No JianWen cloud sync.** Nothing is uploaded to or downloaded from a
  JianWen-controlled service. Backing up or migrating your data is something
  you do yourself (for example via OPML export).
- **AI is BYOK (bring your own key).** AI features work only if you configure a
  provider yourself. There is no shared, built-in or fallback AI key.
- **API key stored locally using Android secure storage.** The key you enter is
  encrypted with an AES-256-GCM key held in the Android Keystore, and only the
  ciphertext is written to the app's local DataStore. The key is not logged and
  is sent only to the base URL you configured.

## What the app does NOT do

- It does not collect analytics, crash reports or usage statistics.
- It does not embed advertising or tracking SDKs.
- It does not read your contacts, location, microphone or camera.
- It does not request broad file or storage access. The app touches files only
  when you actively import or export an OPML file — through Android's system
  file picker, and limited to the file you explicitly select.
- It does not create a user profile about you and has nothing to sell.

## What data the app stores, and where

All of the following live in the app's private internal storage on your device:

- Subscribed feeds and topic/source follow settings
- Fetched articles (title, translated title, summary, body, images, timestamps)
- The full-text search index (SQLite FTS4) over that content
- Bookmarks and read history
- App settings, including your AI provider configuration
- Your AI API key, **encrypted** as described above

`android:allowBackup` is enabled in the manifest, which means Android's standard
platform backup mechanism may copy this app data to the backup location your
device is configured to use (typically your Google account backup on Pixel and
many other devices). This is an Android platform behaviour, not a JianWen
service. You can exclude the app from device backups in your system settings.

## Network requests the app makes

JianWen is a news reader; it uses the network. The `INTERNET` permission is
declared and required. Specifically, the app may contact:

1. **The RSS / Atom feeds you subscribe to** — to download new articles. This
   includes the 70 built-in sources if you keep them enabled.
2. **Trending-list endpoints** — for Weibo Trending and Zhihu Hot List data.
3. **Article-related hosts** — to load images shown in the article list and
   reader, and, when you tap an article, to open it in your system browser
   (JianWen contains no in-app browser; once you leave the app, that traffic is
   handled by your browser under its own privacy policy).
4. **Your configured AI provider** — but only if you have configured one. When
   an AI feature runs (summary, translation, rating, daily/weekly brief), the
   article text needed for that task is sent **directly from your device to the
   base URL you entered**. JianWen adds no intermediary server. Which provider
   you use, and what its own privacy practices are, is between you and that
   provider.

The app makes **no other** network requests. There is no telemetry endpoint.

## AI requests, in detail

- If no provider is configured, no AI request is ever made and AI features are
  simply unavailable.
- The API key travels only in the `Authorization: Bearer <key>` header of
  requests to the base URL you configured.
- Article content sent to the provider is limited to what the chosen task
  needs (for example, a title and body for a summary).
- The app does not send your subscription list, bookmarks, or any identifier
  that could be used to build a profile of you.

## Permissions

| Permission | Why |
|---|---|
| `INTERNET` | Fetch feeds, article images, hot lists; call your AI provider |
| `ACCESS_NETWORK_STATE` | Detect connectivity so refresh can wait for a network |
| `POST_NOTIFICATIONS` | Show the optional background-refresh notification (Android 13+) |

## Deleting your data

Uninstalling the app removes JianWen's local app data on the device: articles,
search index, settings and the encrypted key ciphertext. The Android Keystore
key is destroyed with it, so any leftover ciphertext cannot be decrypted
without that key.

However, if Android's platform backup (described above) previously saved a copy
of the app data, the lifecycle of that copy is governed by Android and by your
device's backup settings — not by uninstalling the app. You can manage or turn
off backups in your system settings.

## Changes to this document

If the app's behaviour changes, this document changes with it. Check the
repository history for the current wording.
