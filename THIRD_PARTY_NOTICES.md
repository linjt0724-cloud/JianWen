# Third-Party Notices

JianWen is licensed under the Apache License, Version 2.0 (see [LICENSE](./LICENSE)).
This document lists the third-party components JianWen depends on, together with
their versions and licences.

Versions below are the ones declared in [`gradle/libs.versions.toml`](./gradle/libs.versions.toml).
Compose artifact versions are those pinned by the Compose BOM (`2024.09.03`).
Licence information was taken from each dependency's published POM metadata.

## Runtime dependencies (shipped in the app)

| Dependency | Version | License |
|---|---|---|
| androidx.core:core-ktx | 1.13.1 | Apache License 2.0 |
| androidx.activity:activity-compose | 1.9.2 | Apache License 2.0 |
| androidx.lifecycle:lifecycle-runtime-compose | 2.8.6 | Apache License 2.0 |
| androidx.lifecycle:lifecycle-viewmodel-compose | 2.8.6 | Apache License 2.0 |
| androidx.compose:compose-bom (platform) | 2024.09.03 | Apache License 2.0 |
| androidx.compose.ui:ui | 1.7.3 | Apache License 2.0 |
| androidx.compose.ui:ui-tooling-preview | 1.7.3 | Apache License 2.0 |
| androidx.compose.material3:material3 | 1.3.0 | Apache License 2.0 |
| androidx.compose.material:material-icons-extended | 1.7.3 | Apache License 2.0 |
| androidx.navigation:navigation-compose | 2.8.1 | Apache License 2.0 |
| androidx.room:room-runtime | 2.6.1 | Apache License 2.0 |
| androidx.room:room-ktx | 2.6.1 | Apache License 2.0 |
| androidx.work:work-runtime-ktx | 2.9.1 | Apache License 2.0 |
| androidx.datastore:datastore-preferences | 1.1.1 | Apache License 2.0 |
| org.jetbrains.kotlinx:kotlinx-serialization-json | 1.7.3 | Apache License 2.0 |
| org.jetbrains.kotlinx:kotlinx-coroutines-android | 1.9.0 | Apache License 2.0 |
| com.squareup.retrofit2:retrofit | 2.11.0 | Apache License 2.0 |
| com.squareup.retrofit2:converter-kotlinx-serialization | 2.11.0 | Apache License 2.0 |
| com.squareup.okhttp3:okhttp | 4.12.0 | Apache License 2.0 |
| com.prof18.rssparser:rssparser | 6.0.10 | Apache License 2.0 |
| io.coil-kt:coil-compose | 2.7.0 | Apache License 2.0 |
| org.jsoup:jsoup | 1.18.1 | MIT License |

## Test-only dependencies (not shipped in release builds)

| Dependency | Version | License |
|---|---|---|
| junit:junit | 4.13.2 | Eclipse Public License 1.0 |
| com.squareup.okhttp3:mockwebserver | 4.12.0 | Apache License 2.0 |
| org.jetbrains.kotlinx:kotlinx-coroutines-test | 1.9.0 | Apache License 2.0 |
| androidx.compose.ui:ui-tooling | 1.7.3 | Apache License 2.0 |

## Build-time dependencies (not distributed with the app)

| Dependency | Version | License |
|---|---|---|
| Android Gradle Plugin | 8.5.2 | Apache License 2.0 |
| Kotlin Gradle Plugin (incl. Compose & Serialization plugins) | 2.0.20 | Apache License 2.0 |
| KSP (com.google.devtools.ksp) | 2.0.20-1.0.25 | Apache License 2.0 |
| androidx.room:room-compiler | 2.6.1 | Apache License 2.0 (bundles ANTLR, BSD licence) |
| Gradle | 8.10.2 | Apache License 2.0 |

## License audit summary

- **Copyleft components:** none. No GPL, LGPL or AGPL licensed component is
  used at runtime.
- **Strong copyleft in build tooling:** none.
- **Notable non-Apache licence:** `org.jsoup:jsoup` is MIT, and `junit:junit` is
  Eclipse Public License 1.0 (test scope only, never shipped in a release APK).
  Both are permissive and compatible with distributing JianWen under Apache 2.0.
- **`androidx.room:room-compiler`** declares a second BSD licence entry covering
  the ANTLR runtime it bundles. This is a build-time annotation processor; it is
  not distributed with the app.
- **Conclusion:** no licence conflict identified. Apache License 2.0 is
  appropriate for JianWen.

## Full license texts

- Apache License 2.0 — <https://www.apache.org/licenses/LICENSE-2.0.txt>
- MIT License (jsoup) — <https://jsoup.org/license>
- Eclipse Public License 1.0 — <https://www.eclipse.org/legal/epl-v10.html>
- ANTLR BSD licence — <https://www.antlr.org/license.html>
