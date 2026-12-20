package com.ljt.news.data.update

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object StableUpdateClient {
    @Suppress("DEPRECATION")
    fun identity(context: Context): StableUpdate.Installed? {
        val modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
        val flag = if (modern) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        return try {
            val p = context.packageManager.getPackageInfo(context.packageName, flag)
            val s = if (modern) p.signingInfo?.apkContentsSigners else p.signatures
            val sig = s?.singleOrNull() ?: return null
            val cert = MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            val code = if (modern) p.longVersionCode else p.versionCode.toLong()
            StableUpdate.Installed(p.packageName, code, cert, Build.VERSION.SDK_INT)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }

    suspend fun check(installed: StableUpdate.Installed): StableUpdate.Result = withContext(Dispatchers.IO) {
        if (!StableUpdate.isStable(installed)) return@withContext StableUpdate.Result.Unsupported
        try {
            val conn = URL(StableUpdate.MANIFEST_URL).openConnection() as HttpsURLConnection
            try {
                conn.connectTimeout = 5_000
                conn.readTimeout = 5_000
                conn.instanceFollowRedirects = false
                conn.useCaches = false
                conn.setRequestProperty("Accept", "application/json")
                when (conn.responseCode) {
                    HttpURLConnection.HTTP_OK -> {
                        if (conn.contentLengthLong > StableUpdate.MAX_BYTES) {
                            return@withContext StableUpdate.Result.Invalid
                        }
                        val bytes = conn.inputStream.use { input ->
                            val out = ByteArrayOutputStream()
                            val chunk = ByteArray(1024)
                            while (true) {
                                val n = input.read(chunk, 0, minOf(chunk.size, StableUpdate.MAX_BYTES + 1 - out.size()))
                                if (n < 0) break
                                out.write(chunk, 0, n)
                                if (out.size() > StableUpdate.MAX_BYTES) return@withContext StableUpdate.Result.Invalid
                            }
                            out.toByteArray()
                        }
                        StableUpdate.evaluate(bytes.toString(Charsets.UTF_8), installed)
                    }
                    HttpURLConnection.HTTP_NOT_FOUND -> StableUpdate.Result.NotAvailable
                    else -> StableUpdate.Result.Invalid
                }
            } finally {
                conn.disconnect()
            }
        } catch (_: IOException) {
            StableUpdate.Result.NotAvailable
        } catch (_: SecurityException) {
            StableUpdate.Result.NotAvailable
        }
    }
}
