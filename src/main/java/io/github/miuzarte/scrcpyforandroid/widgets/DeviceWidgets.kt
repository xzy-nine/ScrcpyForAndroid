package io.github.miuzarte.scrcpyforandroid.widgets

import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.miuzarte.scrcpyforandroid.NativeCoreFacade
import io.github.miuzarte.scrcpyforandroid.ScrcpySessionInfo
import io.github.miuzarte.scrcpyforandroid.constants.UiSpacing
import io.github.miuzarte.scrcpyforandroid.scrcpy.Scrcpy
import io.github.miuzarte.scrcpyforandroid.services.LocalInputService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text
import java.util.Locale
import kotlin.math.roundToInt

/** 触摸事件动作，与引擎侧注入协议一致。 */
private object UiMotionActions {
    const val DOWN = 0
    const val UP = 1
    const val MOVE = 2
    const val CANCEL = 3
}


/**
 * 输入法桥接参数。
 *
 * 画面层与触摸层都需要同一组输入法回调，收成一个对象传给两者，避免同一份参数在两层各写一遍。
 *
 * @param requestToken 非 0 时弹出软键盘；值变化即重新请求
 * @param onCommitText 提交文本
 * @param onDeleteSurrounding 删除光标前后的字符
 * @param onKeyEvent 按键事件；返回 true 表示已消费
 */
data class ImeBridge(
    val requestToken: Int = 0,
    val onCommitText: (suspend (String) -> Unit)? = null,
    val onDeleteSurrounding: (suspend (beforeLength: Int, afterLength: Int) -> Unit)? = null,
    val onKeyEvent: (suspend (KeyEvent) -> Boolean)? = null,
)

/**
 * FullscreenControlScreen
 *
 * Purpose:
 * - Presents a fullscreen interactive touch surface that maps Compose touch events
 *   to device coordinates and injects them via [onInjectTouch].
 * - Responsible for pointer tracking, multi-touch mapping, coordinate normalization,
 *   and lifetime of synthetic touch events sent to the device.
 *
 * Concurrency and side-effects:
 * - All heavy computations are local to the UI thread; injection itself is a quick
 *   callback (`onInjectTouch`) which delegates to native code elsewhere — keep that
 *   callback lightweight.
 * - Use `pointerInteropFilter` to receive raw MotionEvent instances for precise
 *   multi-touch handling and to map Android pointer IDs to device pointers.
 */
@Composable
fun FullscreenControlScreen(
    session: ScrcpySessionInfo,
    scrcpySession: Scrcpy.Session?,
    onDismiss: () -> Unit,
    enableBackHandler: Boolean = true,
    onInjectTouch: (action: Int, pointerId: Long, x: Int, y: Int, pressure: Float, buttons: Int) -> Unit,
    ime: ImeBridge = ImeBridge(),
) {
    var touchAreaSize by remember { mutableStateOf(IntSize.Zero) }
    val activePointerIds = remember { linkedSetOf<Int>() }
    val activePointerPositions = remember { linkedMapOf<Int, Offset>() }
    val activePointerDevicePositions = remember { linkedMapOf<Int, Pair<Int, Int>>() }
    val pointerLabels = remember { linkedMapOf<Int, Int>() }
    var nextPointerLabel by remember { mutableIntStateOf(1) }
    var activeTouchCount by remember { mutableIntStateOf(0) }
    var activeTouchDebug by remember { mutableStateOf("") }
    BackHandler(enabled = enableBackHandler, onBack = onDismiss)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInteropFilter { event ->
                if (touchAreaSize.width == 0 || touchAreaSize.height == 0) {
                    return@pointerInteropFilter true
                }

                val sessionAspect = if (session.height == 0) {
                    16f / 9f
                } else {
                    session.width.toFloat() / session.height.toFloat()
                }
                val containerWidth = touchAreaSize.width.toFloat()
                val containerHeight = touchAreaSize.height.toFloat()
                val containerAspect = containerWidth / containerHeight
                val contentWidth: Float
                val contentHeight: Float
                if (sessionAspect > containerAspect) {
                    contentWidth = containerWidth
                    contentHeight = containerWidth / sessionAspect
                } else {
                    contentHeight = containerHeight
                    contentWidth = containerHeight * sessionAspect
                }
                val contentLeft = (containerWidth - contentWidth) / 2f
                val contentTop = (containerHeight - contentHeight) / 2f

                fun isInsideContent(rawX: Float, rawY: Float): Boolean {
                    return rawX in contentLeft..(contentLeft + contentWidth) &&
                            rawY in contentTop..(contentTop + contentHeight)
                }

                fun mapToDevice(rawX: Float, rawY: Float): Pair<Int, Int> {
                    val normalizedX = ((rawX - contentLeft) / contentWidth).coerceIn(0f, 1f)
                    val normalizedY = ((rawY - contentTop) / contentHeight).coerceIn(0f, 1f)
                    val x = (normalizedX * (session.width - 1).coerceAtLeast(0)).roundToInt()
                        .coerceIn(0, (session.width - 1).coerceAtLeast(0))
                    val y = (normalizedY * (session.height - 1).coerceAtLeast(0)).roundToInt()
                        .coerceIn(0, (session.height - 1).coerceAtLeast(0))
                    return x to y
                }

                fun pointerLabel(pointerId: Int): Int {
                    val existing = pointerLabels[pointerId]
                    if (existing != null) {
                        return existing
                    }
                    val assigned = nextPointerLabel
                    nextPointerLabel += 1
                    pointerLabels[pointerId] = assigned
                    return assigned
                }

                fun refreshTouchDebug() {
                    if (activePointerIds.isEmpty()) {
                        activeTouchDebug = ""
                        return
                    }
                    activeTouchDebug = activePointerIds
                        .sortedBy { pointerLabel(it) }
                        .joinToString(separator = "\n") { pointerId ->
                            val label = pointerLabel(pointerId)
                            val pos = activePointerDevicePositions[pointerId]
                            if (pos == null) {
                                "#$label(id=$pointerId):?"
                            } else {
                                "#$label(id=$pointerId):${pos.first},${pos.second}"
                            }
                        }
                }

                fun releasePointer(pointerId: Int, reason: String) {
                    if (!activePointerIds.contains(pointerId)) return
                    val pos = activePointerPositions[pointerId] ?: Offset.Zero
                    val (x, y) = mapToDevice(pos.x, pos.y)
                    // val label = pointerLabel(pointerId)
                    // Log.d(
                    //     FULLSCREEN_TOUCH_LOG_TAG,
                    //     "抬起($reason): pointer#$label(id=$pointerId) x=$x y=$y"
                    // )
                    onInjectTouch(UiMotionActions.UP, pointerId.toLong(), x, y, 0f, 0)
                    activePointerIds -= pointerId
                    activePointerPositions.remove(pointerId)
                    activePointerDevicePositions.remove(pointerId)
                    pointerLabels.remove(pointerId)
                }

                if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
                    val toCancel = activePointerIds.toList()
                    for (pointerId in toCancel) {
                        releasePointer(pointerId, reason = "cancel")
                    }
                    activeTouchCount = activePointerIds.size
                    refreshTouchDebug()
                    return@pointerInteropFilter true
                }

                val eventPointerIds = HashSet<Int>(event.pointerCount)
                val eventPositions = HashMap<Int, Offset>(event.pointerCount)
                val eventPressures = HashMap<Int, Float>(event.pointerCount)
                for (i in 0 until event.pointerCount) {
                    val pointerId = event.getPointerId(i)
                    eventPointerIds += pointerId
                    eventPositions[pointerId] = Offset(event.getX(i), event.getY(i))
                    eventPressures[pointerId] = event.getPressure(i).coerceIn(0f, 1f)
                }

                val disappearedPointers = activePointerIds.filter { it !in eventPointerIds }
                for (pointerId in disappearedPointers) {
                    releasePointer(pointerId, reason = "missing")
                }

                val endedPointerId = when (event.actionMasked) {
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> event.getPointerId(event.actionIndex)
                    else -> null
                }

                val justPressed = HashSet<Int>()
                for (i in 0 until event.pointerCount) {
                    val pointerId = event.getPointerId(i)
                    if (pointerId == endedPointerId) continue
                    val raw = eventPositions[pointerId] ?: continue
                    val pressure = eventPressures[pointerId] ?: 0f
                    if (!activePointerIds.contains(pointerId)) {
                        if (!isInsideContent(raw.x, raw.y)) continue
                        val (x, y) = mapToDevice(raw.x, raw.y)
                        // val label = pointerLabel(pointerId)
                        // Log.d(
                        //     FULLSCREEN_TOUCH_LOG_TAG,
                        //     "按下: pointer#$label(id=$pointerId) x=$x y=$y"
                        // )
                        activePointerIds += pointerId
                        activePointerPositions[pointerId] = raw
                        activePointerDevicePositions[pointerId] = x to y
                        justPressed += pointerId
                        onInjectTouch(UiMotionActions.DOWN, pointerId.toLong(), x, y, pressure, 0)
                    }
                }

                for (i in 0 until event.pointerCount) {
                    val pointerId = event.getPointerId(i)
                    if (!activePointerIds.contains(pointerId)) continue
                    if (pointerId == endedPointerId) continue
                    if (pointerId in justPressed) continue
                    val raw = eventPositions[pointerId] ?: continue
                    val pressure = eventPressures[pointerId] ?: 0f
                    activePointerPositions[pointerId] = raw
                    val (x, y) = mapToDevice(raw.x, raw.y)
                    activePointerDevicePositions[pointerId] = x to y
                    onInjectTouch(UiMotionActions.MOVE, pointerId.toLong(), x, y, pressure, 0)
                }

                if (endedPointerId != null) {
                    val endPos = eventPositions[endedPointerId]
                    if (endPos != null) {
                        activePointerPositions[endedPointerId] = endPos
                    }
                    releasePointer(endedPointerId, reason = "event")
                }

                activeTouchCount = activePointerIds.size
                refreshTouchDebug()
                true
            }
            .onSizeChanged { touchAreaSize = it },
    ) {
        val sessionAspect = if (session.height == 0) {
            16f / 9f
        } else {
            session.width.toFloat() / session.height.toFloat()
        }
        val containerAspect = maxWidth.value / maxHeight.value
        val fittedModifier = if (sessionAspect > containerAspect) {
            Modifier
                .fillMaxWidth()
                .aspectRatio(sessionAspect)
        } else {
            Modifier
                .fillMaxHeight()
                .aspectRatio(sessionAspect)
        }

        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .then(fittedModifier),
        ) {
            ScrcpyVideoSurface(
                modifier = Modifier.fillMaxSize(),
                session = session,
                ime = ime,
            )
        }

    }
}

/**
 * ScrcpyVideoSurface
 *
 * Purpose:
 * - Hosts a `ScrcpyInputSurfaceView` and bridges its `Surface` to `nativeCore` for video rendering.
 * - Supports IME input through `ScrcpyInputSurfaceView.InputCallbacks`.
 * - Ensures only a single `Surface` instance is registered at any time.
 *
 * Concurrency / lifecycle:
 * - `currentSurface` is only mutated on the UI thread via SurfaceHolder callbacks.
 * - Registration to `nativeCore` is triggered from a [LaunchedEffect] when both
 *   `session` and `currentSurface` are available. Unregistration happens in
 *   `surfaceDestroyed` and `DisposableEffect.onDispose` to guarantee
 *   cleanup even if the composable leaves composition.
 *
 * Reliability notes:
 * - Always release old surfaces before assigning new ones to avoid native renderer
 *   referencing stale surfaces.
 */
@Composable
private fun ScrcpyVideoSurface(
    modifier: Modifier,
    session: ScrcpySessionInfo?,
    ime: ImeBridge = ImeBridge(),
) {
    var currentSurface by remember { mutableStateOf<Surface?>(null) }
    var currentSurfaceView by remember { mutableStateOf<ScrcpyInputSurfaceView?>(null) }
    val scope = rememberCoroutineScope()
    val ioScope = remember { CoroutineScope(SupervisorJob() + Dispatchers.IO) }

    LaunchedEffect(session, currentSurface) {
        if (session != null && currentSurface != null) {
            NativeCoreFacade.attachVideoSurface(currentSurface!!)
        }
    }

    LaunchedEffect(session?.width, session?.height, currentSurfaceView) {
        val surfaceView = currentSurfaceView ?: return@LaunchedEffect
        val currentSession = session ?: return@LaunchedEffect
        if (currentSession.width > 0 && currentSession.height > 0) {
            surfaceView.holder.setFixedSize(currentSession.width, currentSession.height)
        }
    }

    LaunchedEffect(ime.requestToken, currentSurfaceView) {
        if (ime.requestToken == 0) return@LaunchedEffect
        val surfaceView = currentSurfaceView ?: return@LaunchedEffect
        surfaceView.setCommitTextEnabled(true)
        io.github.miuzarte.scrcpyforandroid.services.LocalInputService.showSoftKeyboard(surfaceView)
    }

    DisposableEffect(Unit) {
        onDispose {
            val surface = currentSurface
            if (surface != null) {
                NativeCoreFacade.detachVideoSurface(surface, releaseDecoder = true)
            }
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            ScrcpyInputSurfaceView(context).apply {
                currentSurfaceView = this
                inputCallbacks = object : ScrcpyInputSurfaceView.InputCallbacks {
                    override fun handleKeyEvent(event: KeyEvent): Boolean {
                        val handler = ime.onKeyEvent ?: return false
                        ioScope.launch {
                            handler(event)
                        }
                        return true
                    }

                    override fun handleCommitText(text: CharSequence): Boolean {
                        val handler = ime.onCommitText ?: return false
                        ioScope.launch {
                            handler(text.toString())
                        }
                        return true
                    }

                    override fun handleDeleteSurroundingText(
                        beforeLength: Int,
                        afterLength: Int
                    ): Boolean {
                        val handler = ime.onDeleteSurrounding ?: return false
                        ioScope.launch {
                            handler(beforeLength, afterLength)
                        }
                        return true
                    }
                }
                holder.addCallback(object : android.view.SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: android.view.SurfaceHolder) {
                        val newSurface = holder.surface
                        if (!newSurface.isValid) return
                        currentSurface = newSurface
                        if (session != null) {
                            scope.launch {
                                NativeCoreFacade.attachVideoSurface(newSurface)
                            }
                        }
                    }

                    override fun surfaceChanged(
                        holder: android.view.SurfaceHolder,
                        format: Int,
                        width: Int,
                        height: Int
                    ) = Unit

                    override fun surfaceDestroyed(holder: android.view.SurfaceHolder) {
                        val surface = currentSurface
                        currentSurface = null
                        if (surface != null) {
                            scope.launch {
                                NativeCoreFacade.detachVideoSurface(surface, releaseDecoder = true)
                            }
                        }
                    }
                })
            }
        },
        update = { view ->
            if (ime.requestToken == 0) {
                view.setCommitTextEnabled(false)
            }
        },
    )
}