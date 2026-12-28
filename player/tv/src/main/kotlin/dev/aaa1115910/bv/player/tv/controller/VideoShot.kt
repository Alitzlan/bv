package dev.aaa1115910.bv.player.tv.controller

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import dev.aaa1115910.biliapi.entity.video.VideoShot
import dev.aaa1115910.bv.player.tv.VideoSeekBar
import dev.aaa1115910.bv.player.util.VideoShotLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.conflate

@Composable
fun VideoShot(
    modifier: Modifier = Modifier,
    videoShot: VideoShot,
    position: Long,
    duration: Long,
    coercedOffset: Dp = 0.dp
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val loader = remember(videoShot) { VideoShotLoader(videoShot) }
    val tile = videoShot.tileAt(position / 1000)
    var bitmap by remember(videoShot) { mutableStateOf<ImageBitmap?>(null) }
    var imageWidth by remember { mutableStateOf(0.dp) }

    val target by rememberUpdatedState(tile)
    LaunchedEffect(loader, tile?.url) {
        if (view.isInEditMode) return@LaunchedEffect
        bitmap = null
        // Keep the download alive across repeat keys within a sheet. Once it arrives,
        // decode the newest requested tile instead of replaying queued key presses.
        snapshotFlow { target }.conflate().collect { requested ->
            if (requested == null) return@collect
            try {
                val decoded = loader.load(requested)
                if (target == requested) bitmap = decoded?.asImageBitmap()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                bitmap = null
            }
        }
    }
    val image = bitmap ?: if (view.isInEditMode) ImageBitmap(1, 1) else return
    BoxWithConstraints(
        modifier = modifier.fillMaxWidth()
    ) {
        val fraction = (position.toFloat() / duration.coerceAtLeast(1)).coerceIn(0f, 1f)
        val coercedImageOffset = (maxWidth * fraction - imageWidth / 2)
            .coerceIn(coercedOffset, maxOf(coercedOffset, maxWidth - imageWidth - coercedOffset))
        VideoShotImage(
            modifier = Modifier
                .offset(x = coercedImageOffset)
                .onSizeChanged {
                    imageWidth = with(density) { it.width.toDp() }
                },
            bitmap = image
        )
    }
}

@Composable
fun VideoShotImage(
    modifier: Modifier = Modifier,
    bitmap: ImageBitmap
) {
    val view = LocalView.current

    Image(
        modifier = modifier
            .height(100.dp)
            .shadow(4.dp, MaterialTheme.shapes.large)
            .clip(MaterialTheme.shapes.large)
            .drawBehind {
                if (view.isInEditMode) {
                    drawLine(Color.White, Offset(center.x, 0f), Offset(center.x, size.height), 2f)
                }
            },
        bitmap = bitmap,
        contentDescription = null,
        contentScale = ContentScale.FillHeight
    )
}

@Preview
@Composable
private fun VideoShotImagePreview() {
    MaterialTheme {
        VideoShotImage(bitmap = ImageBitmap(1, 1))
    }
}

@Preview(device = "id:tv_1080p")
@Composable
private fun VideoShotPreview(@PreviewParameter(VideoShotProgressProvider::class) data: Pair<Long, Long>) {
    MaterialTheme {
        Column {
            VideoShot(
                videoShot = VideoShot(
                    times = emptyList(),
                    imageCountX = 0,
                    imageCountY = 0,
                    imageWidth = 0,
                    imageHeight = 0,
                    images = emptyList()
                ),
                position = data.second,
                duration = data.first
            )
            VideoSeekBar(
                duration = data.first,
                position = data.second,
                bufferedPercentage = 1
            )
        }
    }
}

private class VideoShotProgressProvider : PreviewParameterProvider<Pair<Long, Long>> {
    override val values = sequenceOf(
        Pair(1234_000L, 0L),
        Pair(1234_000L, 234_000L),
        Pair(1234_000L, 555_000L),
        Pair(1234_000L, 1234_000L)
    )
}