package top.levitatemedia.renzo.hub.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import top.levitatemedia.renzo.hub.core.update.HubUpdateInstaller
import top.levitatemedia.renzo.hub.core.update.HubUpdateManifest
import top.levitatemedia.renzo.hub.core.update.HubUpdates
import top.levitatemedia.renzo.hub.core.update.JarPatcher
import java.io.File
import java.io.IOException
import java.util.Properties
import kotlin.system.exitProcess

/**
 * Windows install layout (tools/build-windows-exe.sh): RenzoHub.exe (launcher),
 * RenzoHub.jar, jre/, vlc/, runtime.txt. An update writes RenzoHub.jar.new and
 * restarts through the launcher, which swaps it in before starting Java.
 * The JRE or libVLC changing (or an install older than runtime.txt) needs the
 * full installer instead.
 */
object DesktopUpdater : HubUpdateInstaller {
    private val jar: File? = runCatching {
        File(DesktopUpdater::class.java.protectionDomain.codeSource.location.toURI())
    }.getOrNull()?.takeIf {
        it.name == "RenzoHub.jar" && File(it.parentFile, "RenzoHub.exe").isFile &&
            System.getProperty("os.name").startsWith("Windows")
    }

    override val currentVersionCode: Int = runCatching {
        Properties().apply {
            DesktopUpdater::class.java.getResourceAsStream("/hub-version.properties")!!.use { load(it) }
        }.getProperty("code").toInt()
    }.getOrDefault(Int.MAX_VALUE)

    /** Null outside an installed Windows build (a dev run has nothing to update). */
    val installer: HubUpdateInstaller? get() = if (jar != null) this else null

    override suspend fun install(m: HubUpdateManifest, progress: (Float) -> Unit) {
        val jar = jar ?: return
        val dir = jar.parentFile
        val runtime = File(dir, "runtime.txt").takeIf { it.isFile }?.readText()?.trim()
        val jarAsset = m.jar
        if (jarAsset == null || m.runtime == null || runtime != m.runtime) {
            val setup = m.setup ?: throw IOException("This release has no Windows installer")
            val exe = File(System.getProperty("java.io.tmpdir"), "RenzoHub-Setup-${m.versionName}.exe")
            HubUpdates.download(m, setup, exe, progress)
            // The installer closes this app itself before copying files.
            ProcessBuilder(exe.path).start()
            exitProcess(0)
        }
        val next = File(dir, "RenzoHub.jar.new")
        val patched = withContext(Dispatchers.IO) {
            JarPatcher.patch(jar, jarAsset.size, next, { from, to -> range(m.url(jarAsset), from, to) }, progress)
        }
        if (!patched) HubUpdates.download(m, jarAsset, next, progress)
        ProcessBuilder(File(dir, "RenzoHub.exe").path).directory(dir).start()
        exitProcess(0)
    }

    private fun range(url: String, from: Long, toExclusive: Long): ByteArray =
        HubUpdates.http.newCall(
            Request.Builder().url(url).header("Range", "bytes=$from-${toExclusive - 1}").build(),
        ).execute().use { r ->
            if (r.code != 206) throw IOException("The download server refused a partial download (HTTP ${r.code})")
            r.body!!.bytes().also {
                if (it.size.toLong() != toExclusive - from) throw IOException("Short download")
            }
        }
}
