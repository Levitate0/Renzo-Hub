package top.levitatemedia.renzo.hub.core.update

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import top.levitatemedia.renzo.hub.core.HUB_USER_AGENT
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** hub-update.json, published with every Hub release (tools/hub-update-manifest.sh). */
@Serializable
data class HubUpdateManifest(
    val versionCode: Int,
    val versionName: String,
    val notes: String = "",
    /** Bundled JRE + libVLC of the Windows build; a change needs the full installer. */
    val runtime: String? = null,
    val apk: Asset? = null,
    val jar: Asset? = null,
    val setup: Asset? = null,
) {
    @Serializable
    data class Asset(val name: String, val sha256: String, val size: Long)

    fun url(a: Asset): String = "$RELEASES/download/v$versionName/${a.name}"
}

private const val RELEASES = "https://github.com/Levitate0/Renzo-Hub/releases"

/** What each platform does once the user says Update. */
interface HubUpdateInstaller {
    val currentVersionCode: Int
    /** Downloads and applies [m]; on success the app restarts or hands over to the system installer. */
    suspend fun install(m: HubUpdateManifest, progress: (Float) -> Unit)
}

object HubUpdates {
    val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .addInterceptor { it.proceed(it.request().newBuilder().header("User-Agent", HUB_USER_AGENT).build()) }
            .build()
    }
    private val json = Json { ignoreUnknownKeys = true }

    /** The latest release's manifest, or null when there is none (or no network). */
    suspend fun latest(): HubUpdateManifest? = withContext(Dispatchers.IO) {
        runCatching {
            http.newCall(Request.Builder().url("$RELEASES/latest/download/hub-update.json").build()).execute().use { r ->
                if (!r.isSuccessful) null else json.decodeFromString<HubUpdateManifest>(r.body!!.string())
            }
        }.getOrNull()
    }

    /** Downloads [a] to [dest], refusing anything whose sha256 differs from the manifest's. */
    suspend fun download(m: HubUpdateManifest, a: HubUpdateManifest.Asset, dest: File, progress: (Float) -> Unit) =
        withContext(Dispatchers.IO) {
            dest.parentFile?.mkdirs()
            val tmp = File(dest.path + ".part")
            val md = MessageDigest.getInstance("SHA-256")
            http.newCall(Request.Builder().url(m.url(a)).build()).execute().use { r ->
                if (!r.isSuccessful) throw IOException("Download failed (HTTP ${r.code})")
                r.body!!.byteStream().use { inp ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            val n = inp.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n); md.update(buf, 0, n)
                            done += n
                            progress((done.toFloat() / a.size).coerceIn(0f, 1f))
                        }
                    }
                }
            }
            if (md.digest().toHex() != a.sha256.lowercase()) {
                tmp.delete()
                throw IOException("The download was damaged (checksum mismatch). Try again.")
            }
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) throw IOException("Couldn't save the update")
        }
}

fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

private val Surface = Color(0xFF161616)
private val Accent = Color(0xFFE11D48)

/**
 * Asks once per launch when a newer release exists. Nothing is downloaded
 * unless the user presses Update; Later hides it until the next launch.
 */
@Composable
fun HubUpdatePrompt(installer: HubUpdateInstaller?) {
    if (installer == null) return
    var offer by remember { mutableStateOf<HubUpdateManifest?>(null) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        offer = HubUpdates.latest()?.takeIf { it.versionCode > installer.currentVersionCode }
    }
    val m = offer ?: return
    val working = progress != null && error == null
    AlertDialog(
        onDismissRequest = { if (!working) offer = null },
        containerColor = Surface,
        titleContentColor = Color.White,
        textContentColor = Color(0xFFCFCFCF),
        title = { Text(if (working) "Updating Renzo Hub…" else "Renzo Hub ${m.versionName} is available") },
        text = {
            Column {
                when {
                    error != null -> Text(error!!)
                    working -> {
                        Text("Downloading ${m.versionName}. The app restarts when it's done.")
                        LinearProgressIndicator(
                            progress = { progress ?: 0f },
                            color = Accent,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                    }
                    else -> {
                        Text("Do you want to update now?")
                        if (m.notes.isNotBlank()) {
                            Text(
                                m.notes.replace("**", "").trim(),
                                modifier = Modifier.padding(top = 12.dp).heightIn(max = 280.dp)
                                    .verticalScroll(rememberScrollState()),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (!working) {
                TextButton(
                    colors = ButtonDefaults.textButtonColors(contentColor = Accent),
                    onClick = {
                        error = null
                        progress = 0f
                        scope.launch {
                            try {
                                installer.install(m) { p -> progress = p }
                                // Android hands over to the system installer and keeps running.
                                offer = null
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                error = "The update failed: ${e.message ?: e::class.simpleName}"
                            }
                        }
                    },
                ) { Text(if (error != null) "Try again" else "Update") }
            }
        },
        dismissButton = {
            if (!working) {
                TextButton(
                    colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
                    onClick = { offer = null },
                ) { Text("Later") }
            }
        },
    )
}
