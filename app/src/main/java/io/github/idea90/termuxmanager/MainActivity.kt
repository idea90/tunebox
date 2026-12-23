package io.github.idea90.termuxmanager

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import io.github.idea90.termuxmanager.ui.App
import io.github.idea90.termuxmanager.ui.AppTheme
import io.github.idea90.termuxmanager.ui.isDark
import android.graphics.Color as AndroidColor

class MainActivity : ComponentActivity() {
    private val model by viewModels<MainViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val dark = isDark(model.theme)
            LaunchedEffect(dark) {
                // Status bar icons follow the app's theme, which can be dark on a light phone.
                val bars = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT) { dark }
                enableEdgeToEdge(bars, bars)
            }
            AppTheme(model.theme) { App(model) }
        }
    }
}
