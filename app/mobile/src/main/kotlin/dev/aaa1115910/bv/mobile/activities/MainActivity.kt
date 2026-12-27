package dev.aaa1115910.bv.mobile.activities

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import dev.aaa1115910.bv.mobile.screen.MobileMainScreen
import dev.aaa1115910.bv.mobile.screen.RegionBlockScreen
import dev.aaa1115910.bv.mobile.theme.BVMobileTheme
import dev.aaa1115910.bv.util.NetworkUtil
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        var keepSplashScreen = true
        installSplashScreen().apply {
            setKeepOnScreenCondition { keepSplashScreen }
        }
        super.onCreate(savedInstanceState)

        // Some Fire TV launchers resolve MAIN/LAUNCHER instead of LEANBACK_LAUNCHER.
        val isTv = packageManager.hasSystemFeature("amazon.hardware.fire_tv") ||
            resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK ==
                Configuration.UI_MODE_TYPE_TELEVISION
        if (isTv) {
            val tv = Intent().setClassName(this, "dev.aaa1115910.bv.tv.activities.MainActivity")
            if (tv.resolveActivity(packageManager) != null) {
                startActivity(tv)
                finish()
                return
            }
        }

        setContent {
            var retryNetwork by remember { mutableStateOf(false) }
            var isCheckingNetwork by remember { mutableStateOf(true) }
            var isMainlandChina by remember { mutableStateOf(false) }

            LaunchedEffect(Unit) {
                while (true) {
                    val result = NetworkUtil.isMainlandChina()
                    keepSplashScreen = false
                    if (result != null) {
                        isMainlandChina = result
                        isCheckingNetwork = false
                        retryNetwork = false
                        break
                    }
                    retryNetwork = true
                    delay(5_000)
                }
            }

            BVMobileTheme {
                if (retryNetwork) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("网络暂不可用，正在重试…")
                    }
                } else if (isCheckingNetwork) {
                    // 避免提前加载内容
                } else if (isMainlandChina) {
                    RegionBlockScreen()
                } else {
                    MobileMainScreen()
                }
            }
        }
    }
}