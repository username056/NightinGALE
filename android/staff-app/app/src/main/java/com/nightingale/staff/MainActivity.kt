package com.nightingale.staff

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.nightingale.staff.ui.AppRoot
import com.nightingale.staff.ui.theme.NightinGALEStaffTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = AppContainer.get(this)
        setContent {
            NightinGALEStaffTheme {
                AppRoot(container)
            }
        }
    }
}
