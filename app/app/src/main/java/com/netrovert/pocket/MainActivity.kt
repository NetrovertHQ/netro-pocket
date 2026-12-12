package com.netrovert.pocket

import android.Manifest
import android.content.Context.MODE_PRIVATE
import android.content.ClipboardManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.solanamobile.seekerconnect.compose.SeekerConnectDialogs

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        val startDark = ThemeChoice.from(getSharedPreferences("pocket", MODE_PRIVATE).getString("theme", "system"))
            .isDark((resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES)
        enableEdgeToEdge(barStyle(startDark), barStyle(startDark))
        setContent {
            PocketTheme(vm.themeChoice, vm::setTheme) {
                val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> vm.setNotify(ok) }
                val askNotify = { if (Build.VERSION.SDK_INT >= 33) perm.launch(Manifest.permission.POST_NOTIFICATIONS) else vm.setNotify(true) }
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                    when (vm.screen) {
                        Screen.Link -> vm.offerClipboard(readClip())
                        Screen.Home -> if (System.currentTimeMillis() / 1000 - (vm.wallet?.generated ?: 0) > 60) vm.refresh()
                        else -> {}
                    }
                }
                Box(Modifier.fillMaxSize().background(C.bg)) {
                    AnimatedContent(vm.screen, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) }, label = "screen") { s ->
                        when (s) {
                            Screen.Welcome -> WelcomeScreen(vm) { vm.connect(this@MainActivity) }
                            Screen.Link -> LinkScreen(vm)
                            Screen.Home -> { HomeScreen(vm, askNotify); WriteOffSheet(vm); AddTokenSheet(vm); TokenSheet(vm); BagSheet(vm); BuySheet(vm) }
                        }
                    }
                }
                SeekerConnectDialogs(vm.dialogs)   // template: wallet hand-off and error dialogs
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Android only lets apps read the clipboard while focused, so check again once focus lands.
        if (hasFocus && vm.screen == Screen.Link) vm.offerClipboard(readClip())
    }

    private fun readClip(): String? = runCatching {
        val cm = getSystemService(ClipboardManager::class.java)
        cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
    }.getOrNull()
}
