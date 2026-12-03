package com.example.hp01

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableIntStateOf

class MainActivity : ComponentActivity() {
    // Incremented on every resume so that the screen re-reads the saved settings.
    private val resumeCount = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keep the screen on while the layout is being evaluated.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent { Hp01Screen(resumeCount.intValue) }
    }

    override fun onResume() {
        super.onResume()
        Hp01Runtime.foreground = true
        resumeCount.intValue++
    }

    override fun onPause() {
        Hp01Runtime.foreground = false
        super.onPause()
    }
}
