package app.ownapps.models

import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * Takes chosen files out of a model archive (sherpa-onnx ships many models only as .tar.bz2 on
 * GitHub). Only the listed members are written, under the names the catalog gives them, so a
 * path inside the archive can never write outside the model folder.
 */
internal object Archives {
    /** [onProgress] gets the bytes of the archive read so far. */
    fun extract(archive: File, dir: File, members: Map<String, String>, onProgress: (Long) -> Unit = {}) {
        val wanted = members.mapKeys { it.key.removePrefix("./") }
        val found = HashSet<String>()
        open(archive, onProgress).use { raw ->
            TarArchiveInputStream(raw).use { tar ->
                while (true) {
                    val entry = tar.nextEntry ?: break
                    if (!entry.isFile) continue
                    val path = entry.name.removePrefix("./")
                    val out = wanted[path] ?: continue
                    val part = File(dir, out + ModelInstaller.PART)
                    part.outputStream().use { tar.copyTo(it, 1 shl 16) }
                    val target = File(dir, out)
                    target.delete()
                    if (!part.renameTo(target)) throw IOException("Cannot write $out")
                    found += path
                }
            }
        }
        val missing = wanted.keys - found
        if (missing.isNotEmpty()) throw IOException("${archive.name} does not contain ${missing.joinToString()}")
    }

    private fun open(f: File, onProgress: (Long) -> Unit): InputStream {
        val input = BufferedInputStream(Counting(f.inputStream(), onProgress), 1 shl 16)
        return when {
            f.name.endsWith(".tar.bz2") || f.name.endsWith(".tbz2") -> BZip2CompressorInputStream(input)
            f.name.endsWith(".tar.gz") || f.name.endsWith(".tgz") -> GzipCompressorInputStream(input)
            f.name.endsWith(".tar") -> input
            else -> {
                input.close()
                throw IOException("Unknown archive type: ${f.name}")
            }
        }
    }

    /** Reports how much of the file has been read, at most every 4 MB. */
    private class Counting(input: InputStream, private val onProgress: (Long) -> Unit) : java.io.FilterInputStream(input) {
        private var read = 0L
        private var reported = 0L
        private fun add(n: Int) {
            if (n <= 0) return
            read += n
            if (read - reported >= 4L shl 20) { reported = read; onProgress(read) }
        }
        override fun read(): Int = super.read().also { if (it >= 0) add(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { add(it) }
    }
}