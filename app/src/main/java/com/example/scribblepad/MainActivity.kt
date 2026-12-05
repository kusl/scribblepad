package com.example.scribblepad

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.geometry.Offset
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModel

class PadViewModel : ViewModel() {
    val strokes = mutableStateListOf<List<Offset>>()
}

class MainActivity : ComponentActivity() {
    private val pad: PadViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.enableEdgeToEdge(window)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        setContent { Pad(pad.strokes) }
    }
}
