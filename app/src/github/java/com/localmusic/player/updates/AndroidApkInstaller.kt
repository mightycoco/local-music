package com.localmusic.player.updates

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException

/** Uses Android's permission screen and installer UI; no unattended installs. */
class AndroidApkInstaller(context: Context) : ApkDownloader {
    private val application = context.applicationContext
    private val updateDirectory = File(application.cacheDir, "updates")
    private val downloader = VerifiedApkDownloader(updateDirectory, ::verifyPackage)

    override suspend fun download(release: AppRelease, onProgress: (Int?) -> Unit): File =
        downloader.download(release, onProgress)

    fun canRequestInstalls(): Boolean = application.packageManager.canRequestPackageInstalls()

    fun permissionIntent(): Intent = Intent(
        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        Uri.parse("package:${application.packageName}")
    )

    @Suppress("DEPRECATION")
    fun installIntent(file: File): Intent {
        if (file.canonicalFile.parentFile != updateDirectory.canonicalFile ||
            !Regex("local-music-v[0-9]+\\.[0-9]+\\.[0-9]+\\.apk").matches(file.name) ||
            !file.isFile || file.length() == 0L
        ) throw IOException("The downloaded update is no longer available. Try again.")
        val uri = FileProvider.getUriForFile(application, "${application.packageName}.updates", file)
        return Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newRawUri("Local Music update", uri)
            putExtra(Intent.EXTRA_RETURN_RESULT, true)
        }
    }

    @Suppress("DEPRECATION")
    private fun verifyPackage(file: File, release: AppRelease) {
        val manager = application.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val archive = manager.getPackageArchiveInfo(file.absolutePath, flags)
            ?: throw IOException("The downloaded file is not a valid Android APK.")
        val installed = manager.getPackageInfo(application.packageName, flags)
        if (archive.packageName != application.packageName) throw IOException("The downloaded APK is not Local Music.")
        val advertisedVersion = StableVersion.parse(release.versionName)
        if (advertisedVersion == null || StableVersion.parse(archive.versionName.orEmpty()) != advertisedVersion) {
            throw IOException("The APK version does not match the selected release.")
        }
        if (archive.versionCodeLong() <= installed.versionCodeLong()) {
            throw IOException("This APK is not newer than the installed app.")
        }
        if (!hasCompatibleSignature(installed, archive)) {
            throw IOException("This update uses a different signing key from the installed app. A GitHub release cannot update this build.")
        }
    }

    @Suppress("DEPRECATION")
    private fun hasCompatibleSignature(installed: PackageInfo, archive: PackageInfo): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val installedSigning = installed.signingInfo ?: return false
            val archiveSigning = archive.signingInfo ?: return false
            if (installedSigning.hasMultipleSigners() || archiveSigning.hasMultipleSigners()) {
                val current = installedSigning.apkContentsSigners?.toSet().orEmpty()
                return current.isNotEmpty() && current == archiveSigning.apkContentsSigners?.toSet()
            }
            // A new certificate must prove a lineage from the currently installed signer.
            // Package Installer performs the final platform signature/capability check.
            val current = installedSigning.apkContentsSigners?.singleOrNull() ?: return false
            return archiveSigning.signingCertificateHistory?.contains(current) == true
        }
        val current = installed.signatures?.toSet().orEmpty()
        return current.isNotEmpty() && current == archive.signatures?.toSet()
    }

    @Suppress("DEPRECATION")
    private fun PackageInfo.versionCodeLong(): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) longVersionCode else versionCode.toLong()
}
