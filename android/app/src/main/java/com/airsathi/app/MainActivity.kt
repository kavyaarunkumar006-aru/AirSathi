package com.airsathi.app

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import com.airsathi.app.ui.AppRoot
import com.airsathi.app.ui.MainViewModel

/** Notification permission is no longer asked at start-up: it is asked when someone turns alerts on (see NotifyPermission.kt). */
class MainActivity : AppCompatActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AppRoot(vm) }
    }
}
