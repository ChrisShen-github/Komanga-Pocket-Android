package com.chrisshen.komangapocket.android

import android.app.Activity
import android.app.Application
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel

// Only the preference survives process death. An unlocked session survives rotation.
internal class PocketLockSession(app: Application) : AndroidViewModel(app) {
    private val store = app.getSharedPreferences("pocket_privacy", Context.MODE_PRIVATE)
    var enabled by mutableStateOf(store.getBoolean("app_lock", false))
        private set
    var locked by mutableStateOf(enabled)
        private set

    fun background() { locked = enabled }

    fun verified(enable: Boolean) {
        if (enable != enabled) {
            store.edit { putBoolean("app_lock", enable) }
            enabled = enable
        }
        locked = false
    }
}

internal class PocketAppLock(
    private val activity: ComponentActivity,
    private val session: PocketLockSession,
    private val onUnlocked: () -> Unit,
) {
    private enum class Action(val title: String) {
        Enable("开启 Komanga Pocket 应用锁"),
        Disable("关闭 Komanga Pocket 应用锁"),
        Unlock("解锁 Komanga Pocket"),
    }

    private val keyguard = activity.getSystemService(KeyguardManager::class.java)
    private var active by mutableStateOf(false)
    private var obscured by mutableStateOf(false)
    private var promptOnResume = session.locked
    private var pending by mutableStateOf<CancellationSignal?>(null)
    private var credentialAction: Action? = null
    private val credentialLauncher = activity.registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val action = credentialAction ?: return@registerForActivityResult
        credentialAction = null
        pending = null
        if (result.resultCode == Activity.RESULT_OK) verified(action)
    }

    val enabled get() = session.enabled
    val covered get() = enabled && (!active || session.locked || obscured)
    val busy get() = pending != null
    var message by mutableStateOf<String?>(null)
        private set

    init { protectPreview() }

    // Overview can keep a live, RESUMED window instead of using a task snapshot.
    // Follow focus into our sheets and menus so opening one doesn't hide the app.
    private var watchedWindow: View? = null
    private val hiddenWindows = mutableMapOf<View, Float>()
    private val cover = Runnable { obscured = true }
    private val checkFocus = Runnable { updateFocus(leaving = true) }
    private val focusListener = ViewTreeObserver.OnWindowFocusChangeListener(::focusChanged)

    fun focusChanged(focused: Boolean) {
        if (Build.VERSION.SDK_INT < 29 || !enabled || !active) return
        val root = activity.window.decorView
        root.removeCallbacks(checkFocus)
        if (focused) {
            revealWindows()
            if (root.hasWindowFocus()) watch(null)
            if (session.locked && promptOnResume) unlock()
        } else {
            // Let the system deliver focus to the next app window first.
            root.postDelayed(checkFocus, 100L)
        }
    }

    private fun watch(view: View?) {
        if (view === watchedWindow) return
        watchedWindow?.viewTreeObserver?.takeIf { it.isAlive }?.removeOnWindowFocusChangeListener(focusListener)
        watchedWindow = view
        view?.viewTreeObserver?.addOnWindowFocusChangeListener(focusListener)
    }

    private fun updateFocus(leaving: Boolean = false) {
        if (Build.VERSION.SDK_INT < 29 || !enabled || !active) return
        val root = activity.window.decorView
        val windows = WindowInspector.getGlobalWindowViews()
        val focused = windows.firstOrNull { it.hasWindowFocus() }
        watch(focused?.takeUnless { it === root })
        if (focused != null) {
            revealWindows()
            return
        }
        // The launcher can freeze a closing dialog's last frame in Overview.
        // Draw it transparent before Compose removes the dialog window.
        for (view in windows) {
            if (view === root || !view.isAttachedToWindow) continue
            hiddenWindows.putIfAbsent(view, view.alpha)
            view.alpha = 0f
        }
        // Selecting a live Overview card again doesn't necessarily cause onStop.
        val action = if (leaving && !busy && !session.locked) lockAfterFocusLoss else cover
        if (hiddenWindows.isEmpty()) action.run() else root.postOnAnimation(action)
    }

    private val lockAfterFocusLoss = Runnable {
        if (active && enabled && !busy && !session.locked) {
            session.background()
            promptOnResume = true
        }
    }

    private fun revealWindows() {
        activity.window.decorView.removeCallbacks(lockAfterFocusLoss)
        activity.window.decorView.removeCallbacks(cover)
        hiddenWindows.forEach { (view, alpha) -> view.alpha = alpha }
        hiddenWindows.clear()
        obscured = false
    }

    private fun protectPreview() {
        if (Build.VERSION.SDK_INT >= 33) {
            activity.setRecentsScreenshotEnabled(!enabled)
        } else {
            val secure = WindowManager.LayoutParams.FLAG_SECURE
            if (enabled) activity.window.addFlags(secure) else activity.window.clearFlags(secure)
        }
    }

    fun resume() {
        active = true
        updateFocus()
        if (session.locked && promptOnResume) unlock()
    }

    fun pause() {
        active = false
        activity.window.decorView.removeCallbacks(checkFocus)
        activity.window.decorView.removeCallbacks(lockAfterFocusLoss)
        activity.window.decorView.removeCallbacks(cover)
        watch(null)
    }

    fun stop() {
        // A legacy credential check starts a system Activity and stops ours.
        if (!activity.isChangingConfigurations) session.background()
        if (credentialAction != null) return
        val request = pending
        pending = null
        request?.cancel()
        promptOnResume = session.locked
        message = null
    }

    fun toggle() {
        if (!session.locked) verify(if (enabled) Action.Disable else Action.Enable)
    }

    fun unlock(credentialOnly: Boolean = false) {
        if (session.locked) verify(Action.Unlock, credentialOnly)
    }

    private fun verified(action: Action) {
        val wasLocked = session.locked
        session.verified(action != Action.Disable)
        protectPreview()
        if (enabled) updateFocus() else {
            watch(null)
            revealWindows()
        }
        if (wasLocked) onUnlocked()
    }

    private fun verify(action: Action, credentialOnly: Boolean = false) {
        if (!active || busy) return
        promptOnResume = false
        message = null
        if (keyguard?.isDeviceSecure != true) {
            message = "请先在系统设置中设置锁屏密码。"
            return
        }
        val request = CancellationSignal()
        pending = request
        try {
            if (Build.VERSION.SDK_INT >= 28 && (!credentialOnly || Build.VERSION.SDK_INT >= 30)) {
                showPrompt(action, request, credentialOnly)
            } else {
                showLegacyCredential(action)
            }
        } catch (_: RuntimeException) {
            credentialAction = null
            pending = null
            message = "无法启动系统验证，请重试。"
        }
    }

    @Suppress("DEPRECATION")
    private fun showLegacyCredential(action: Action) {
        val intent = keyguard?.createConfirmDeviceCredentialIntent(action.title, null)
        if (intent == null) {
            pending = null
            message = "请先在系统设置中设置锁屏密码。"
            return
        }
        credentialAction = action
        credentialLauncher.launch(intent)
    }

    @RequiresApi(28)
    private fun showPrompt(action: Action, request: CancellationSignal, credentialOnly: Boolean) {
        fun useCredential() {
            if (pending !== request) return
            pending = null
            verify(action, credentialOnly = true)
        }

        val builder = BiometricPrompt.Builder(activity).setTitle(action.title)
        if (Build.VERSION.SDK_INT >= 30) {
            val methods = if (credentialOnly) Authenticators.DEVICE_CREDENTIAL
                else Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL
            builder.setAllowedAuthenticators(methods)
        } else {
            builder.setNegativeButton("使用锁屏密码", activity.mainExecutor) { _, _ -> useCredential() }
        }
        builder.build().authenticate(request, activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                if (pending !== request) return
                pending = null
                verified(action)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                if (pending !== request) return
                val cancelled = errorCode == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED ||
                    errorCode == BiometricPrompt.BIOMETRIC_ERROR_CANCELED
                if (!cancelled && !credentialOnly && Build.VERSION.SDK_INT < 30) {
                    useCredential()
                    return
                }
                pending = null
                if (!cancelled) message = errString.toString()
            }
        })
    }
}
