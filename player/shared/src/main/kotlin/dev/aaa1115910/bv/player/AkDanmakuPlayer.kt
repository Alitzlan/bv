package dev.aaa1115910.bv.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.kuaishou.akdanmaku.ui.DanmakuPlayer
import com.kuaishou.akdanmaku.ui.DanmakuView

@Composable
fun AkDanmakuPlayer(
    modifier: Modifier = Modifier,
    danmakuPlayer: DanmakuPlayer?
) {
    if (danmakuPlayer == null) return
    // The ViewModel owns the engine across Activity configuration changes.
    Box(modifier = modifier.fillMaxSize()) {
        androidx.compose.runtime.key(danmakuPlayer) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context -> DanmakuView(context).also { danmakuPlayer.bindView(it) } }
            )
        }
    }
}
