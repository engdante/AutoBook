package app.ownapps.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CatalogTest {
    private fun one(file: String = """{"name":"a.gguf","url":"https://x/a.gguf","size":10,"sha256":"AB"}""", extra: String = "") =
        """{"schema":1,"models":[{"id":"bonsai-9b","version":"2.0","kind":"llm","label":"Bonsai","minRamMb":6000,"recRamMb":8000$extra,"files":[$file]}]}"""

    @Test
    fun parsesEntry() {
        val e = Catalog.parse(one()).single()
        assertEquals("bonsai-9b", e.id)
        assertEquals("2.0", e.version)
        assertEquals(6000, e.minRamMb)
        assertEquals("ab", e.files.single().sha256)
        assertEquals(10L, e.totalBytes)
        assertNull(e.licenseUrl)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsPathInFileName() {
        Catalog.parse(one(file = """{"name":"../evil","url":"https://x"}"""))
    }

    @Test
    fun parsesArchive() {
        val f = Catalog.parse(one(file = """{"name":"v.tar.bz2","url":"https://x","size":5,"sha256":"ab",
            "extract":{"v/model.onnx":"model.onnx","v/tokens.txt":"tokens.txt"}}""")).single().files.single()
        assertTrue(f.isArchive)
        assertEquals(setOf("model.onnx", "tokens.txt"), f.outputs.toSet())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsPathAsArchiveOutput() {
        Catalog.parse(one(file = """{"name":"v.tar.bz2","url":"https://x","extract":{"v/m":"../m"}}"""))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNewerSchema() {
        Catalog.parse("""{"schema":99,"models":[]}""")
    }

    @Test
    fun fitByRam() {
        val e = Catalog.parse(one()).single()
        assertEquals(Fit.NO, DeviceFit.of(e, 5000))
        assertEquals(Fit.SLOW, DeviceFit.of(e, 6000))
        assertEquals(Fit.GOOD, DeviceFit.of(e, 7600)) // an "8 GB" phone reports ~7.6 GB
        assertEquals(Fit.GOOD, DeviceFit.of(e, 0))
    }

    /** The catalogs that ship in the apps must parse and be fully filled in by tools/catalog_entry.py. */
    @Test
    fun shippedCatalogsAreComplete() {
        val root = File(System.getProperty("user.dir")!!).let { if (File(it, "core").isDirectory) it else it.parentFile!!.parentFile!! }
        val found = listOf(
            "android_audiobook/app/src/main/assets/models.json",
            "SampleGen Yo/app/src/main/assets/models.json",
        ).map { File(root, it) }.filter { it.isFile }
        assertTrue("no catalogs found from $root", found.isNotEmpty())
        for (f in found) for (e in Catalog.parse(f.readText())) for (file in e.files) {
            assertTrue("${f.path}: ${e.id}/${file.name} has no size", file.size > 0)
            assertEquals("${f.path}: ${e.id}/${file.name} sha256", 64, file.sha256?.length)
        }
    }
}
