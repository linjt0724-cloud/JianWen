package com.ljt.news.data.update

import org.junit.Assert.*
import org.junit.Test

class StableUpdateTest {
    private val root = "https://github.com/linjt0724-cloud/JianWen/releases"
    private val installed = StableUpdate.Installed("com.ljt.news", 20, StableUpdate.CERT, 35)
    private val fixture = """{"schema":1,"channel":"stable","package":"com.ljt.news","versionCode":21,
        "versionName":"0.3.7","minSdk":26,"targetSdk":35,"signerSha256":"${StableUpdate.CERT}",
        "sha256":"${"b".repeat(64)}","previousApkSha256":"${"a".repeat(64)}","commit":"${"c".repeat(40)}","sizeBytes":1000,
        "tag":"v0.3.7","releaseUrl":"$root/tag/v0.3.7","apkUrl":"$root/download/v0.3.7/JianWen.apk"}"""
    @Test fun exactStableReleaseIsOffered() {
        assertEquals(StableUpdate.Result.Available("0.3.7", "$root/tag/v0.3.7"), StableUpdate.evaluate(fixture, installed))
    }
    @Test fun neverOffersAnOldOrUnsupportedVersion() {
        assertEquals(StableUpdate.Result.Current, StableUpdate.evaluate(fixture, installed.copy(versionCode = 21)))
        assertEquals(StableUpdate.Result.IncompatibleAndroid, StableUpdate.evaluate(fixture, installed.copy(sdk = 25)))
        for (i in listOf(installed.copy(signer = "b".repeat(64)), installed.copy(packageName = "com.ljt.news.paper"),
                         installed.copy(packageName = "com.ljt.news.candidate"))) {
            assertEquals(StableUpdate.Result.Unsupported, StableUpdate.evaluate(fixture, i))
        }
    }
    @Test fun malformedDifferentChannelAndUnexpectedUrlsFailClosed() {
        for (raw in listOf("{}", fixture.repeat(100), fixture.replace("stable", "paper"),
                           fixture.replace(StableUpdate.CERT, "b".repeat(64)), fixture.replace("JianWen.apk", "%2e%2e/test.apk"),
                           fixture.replace("$root/tag/v0.3.7", "$root/tag/v0.3.7?next=1"),
                           fixture.replace("https://github.com/", "https://github.com.example.test/"),
                           fixture.replace("\"versionCode\":21", "\"versionCode\":2147483648"))) {
            assertEquals(raw.take(80), StableUpdate.Result.Invalid, StableUpdate.evaluate(raw, installed))
        }
    }
}
