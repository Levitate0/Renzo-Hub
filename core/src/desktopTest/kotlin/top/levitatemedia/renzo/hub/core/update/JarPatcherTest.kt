package top.levitatemedia.renzo.hub.core.update

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.random.Random

class JarPatcherTest {
    private fun jar(f: File, entries: List<Pair<String, ByteArray>>) =
        ZipOutputStream(f.outputStream()).use { z ->
            for ((n, d) in entries) { z.putNextEntry(ZipEntry(n)); z.write(d); z.closeEntry() }
        }.let { f }

    private fun contents(f: File) = ZipFile(f).use { z ->
        z.entries().toList().map { it.name to z.getInputStream(it).readBytes() }
    }

    @Test
    fun onlyChangedEntriesAreFetchedAndTheResultMatchesTheNewJar() {
        val dir = createTempDirectory()
        val big = Random(1).nextBytes(400_000) // incompressible, unchanged
        val old = jar(File(dir, "old.jar"), listOf("META-INF/MANIFEST.MF" to "v1".toByteArray(), "lib/big.bin" to big,
            "app/A.class" to "old A".toByteArray(), "app/Gone.class" to "gone".toByteArray()))
        val new = jar(File(dir, "new.jar"), listOf("META-INF/MANIFEST.MF" to "v1".toByteArray(), "lib/big.bin" to big,
            "app/A.class" to "new A, longer".toByteArray(), "app/B.class" to "added".toByteArray()))
        val remote = new.readBytes()
        var fetched = 0L
        val out = File(dir, "out.jar")
        val ok = JarPatcher.patch(old, remote.size.toLong(), out, { a, b ->
            fetched += b - a
            remote.copyOfRange(a.toInt(), b.toInt())
        })
        assertTrue(ok)
        assertTrue("fetched $fetched of ${remote.size}", fetched < remote.size / 2)
        val want = contents(new)
        val got = contents(out)
        assertEquals(want.map { it.first }, got.map { it.first })
        want.zip(got).forEach { (w, g) -> assertArrayEquals(w.first, w.second, g.second) }
    }

    @Test
    fun mostlyChangedJarFallsBackToAFullDownload() {
        val dir = createTempDirectory()
        val old = jar(File(dir, "old.jar"), listOf("a" to Random(2).nextBytes(50_000)))
        val new = jar(File(dir, "new.jar"), listOf("a" to Random(3).nextBytes(50_000)))
        val remote = new.readBytes()
        val out = File(dir, "out.jar")
        assertFalse(JarPatcher.patch(old, remote.size.toLong(), out, { a, b -> remote.copyOfRange(a.toInt(), b.toInt()) }))
        assertFalse(out.exists())
    }

    private fun createTempDirectory() = kotlin.io.path.createTempDirectory("jarpatch").toFile().also { it.deleteOnExit() }
}
