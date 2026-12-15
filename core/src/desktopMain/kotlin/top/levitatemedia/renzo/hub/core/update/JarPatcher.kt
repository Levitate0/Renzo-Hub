package top.levitatemedia.renzo.hub.core.update

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.Inflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Rebuilds the new release's jar from the installed one plus only the entries
 * that changed, fetched by HTTP range from the published jar. An entry is
 * reused when its name, CRC-32 and size match; every fetched entry is checked
 * against the CRC in the new jar's central directory.
 *
 * Returns false (nothing written) when patching would not save much or the jar
 * uses a layout this reader does not handle (zip64); the caller then downloads
 * the whole jar and checks its sha256.
 */
object JarPatcher {
    /** [fetch] returns bytes [from, toExclusive) of the remote jar of [remoteSize] bytes. */
    fun patch(
        installed: File,
        remoteSize: Long,
        out: File,
        fetch: (from: Long, toExclusive: Long) -> ByteArray,
        progress: (Float) -> Unit = {},
    ): Boolean {
        val tailLen = minOf(remoteSize, 65_557L)
        val tail = fetch(remoteSize - tailLen, remoteSize)
        val eocd = (tail.size - 22 downTo 0).firstOrNull { le(tail).getInt(it) == 0x06054b50 } ?: return false
        val tb = le(tail)
        val count = tb.getShort(eocd + 10).toInt() and 0xFFFF
        val cdSize = tb.getInt(eocd + 12).toLong() and 0xFFFFFFFFL
        val cdOffset = tb.getInt(eocd + 16).toLong() and 0xFFFFFFFFL
        if (count == 0xFFFF || cdOffset == 0xFFFFFFFFL) return false // zip64

        val cd = le(fetch(cdOffset, cdOffset + cdSize))
        val remote = ArrayList<Remote>(count)
        var p = 0
        repeat(count) {
            if (cd.getInt(p) != 0x02014b50) throw IOException("Bad central directory")
            val n = cd.getShort(p + 28).toInt() and 0xFFFF
            val x = cd.getShort(p + 30).toInt() and 0xFFFF
            val c = cd.getShort(p + 32).toInt() and 0xFFFF
            val name = ByteArray(n).also { cd.position(p + 46); cd.get(it) }.toString(Charsets.UTF_8)
            remote += Remote(
                name = name,
                method = cd.getShort(p + 10).toInt() and 0xFFFF,
                crc = cd.getInt(p + 16).toLong() and 0xFFFFFFFFL,
                csize = cd.getInt(p + 20).toLong() and 0xFFFFFFFFL,
                size = cd.getInt(p + 24).toLong() and 0xFFFFFFFFL,
                offset = cd.getInt(p + 42).toLong() and 0xFFFFFFFFL,
            )
            p += 46 + n + x + c
        }

        ZipFile(installed).use { old ->
            val have = HashMap<String, ZipEntry>()
            for (e in old.entries()) have[e.name] = e
            fun reusable(r: Remote) = have[r.name]?.let { it.crc == r.crc && it.size == r.size } == true
            val byOffset = remote.sortedBy { it.offset }
            val end = HashMap<Remote, Long>() // where each entry's local record ends
            byOffset.forEachIndexed { i, r -> end[r] = byOffset.getOrNull(i + 1)?.offset ?: cdOffset }
            val needed = byOffset.filter { !reusable(it) }
            val neededBytes = needed.sumOf { end[it]!! - it.offset }
            if (neededBytes > remoteSize * 6 / 10) return false

            // Neighbouring records in one request (gaps under 256 KB are fetched and discarded).
            val fetched = HashMap<String, ByteArray>()
            var done = 0L
            var i = 0
            while (i < needed.size) {
                var j = i
                while (j + 1 < needed.size && needed[j + 1].offset - end[needed[j]]!! < 256 * 1024) j++
                val from = needed[i].offset
                val to = end[needed[j]]!!
                val block = fetch(from, to)
                for (r in needed.subList(i, j + 1)) {
                    fetched[r.name] = inflate(block, (r.offset - from).toInt(), r)
                }
                done += to - from
                progress((done.toFloat() / neededBytes.coerceAtLeast(1)).coerceIn(0f, 1f))
                i = j + 1
            }

            val tmp = File(out.path + ".part")
            ZipOutputStream(tmp.outputStream().buffered()).use { zos ->
                for (r in remote) { // central-directory order: MANIFEST.MF stays first
                    val data = fetched[r.name] ?: old.getInputStream(have[r.name]!!).use { it.readBytes() }
                    val e = ZipEntry(r.name)
                    if (r.method == ZipEntry.STORED) {
                        e.method = ZipEntry.STORED
                        e.size = data.size.toLong(); e.compressedSize = data.size.toLong(); e.crc = r.crc
                    }
                    zos.putNextEntry(e)
                    zos.write(data)
                    zos.closeEntry()
                }
            }
            if (out.exists()) out.delete()
            if (!tmp.renameTo(out)) throw IOException("Couldn't save the update")
        }
        return true
    }

    private class Remote(val name: String, val method: Int, val crc: Long, val csize: Long, val size: Long, val offset: Long)

    private fun le(b: ByteArray) = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)

    private fun inflate(block: ByteArray, at: Int, r: Remote): ByteArray {
        val b = le(block)
        if (b.getInt(at) != 0x04034b50) throw IOException("Bad entry ${r.name}")
        val start = at + 30 + (b.getShort(at + 26).toInt() and 0xFFFF) + (b.getShort(at + 28).toInt() and 0xFFFF)
        val data = when (r.method) {
            ZipEntry.STORED -> block.copyOfRange(start, start + r.size.toInt())
            ZipEntry.DEFLATED -> {
                val inf = Inflater(true)
                try {
                    inf.setInput(block, start, r.csize.toInt())
                    val bos = ByteArrayOutputStream(r.size.toInt())
                    val buf = ByteArray(64 * 1024)
                    while (!inf.finished()) {
                        val n = inf.inflate(buf)
                        if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break
                        bos.write(buf, 0, n)
                    }
                    bos.toByteArray()
                } finally { inf.end() }
            }
            else -> throw IOException("Unsupported compression in ${r.name}")
        }
        val crc = CRC32().apply { update(data) }.value
        if (data.size.toLong() != r.size || crc != r.crc) throw IOException("Damaged entry ${r.name}")
        return data
    }
}
