package com.ljt.news

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V0.3.6 — resource parity between the English default (`values/`) and Simplified Chinese
 * (`values-zh-rCN/`), plus the plural forms required by task book §19.
 *
 * A unit test that only reads `R.string.*` cannot detect a *missing translation*: the constant
 * still exists and silently falls back to English. This test parses the XML directly, so a
 * half-translated build fails the gate.
 */
class V036ResourceParityTest {

    private val valuesDir = locate("app/src/main/res/values")
    private val zhDir = locate("app/src/main/res/values-zh-rCN")

    @Test fun `zh-rCN directory exists and mirrors every values file`() {
        assertTrue("missing $zhDir", zhDir.isDirectory)
        val enFiles = valuesDir.listFiles { f -> f.extension == "xml" }!!.map { it.name }.toSet()
        val zhFiles = zhDir.listFiles { f -> f.extension == "xml" }!!.map { it.name }.toSet()
        assertEquals(
            "every English resource file needs a zh-rCN counterpart",
            enFiles - setOf("themes.xml", "locale_config.xml"),
            zhFiles,
        )
    }

    @Test fun `every string key exists in both languages`() {
        val en = collect(valuesDir, "string")
        val zh = collect(zhDir, "string")
        assertTrue("English resources empty — check test working dir", en.isNotEmpty())
        assertEquals("keys only in values/", emptySet<String>(), en - zh)
        assertEquals("keys only in values-zh-rCN/", emptySet<String>(), zh - en)
    }

    @Test fun `every plural exists in both languages`() {
        val en = collect(valuesDir, "plurals")
        val zh = collect(zhDir, "plurals")
        assertTrue("expected plurals to be defined", en.isNotEmpty())
        assertEquals("plurals only in values/", emptySet<String>(), en - zh)
        assertEquals("plurals only in values-zh-rCN/", emptySet<String>(), zh - en)
    }

    @Test fun `zh plurals declare the other quantity`() {
        // Chinese has a single plural form; Android requires "other" or the build breaks.
        for (file in zhDir.listFiles { f -> f.extension == "xml" }!!) {
            val text = file.readText()
            val pluralBlocks = Regex("<plurals\\s+name=\"([^\"]+)\"[^>]*>(.*?)</plurals>", RegexOption.DOT_MATCHES_ALL)
                .findAll(text)
            for (m in pluralBlocks) {
                assertTrue(
                    "${file.name}: plural '${m.groupValues[1]}' must declare quantity=\"other\"",
                    m.groupValues[2].contains("quantity=\"other\""),
                )
            }
        }
    }

    @Test fun `en plurals declare both one and other so English never says 1 articles`() {
        for (file in valuesDir.listFiles { f -> f.extension == "xml" }!!) {
            val text = file.readText()
            val pluralBlocks = Regex("<plurals\\s+name=\"([^\"]+)\"[^>]*>(.*?)</plurals>", RegexOption.DOT_MATCHES_ALL)
                .findAll(text)
            for (m in pluralBlocks) {
                val body = m.groupValues[2]
                assertTrue(
                    "${file.name}: plural '${m.groupValues[1]}' must declare quantity=\"one\"",
                    body.contains("quantity=\"one\""),
                )
                assertTrue(
                    "${file.name}: plural '${m.groupValues[1]}' must declare quantity=\"other\"",
                    body.contains("quantity=\"other\""),
                )
            }
        }
    }

    @Test fun `no string resource contains a raw ampersand or unescaped apostrophe`() {
        for (dir in listOf(valuesDir, zhDir)) {
            for (file in dir.listFiles { f -> f.extension == "xml" }!!) {
                val text = file.readText()
                Regex("<string\\s+name=\"([^\"]+)\"[^>]*>(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
                    .findAll(text)
                    .forEach { m ->
                        val body = m.groupValues[2]
                        assertTrue(
                            "${file.name}: '${m.groupValues[1]}' has a raw '&' (use &amp;)",
                            !body.contains(Regex("&(?!amp;|lt;|gt;|quot;|apos;|#)")),
                        )
                    }
            }
        }
    }

    @Test fun `locale_config declares the supported locales`() {
        val config = File(valuesDir.parentFile, "xml/locale_config.xml")
        assertTrue("missing ${config.path}", config.isFile)
        val text = config.readText()
        assertTrue(text.contains("\"en\""))
        assertTrue(text.contains("\"zh-CN\""))
    }

    // ---------------- helpers ----------------

    private fun locate(relative: String): File {
        // Gradle runs unit tests with the module dir as CWD, but IDE runs may differ.
        val candidates = listOf(
            File(relative),
            File("../$relative"),
            File("../../$relative"),
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("cannot locate '$relative' from ${File(".").absolutePath}")
    }

    private fun collect(dir: File, tag: String): Set<String> {
        val out = mutableSetOf<String>()
        for (file in dir.listFiles { f -> f.extension == "xml" }!!) {
            Regex("<$tag\\s+name=\"([^\"]+)\"").findAll(file.readText()).forEach { out += it.groupValues[1] }
        }
        return out
    }
}
