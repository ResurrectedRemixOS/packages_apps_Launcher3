/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.launcher3.folder

import android.app.KeyguardManager
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.text.TextUtils
import android.widget.Toast
import com.android.launcher3.Launcher
import com.android.launcher3.R
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.ItemInfo
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap

object FolderLock {

    private val unlocked: MutableSet<FolderInfo> = Collections.newSetFromMap(WeakHashMap())
    private var prompt: CancellationSignal? = null
    private var promptOwner: WeakReference<Launcher>? = null

    @JvmStatic
    fun isLocked(info: ItemInfo?) = info is FolderInfo && info.hasOption(FolderInfo.FLAG_LOCKED)

    @JvmStatic
    fun isSealed(info: ItemInfo?) =
        info is FolderInfo && info.hasOption(FolderInfo.FLAG_LOCKED) && info !in unlocked

    @JvmStatic
    fun lock(launcher: Launcher, icon: FolderIcon) {
        if (!isSecure(launcher)) {
            Toast.makeText(launcher, R.string.big_folder_lock_needs_screen_lock, Toast.LENGTH_SHORT)
                .show()
            return
        }
        icon.mInfo.setOption(FolderInfo.FLAG_LOCKED, true, launcher.modelWriter)
        unlocked.remove(icon.mInfo)
        icon.onLockChanged()
    }

    @JvmStatic
    fun unlock(launcher: Launcher, icon: FolderIcon, then: Runnable?, onCancel: Runnable?) {
        val info = icon.mInfo
        if (!isSealed(info)) {
            then?.run()
            return
        }
        authenticate(
            launcher,
            info.title,
            {
                unlocked.add(info)
                launcher.findFolderIcon(info.id)?.onLockChanged()
                then?.run()
            },
            onCancel,
        )
    }

    @JvmStatic
    fun removeLock(launcher: Launcher, icon: FolderIcon) {
        val info = icon.mInfo
        val remove = Runnable {
            info.setOption(FolderInfo.FLAG_LOCKED, false, launcher.modelWriter)
            unlocked.remove(info)
            launcher.findFolderIcon(info.id)?.let {
                it.onLockChanged()
                if (it.mInfo === info && info.getContents().size < 2) {
                    it.folder.replaceFolderWithFinalItem()
                }
            }
        }
        if (isSealed(info)) authenticate(launcher, info.title, remove, null) else remove.run()
    }

    private fun authenticate(
        launcher: Launcher,
        title: CharSequence?,
        onSuccess: Runnable,
        onCancel: Runnable?,
    ) {
        if (!isSecure(launcher)) {
            onSuccess.run()
            return
        }
        if (prompt != null) return
        val signal = CancellationSignal()
        prompt = signal
        promptOwner = WeakReference(launcher)
        val name =
            if (TextUtils.isEmpty(title)) launcher.getString(R.string.unnamed_folder) else title
        BiometricPrompt.Builder(launcher)
            .setTitle(launcher.getString(R.string.big_folder_unlock_title, name))
            .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
            .build()
            .authenticate(
                signal,
                launcher.mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(
                        result: BiometricPrompt.AuthenticationResult?
                    ) {
                        if (!finish(signal)) return
                        onSuccess.run()
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                        if (!finish(signal)) return
                        onCancel?.run()
                        if (
                            errorCode != BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED &&
                                errorCode != BiometricPrompt.BIOMETRIC_ERROR_CANCELED &&
                                !TextUtils.isEmpty(errString)
                        ) {
                            Toast.makeText(launcher, errString, Toast.LENGTH_SHORT).show()
                        }
                    }
                },
            )
    }

    private fun isSecure(launcher: Launcher) =
        launcher.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    private fun finish(signal: CancellationSignal): Boolean {
        if (prompt !== signal) return false
        prompt = null
        promptOwner = null
        return true
    }

    private fun cancel(launcher: Launcher) {
        if (promptOwner?.get() !== launcher) return
        val signal = prompt ?: return
        prompt = null
        promptOwner = null
        signal.cancel()
    }

    @JvmStatic
    fun onScreenOff(launcher: Launcher) {
        cancel(launcher)
        if (unlocked.isEmpty()) return
        unlocked.clear()
        Folder.getOpen(launcher)?.let { if (isLocked(it.mInfo)) it.close(false) }
        launcher.workspace.mapOverItems { info, view ->
            if (view is FolderIcon && isLocked(info)) view.onLockChanged()
            false
        }
    }

    @JvmStatic
    fun onLauncherDestroyed(launcher: Launcher) = cancel(launcher)
}
