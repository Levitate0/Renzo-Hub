package top.levitatemedia.renzo.hub

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.pm.PackageInstaller
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import top.levitatemedia.renzo.hub.core.update.HubUpdateInstaller
import top.levitatemedia.renzo.hub.core.update.HubUpdateManifest
import top.levitatemedia.renzo.hub.core.update.HubUpdates
import java.io.File
import java.io.IOException

/**
 * Downloads the release APK (sha256-checked) and installs it. Android only
 * accepts an APK signed with this app's key.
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
        commit(file)
    }

    /**
     * Installs through a PackageInstaller session rather than the installer
     * screen. Once Hub is the installer of record (after the first update it
     * installs itself), Android 12+ applies later updates without asking.
     */
    private fun commit(file: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, file.length()).use { out ->
                file.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pi = PendingIntent.getBroadcast(context, id, Intent(context, UpdateInstallReceiver::class.java), flags)
            session.commit(pi.intentSender)
        }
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

/** Shows Android's confirmation when an install session still needs the user (first update, or Android < 12). */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1) != PackageInstaller.STATUS_PENDING_USER_ACTION) return
        @Suppress("DEPRECATION")
        val confirm = (if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            else intent.getParcelableExtra(Intent.EXTRA_INTENT)) ?: return
        context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
