package com.radarway.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

/**
 * Hands a downloaded update APK to the Android package installer.
 *
 * On Android 8+ the user must allow "install unknown apps" for RadarWay once
 * ([REQUEST_INSTALL_PACKAGES][android.Manifest.permission.REQUEST_INSTALL_PACKAGES]); when that
 * permission is missing, [install] opens the system settings page for this app instead and
 * returns false, so the next tap opens the installer.
 */
object ApkInstaller {
    const val MIME_TYPE = "application/vnd.android.package-archive"

    /** True when the app may open the system installer for an APK right now. */
    fun canInstall(context: Context): Boolean = try {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()
    } catch (_: Throwable) {
        true
    }

    /** Authority of the app's FileProvider (matches the manifest `${applicationId}.fileprovider`). */
    fun authority(context: Context): String = "${context.packageName}.fileprovider"

    /** Opens the "install unknown apps" settings page for this app (API 26+); ignores failures. */
    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        try {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Throwable) {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Throwable) {
            }
        }
    }

    /**
     * Opens the system package installer for [apk]. Returns true when the installer was launched.
     * When the "install unknown apps" permission is missing, opens that settings page instead
     * and returns false. Never throws.
     */
    fun install(context: Context, apk: File): Boolean {
        if (!apk.exists() || !apk.isFile || apk.length() <= 0L) return false
        if (!canInstall(context)) {
            openInstallPermissionSettings(context)
            return false
        }
        return try {
            val uri = FileProvider.getUriForFile(context, authority(context), apk)
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, MIME_TYPE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (_: Throwable) {
            openInstallPermissionSettings(context)
            false
        }
    }
}
