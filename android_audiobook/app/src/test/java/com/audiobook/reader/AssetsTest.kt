package com.audiobook.reader

import app.ownapps.models.Catalog
import app.ownapps.speech.KOKORO_VOICES
import app.ownapps.speech.LIGHT_VOICES
import com.audiobook.reader.tts.ModelVariant
import com.audiobook.reader.tts.VoiceSamples
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipFile

/** The built-in files (model catalog, voice samples, starter book) match the code. */
class AssetsTest {
    private val assets = File("src/main/assets")
    private val catalog = Catalog.parse(File(assets, "models.json").readText())
    private val ids = catalog.map { it.id }

    @Test
    fun everyVoiceHasItsModelInTheCatalog() {
        for (v in LIGHT_VOICES) assertTrue("${v.key} needs ${v.modelId}", v.modelId in ids)
        for (m in ModelVariant.entries) assertTrue("${m.key} missing", m.key in ids)
        assertTrue("pocket-tts" in ids)
        assertTrue("moonshine-tiny-en" in ids)
    }

    @Test
    fun noModelForAVoiceThatIsNotOffered() {
        val used = LIGHT_VOICES.map { it.modelId } + ModelVariant.entries.map { it.key } + listOf("pocket-tts", "moonshine-tiny-en")
        assertEquals(emptyList<String>(), ids - used.toSet())
    }

    @Test
    fun everyModelFileIsHttpsWithChecksum() {
        for (e in catalog) for (f in e.files) {
            assertTrue("${e.id}/${f.name} url", f.url.startsWith("https://"))
            assertTrue("${e.id}/${f.name} sha256", f.sha256?.length == 64)
            assertTrue("${e.id}/${f.name} size", f.size > 0)
        }
    }

    @Test
    fun samplesMatchTheVoices() {
        val expected = (KOKORO_VOICES.map { VoiceSamples.key(it) } + LIGHT_VOICES.map { VoiceSamples.key(it) }).map { "$it.mp3" }.toSet()
        val present = File(assets, "voice_samples").list()!!.toSet()
        assertEquals(expected, present)
        for (n in present) assertTrue("$n is empty", File(assets, "voice_samples/$n").length() > 20_000)
    }

    @Test
    fun starterBookIsAliceWithGutenbergLicence() {
        val f = File(assets, "books/alice.epub")
        assertTrue(f.isFile)
        ZipFile(f).use { z ->
            val text = z.entries().asSequence().filter { it.name.endsWith(".xhtml") || it.name.endsWith(".html") }
                .joinToString(" ") { z.getInputStream(it).reader().readText() }
            assertTrue("Alice text", "Alice was beginning to get very tired" in text)
            assertTrue("Gutenberg licence kept", "Project Gutenberg License" in text || "PROJECT GUTENBERG LICENSE" in text)
        }
    }
}
