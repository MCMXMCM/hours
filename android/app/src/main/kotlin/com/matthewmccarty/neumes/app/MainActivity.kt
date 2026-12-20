package com.matthewmccarty.neumes.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.matthewmccarty.neumes.cantor.LocalCantorGuide
import com.matthewmccarty.neumes.design.HoursTheme
import com.matthewmccarty.neumes.model.LocalAppModel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val model get() = (application as HoursApplication).model

    override fun onCreate(savedInstanceState: Bundle?) {
        // The launch screen stands until the edition has been made ready and Home has its day.
        installSplashScreen().setKeepOnScreenCondition { !model.isStarted }
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) { model.refreshAfterBecomingActive() }
        }
        setContent {
            val dark = appearanceIsDark(model)
            LaunchedEffect(dark) {
                // The bars' icons take the page's appearance, whatever the system's.
                val style = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            CompositionLocalProvider(LocalAppModel provides model, LocalCantorGuide provides (application as HoursApplication).cantorGuide) {
                HoursTheme(dark = dark) { HoursApp() }
            }
        }
    }
}
