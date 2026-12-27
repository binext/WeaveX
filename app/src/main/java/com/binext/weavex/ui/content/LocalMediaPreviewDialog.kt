package com.binext.weavex.ui.content

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import android.view.MotionEvent
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil3.compose.AsyncImage
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.outlined.Close
import com.composables.icons.materialsymbols.outlined.Play_arrow
import com.composables.icons.materialsymbols.outlined.Pause
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale

/** A local preview item; original files are read-only and never modified by the viewer. */
internal data class LocalPreviewMedia(
    val path: String,
    val label: String,
    val isVideo: Boolean,
)

private class PreviewPlayback {
    var view by mutableStateOf<VideoView?>(null)
    var ready by mutableStateOf(false)
    var playing by mutableStateOf(false)
    var duration by mutableStateOf(0)
    var position by mutableStateOf(0)
    var error by mutableStateOf<String?>(null)
    var wantsPlay = true
    var completed = false
    var mountEpoch by mutableStateOf(0)

    fun pause() {
        wantsPlay = false
        view?.let { current ->
            if (ready) runCatching {
                if (!completed) {
                    val currentPosition = current.currentPosition.coerceAtLeast(0)
                    if (currentPosition > 0 || position == 0) position = currentPosition
                }
                current.pause()
            }
        }
        playing = false
    }

    /** Do not rely on a background composition frame to dispose the native decoder. */
    fun suspendPlayback() {
        pause()
        view?.let {
            release(it)
            mountEpoch++
        }
    }

    fun fail() {
        ready = false
        playing = false
        wantsPlay = false
        error = "无法在模块内播放此视频"
    }

    fun start(current: VideoView) {
        runCatching {
            if (completed || (duration > 0 && position >= duration)) {
                current.seekTo(0)
                position = 0
                completed = false
            }
            current.start()
            playing = true
        }.onFailure { fail() }
    }

    fun release(current: VideoView) {
        // Ignore late disposal of a previous surface, and detach all player callbacks first.
        if (view === current) {
            if (ready && !completed) runCatching {
                val currentPosition = current.currentPosition.coerceAtLeast(0)
                // A destroyed Surface may already have reset the native position to zero.
                if (currentPosition > 0 || position == 0) position = currentPosition
            }
            ready = false
            playing = false
            view = null
        }
        current.setOnPreparedListener(null)
        current.setOnCompletionListener(null)
        current.setOnErrorListener(null)
        runCatching { current.stopPlayback() }
    }
}

/**
 * One preview dialog for images and videos. Only the settled visible video owns a VideoView.
 * The host Activity lifecycle is observed directly: injected dialog lifecycle owners can stay
 * resumed even after WeChat goes into the background.
 */
@Composable
internal fun LocalMediaPreviewDialog(
    media: List<LocalPreviewMedia>,
    initialPage: Int,
    onDismiss: () -> Unit,
    onOpenExternal: (Int) -> Unit,
) {
    if (media.isEmpty()) return
    val pager = rememberPagerState(initialPage = initialPage.coerceIn(media.indices)) { media.size }
    val states = remember(media) { List(media.size) { PreviewPlayback() } }
    var fullscreen by remember { mutableStateOf(false) }
    var foreground by remember { mutableStateOf(true) }
    val host = LocalContext.current.findPreviewActivity()
    DisposableEffect(host, states) {
        val callbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                if (activity === host) foreground = true
            }
            override fun onActivityPaused(activity: Activity) {
                if (activity === host) {
                    foreground = false
                    states.forEach { it.suspendPlayback() }
                }
            }
            override fun onActivityStopped(activity: Activity) {
                if (activity === host) {
                    foreground = false
                    states.forEach { it.suspendPlayback() }
                }
            }
            override fun onActivityDestroyed(activity: Activity) {
                if (activity === host) {
                    foreground = false
                    states.forEach { state -> state.view?.let { state.release(it) } }
                }
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        }
        host?.application?.registerActivityLifecycleCallbacks(callbacks)
        onDispose {
            host?.application?.unregisterActivityLifecycleCallbacks(callbacks)
            states.forEach { state -> state.view?.let { state.release(it) } }
        }
    }
    val dismiss = { if (fullscreen) fullscreen = false else onDismiss() }
    Dialog(
        onDismissRequest = dismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = !fullscreen,
            decorFitsSystemWindows = !fullscreen,
        ),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(fullscreen, window) {
            val controller = window?.let { WindowInsetsControllerCompat(it, it.decorView) }
            if (fullscreen) {
                controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller?.hide(WindowInsetsCompat.Type.systemBars())
            }
            onDispose {
                if (fullscreen) controller?.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        val current = media[pager.currentPage]
        val hasVideos = media.any { it.isVideo }
        val previewHeight = (LocalConfiguration.current.screenHeightDp.dp * 0.52f).coerceIn(180.dp, 420.dp)
        val shape = if (fullscreen) RoundedCornerShape(0.dp) else RoundedCornerShape(14.dp)
        Column(
            modifier = (if (fullscreen) Modifier.fillMaxSize() else Modifier.fillMaxWidth())
                .clip(shape).background(Color.Black),
        ) {
            // Retain the original tap-to-close image presentation for image-only previews.
            if (hasVideos || fullscreen) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(MaterialSymbols.Outlined.Close, "关闭预览", tint = Color.White)
                    }
                    Text(
                        text = "${pager.currentPage + 1}/${media.size}",
                        color = Color.White.copy(alpha = 0.8f),
                        style = MaterialTheme.typography.labelMedium,
                    )
                    TextButton(onClick = { fullscreen = !fullscreen }) {
                        Text(if (fullscreen) "退出全屏" else "全屏", color = Color.White)
                    }
                }
            }
            val pageContent: @Composable (Int) -> Unit = { page ->
                val item = media[page]
                if (item.isVideo) {
                    PreviewVideo(
                        media = item,
                        state = states[page],
                        active = foreground && page == pager.settledPage && !pager.isScrollInProgress,
                        fullscreen = fullscreen,
                        previewHeight = previewHeight,
                        onOpenExternal = {
                            states[page].pause()
                            states[page].view?.let { states[page].release(it) }
                            onOpenExternal(page)
                        },
                    )
                } else {
                    Box(
                        (if (fullscreen) Modifier.fillMaxSize() else Modifier.fillMaxWidth())
                            .clickable { dismiss() },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (File(item.path).isFile) {
                            AsyncImage(
                                model = File(item.path), contentDescription = item.label,
                                imageLoader = GlobalImageLoader, contentScale = ContentScale.Fit,
                                modifier = if (fullscreen) Modifier.fillMaxSize() else Modifier.fillMaxWidth(),
                            )
                        } else {
                            Text("附件已缺失", color = Color.White, modifier = Modifier.height(120.dp))
                        }
                    }
                }
            }
            if (media.size == 1 && !fullscreen && !current.isVideo) {
                pageContent(0)
            } else {
                Box(
                    if (fullscreen) Modifier.fillMaxWidth().weight(1f)
                    else Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 540.dp),
                ) {
                    HorizontalPager(
                        state = pager,
                        modifier = if (fullscreen) Modifier.fillMaxSize() else Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) { page -> pageContent(page) }
                    if (!hasVideos && media.size > 1) {
                        Text(
                            "${pager.currentPage + 1}/${media.size}", color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp)
                                .clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.55f))
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewVideo(
    media: LocalPreviewMedia,
    state: PreviewPlayback,
    active: Boolean,
    fullscreen: Boolean,
    previewHeight: androidx.compose.ui.unit.Dp,
    onOpenExternal: () -> Unit,
) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val missing = !File(media.path).isFile
    val view = state.view
    LaunchedEffect(active) { if (!active) drag = null }
    LaunchedEffect(view, state.ready, active) {
        if (view == null || !active || !state.ready) return@LaunchedEffect
        while (true) {
            if (state.view !== view) break
            runCatching {
                if (drag == null && !state.completed) {
                    val currentPosition = view.currentPosition.coerceAtLeast(0)
                    // During a Surface resize a temporary zero is not a real seek.
                    if (currentPosition > 0 || state.position == 0) state.position = currentPosition
                }
                state.playing = view.isPlaying
            }
            delay(250)
        }
    }
    Column(if (fullscreen) Modifier.fillMaxSize() else Modifier.fillMaxWidth()) {
        Box(
            (if (fullscreen) Modifier.fillMaxWidth().weight(1f) else Modifier.fillMaxWidth().height(previewHeight))
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            if (missing) {
                Text("视频附件已缺失", color = Color.White)
            } else if (state.error != null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(state.error.orEmpty(), color = Color.White)
                    TextButton(onClick = onOpenExternal) { Text("使用外部播放器", color = Color.White) }
                }
            } else if (active) {
                key(state.mountEpoch) {
                    AndroidView(
                        factory = { context ->
                            // No native controller: touches are reserved for the Compose pager/controls.
                            object : VideoView(context) {
                                override fun onTouchEvent(event: MotionEvent): Boolean = false
                                override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
                                    super.onWindowFocusChanged(hasWindowFocus)
                                    if (state.view !== this || !state.ready) return
                                    if (!hasWindowFocus) state.pause()
                                    else if (state.wantsPlay && !state.playing) state.start(this)
                                }
                            }.also { playerView ->
                                state.view = playerView
                                state.ready = false
                                playerView.setOnPreparedListener { player ->
                                    if (state.view !== playerView) return@setOnPreparedListener
                                    runCatching {
                                        state.duration = player.duration.coerceAtLeast(0)
                                        state.ready = true
                                        val seek = state.position.coerceIn(0, state.duration)
                                        if (seek > 0) playerView.seekTo(seek)
                                        if (state.wantsPlay && playerView.hasWindowFocus()) {
                                            state.start(playerView)
                                        } else {
                                            // Seeking on a paused player also renders a first frame.
                                            if (seek == 0) playerView.seekTo(1)
                                            state.playing = false
                                        }
                                    }.onFailure { state.fail() }
                                }
                                playerView.setOnCompletionListener {
                                    if (state.view === playerView) {
                                        state.position = state.duration
                                        state.completed = true
                                        state.playing = false
                                        state.wantsPlay = false
                                    }
                                }
                                playerView.setOnErrorListener { _, _, _ ->
                                    if (state.view === playerView) {
                                        state.fail()
                                    }
                                    true
                                }
                                runCatching { playerView.setVideoPath(media.path) }.onFailure {
                                    state.error = "无法打开此视频"
                                    state.wantsPlay = false
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                        onReset = null,
                        onRelease = { state.release(it) },
                    )
                }
            } else {
                Icon(MaterialSymbols.Outlined.Play_arrow, "视频", tint = Color.White, modifier = Modifier.size(40.dp))
            }
        }
        if (!missing && state.error == null) {
            val total = state.duration.coerceAtLeast(1)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    enabled = active && state.ready,
                    onClick = {
                        val player = state.view ?: return@IconButton
                        if (state.playing) {
                            state.pause()
                        } else {
                            state.wantsPlay = true
                            state.start(player)
                        }
                    },
                ) {
                    Icon(
                        if (state.playing) MaterialSymbols.Outlined.Pause else MaterialSymbols.Outlined.Play_arrow,
                        if (state.playing) "暂停" else "播放", tint = Color.White,
                    )
                }
                Text(previewTime((drag?.toInt() ?: state.position)), color = Color.White, style = MaterialTheme.typography.labelSmall)
                Slider(
                    value = (drag ?: state.position.toFloat()).coerceIn(0f, total.toFloat()),
                    onValueChange = { drag = it },
                    onValueChangeFinished = {
                        drag?.toInt()?.let { target ->
                            if (state.ready) runCatching { state.view?.seekTo(target) }.onFailure { state.fail() }
                            state.position = target
                            state.completed = false
                        }
                        drag = null
                    },
                    enabled = active && state.ready && state.duration > 0,
                    valueRange = 0f..total.toFloat(),
                    modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White, activeTrackColor = Color.White,
                        inactiveTrackColor = Color.White.copy(alpha = 0.25f),
                    ),
                )
                Text(previewTime(state.duration), color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

private fun previewTime(milliseconds: Int): String {
    val seconds = milliseconds.coerceAtLeast(0) / 1000
    val hours = seconds / 3600
    return if (hours > 0) String.format(Locale.ROOT, "%d:%02d:%02d", hours, seconds / 60 % 60, seconds % 60)
    else String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
}

private fun Context.findPreviewActivity(): Activity? {
    var value: Context = this
    while (value is ContextWrapper) {
        if (value is Activity) return value
        val base = value.baseContext
        if (base === value) break
        value = base
    }
    return value as? Activity
}
