package top.levitatemedia.renzo.hub

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import top.levitatemedia.renzo.hub.core.update.HubUpdateInstaller
import top.levitatemedia.renzo.hub.core.update.HubUpdateManifest
import top.levitatemedia.renzo.hub.core.update.HubUpdates
import java.io.File
import java.io.IOException

/**
 * Downloads the release APK (sha256-checked) and opens the system installer,
 * which asks the user again and only accepts an APK signed with this app's key.
 */
class AndroidUpdater(private val context: Context) : HubUpdateInstaller {
    override val currentVersionCode: Int = context.packageManager
        .getPackageInfo(context.packageName, 0)
        .let { if (Build.VERSION.SDK_INT >= 28) it.longVersionCode.toInt() else @Suppress("DEPRECATION") it.versionCode }

    override suspend fun install(m: HubUpdateManifest, progress: (Float) -> Unit) {
        val apk = m.apk ?: throw IOException("This release has no Android app")
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            throw IOException("Allow Renzo Hub to install apps, then press Try again.")
        }
        val file = File(context.cacheDir, "updates/RenzoHub.apk")
        HubUpdates.download(m, apk, file, progress)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    companion object {
        /**
         * Only the real GitHub app updates itself: demo/beta builds install
         * alongside it, and the Play build is updated by Play.
         */
        fun forApp(context: Context): HubUpdateInstaller? =
            if (context.packageName == "top.levitatemedia.renzo" && BuildConfig.BUILD_TYPE != "play") AndroidUpdater(context) else null
    }
}
