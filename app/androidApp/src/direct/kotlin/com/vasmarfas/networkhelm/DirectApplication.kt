package com.vasmarfas.networkhelm

import android.app.Application
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.vasmarfas.networkhelm.app.AppInstaller
import com.vasmarfas.networkhelm.app.InstallResult
import com.vasmarfas.networkhelm.app.downloadUpdate
import com.vasmarfas.networkhelm.update.ReleaseAsset
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class DirectApplication : Application(), AppInstaller {
    internal val sessions = ConcurrentHashMap<Int, CompletableDeferred<InstallResult>>()

    override fun file(version: String) = "NetworkHelm-$version.apk"

    override suspend fun install(asset: ReleaseAsset, progress: (Int) -> Unit): InstallResult {
        if (!packageManager.canRequestPackageInstalls()) {
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return InstallResult.Permission
        }
        return withContext(Dispatchers.IO) {
            val apk = File.createTempFile("update-", ".apk", cacheDir)
            try {
                if (!downloadUpdate(asset, apk, progress) || !matches(apk, asset)) return@withContext InstallResult.Unverified
                currentCoroutineContext().ensureActive()
                submit(apk)
            } finally {
                apk.delete()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun matches(apk: File, asset: ReleaseAsset): Boolean {
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        fun PackageInfo.signers() = if (Build.VERSION.SDK_INT >= 28) signingInfo?.apkContentsSigners else signatures
        fun PackageInfo.code() = if (Build.VERSION.SDK_INT >= 28) longVersionCode else versionCode.toLong()
        val installed = packageManager.getPackageInfo(packageName, flags)
        val candidate = packageManager.getPackageArchiveInfo(apk.absolutePath, flags) ?: return false
        val expected = installed.signers()?.toSet().orEmpty()
        return candidate.packageName == packageName && candidate.code() > installed.code() &&
            file(candidate.versionName ?: return false) == asset.name &&
            expected.isNotEmpty() && candidate.signers()?.toSet() == expected
    }

    private suspend fun submit(apk: File): InstallResult {
        val installer = packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= 31) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val id = installer.createSession(params)
        val result = CompletableDeferred<InstallResult>()
        sessions[id] = result
        var committed = false
        try {
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                currentCoroutineContext().ensureActive()
                val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                val intent = Intent(this, InstallReceiver::class.java).putExtra("session", id)
                val callback = PendingIntent.getBroadcast(this, id, intent, flags or PendingIntent.FLAG_UPDATE_CURRENT)
                session.commit(callback.intentSender)
                committed = true
            }
            return withTimeoutOrNull(300_000) { result.await() } ?: InstallResult.Failed
        } finally {
            sessions.remove(id)
            if (!committed) installer.abandonSession(id)
        }
    }
}

class InstallReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra("session", -1)
        val result = (context.applicationContext as DirectApplication).sessions[id] ?: return
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm == null) {
                    result.complete(InstallResult.Failed)
                } else {
                    try {
                        context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (e: RuntimeException) {
                        result.complete(InstallResult.Failed)
                    }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> result.complete(InstallResult.Opened)
            else -> result.complete(InstallResult.Failed)
        }
    }
}
