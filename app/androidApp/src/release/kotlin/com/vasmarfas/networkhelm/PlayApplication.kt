package com.vasmarfas.networkhelm

import android.app.Activity
import android.app.Application
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import com.vasmarfas.networkhelm.app.PlayStatus
import com.vasmarfas.networkhelm.app.PlayUpdates

class PlayApplication : Application(), PlayUpdatesProvider {
    override fun updates(activity: ComponentActivity): PlayUpdates =
        GooglePlayUpdates(activity, AppUpdateManagerFactory.create(this))
}

internal class GooglePlayUpdates(
    activity: ComponentActivity,
    private val manager: AppUpdateManager,
) : PlayUpdates, DefaultLifecycleObserver {
    override var status by mutableStateOf(PlayStatus.Idle)
        private set
    override var percent by mutableStateOf<Int?>(null)
        private set
    override var versionCode by mutableStateOf<Int?>(null)
        private set
    private val flow = activity.getSharedPreferences("play-update", Context.MODE_PRIVATE)
    private var available: AppUpdateInfo? = null
    private var generation = 0
    private var resumed = false
    private var continueImmediate = false
    private val listener = InstallStateUpdatedListener { state ->
        installed(state.installStatus(), state.bytesDownloaded(), state.totalBytesToDownload())
    }
    private val launcher = activity.registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (status == PlayStatus.Starting) {
            when (result.resultCode) {
                Activity.RESULT_OK -> {
                    status = PlayStatus.Downloading
                    check()
                }
                Activity.RESULT_CANCELED -> {
                    status = PlayStatus.Idle
                    check()
                }
                else -> status = PlayStatus.Failed
            }
        }
    }

    init {
        activity.lifecycle.addObserver(this)
    }

    override fun onStart(owner: LifecycleOwner) {
        manager.registerListener(listener)
    }

    override fun onResume(owner: LifecycleOwner) {
        resumed = true
        if (continueImmediate) start()
        else if (status == PlayStatus.Downloading || status == PlayStatus.Available || status == PlayStatus.Ready) check()
    }

    override fun onPause(owner: LifecycleOwner) {
        resumed = false
    }

    override fun onStop(owner: LifecycleOwner) {
        manager.unregisterListener(listener)
    }

    override fun onDestroy(owner: LifecycleOwner) {
        generation++
    }

    override fun check() {
        if (status == PlayStatus.Checking || status == PlayStatus.Starting || status == PlayStatus.Installing) return
        val request = ++generation
        if (status != PlayStatus.Downloading && status != PlayStatus.Ready) {
            status = PlayStatus.Checking
        }
        manager.appUpdateInfo.addOnCompleteListener { task ->
            if (request != generation) return@addOnCompleteListener
            if (!task.isSuccessful) {
                if (status != PlayStatus.Ready) status = PlayStatus.Failed
                return@addOnCompleteListener
            }
            val info = task.result
            available = null
            continueImmediate = false
            versionCode = info.availableVersionCode().takeIf { it > BuildConfig.VERSION_CODE }
            val immediate = versionCode != null && flow.getInt("immediate", 0) == versionCode
            if (info.installStatus() == InstallStatus.DOWNLOADED || info.installStatus() == InstallStatus.INSTALLING) {
                installed(info.installStatus(), info.bytesDownloaded(), info.totalBytesToDownload())
            } else if (immediate && info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS) {
                available = info
                continueImmediate = true
                status = PlayStatus.Available
                if (resumed) start()
            } else if (info.installStatus() == InstallStatus.PENDING || info.installStatus() == InstallStatus.DOWNLOADING) {
                installed(info.installStatus(), info.bytesDownloaded(), info.totalBytesToDownload())
            } else if (info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE &&
                (info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE) || info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE))) {
                available = info
                status = PlayStatus.Available
            } else {
                status = PlayStatus.Idle
            }
        }
    }

    private fun installed(state: Int, bytes: Long, total: Long) {
        generation++
        continueImmediate = false
        available = null
        percent = if (state == InstallStatus.DOWNLOADING && total > 0) (100L * bytes / total).toInt().coerceIn(0, 100) else null
        status = when (state) {
            InstallStatus.PENDING, InstallStatus.DOWNLOADING -> PlayStatus.Downloading
            InstallStatus.DOWNLOADED -> PlayStatus.Ready
            InstallStatus.INSTALLING -> PlayStatus.Installing
            InstallStatus.INSTALLED -> PlayStatus.Idle
            InstallStatus.CANCELED -> PlayStatus.Idle
            else -> PlayStatus.Failed
        }
    }

    override fun start() {
        val info = available ?: return
        if (!resumed || status != PlayStatus.Available) return
        val type = if (!continueImmediate && info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE)) AppUpdateType.FLEXIBLE else AppUpdateType.IMMEDIATE
        flow.edit().putInt("immediate", if (type == AppUpdateType.IMMEDIATE) info.availableVersionCode() else 0).apply()
        continueImmediate = false
        available = null
        status = PlayStatus.Starting
        try {
            if (!manager.startUpdateFlowForResult(info, launcher, AppUpdateOptions.newBuilder(type).build())) {
                status = PlayStatus.Failed
            }
        } catch (e: RuntimeException) {
            status = PlayStatus.Failed
        }
    }

    override fun complete() {
        if (status != PlayStatus.Ready) return
        val request = ++generation
        status = PlayStatus.Installing
        manager.completeUpdate().addOnFailureListener {
            if (generation == request) status = PlayStatus.Failed
        }
    }
}
