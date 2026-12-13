package com.lastwave.app.data.mornye

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.lastwave.app.util.FileExportHelper
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Inter-app bridge to Mornye (formerly SpotiFLAC Mobile, `com.zarz.mornye`).
 *
 * Mornye has no download sources of its own: its community `.sflx` extensions
 * (registry at mornyeapp/Mornye-Extension) resolve and download the best
 * available quality (Tidal/Qobuz/Deezer/Amazon hi-res FLAC, etc.) into
 * `Music/Mornye`. LastWave hands a track link to Mornye and later plays the
 * downloaded file from that shared folder (see [MornyeLibrary]).
 *
 * Hand-off order:
 *  1. Mornye's own download action ([ACTION_DOWNLOAD_TRACK]) when a Mornye
 *     build exposes it — the track is queued unattended at best quality.
 *     No released Mornye build handles this action today; it is the contract
 *     documented in `docs/mornye-integration.md`.
 *  2. Mornye's existing `ACTION_SEND` text/plain handler, which opens the
 *     track page (`MainActivity._handleSharedUrl` in mornyeapp/Mornye) ready
 *     for one tap on Download there.
 *  3. The system share chooser.
 */
@Singleton
class MornyeBridge @Inject constructor(
    @ApplicationContext private val context: Context,
    private val fileExportHelper: FileExportHelper,
) {
    enum class SendResult {
        /** Mornye accepted the track via its download action. */
        AUTO_DOWNLOAD,

        /** Mornye's share handler opened the track. */
        SHARED,

        /** Mornye was not reachable; the system chooser was shown instead. */
        CHOOSER,
    }

    fun isInstalled(): Boolean =
        runCatching {
            context.packageManager.getPackageInfo(PACKAGE, 0)
            true
        }.getOrDefault(false)

    fun installedVersion(): String? =
        runCatching {
            context.packageManager.getPackageInfo(PACKAGE, 0).versionName
        }.getOrNull()

    /** True only when an installed Mornye build handles [ACTION_DOWNLOAD_TRACK]. */
    fun supportsAutoDownload(): Boolean {
        if (!isInstalled()) return false
        val intent = Intent(ACTION_DOWNLOAD_TRACK).setPackage(PACKAGE)
        return runCatching { intent.resolveActivity(context.packageManager) != null }
            .getOrDefault(false)
    }

    fun sendTrack(url: String, subject: String, title: String, artist: String): SendResult {
        if (supportsAutoDownload()) {
            val started = runCatching {
                context.startActivity(
                    Intent(ACTION_DOWNLOAD_TRACK).apply {
                        setPackage(PACKAGE)
                        putExtra(Intent.EXTRA_TEXT, url)
                        putExtra(Intent.EXTRA_SUBJECT, subject)
                        putExtra(EXTRA_TITLE, title)
                        putExtra(EXTRA_ARTIST, artist)
                        putExtra(EXTRA_QUALITY, QUALITY_BEST)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    },
                )
                true
            }.getOrDefault(false)
            if (started) return SendResult.AUTO_DOWNLOAD
        }
        val sharedDirectly = fileExportHelper.shareToPackageOrChooser(
            text = url,
            subject = subject,
            targetPackage = PACKAGE,
            chooserTitle = "Mornye",
        )
        return if (sharedDirectly) SendResult.SHARED else SendResult.CHOOSER
    }

    /** Opens Mornye when installed; falls back to its website otherwise. */
    fun openMornyeApp() {
        val launch = context.packageManager.getLaunchIntentForPackage(PACKAGE)
        if (launch != null) {
            runCatching {
                context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            }
        }
        openUrl(MORNYE_WEBSITE_URL)
    }

    /** Mornye publishes Android builds on its GitHub releases page. */
    fun openInstallPage() = openUrl(MORNYE_RELEASES_URL)

    private fun openUrl(url: String) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    companion object {
        const val PACKAGE = "com.zarz.mornye"

        /** Contract action for Mornye-side builds; see docs/mornye-integration.md. */
        const val ACTION_DOWNLOAD_TRACK = "com.zarz.mornye.action.DOWNLOAD_TRACK"
        const val EXTRA_TITLE = "com.zarz.mornye.extra.TITLE"
        const val EXTRA_ARTIST = "com.zarz.mornye.extra.ARTIST"
        const val EXTRA_QUALITY = "com.zarz.mornye.extra.QUALITY"
        const val QUALITY_BEST = "best"

        const val MORNYE_WEBSITE_URL = "https://mornye.com/"
        const val MORNYE_RELEASES_URL = "https://github.com/mornyeapp/Mornye/releases"

        /** Default public folder Mornye downloads into (`Music/<leaf>`). */
        const val DEFAULT_FOLDER_LEAF = "Mornye"
    }
}
