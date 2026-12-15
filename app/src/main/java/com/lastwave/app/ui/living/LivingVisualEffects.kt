@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)

package com.lastwave.app.ui.living

import android.content.Context
import android.graphics.RuntimeShader
import android.graphics.RenderEffect as AndroidRenderEffect
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.view.Surface
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.R
import com.lastwave.app.data.living.AcousticGlassMath
import com.lastwave.app.data.living.AcousticGlassParams
import com.lastwave.app.data.living.BreathingMath
import com.lastwave.app.data.living.CoverFrameStyle
import com.lastwave.app.data.living.GlitchCutMath
import com.lastwave.app.data.living.GrammarParticle
import com.lastwave.app.data.living.GravityTiltMath
import com.lastwave.app.data.living.ParticleBurstRequest
import com.lastwave.app.data.living.ParticleGrammarEngine
import com.lastwave.app.data.living.ParticleKind
import com.lastwave.app.data.living.SeasonKind
import com.lastwave.app.data.living.SeasonalSkinEngine
import com.lastwave.app.data.living.SingingTypeMath
import com.lastwave.app.data.living.TransitionVisualEvent
import com.lastwave.app.playback.rhythm.FluidRhythmEngine
import com.lastwave.app.ui.common.LocalAmbientAnimationsActive
import com.lastwave.app.ui.player.rememberPlayerReduceMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Immutable
data class LivingVisualSnapshot(
    val breathingEnabled: Boolean = true,
    val breathingPulse: Float = 0f,
    val acousticGlassEnabled: Boolean = true,
    val acousticParams: AcousticGlassParams = AcousticGlassMath.modulate(0f, 0f, 0f, false),
    val gravityShelvesEnabled: Boolean = true,
    val gravityTilt: Offset = Offset.Zero,
    val singingTypographyEnabled: Boolean = true,
    val vocalEnergy: Float = 0f,
    val bassEnergy: Float = 0f,
    val highEnergy: Float = 0f,
    val glitchCutEnabled: Boolean = true,
    val seasonKind: SeasonKind? = null,
    val coverFrameStyle: CoverFrameStyle = CoverFrameStyle.CLEAN_GLASS,
    val coverCornerDp: Int = 22,
    val coverBleedStrength: Float = 0.72f,
    val artworkColorTintCards: Boolean = true,
    val hardwareSkinPref: String = "off",
    val pocketUniverseMini: Boolean = false,
    val particleGrammarEnabled: Boolean = true,
    val vinylRitualForLocal: Boolean = false,
    val vinylRitualAlways: Boolean = false,
    val isPlaying: Boolean = false,
)

val LocalLivingVisualState = compositionLocalOf { LivingVisualSnapshot() }

/** Callback so any UI component (like Heart button) can trigger a particle burst at a screen fraction. */
val LocalParticleBurstTrigger = staticCompositionLocalOf<(ParticleKind, Float, Float) -> Unit> { { _, _, _ -> } }

/** Shared AGSL horizontal slice RGB-split shader for Glitch-Cut Transitions (#5) on API 33+. */
private const val GLITCH_CUT_AGSL = """
    uniform shader content;
    uniform float2 size;
    uniform float progress;
    uniform float seed;
    half4 main(float2 coord) {
        float env = sin(progress * 3.14159265) * (1.0 - progress * 0.35);
        float band = floor(coord.y / max(size.y / 9.0, 1.0));
        float h = fract(sin(band * 91.7 + seed * 17.3 + floor(progress * 10.0) * 13.1) * 43758.5453);
        float shift = (h - 0.5) * 44.0 * env;
        float split = (6.0 + 16.0 * h) * env;
        float2 base = float2(clamp(coord.x + shift, 0.0, size.x), coord.y);
        half r = content.eval(float2(clamp(base.x + split, 0.0, size.x), base.y)).r;
        half g = content.eval(base).g;
        half b = content.eval(float2(clamp(base.x - split, 0.0, size.x), base.y)).b;
        half a = content.eval(base).a;
        return half4(r, g, b, a);
    }
"""

/** Pre-built lattice of Google Sans Flex variable-font cuts so Singing Typography never allocates per frame. */
object SingingFontPool {
    private val weights = intArrayOf(450, 600, 740, 860, 960)
    private val widths = floatArrayOf(100f, 108f, 118f)
    private val slants = floatArrayOf(0f, -4f, -8f)

    private val cache: Array<FontFamily> by lazy {
        Array(weights.size * widths.size * slants.size) { idx ->
            val wi = idx / (widths.size * slants.size)
            val rem = idx % (widths.size * slants.size)
            val wdi = rem / slants.size
            val si = rem % slants.size
            val wght = weights[wi]
            FontFamily(
                Font(
                    R.font.google_sans_flex,
                    weight = when {
                        wght >= 800 -> FontWeight.ExtraBold
                        wght >= 700 -> FontWeight.Bold
                        wght >= 600 -> FontWeight.SemiBold
                        else -> FontWeight.Medium
                    },
                    variationSettings = FontVariation.Settings(
                        FontVariation.weight(wght),
                        FontVariation.width(widths[wdi]),
                        FontVariation.Setting("slnt", slants[si]),
                        FontVariation.Setting("ROND", 80f),
                        FontVariation.Setting("opsz", 36f),
                    ),
                ),
            )
        }
    }

    fun pick(weight: Int, width: Float, slant: Float): FontFamily {
        val wi = weights.indices.minByOrNull { kotlin.math.abs(weights[it] - weight) } ?: 2
        val wdi = widths.indices.minByOrNull { kotlin.math.abs(widths[it] - width) } ?: 0
        val si = slants.indices.minByOrNull { kotlin.math.abs(slants[it] - slant) } ?: 0
        return cache[(wi * widths.size + wdi) * slants.size + si]
    }
}

/**
 * #1, #2, #3, #4, #9, #23 Root host providing live visual signals to the whole
 * Compose tree without polling or recomposing heavy subtrees unnecessarily.
 */
@Composable
fun LivingVisualHost(
    viewModel: LivingStudioViewModel = hiltViewModel(),
    content: @Composable () -> Unit,
) {
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val bands by viewModel.bandLevels.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val ambientActive = LocalAmbientAnimationsActive.current
    val reduceMotion = rememberPlayerReduceMotion()

    val isPlaying = playerState.isPlaying
    val activeMotion = ambientActive && !reduceMotion

    // #1 Breathing Shell pulse (30 Hz only when enabled + playing + visible)
    var breathingPulse by remember { mutableFloatStateOf(0f) }
    var timeSec by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(prefs.breathingShell, isPlaying, activeMotion) {
        if (!prefs.breathingShell || !isPlaying || !activeMotion) {
            breathingPulse = 0f
            return@LaunchedEffect
        }
        var lastNanos = withFrameNanos { it }
        while (true) {
            delay(33L)
            val now = withFrameNanos { it }
            val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.1f)
            lastNanos = now
            timeSec += dt
            val rhythm = FluidRhythmEngine.tick(dt, true)
            breathingPulse = BreathingMath.pulse(timeSec, rhythm, isPlaying = true, beatLocked = true)
        }
    }

    // #3 Gravity Tilt (single shared sensor registration for the entire app)
    val gravityTilt by rememberGravityTilt(enabled = prefs.gravityShelves && activeMotion)

    // #2 Acoustic Glass parameters
    val bass = (bands.sub * 0.55f + bands.bass * 0.45f).coerceIn(0f, 1f)
    val mid = (bands.lowMid * 0.4f + bands.vocal * 0.6f).coerceIn(0f, 1f)
    val high = bands.high.coerceIn(0f, 1f)
    val acousticParams = remember(prefs.acousticGlass, bass, mid, high, isPlaying, timeSec) {
        if (prefs.acousticGlass) AcousticGlassMath.modulate(bass, mid, high, isPlaying, timeSec)
        else AcousticGlassMath.modulate(0f, 0f, 0f, false)
    }

    // #9 Seasonal Skin
    val seasonKind = remember(prefs.seasonalSkin) {
        val cal = Calendar.getInstance()
        SeasonalSkinEngine.resolve(
            preferenceId = prefs.seasonalSkin,
            month1Based = cal.get(Calendar.MONTH) + 1,
            dayOfMonth = cal.get(Calendar.DAY_OF_MONTH),
        )
    }

    val snapshot = remember(
        prefs, breathingPulse, acousticParams, gravityTilt,
        bands.vocal, bass, high, seasonKind, isPlaying,
    ) {
        LivingVisualSnapshot(
            breathingEnabled = prefs.breathingShell,
            breathingPulse = breathingPulse,
            acousticGlassEnabled = prefs.acousticGlass,
            acousticParams = acousticParams,
            gravityShelvesEnabled = prefs.gravityShelves,
            gravityTilt = gravityTilt,
            singingTypographyEnabled = prefs.singingTypography,
            vocalEnergy = bands.vocal,
            bassEnergy = bass,
            highEnergy = high,
            glitchCutEnabled = prefs.glitchCutTransitions,
            seasonKind = seasonKind,
            coverFrameStyle = CoverFrameStyle.fromId(prefs.coverFrameStyle),
            coverCornerDp = prefs.coverCornerDp.coerceIn(4, 36),
            coverBleedStrength = prefs.coverBleedStrength.coerceIn(0f, 1f),
            artworkColorTintCards = prefs.artworkColorTintCards,
            hardwareSkinPref = prefs.playerHardwareSkin,
            pocketUniverseMini = prefs.pocketUniverseMini,
            particleGrammarEnabled = prefs.particleGrammar,
            vinylRitualForLocal = prefs.vinylRitualForLocal,
            vinylRitualAlways = prefs.vinylRitualAlways,
            isPlaying = isPlaying,
        )
    }

    val triggerBurst: (ParticleKind, Float, Float) -> Unit = remember(viewModel) {
        { kind, x, y -> viewModel.controller.emitBurst(kind, x, y) }
    }

    CompositionLocalProvider(
        LocalLivingVisualState provides snapshot,
        LocalParticleBurstTrigger provides triggerBurst,
    ) {
        Box(Modifier.fillMaxSize()) {
            content()
            if (seasonKind != null && activeMotion) {
                SeasonalSkinOverlay(kind = seasonKind, modifier = Modifier.fillMaxSize())
            }
            if (prefs.particleGrammar && activeMotion) {
                ParticleGrammarOverlay(bursts = viewModel.particleBursts, modifier = Modifier.fillMaxSize())
            }
        }
    }
}

/** #3 Shared rotation-vector / gravity tilt sensor state. */
@Composable
fun rememberGravityTilt(enabled: Boolean): State<Offset> {
    val context = LocalContext.current
    val tilt = remember { mutableStateOf(Offset.Zero) }
    DisposableEffect(context, enabled) {
        if (!enabled) {
            tilt.value = Offset.Zero
            return@DisposableEffect onDispose {}
        }
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (sm == null || sensor == null) {
            tilt.value = Offset.Zero
            return@DisposableEffect onDispose {}
        }
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        var baseX = Float.NaN
        var baseY = Float.NaN
        var smoothX = 0f
        var smoothY = 0f
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val rawX = event.values.getOrNull(0) ?: return
                val rawY = event.values.getOrNull(1) ?: return
                @Suppress("DEPRECATION")
                val rot = wm?.defaultDisplay?.rotation ?: Surface.ROTATION_0
                val (ax, ay) = when (rot) {
                    Surface.ROTATION_90 -> -rawY to rawX
                    Surface.ROTATION_180 -> -rawX to -rawY
                    Surface.ROTATION_270 -> rawY to -rawX
                    else -> rawX to rawY
                }
                if (baseX.isNaN()) {
                    baseX = ax; baseY = ay
                }
                // Slow baseline drift adaptation so holding phone at a new angle feels natural.
                baseX += (ax - baseX) * 0.008f
                baseY += (ay - baseY) * 0.008f
                val dx = ((ax - baseX) / 4.2f).coerceIn(-1f, 1f)
                val dy = ((ay - baseY) / 4.2f).coerceIn(-1f, 1f)
                smoothX += (dx - smoothX) * 0.16f
                smoothY += (dy - smoothY) * 0.16f
                tilt.value = Offset(-smoothX, smoothY)
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { sm.unregisterListener(listener) }
    }
    return tilt
}

/** #3 Applies physical tilt & depth parallax when Gravity Shelves is enabled. */
@Composable
fun Modifier.gravityShelf(depth: Float = 1f): Modifier {
    val state = LocalLivingVisualState.current
    if (!state.gravityShelvesEnabled) return this
    val density = LocalDensity.current.density
    val t = GravityTiltMath.transform(state.gravityTilt.x, state.gravityTilt.y, depth)
    return this.graphicsLayer {
        cameraDistance = 14f * density
        rotationX = t.rotationXDeg
        rotationY = t.rotationYDeg
        translationX = t.layerOffsetX
        translationY = t.layerOffsetY
    }
}

/** #4 Singing Typography headline that modulates variable axes with vocal energy. */
@Composable
fun SingingHeadline(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
    overflow: TextOverflow = TextOverflow.Ellipsis,
) {
    val state = LocalLivingVisualState.current
    val active = state.singingTypographyEnabled && state.isPlaying
    val axes = remember(active, state.vocalEnergy) {
        SingingTypeMath.axesFor(state.vocalEnergy, syllableProgress = 0.5f, isActive = active, baseWeight = 760)
    }
    val resolvedStyle = if (active) {
        style.copy(fontFamily = SingingFontPool.pick(axes.weight, axes.width, axes.slant))
    } else style
    Text(
        text = text,
        style = resolvedStyle,
        color = color,
        maxLines = maxLines,
        overflow = overflow,
        modifier = modifier.graphicsLayer {
            if (active) {
                scaleX = axes.scaleBoost
                scaleY = axes.scaleBoost
            }
        },
    )
}

/**
 * #5 Glitch-Cut Transitions: RGB-split horizontal slice glitch on skip/seek
 * and vinyl-style radial wipe on Automix blends.
 */
@Composable
fun Modifier.glitchCutArtwork(
    trackKey: String,
    positionMs: Long,
    isAutomixBlending: Boolean = false,
    blendProgress: Float = 0f,
): Modifier {
    val state = LocalLivingVisualState.current
    if (!state.glitchCutEnabled) return this
    val glitchAnim = remember { Animatable(0f) }
    var lastTrack by remember { mutableStateOf(trackKey) }
    var lastPos by remember { mutableStateOf(positionMs) }
    var glitchSeed by remember { mutableStateOf(1) }

    LaunchedEffect(trackKey, positionMs) {
        val isTrackJump = trackKey != lastTrack
        val isSeekJump = trackKey == lastTrack && kotlin.math.abs(positionMs - lastPos) > 2_500L
        lastTrack = trackKey
        lastPos = positionMs
        if ((isTrackJump || isSeekJump) && !isAutomixBlending) {
            glitchSeed = trackKey.hashCode() xor positionMs.toInt()
            glitchAnim.snapTo(0f)
            glitchAnim.animateTo(1f, tween(380))
        }
    }

    val shader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(GLITCH_CUT_AGSL) }.getOrNull()
        } else null
    }

    return this
        .graphicsLayer {
            val p = glitchAnim.value
            if (shader != null && p > 0.01f && p < 0.99f && size.width > 1f && size.height > 1f) {
                shader.setFloatUniform("size", size.width, size.height)
                shader.setFloatUniform("progress", p)
                shader.setFloatUniform("seed", (glitchSeed % 997).toFloat())
                renderEffect = AndroidRenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
            } else {
                renderEffect = null
            }
        }
        .drawWithContent {
            drawContent()
            val p = glitchAnim.value
            if (shader == null && p > 0.01f && p < 0.99f) {
                val slices = GlitchCutMath.slices(glitchSeed, p)
                for (s in slices) {
                    val top = s.yFraction * size.height
                    val h = (s.heightFraction * size.height).coerceAtLeast(2f)
                    clipRect(0f, top, size.width, (top + h).coerceAtMost(size.height)) {
                        drawRect(Color.Cyan.copy(alpha = 0.16f), Offset(s.offsetXFraction * size.width - s.rgbSplitPx, top), Size(size.width, h))
                        drawRect(Color.Magenta.copy(alpha = 0.16f), Offset(s.offsetXFraction * size.width + s.rgbSplitPx, top), Size(size.width, h))
                    }
                }
            }
            if (isAutomixBlending && blendProgress in 0.02f..0.98f) {
                val sweep = GlitchCutMath.automixWipeDegrees(blendProgress)
                drawArc(
                    color = Color.White.copy(alpha = 0.18f),
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = true,
                )
                drawArc(
                    color = Color.White.copy(alpha = 0.55f),
                    startAngle = -90f + sweep - 6f,
                    sweepAngle = 6f,
                    useCenter = false,
                    style = Stroke(width = 3f),
                )
            }
        }
}

/** #9 Seasonal Skins overlay: winter frost, monsoon streaks, festival grain, spring bloom, autumn ember. */
@Composable
fun SeasonalSkinOverlay(kind: SeasonKind, modifier: Modifier = Modifier) {
    var phase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(kind) {
        while (true) {
            delay(33L)
            phase = (phase + 0.02f) % 1000f
        }
    }
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        when (kind) {
            SeasonKind.WINTER_FROST -> {
                val frost = Color(0xFFBFE9FF).copy(alpha = 0.16f)
                drawRect(frost, Offset.Zero, Size(w, 8f))
                drawRect(frost, Offset(0f, h - 8f), Size(w, 8f))
                for (i in 0 until 26) {
                    val x = ((i * 73.7f + sin(phase + i) * 24f) % w + w) % w
                    val y = ((phase * 48f * (0.7f + (i % 4) * 0.25f) + i * 97f) % h)
                    drawCircle(Color.White.copy(alpha = 0.22f), radius = 1.6f + (i % 3), center = Offset(x, y))
                }
            }
            SeasonKind.MONSOON_STREAKS -> {
                for (i in 0 until 28) {
                    val x = ((i * 61.3f + phase * 36f) % w)
                    val y = ((phase * 340f + i * 83f) % (h + 80f)) - 40f
                    drawLine(
                        color = Color(0xFF90CAF9).copy(alpha = 0.22f),
                        start = Offset(x, y),
                        end = Offset(x - 10f, y + 36f),
                        strokeWidth = 1.6f,
                        cap = StrokeCap.Round,
                    )
                }
            }
            SeasonKind.FESTIVAL_CONFETTI -> {
                val colors = listOf(Color(0xFFFFD54F), Color(0xFFFF7043), Color(0xFF81D4FA), Color(0xFFF48FB1))
                for (i in 0 until 24) {
                    val x = ((i * 89.1f + sin(phase * 1.4f + i) * 32f) % w + w) % w
                    val y = ((phase * 85f * (0.8f + (i % 3) * 0.2f) + i * 111f) % h)
                    rotate(degrees = phase * 90f + i * 25f, pivot = Offset(x, y)) {
                        drawRoundRect(
                            color = colors[i % colors.size].copy(alpha = 0.30f),
                            topLeft = Offset(x - 4f, y - 2.5f),
                            size = Size(8f, 5f),
                            cornerRadius = CornerRadius(1.5f, 1.5f),
                        )
                    }
                }
            }
            SeasonKind.SPRING_BLOOM -> {
                for (i in 0 until 20) {
                    val x = ((i * 93.4f + sin(phase + i * 0.7f) * 38f) % w + w) % w
                    val y = ((phase * 64f + i * 123f) % h)
                    drawCircle(Color(0xFFFFB7D5).copy(alpha = 0.24f), radius = 3.2f + (i % 3), center = Offset(x, y))
                }
            }
            SeasonKind.AUTUMN_EMBER -> {
                for (i in 0 until 20) {
                    val x = ((i * 87.2f + cos(phase + i) * 34f) % w + w) % w
                    val y = ((phase * 72f + i * 117f) % h)
                    drawCircle(Color(0xFFFF9E40).copy(alpha = 0.25f), radius = 3f + (i % 3), center = Offset(x, y))
                }
            }
        }
    }
}

/** #23 Unified Particle Grammar overlay for hearts, download bubbles, and sleeve-rack motions. */
@Composable
fun ParticleGrammarOverlay(
    bursts: SharedFlow<ParticleBurstRequest>,
    modifier: Modifier = Modifier,
) {
    val primary = MaterialTheme.colorScheme.primary.toArgb()
    val secondary = MaterialTheme.colorScheme.tertiary.toArgb()
    val particles = remember { mutableStateListOf<GrammarParticle>() }
    var canvasSize by remember { mutableStateOf(Size.Zero) }

    LaunchedEffect(bursts, primary, secondary) {
        bursts.collect { req ->
            val w = canvasSize.width.takeIf { it > 0f } ?: 1080f
            val h = canvasSize.height.takeIf { it > 0f } ?: 2200f
            val spawned = ParticleGrammarEngine.spawnBurst(
                kind = req.kind,
                originX = w * req.xFraction,
                originY = h * req.yFraction,
                primaryArgb = primary,
                secondaryArgb = secondary,
            )
            particles.addAll(spawned)
            if (particles.size > 140) {
                repeat(particles.size - 140) { particles.removeAt(0) }
            }
        }
    }

    LaunchedEffect(particles.isNotEmpty()) {
        if (particles.isEmpty()) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (particles.isNotEmpty()) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
            last = now
            val copy = particles.toMutableList()
            ParticleGrammarEngine.step(copy, dt)
            particles.clear()
            particles.addAll(copy)
        }
    }

    Canvas(modifier = modifier) {
        canvasSize = size
        for (p in particles) {
            val alpha = (1f - p.lifeFraction * p.lifeFraction).coerceIn(0f, 1f)
            val color = Color(p.colorArgb).copy(alpha = alpha * 0.9f)
            when (p.kind) {
                ParticleKind.HEART_BURST -> {
                    translate(p.x, p.y) {
                        rotate(p.rotation, Offset.Zero) {
                            val s = p.sizePx
                            val path = Path().apply {
                                moveTo(0f, s * 0.35f)
                                cubicTo(-s * 0.6f, -s * 0.25f, -s * 0.45f, -s * 0.85f, 0f, -s * 0.35f)
                                cubicTo(s * 0.45f, -s * 0.85f, s * 0.6f, -s * 0.25f, 0f, s * 0.35f)
                                close()
                            }
                            drawPath(path, color)
                        }
                    }
                }
                ParticleKind.DOWNLOAD_BUBBLE -> {
                    drawCircle(color = color.copy(alpha = alpha * 0.28f), radius = p.sizePx, center = Offset(p.x, p.y))
                    drawCircle(color = color, radius = p.sizePx, center = Offset(p.x, p.y), style = Stroke(width = 2.2f))
                }
                ParticleKind.SLEEVE_RACK -> {
                    translate(p.x, p.y) {
                        rotate(p.rotation, Offset.Zero) {
                            drawRoundRect(
                                color = color,
                                topLeft = Offset(-p.sizePx / 2f, -p.sizePx / 2f),
                                size = Size(p.sizePx, p.sizePx),
                                cornerRadius = CornerRadius(4f, 4f),
                            )
                        }
                    }
                }
            }
        }
    }
}
