package com.ljt.news.data.update

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** Strict stable-channel discovery; this code does not download or install APKs. */
internal object StableUpdate {
    const val PACKAGE = "com.ljt.news"
    const val CERT = "194020865174a1f7747f581ec673d1504a84e7d3d34e69e6504a8daccfc97e8c"
    const val MANIFEST_URL = "https://raw.githubusercontent.com/linjt0724-cloud/JianWen/main/updates/stable.json"
    const val MAX_BYTES = 8 * 1024
    private const val RELEASE_ROOT = "https://github.com/linjt0724-cloud/JianWen/releases"
    private val HEX64 = Regex("[0-9a-f]{64}")
    private val HEX40 = Regex("[0-9a-f]{40}")
    private val VERSION = Regex("(?:0|[1-9][0-9]*)\\.(?:0|[1-9][0-9]*)\\.(?:0|[1-9][0-9]*)")
    private val APK_FILE = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,99}\\.apk")
    private val parser = Json { ignoreUnknownKeys = true }

    data class Installed(val packageName: String, val versionCode: Long, val signer: String, val sdk: Int)

    sealed interface Result {
        data object Unsupported : Result
        data object NotAvailable : Result
        data object Invalid : Result
        data object Current : Result
        data object IncompatibleAndroid : Result
        data class Available(val version: String, val releasePage: String) : Result
    }

    @Serializable
    private data class Manifest(
        val schema: Int, val channel: String, val `package`: String, val versionCode: Long,
        val versionName: String, val minSdk: Int, val targetSdk: Int, val signerSha256: String,
        val sha256: String, val sizeBytes: Long, val commit: String, val previousApkSha256: String,
        val tag: String, val releaseUrl: String, val apkUrl: String,
    )

    fun isStable(installed: Installed): Boolean =
        installed.packageName == PACKAGE && installed.signer == CERT && installed.versionCode > 0

    fun evaluate(raw: String, installed: Installed): Result {
        if (!isStable(installed)) return Result.Unsupported
        if (raw.length > MAX_BYTES || raw.toByteArray(Charsets.UTF_8).size > MAX_BYTES) return Result.Invalid
        val m = try {
            parser.decodeFromString<Manifest>(raw)
        } catch (_: SerializationException) {
            return Result.Invalid
        } catch (_: IllegalArgumentException) {
            return Result.Invalid
        }
        if (m.schema != 1 || m.channel != "stable" || m.`package` != installed.packageName ||
            m.signerSha256 != installed.signer || m.versionCode !in 1..Int.MAX_VALUE.toLong() ||
            !VERSION.matches(m.versionName) || m.tag != "v${m.versionName}" ||
            m.minSdk < 1 || m.targetSdk < m.minSdk ||
            m.sizeBytes !in 1..(100L * 1024 * 1024) ||
            !HEX64.matches(m.sha256) || !HEX64.matches(m.previousApkSha256) || !HEX40.matches(m.commit)
        ) return Result.Invalid

        val page = "$RELEASE_ROOT/tag/${m.tag}"
        val assetRoot = "$RELEASE_ROOT/download/${m.tag}/"
        if (m.releaseUrl != page || !m.apkUrl.startsWith(assetRoot) ||
            !APK_FILE.matches(m.apkUrl.removePrefix(assetRoot))
        ) return Result.Invalid
        if (m.versionCode <= installed.versionCode) return Result.Current
        if (m.minSdk > installed.sdk) return Result.IncompatibleAndroid
        return Result.Available(m.versionName, page)
    }
}
