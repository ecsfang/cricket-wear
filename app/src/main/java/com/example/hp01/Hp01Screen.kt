package com.example.hp01

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import kotlin.math.min

private const val MAX_ZOOM = 3.5f
private const val DOUBLE_TAP_ZOOM = 1.8f
// How far below the key-area top the first key row is scrolled when zooming in (photo pixels).
private const val KEYS_TOP_SKIP = 14f
private const val KEY_BLINK_MS = 60L
private const val FLASH_PERIOD_MS = 350L

/**
 * Whole-screen view of the HP-01 face.
 *
 * - Tap a key: press it (registered on release; a drag cancels the press).
 * - Double-tap on the display/case: zoom the key area only (display never moves), or back out.
 * - Pinch / drag: zoom and pan.
 */
@Composable
fun Hp01Screen(resumeCount: Int = 0) {
    val context = LocalContext.current
    val store = remember { SettingsStore(context) }
    val state = remember { Hp01State(settings = store.load(), onSettingsChanged = {
            store.save(it)
            AlarmScheduler.update(context, it) // Alarm and timer must also ring when the app is closed.
        })
    }
    // After the app was paused the receiver may have changed the saved settings.
    LaunchedEffect(resumeCount) {
        if (resumeCount > 0) state.reload(store.load()) }
    val buzzer = remember { Buzzer(context) }
    DisposableEffect(Unit) { onDispose { buzzer.stop() } }
    var now by remember { mutableStateOf(LocalDateTime.now()) }

    LaunchedEffect(Unit) {
        while (true) {
            if (state.lit) now = LocalDateTime.now()
            state.tick() // Checks the alarm; the beeping itself is started by the effect below.
            delay(200)
        }
    }
    // The display goes dark a while after the last key press (5 s for time, 13 s for everything else; twice the original, since power is no concern).
    LaunchedEffect(state.wakeCount) {
        delay(state.displayTimeoutMs)
        state.sleep()
    }

    // Alarm: beep and vibrate until a key is pressed (at most 20 s).
    LaunchedEffect(state.ringCount) {
        if (state.ringCount > 0) {
            buzzer.start()
            try {
                var n = 0
                while (state.ringing && n < 40) {
                    buzzer.beep()
                    delay(500)
                    n++
                }
            } finally {
                buzzer.stop()
            }
        }
    }

    // The real display blinks briefly on every key press to show that the key was recognised.
    var keyBlink by remember { mutableStateOf(false) }
    LaunchedEffect(state.wakeCount) {
        if (state.wakeCount > 0) {
            keyBlink = true
            delay(KEY_BLINK_MS)
            keyBlink = false
        }
    }

    // Overflow and division by zero make the display flash until C is pressed.
    val flashing = state.flashing
    var flashOn by remember { mutableStateOf(true) }
    LaunchedEffect(flashing) {
        flashOn = true
        while (flashing) {
            delay(FLASH_PERIOD_MS)
            flashOn = !flashOn
        }
        flashOn = true
    }
    val displayLit = state.lit && !keyBlink && flashOn

    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    // Sizes are in face units (photo pixels); px.toSp() makes the text scale with the canvas transform.
    val styles = remember(density) {
        with(density) {
            FaceStyles(
                key = TextStyle(
                    color = Palette.keyLabel,
                    fontSize = 20f.toSp(),
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.SansSerif,
                ),
                legend = TextStyle(
                    color = Palette.legend,
                    fontSize = 14f.toSp(),
                    fontWeight = FontWeight.Medium,
                    fontFamily = FontFamily.SansSerif,
                ),
                brand = TextStyle(
                    color = Palette.brandText,
                    fontSize = 15f.toSp(),
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.SansSerif,
                    letterSpacing = 9.5f.toSp(), // the real watch spaces the brand line widely
                ),
            )
        }
    }

    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    // Key-area view: zoom, logical x at the screen centre, logical y at the top edge of the key area.
    var zoom by remember { mutableFloatStateOf(1f) }
    var cx by remember { mutableFloatStateOf(Geo.VIEW_CX) }
    var ky by remember { mutableFloatStateOf(Geo.STRIP_BOTTOM) }
    var pressedId by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    // Scale of the default (unzoomed) view; the display always uses this scale.
    fun fit(): Float = min(viewSize.width, viewSize.height) / 2f / Geo.VIEW_RADIUS

    // Screen y where the key area starts. Everything above it (the display) never moves or zooms.
    fun clipTop(): Float = viewSize.height / 2f + (Geo.STRIP_BOTTOM - Geo.VIEW_CY) * fit()

    fun clampView() {
        val s = fit() * zoom
        if (s <= 0f) return
        val halfW = viewSize.width / 2f / s
        cx = if (halfW * 2f >= Geo.BOUNDS_R - Geo.BOUNDS_L) {
            (Geo.BOUNDS_L + Geo.BOUNDS_R) / 2f
        } else {
            cx.coerceIn(Geo.BOUNDS_L + halfW, Geo.BOUNDS_R - halfW)
        }
        // The brand strip must not scroll into the key area, nor the view run past the bottom edge.
        val visibleH = (viewSize.height - clipTop()) / s
        ky = ky.coerceIn(Geo.STRIP_BOTTOM, maxOf(Geo.STRIP_BOTTOM, Geo.BOUNDS_B - visibleH))
    }

    /** Screen point in the key area -> face coordinates. */
    fun toKeyLogical(p: Offset): Offset {
        val s = fit() * zoom
        return Offset((p.x - viewSize.width / 2f) / s + cx, (p.y - clipTop()) / s + ky)
    }

    fun animateView(targetZoom: Float, tx: Float, tky: Float) {
        scope.launch {
            val z0 = zoom
            val x0 = cx
            val y0 = ky
            animate(0f, 1f, animationSpec = tween(250)) { t, _ ->
                zoom = z0 + (targetZoom - z0) * t
                cx = x0 + (tx - x0) * t
                ky = y0 + (tky - y0) * t
                clampView()
            }
        }
    }

    val text = state.displayText(now)
    val cells = remember(text) { parseCells(text) }

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged {
                viewSize = it
                clampView()
            }
            .pointerInput(Unit) {
                detectTransformGestures { centroid, pan, zoomChange, _ ->
                    // Only the key area can be zoomed and panned.
                    if (centroid.y < clipTop()) return@detectTransformGestures
                    val before = toKeyLogical(centroid)
                    zoom = (zoom * zoomChange).coerceIn(1f, MAX_ZOOM)
                    val s = fit() * zoom
                    // Keep the point under the fingers fixed, then apply the drag.
                    cx = before.x - (centroid.x + pan.x - viewSize.width / 2f) / s
                    ky = before.y - (centroid.y + pan.y - clipTop()) / s
                    clampView()
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = { offset ->
                        val key = if (offset.y >= clipTop()) {
                            val p = toKeyLogical(offset)
                            Geo.hitKey(p.x, p.y)
                        } else {
                            null
                        }
                        pressedId = key?.id
                        if (key != null) buzzer.click() // Short vibration as key feedback.
                        val released = tryAwaitRelease()
                        pressedId = null
                        if (released && key != null) state.press(key)
                    },
                    onDoubleTap = { offset ->
                        // Double-tap on the display or case: toggle the key-area zoom.
                        if (offset.y < clipTop()) {
                            if (zoom > 1.05f) {
                                animateView(1f, Geo.VIEW_CX, Geo.STRIP_BOTTOM)
                            } else {
                                animateView(DOUBLE_TAP_ZOOM, Geo.VIEW_CX, Geo.STRIP_BOTTOM + KEYS_TOP_SKIP)
                            }
                        }
                    },
                )
            },
    ) {
        val s0 = min(size.width, size.height) / 2f / Geo.VIEW_RADIUS
        // 1. The whole face at the default scale: display, case and the unzoomed keys.
        withTransform({
            translate(left = size.width / 2f - Geo.VIEW_CX * s0, top = size.height / 2f - Geo.VIEW_CY * s0)
            scale(s0, s0, Offset.Zero)
        }) {
            drawFace(displayLit, cells, if (zoom > 1.001f) null else pressedId, textMeasurer, styles)
        }
        // 2. The zoomed keys, clipped to the area below the display.
        if (zoom > 1.001f) {
            val top = clipTop()
            val s = s0 * zoom
            clipRect(left = 0f, top = top, right = size.width, bottom = size.height) {
                withTransform({
                    translate(left = size.width / 2f - cx * s, top = top - ky * s)
                    scale(s, s, Offset.Zero)
                }) {
                    drawFace(displayLit, cells, pressedId, textMeasurer, styles)
                }
            }
        }
    }
}
