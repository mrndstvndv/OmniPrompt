package com.mrndstvndv.search.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.mrndstvndv.search.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

private const val AMBIENT_FLAKE_COUNT = 68
private const val RIDGE_BUCKETS = 64
private const val BURST_CAPACITY = 112
private const val MAX_RIDGE_DP = 6.2f
private const val MAX_DT_SECONDS = 0.05f
private const val SANTA_FRAME_COUNT = 8
private const val SANTA_FPS = 13f
private const val SANTA_FLYBY_DURATION_SEC = 4.5f
private const val SANTA_START_DELAY_SEC = 0.2f
private const val SANTA_WIDTH_DP = 198f
private const val SANTA_ASPECT_H_OVER_W = 136f / 360f
private const val SANTA_SPARKLE_CAPACITY = 48

internal class AmbientFlake(
    var xNorm: Float,
    var yNorm: Float,
    var radiusDp: Float,
    var speedDpPerSec: Float,
    var swayAmpDp: Float,
    var swayFreq: Float,
    var phase: Float,
    var baseAlpha: Float,
    var softHalo: Boolean,
    var canopyBias: Boolean,
)

internal class BurstParticle(
    var active: Boolean = false,
    var xNorm: Float = 0f,
    var xOffsetDp: Float = 0f,
    var yDp: Float = 0f,
    var vxDp: Float = 0f,
    var vyDp: Float = 0f,
    var gravityDp: Float = 190f,
    var radiusDp: Float = 1.5f,
    var life: Float = 0f,
    var maxLife: Float = 0.7f,
    var baseAlpha: Float = 0.9f,
    var flutterPhase: Float = 0f,
)

internal class SantaSparkle(
    var active: Boolean = false,
    var xPx: Float = 0f,
    var yPx: Float = 0f,
    var vxDp: Float = 0f,
    var vyDp: Float = 0f,
    var radiusDp: Float = 1.4f,
    var life: Float = 0f,
    var maxLife: Float = 0.8f,
    var warmGold: Boolean = true,
)

internal data class FrostSegment(
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
    val widthDp: Float,
    val alpha: Float,
    val rightSide: Boolean,
)

internal data class FrostSpeckle(
    val u: Float,
    val v: Float,
    val radiusDp: Float,
    val alpha: Float,
    val rightSide: Boolean,
)

internal class FrostCrystalGeometry(
    val segments: List<FrostSegment>,
    val speckles: List<FrostSpeckle>,
)

/**
 * Self-contained physics & particle state for the December snow easter egg.
 *
 * All per-frame simulation lives in plain fields and advances inside [step], bumping [frameTick]
 * which is read strictly inside Compose draw scopes so the UI incurs zero recompositions per frame.
 */
@Stable
class SnowSimulationState internal constructor(
    seed: Int = 1225,
) {
    private val random = Random(seed)

    internal val frameTick = mutableLongStateOf(0L)

    internal var searchBarBoundsInRoot: Rect = Rect.Zero
    internal var viewportWidthPx: Float = 0f
    internal var viewportHeightPx: Float = 0f
    internal var viewportDensity: Float = 1f
    internal var elapsedSeconds: Float = 0f
        private set
    internal var idleSeconds: Float = 4f
        private set
    internal var isQueryEmpty: Boolean = true
        private set
    internal var frostIntensity: Float = 0.88f
        private set
    internal var targetFrost: Float = 0.88f
        private set

    internal val ridgeHeightsDp = FloatArray(RIDGE_BUCKETS)
    private val ridgeScratch = FloatArray(RIDGE_BUCKETS)
    internal val ridgePath = Path()
    internal val ridgeOutlinePath = Path()

    internal val flakes: Array<AmbientFlake> =
        Array(AMBIENT_FLAKE_COUNT) { index ->
            createFlake(index = index, spawnAtTop = false)
        }

    internal val burstParticles: Array<BurstParticle> =
        Array(BURST_CAPACITY) { BurstParticle() }
    private var burstCursor = 0

    internal var santaActive: Boolean = false
        private set
    internal var santaElapsedSec: Float = 0f
        private set
    internal var santaTrackYFraction: Float = 0.14f
        private set
    internal var santaFromRight: Boolean = false
        private set
    internal var santaBoundsPx: Rect = Rect.Zero
        private set
    internal val santaSparkles: Array<SantaSparkle> =
        Array(SANTA_SPARKLE_CAPACITY) { SantaSparkle() }
    private var santaSparkleCursor = 0
    private var santaSparkleAccumulator = 0f

    internal val frostGeometry: FrostCrystalGeometry = buildFrostGeometry()

    init {
        seedInitialRidge()
    }

    fun resetForFreshOpen(triggerSanta: Boolean = false) {
        idleSeconds = 4f
        isQueryEmpty = true
        targetFrost = 0.88f
        frostIntensity = 0.88f
        seedInitialRidge()
        for (particle in burstParticles) {
            particle.active = false
        }
        if (triggerSanta) {
            triggerSantaFlyby()
        } else {
            clearSantaFlyby()
        }
        frameTick.longValue++
    }

    fun triggerSantaFlyby(fromRight: Boolean = random.nextBoolean()) {
        santaActive = true
        santaElapsedSec = -SANTA_START_DELAY_SEC
        santaFromRight = fromRight
        // Random Y biased across the top / upper-sky region (8%..36% down)
        santaTrackYFraction = 0.08f + random.nextFloat() * 0.28f
        santaSparkleAccumulator = 0f
        for (sparkle in santaSparkles) {
            sparkle.active = false
        }
        frameTick.longValue++
    }

    fun clearSantaFlyby() {
        santaActive = false
        santaElapsedSec = 0f
        santaBoundsPx = Rect.Zero
        for (sparkle in santaSparkles) {
            sparkle.active = false
        }
    }

    fun hitTestSanta(tapOffsetPx: Offset): Boolean {
        if (!santaActive) return false
        val bounds = santaBoundsPx
        if (bounds.width <= 0f || bounds.height <= 0f) return false
        val pad = 16f * viewportDensity
        return tapOffsetPx.x in (bounds.left - pad)..(bounds.right + pad) &&
            tapOffsetPx.y in (bounds.top - pad)..(bounds.bottom + pad)
    }

    fun onQueryChanged(
        previousText: String,
        newText: String,
    ) {
        isQueryEmpty = newText.isEmpty()
        if (previousText == newText) return

        idleSeconds = 0f
        val charDelta = kotlin.math.abs(newText.length - previousText.length).coerceIn(1, 5)
        triggerTypingShake(strength = (0.85f + charDelta * 0.18f).coerceAtMost(1.6f))
        frameTick.longValue++
    }

    internal fun step(
        dtSeconds: Float,
        viewportWidthPx: Float,
        viewportHeightPx: Float,
        density: Float,
    ) {
        val dt = dtSeconds.coerceIn(0f, MAX_DT_SECONDS)
        if (dt <= 0f) return

        elapsedSeconds += dt
        idleSeconds += dt

        // Smooth frost melting when typing, very gentle re-freezing when idle and empty
        if (isQueryEmpty && idleSeconds > 2.2f) {
            targetFrost = (targetFrost + dt * 0.14f).coerceAtMost(0.88f)
        }
        val frostRate = if (targetFrost < frostIntensity) 4.2f else 1.4f
        frostIntensity += (targetFrost - frostIntensity) * (1f - exp(-frostRate * dt))
        if (frostIntensity < 0.005f && targetFrost <= 0f) {
            frostIntensity = 0f
        }

        // Advance ambient snowflakes
        val safeW = max(viewportWidthPx, 1f)
        val safeH = max(viewportHeightPx, 1f)
        val bar = searchBarBoundsInRoot
        val hasBar = bar.width > 1f && bar.height > 1f
        val barRadiusPx = if (hasBar) bar.height * 0.5f else 0f
        val barSpanLeft = bar.left + barRadiusPx * 0.45f
        val barSpanRight = bar.right - barRadiusPx * 0.45f
        val barSpanWidth = max(barSpanRight - barSpanLeft, 1f)

        for (i in flakes.indices) {
            val flake = flakes[i]
            val dyNorm = (flake.speedDpPerSec * density * dt) / safeH
            flake.yNorm += dyNorm

            val px = computeFlakePx(flake, safeW, density)
            val py = flake.yNorm * safeH

            if (hasBar && px in barSpanLeft..barSpanRight) {
                val u = ((px - barSpanLeft) / barSpanWidth).coerceIn(0f, 1f)
                val bucket = (u * (RIDGE_BUCKETS - 1)).toInt().coerceIn(0, RIDGE_BUCKETS - 1)
                val ridgeTopY = bar.top + pillTopOffsetPx(px - bar.left, bar.width, barRadiusPx) - ridgeHeightsDp[bucket] * density
                if (py >= ridgeTopY && py <= bar.top + bar.height * 0.5f) {
                    if (idleSeconds > 0.65f) {
                        depositSnowAt(bucket, amountDp = 0.34f + flake.radiusDp * 0.16f)
                    }
                    respawnFlakeAtTop(flake, hasBar, bar, safeW, safeH, density)
                    continue
                }
            }

            if (flake.yNorm > 1.04f) {
                respawnFlakeAtTop(flake, hasBar, bar, safeW, safeH, density)
            }
        }

        // Slowly rebuild ridge when idle & query empty so snow looks alive even if flakes miss a bucket
        if (isQueryEmpty && idleSeconds > 2.4f) {
            val ambientBuild = dt * 0.22f
            for (i in 0 until RIDGE_BUCKETS) {
                val env = ridgeEnvelope(i)
                if (env <= 0.01f) continue
                val wave = 0.65f + 0.35f * sin(i * 0.43f + 0.7f)
                val cap = MAX_RIDGE_DP * env * wave
                if (ridgeHeightsDp[i] < cap) {
                    ridgeHeightsDp[i] = min(cap, ridgeHeightsDp[i] + ambientBuild * env)
                }
            }
        }

        // Advance typing shake-off burst particles
        for (p in burstParticles) {
            if (!p.active) continue
            p.life += dt
            if (p.life >= p.maxLife) {
                p.active = false
                continue
            }
            p.vyDp += p.gravityDp * dt
            p.vxDp *= (1f - 1.6f * dt).coerceAtLeast(0.5f)
            val flutter = sin(elapsedSeconds * 11f + p.flutterPhase) * 14f
            p.xOffsetDp += (p.vxDp + flutter) * dt
            p.yDp += p.vyDp * dt
        }

        // Advance Santa sleigh flyby & trailing stardust sparkles
        if (santaActive) {
            santaElapsedSec += dt
            if (santaElapsedSec in 0f..SANTA_FLYBY_DURATION_SEC) {
                val progress = (santaElapsedSec / SANTA_FLYBY_DURATION_SEC).coerceIn(0f, 1f)
                val spriteW = SANTA_WIDTH_DP * density
                val spriteH = spriteW * SANTA_ASPECT_H_OVER_W
                val x = computeSantaLeftPx(progress, safeW, spriteW, density)
                val y = computeSantaTopPx(progress, safeH, spriteH, density)
                santaBoundsPx = Rect(x, y, x + spriteW, y + spriteH)
                santaSparkleAccumulator += dt * 30f
                while (santaSparkleAccumulator >= 1f) {
                    santaSparkleAccumulator -= 1f
                    val runnerFracX =
                        if (santaFromRight) {
                            0.72f + random.nextFloat() * 0.14f
                        } else {
                            0.14f + random.nextFloat() * 0.14f
                        }
                    spawnSantaSparkle(
                        runnerXPx = x + spriteW * runnerFracX,
                        runnerYPx = y + spriteH * (0.68f + random.nextFloat() * 0.20f),
                        fromRight = santaFromRight,
                    )
                }
            } else {
                santaBoundsPx = Rect.Zero
                if (santaElapsedSec > SANTA_FLYBY_DURATION_SEC + 1.25f) {
                    santaActive = false
                }
            }
        }
        for (sp in santaSparkles) {
            if (!sp.active) continue
            sp.life += dt
            if (sp.life >= sp.maxLife) {
                sp.active = false
                continue
            }
            sp.xPx += sp.vxDp * density * dt
            sp.yPx += sp.vyDp * density * dt
            sp.vyDp += 18f * dt
        }

        frameTick.longValue++
    }

    internal fun computeSantaLeftPx(
        progress: Float,
        viewportWidthPx: Float,
        spriteWidthPx: Float,
        density: Float,
    ): Float {
        val travelPx = viewportWidthPx + spriteWidthPx + 24f * density
        return if (santaFromRight) {
            viewportWidthPx - progress * travelPx
        } else {
            -spriteWidthPx + progress * travelPx
        }
    }

    internal fun computeSantaTopPx(
        progress: Float,
        viewportHeightPx: Float,
        spriteHeightPx: Float,
        density: Float,
    ): Float {
        val bar = searchBarBoundsInRoot
        val minTop = 44f * density
        val maxTop =
            if (bar.width > 1f && bar.top > minTop + spriteHeightPx + 14f * density) {
                bar.top - spriteHeightPx - 14f * density
            } else {
                max(minTop, viewportHeightPx * 0.38f)
            }
        val baseTop = (santaTrackYFraction * viewportHeightPx).coerceIn(minTop, maxTop)
        val bobPx = sin(progress * 2f * PI.toFloat() * 2.0f) * 8f * density
        return baseTop + bobPx
    }

    private fun spawnSantaSparkle(
        runnerXPx: Float,
        runnerYPx: Float,
        fromRight: Boolean,
    ) {
        val sp = santaSparkles[santaSparkleCursor]
        santaSparkleCursor = (santaSparkleCursor + 1) % SANTA_SPARKLE_CAPACITY
        sp.active = true
        sp.xPx = runnerXPx
        sp.yPx = runnerYPx
        val driftSpeed = 16f + random.nextFloat() * 24f
        sp.vxDp = if (fromRight) driftSpeed else -driftSpeed
        sp.vyDp = (random.nextFloat() - 0.35f) * 14f
        sp.radiusDp = 0.85f + random.nextFloat() * 1.45f
        sp.life = 0f
        sp.maxLife = 0.45f + random.nextFloat() * 0.45f
        sp.warmGold = random.nextFloat() < 0.68f
    }

    internal fun computeFlakePx(
        flake: AmbientFlake,
        viewportWidthPx: Float,
        density: Float,
    ): Float {
        val swayPx = sin(elapsedSeconds * flake.swayFreq + flake.phase) * flake.swayAmpDp * density
        return flake.xNorm * viewportWidthPx + swayPx
    }

    internal fun ridgeMaxHeightDp(): Float {
        var maxH = 0f
        for (h in ridgeHeightsDp) {
            if (h > maxH) maxH = h
        }
        return maxH
    }

    private fun seedInitialRidge() {
        for (i in 0 until RIDGE_BUCKETS) {
            val env = ridgeEnvelope(i)
            val t = i.toFloat() / (RIDGE_BUCKETS - 1).toFloat()
            val undulations =
                0.58f +
                    0.22f * sin(t * 17f + 0.4f) +
                    0.13f * sin(t * 37f + 1.9f) +
                    0.07f * cos(t * 61f + 0.2f)
            ridgeHeightsDp[i] = (3.8f * undulations * env).coerceIn(0f, MAX_RIDGE_DP)
        }
        smoothRidge(passes = 2)
    }

    private fun triggerTypingShake(strength: Float) {
        // Thaw frost steadily over ~7-9 keystrokes
        targetFrost = (targetFrost - 0.13f * strength).coerceAtLeast(0f)

        val currentMax = ridgeMaxHeightDp()
        val dropFraction = (0.24f * strength).coerceAtMost(0.46f)
        var spawned = 0
        val desiredSpawns = (10 + (strength * 5f).toInt()).coerceIn(8, 18)

        // Break up the snow ridge unevenly so it cracks & slumps organically like the Antigravity input
        val pocketCenter = random.nextFloat()
        for (i in 0 until RIDGE_BUCKETS) {
            val h = ridgeHeightsDp[i]
            if (h <= 0.05f) continue
            val t = i.toFloat() / (RIDGE_BUCKETS - 1).toFloat()
            val dist = kotlin.math.abs(t - pocketCenter)
            val pocketBoost = if (dist < 0.22f) (1f - dist / 0.22f) * 0.35f else 0f
            val jitter = 0.72f + random.nextFloat() * 0.56f
            val removed = h * (dropFraction * jitter + pocketBoost)
            val next = (h - removed).coerceAtLeast(0f)
            ridgeHeightsDp[i] = if (next < 0.22f) 0f else next

            if (removed > 0.22f && spawned < desiredSpawns && random.nextFloat() < 0.36f) {
                spawnBurstParticle(xNorm = t, startYDp = -h)
                spawned++
            }
        }
        smoothRidge(passes = 1)

        // Guarantee visible snow puffs when ridge still had snow or frost is thawing
        val fallbackSpawns = if (currentMax > 0.3f) desiredSpawns else if (frostIntensity > 0.12f) 5 else 2
        while (spawned < fallbackSpawns) {
            val t = 0.08f + random.nextFloat() * 0.84f
            val idx = (t * (RIDGE_BUCKETS - 1)).toInt().coerceIn(0, RIDGE_BUCKETS - 1)
            spawnBurstParticle(xNorm = t, startYDp = -ridgeHeightsDp[idx] - 0.8f)
            spawned++
        }
    }

    private fun spawnBurstParticle(
        xNorm: Float,
        startYDp: Float,
    ) {
        val p = burstParticles[burstCursor]
        burstCursor = (burstCursor + 1) % BURST_CAPACITY
        p.active = true
        p.xNorm = xNorm
        p.xOffsetDp = (random.nextFloat() - 0.5f) * 6f
        p.yDp = startYDp
        p.vxDp = (random.nextFloat() - 0.5f) * 92f
        p.vyDp = -(22f + random.nextFloat() * 58f)
        p.gravityDp = 155f + random.nextFloat() * 75f
        p.radiusDp = 0.9f + random.nextFloat() * 1.65f
        p.life = 0f
        p.maxLife = 0.45f + random.nextFloat() * 0.5f
        p.baseAlpha = 0.65f + random.nextFloat() * 0.32f
        p.flutterPhase = random.nextFloat() * (2f * PI.toFloat())
    }

    private fun depositSnowAt(
        centerBucket: Int,
        amountDp: Float,
    ) {
        for (offset in -2..2) {
            val idx = centerBucket + offset
            if (idx !in 0 until RIDGE_BUCKETS) continue
            val weight =
                when (kotlin.math.abs(offset)) {
                    0 -> 1.0f
                    1 -> 0.55f
                    else -> 0.22f
                }
            val env = ridgeEnvelope(idx)
            val maxAllowed = MAX_RIDGE_DP * env
            ridgeHeightsDp[idx] = (ridgeHeightsDp[idx] + amountDp * weight * env).coerceAtMost(maxAllowed)
        }
    }

    private fun smoothRidge(passes: Int) {
        repeat(passes) {
            for (i in 0 until RIDGE_BUCKETS) {
                val left = ridgeHeightsDp[max(0, i - 1)]
                val mid = ridgeHeightsDp[i]
                val right = ridgeHeightsDp[min(RIDGE_BUCKETS - 1, i + 1)]
                ridgeScratch[i] = (left * 0.2f + mid * 0.6f + right * 0.2f) * ridgeEnvelope(i)
            }
            ridgeScratch.copyInto(ridgeHeightsDp)
        }
    }

    private fun createFlake(
        index: Int,
        spawnAtTop: Boolean,
    ): AmbientFlake {
        val canopyBias = index % 4 != 0
        val depth = random.nextFloat()
        val xNorm =
            if (canopyBias) {
                0.04f + random.nextFloat() * 0.92f
            } else {
                random.nextFloat()
            }
        val yNorm = if (spawnAtTop) -random.nextFloat() * 0.14f else random.nextFloat()
        return AmbientFlake(
            xNorm = xNorm,
            yNorm = yNorm,
            radiusDp = 0.95f + depth * 1.65f,
            speedDpPerSec = 20f + depth * 38f,
            swayAmpDp = 4f + (1f - depth) * 11f,
            swayFreq = 0.55f + random.nextFloat() * 1.05f,
            phase = random.nextFloat() * (2f * PI.toFloat()),
            baseAlpha = 0.28f + depth * 0.62f,
            softHalo = depth > 0.58f,
            canopyBias = canopyBias,
        )
    }

    private fun respawnFlakeAtTop(
        flake: AmbientFlake,
        hasBar: Boolean,
        bar: Rect,
        viewportWidthPx: Float,
        viewportHeightPx: Float,
        density: Float,
    ) {
        flake.xNorm =
            if (flake.canopyBias && hasBar) {
                val leftNorm = (bar.left / viewportWidthPx).coerceIn(0f, 1f)
                val widthNorm = (bar.width / viewportWidthPx).coerceIn(0.2f, 1f)
                (leftNorm + random.nextFloat() * widthNorm).coerceIn(0.02f, 0.98f)
            } else {
                random.nextFloat()
            }

        // Spawn flakes within a natural canopy band above the search bar so snowfall stays dense near it
        flake.yNorm =
            if (flake.canopyBias && hasBar && bar.top > 110f * density) {
                val canopyTopPx = max(0f, bar.top - 260f * density)
                val spawnPx = canopyTopPx + random.nextFloat() * min(90f * density, bar.top - canopyTopPx)
                (spawnPx / viewportHeightPx).coerceIn(-0.08f, 0.9f)
            } else {
                -0.02f - random.nextFloat() * 0.12f
            }
        flake.phase = random.nextFloat() * (2f * PI.toFloat())
    }

    private fun buildFrostGeometry(): FrostCrystalGeometry {
        val rng = Random(20261225)
        val segments = mutableListOf<FrostSegment>()
        val speckles = mutableListOf<FrostSpeckle>()

        fun addBranch(
            x: Float,
            y: Float,
            angle: Float,
            length: Float,
            depth: Int,
            alpha: Float,
            rightSide: Boolean,
        ) {
            if (depth <= 0 || length < 0.045f) return
            val nx = x + cos(angle) * length
            val ny = y + sin(angle) * length
            segments +=
                FrostSegment(
                    x1 = x,
                    y1 = y,
                    x2 = nx,
                    y2 = ny,
                    widthDp = 0.42f + depth * 0.16f,
                    alpha = alpha,
                    rightSide = rightSide,
                )
            val midX = x + (nx - x) * 0.55f
            val midY = y + (ny - y) * 0.55f
            val spread = 0.42f + rng.nextFloat() * 0.28f
            addBranch(midX, midY, angle + spread, length * 0.56f, depth - 1, alpha * 0.76f, rightSide)
            addBranch(midX, midY, angle - spread, length * 0.52f, depth - 1, alpha * 0.72f, rightSide)
            if (depth >= 2) {
                val tipTurn = (rng.nextFloat() - 0.5f) * 0.45f
                addBranch(nx, ny, angle + tipTurn, length * 0.64f, depth - 1, alpha * 0.78f, rightSide)
            }
        }

        // Prominent crystalline frost webs along the right pill arc (mirrors Antigravity's frosted corner)
        val rightOrigins =
            listOf(
                Triple(0.99f, 0.18f, 2.55f),
                Triple(1.00f, 0.36f, 2.82f),
                Triple(0.98f, 0.58f, 3.05f),
                Triple(0.96f, 0.80f, 3.42f),
                Triple(0.84f, 0.04f, 1.98f),
                Triple(0.72f, 0.03f, 1.75f),
                Triple(0.82f, 0.96f, 4.18f),
            )
        for ((ox, oy, baseAngle) in rightOrigins) {
            val len = 0.24f + rng.nextFloat() * 0.16f
            addBranch(
                x = ox,
                y = oy,
                angle = baseAngle + (rng.nextFloat() - 0.5f) * 0.18f,
                length = len,
                depth = 3,
                alpha = 0.34f + rng.nextFloat() * 0.24f,
                rightSide = true,
            )
        }

        // Softer matching frost cluster on the bottom-left / left pill arc
        val leftOrigins =
            listOf(
                Triple(0.01f, 0.76f, -0.45f),
                Triple(0.00f, 0.54f, -0.08f),
                Triple(0.03f, 0.28f, 0.35f),
                Triple(0.14f, 0.96f, -1.05f),
            )
        for ((ox, oy, baseAngle) in leftOrigins) {
            val len = 0.19f + rng.nextFloat() * 0.13f
            addBranch(
                x = ox,
                y = oy,
                angle = baseAngle + (rng.nextFloat() - 0.5f) * 0.2f,
                length = len,
                depth = 3,
                alpha = 0.22f + rng.nextFloat() * 0.18f,
                rightSide = false,
            )
        }

        // Fine crystalline frost speckles near both glass corners
        repeat(42) {
            val rightSide = it < 28
            val edgeBias = rng.nextFloat() * rng.nextFloat()
            val u = if (rightSide) 1f - edgeBias * 0.95f else edgeBias * 0.85f
            val v = rng.nextFloat()
            speckles +=
                FrostSpeckle(
                    u = u,
                    v = v,
                    radiusDp = 0.45f + rng.nextFloat() * 0.85f,
                    alpha = (0.14f + rng.nextFloat() * 0.34f) * (1f - edgeBias * 0.65f),
                    rightSide = rightSide,
                )
        }

        return FrostCrystalGeometry(segments = segments, speckles = speckles)
    }
}

private fun ridgeEnvelope(bucketIndex: Int): Float {
    val t = bucketIndex.toFloat() / (RIDGE_BUCKETS - 1).toFloat()
    val edge = min(t, 1f - t)
    val ramp = (edge / 0.11f).coerceIn(0f, 1f)
    return ramp * ramp * (3f - 2f * ramp)
}

private fun pillTopOffsetPx(
    localX: Float,
    widthPx: Float,
    cornerRadiusPx: Float,
): Float {
    if (cornerRadiusPx <= 0f) return 0f
    val r = min(cornerRadiusPx, widthPx * 0.5f)
    val dx =
        when {
            localX < r -> r - localX
            localX > widthPx - r -> localX - (widthPx - r)
            else -> return 0f
        }
    val underRoot = (r * r - dx * dx).coerceAtLeast(0f)
    return r - sqrt(underRoot)
}

@Composable
fun rememberSnowSimulationState(): SnowSimulationState = remember { SnowSimulationState(seed = Random.nextInt()) }

/**
 * Full-screen ambient snowfall layer placed behind the search UI content.
 * Runs a single frame-clock loop when [enabled] and [animate] are true.
 */
@Composable
fun SnowfallBackgroundOverlay(
    state: SnowSimulationState,
    enabled: Boolean,
    animate: Boolean,
    isDarkTheme: Boolean,
    loadSantaSprite: Boolean = false,
    modifier: Modifier = Modifier,
) {
    if (!enabled) return

    val context = LocalContext.current
    var santaSpriteSheet by remember { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(loadSantaSprite, animate) {
        if (loadSantaSprite && animate && santaSpriteSheet == null) {
            santaSpriteSheet =
                withContext(Dispatchers.IO) {
                    BitmapFactory.decodeResource(
                        context.resources,
                        R.drawable.santa_sleigh_spritesheet,
                    )?.asImageBitmap()
                }
        }
    }

    LaunchedEffect(enabled, animate, state) {
        if (!animate) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos != 0L && state.viewportWidthPx > 0f && state.viewportHeightPx > 0f) {
                    val dt = (frameNanos - lastNanos) / 1_000_000_000f
                    state.step(
                        dtSeconds = dt,
                        viewportWidthPx = state.viewportWidthPx,
                        viewportHeightPx = state.viewportHeightPx,
                        density = state.viewportDensity,
                    )
                }
                lastNanos = frameNanos
            }
        }
    }

    val coreColor = if (isDarkTheme) Color.White else Color(0xFFF7FBFF)
    val haloColor = if (isDarkTheme) Color(0xFFCCE7FF) else Color(0xFF6EA8DF)

    Canvas(modifier = modifier) {
        state.viewportWidthPx = size.width
        state.viewportHeightPx = size.height
        state.viewportDensity = density

        // Subscribe to draw-phase frame tick without triggering recomposition
        state.frameTick.longValue

        val bar = state.searchBarBoundsInRoot
        val hasBar = bar.width > 1f && bar.height > 1f

        for (flake in state.flakes) {
            val px = state.computeFlakePx(flake, size.width, density)
            val py = flake.yNorm * size.height
            if (px < -12f || px > size.width + 12f || py < -12f || py > size.height + 12f) continue

            // Fade smoothly in at the top of the snow canopy and out near the bottom edge
            val topFade =
                if (flake.canopyBias && hasBar && bar.top > 100f * density) {
                    val canopyTop = max(0f, bar.top - 260f * density)
                    ((py - canopyTop) / (64f * density)).coerceIn(0f, 1f)
                } else {
                    (py / (56f * density)).coerceIn(0f, 1f)
                }
            val bottomFade = ((size.height - py) / (72f * density)).coerceIn(0f, 1f)
            val alpha = (flake.baseAlpha * topFade * bottomFade).coerceIn(0f, 1f)
            if (alpha <= 0.01f) continue

            val radiusPx = flake.radiusDp * density
            val center = Offset(px, py)

            if (flake.softHalo || !isDarkTheme) {
                val haloAlpha = alpha * if (isDarkTheme) 0.24f else 0.34f
                drawCircle(
                    color = haloColor.copy(alpha = haloAlpha),
                    radius = radiusPx * 2.15f,
                    center = center,
                )
            }
            drawCircle(
                color = coreColor.copy(alpha = alpha),
                radius = radiusPx,
                center = center,
            )
        }

        if (animate) {
            drawSantaFlyby(
                state = state,
                spriteSheet = santaSpriteSheet,
                isDarkTheme = isDarkTheme,
            )
        }
    }
}

private fun DrawScope.drawSantaFlyby(
    state: SnowSimulationState,
    spriteSheet: ImageBitmap?,
    isDarkTheme: Boolean,
) {
    // Draw trailing stardust sparkles from sleigh runners
    val goldColor = if (isDarkTheme) Color(0xFFFFE082) else Color(0xFFE6A21E)
    val icyColor = if (isDarkTheme) Color(0xFFE3F4FF) else Color(0xFF7CB7EA)
    for (sp in state.santaSparkles) {
        if (!sp.active) continue
        val t = (sp.life / sp.maxLife).coerceIn(0f, 1f)
        val alpha = ((1f - t) * (1f - t) * 0.85f).coerceIn(0f, 1f)
        if (alpha <= 0.01f) continue
        val col = if (sp.warmGold) goldColor else icyColor
        val rPx = sp.radiusDp * density * (1f - t * 0.45f)
        val center = Offset(sp.xPx, sp.yPx)
        drawCircle(color = col.copy(alpha = alpha * 0.3f), radius = rPx * 2.2f, center = center)
        drawCircle(color = col.copy(alpha = alpha), radius = rPx, center = center)
    }

    if (!state.santaActive || spriteSheet == null) return
    val elapsed = state.santaElapsedSec
    if (elapsed < 0f || elapsed > SANTA_FLYBY_DURATION_SEC) return

    val progress = (elapsed / SANTA_FLYBY_DURATION_SEC).coerceIn(0f, 1f)
    val frameWidth = spriteSheet.width
    val frameHeight = spriteSheet.height / SANTA_FRAME_COUNT
    if (frameWidth <= 0 || frameHeight <= 0) return

    val frameIndex = ((elapsed * SANTA_FPS).toInt() % SANTA_FRAME_COUNT).coerceIn(0, SANTA_FRAME_COUNT - 1)
    val dstW = (SANTA_WIDTH_DP * density).roundToInt().coerceAtLeast(1)
    val dstH = (dstW * (frameHeight.toFloat() / frameWidth.toFloat())).roundToInt().coerceAtLeast(1)

    val xPx = state.computeSantaLeftPx(progress, size.width, dstW.toFloat(), density)
    val yPx = state.computeSantaTopPx(progress, size.height, dstH.toFloat(), density)
    val baseTiltDeg = cos(progress * 2f * PI.toFloat() * 2.0f) * 2.4f
    val signedTiltDeg = if (state.santaFromRight) -baseTiltDeg else baseTiltDeg

    // Soft fade right at both screen edges so entry/exit feels seamless in either direction
    val edgeAlpha =
        min(
            ((xPx + dstW) / (28f * density)).coerceIn(0f, 1f),
            ((size.width - xPx) / (28f * density)).coerceIn(0f, 1f),
        )
    if (edgeAlpha <= 0.01f) return

    val pivot = Offset(xPx + dstW * 0.5f, yPx + dstH * 0.5f)
    rotate(degrees = signedTiltDeg, pivot = pivot) {
        scale(
            scaleX = if (state.santaFromRight) -1f else 1f,
            scaleY = 1f,
            pivot = pivot,
        ) {
            drawImage(
                image = spriteSheet,
                srcOffset = IntOffset(0, frameIndex * frameHeight),
                srcSize = IntSize(frameWidth, frameHeight),
                dstOffset = IntOffset(xPx.roundToInt(), yPx.roundToInt()),
                dstSize = IntSize(dstW, dstH),
                alpha = edgeAlpha,
                filterQuality = FilterQuality.Medium,
            )

            // Subtle warm Rudolph red nose glow at the front of the lead reindeer
            val noseGlowCenter = Offset(xPx + dstW * 0.905f, yPx + dstH * 0.34f)
            val glowRadius = 9.5.dp.toPx()
            drawCircle(
                brush =
                    Brush.radialGradient(
                        0f to Color(0xFFFF3B30).copy(alpha = 0.55f * edgeAlpha),
                        0.5f to Color(0xFFFF5252).copy(alpha = 0.18f * edgeAlpha),
                        1f to Color.Transparent,
                        center = noseGlowCenter,
                        radius = glowRadius,
                    ),
                radius = glowRadius,
                center = noseGlowCenter,
            )
        }
    }
}

/**
 * Draws the melting frost-crystal webs inside the rounded corners of [SearchField].
 * Apply inside the clipped pill container behind the text/icon row.
 */
fun Modifier.searchBarFrostOverlay(
    state: SnowSimulationState?,
    enabled: Boolean,
    isDarkTheme: Boolean,
): Modifier {
    if (!enabled || state == null) return this
    return this.drawWithContent {
        drawContent()
        state.frameTick.longValue
        val intensity = state.frostIntensity
        if (intensity <= 0.01f) return@drawWithContent

        drawFrostCrystals(
            geometry = state.frostGeometry,
            intensity = intensity,
            isDarkTheme = isDarkTheme,
        )
    }
}

/**
 * Tracks the search bar bounds and draws the accumulated snow ridge along its top edge plus
 * typing shake-off snow burst particles.
 */
fun Modifier.searchBarSnowCap(
    state: SnowSimulationState?,
    enabled: Boolean,
    isDarkTheme: Boolean,
): Modifier {
    if (!enabled || state == null) return this
    return this
        .onGloballyPositioned { coords ->
            state.searchBarBoundsInRoot = coords.boundsInRoot()
        }
        .drawWithContent {
            drawContent()
            state.frameTick.longValue
            drawSnowRidge(state = state, isDarkTheme = isDarkTheme)
            drawBurstParticles(state = state, isDarkTheme = isDarkTheme)
        }
}

private fun DrawScope.drawFrostCrystals(
    geometry: FrostCrystalGeometry,
    intensity: Float,
    isDarkTheme: Boolean,
) {
    val w = size.width
    val h = size.height
    if (w <= 1f || h <= 1f) return

    val cornerSpan = min(w * 0.44f, h * 1.55f)
    val frostLineColor = if (isDarkTheme) Color(0xFFEAF5FF) else Color(0xFF4D8CC8)
    val frostHighlightColor = Color.White
    val frostMistColor = if (isDarkTheme) Color(0xFFD8EEFF) else Color(0xFF8EC2F0)

    // Soft corner frost mist (right side stronger, matching Antigravity's frosted glass look)
    drawRect(
        brush =
            Brush.radialGradient(
                0f to frostMistColor.copy(alpha = (if (isDarkTheme) 0.22f else 0.20f) * intensity),
                0.55f to frostMistColor.copy(alpha = (if (isDarkTheme) 0.08f else 0.08f) * intensity),
                1f to Color.Transparent,
                center = Offset(w * 0.99f, h * 0.42f),
                radius = cornerSpan * 1.05f,
            ),
    )
    drawRect(
        brush =
            Brush.radialGradient(
                0f to frostMistColor.copy(alpha = (if (isDarkTheme) 0.13f else 0.12f) * intensity),
                0.6f to frostMistColor.copy(alpha = (if (isDarkTheme) 0.04f else 0.04f) * intensity),
                1f to Color.Transparent,
                center = Offset(w * 0.01f, h * 0.68f),
                radius = cornerSpan * 0.85f,
            ),
    )

    // Delicate dendritic frost crystal veins
    for (seg in geometry.segments) {
        val alpha = (seg.alpha * intensity).coerceIn(0f, 1f)
        if (alpha <= 0.01f) continue

        val startX = if (seg.rightSide) w - (1f - seg.x1) * cornerSpan else seg.x1 * cornerSpan
        val endX = if (seg.rightSide) w - (1f - seg.x2) * cornerSpan else seg.x2 * cornerSpan
        val startY = seg.y1 * h
        val endY = seg.y2 * h

        drawLine(
            color = frostLineColor.copy(alpha = alpha),
            start = Offset(startX, startY),
            end = Offset(endX, endY),
            strokeWidth = seg.widthDp * density,
            cap = StrokeCap.Round,
        )
    }

    // Fine crystalline frost glints near the glass edges
    for (speckle in geometry.speckles) {
        val alpha = (speckle.alpha * intensity).coerceIn(0f, 1f)
        if (alpha <= 0.01f) continue
        val px = if (speckle.rightSide) w - (1f - speckle.u) * cornerSpan else speckle.u * cornerSpan
        val py = speckle.v * h
        drawCircle(
            color = frostHighlightColor.copy(alpha = alpha),
            radius = speckle.radiusDp * density,
            center = Offset(px, py),
        )
    }
}

private fun DrawScope.drawSnowRidge(
    state: SnowSimulationState,
    isDarkTheme: Boolean,
) {
    val maxH = state.ridgeMaxHeightDp()
    if (maxH <= 0.08f) return

    val w = size.width
    val h = size.height
    if (w <= 1f || h <= 1f) return

    val radiusPx = h * 0.5f
    val spanLeft = radiusPx * 0.45f
    val spanRight = w - radiusPx * 0.45f
    val spanWidth = spanRight - spanLeft
    if (spanWidth <= 4f) return

    val tuckPx = 0.85.dp.toPx()
    val path = state.ridgePath
    val outlinePath = state.ridgeOutlinePath
    path.reset()
    outlinePath.reset()

    fun bucketX(i: Int): Float = spanLeft + (i.toFloat() / (RIDGE_BUCKETS - 1).toFloat()) * spanWidth

    fun bucketBaseY(i: Int): Float = pillTopOffsetPx(bucketX(i), w, radiusPx) + tuckPx

    fun bucketTopY(i: Int): Float =
        pillTopOffsetPx(bucketX(i), w, radiusPx) - state.ridgeHeightsDp[i] * density

    // Top silhouette using smooth quadratic curves through midpoints
    val startX = bucketX(0)
    val startBaseY = bucketBaseY(0)
    path.moveTo(startX, startBaseY)
    path.lineTo(startX, bucketTopY(0))
    outlinePath.moveTo(startX, bucketTopY(0))

    for (i in 0 until RIDGE_BUCKETS - 1) {
        val x0 = bucketX(i)
        val y0 = bucketTopY(i)
        val x1 = bucketX(i + 1)
        val y1 = bucketTopY(i + 1)
        val midX = (x0 + x1) * 0.5f
        val midY = (y0 + y1) * 0.5f
        path.quadraticTo(x0, y0, midX, midY)
        outlinePath.quadraticTo(x0, y0, midX, midY)
    }

    val endX = bucketX(RIDGE_BUCKETS - 1)
    val endTopY = bucketTopY(RIDGE_BUCKETS - 1)
    path.lineTo(endX, endTopY)
    outlinePath.lineTo(endX, endTopY)

    // Close bottom along the pill's top contour so snow hugs the rounded capsule seamlessly
    for (i in RIDGE_BUCKETS - 1 downTo 0) {
        path.lineTo(bucketX(i), bucketBaseY(i))
    }
    path.close()

    val peakPx = maxH * density
    val fillBrush =
        Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.96f),
            0.72f to Color(0xFFEAF5FF).copy(alpha = 0.94f),
            1f to Color(0xFFCDE5FA).copy(alpha = 0.88f),
            startY = -peakPx,
            endY = tuckPx + radiusPx * 0.25f,
        )

    drawPath(path = path, brush = fillBrush)

    // Subtle cool-ice edge stroke so the snow ridge reads crisply on light themes as well as dark
    drawPath(
        path = outlinePath,
        color =
            if (isDarkTheme) {
                Color.White.copy(alpha = 0.55f)
            } else {
                Color(0xFF7FAAD4).copy(alpha = 0.45f)
            },
        style = Stroke(width = 0.85.dp.toPx(), cap = StrokeCap.Round),
    )
}

private fun DrawScope.drawBurstParticles(
    state: SnowSimulationState,
    isDarkTheme: Boolean,
) {
    val w = size.width
    val h = size.height
    if (w <= 1f || h <= 1f) return

    val radiusPx = h * 0.5f
    val spanLeft = radiusPx * 0.45f
    val spanWidth = (w - radiusPx * 0.9f).coerceAtLeast(1f)
    val particleColor = if (isDarkTheme) Color.White else Color(0xFFF5FAFF)
    val rimColor = Color(0xFF7CAEDB)

    for (p in state.burstParticles) {
        if (!p.active) continue
        val progress = (p.life / p.maxLife).coerceIn(0f, 1f)
        val alpha = (p.baseAlpha * (1f - progress) * (1f - progress * 0.35f)).coerceIn(0f, 1f)
        if (alpha <= 0.01f) continue

        val baseX = spanLeft + p.xNorm * spanWidth
        val px = baseX + p.xOffsetDp * density
        val baseTopY = pillTopOffsetPx(baseX, w, radiusPx)
        val py = baseTopY + p.yDp * density
        val rPx = p.radiusDp * density * (1f - progress * 0.35f)
        val center = Offset(px, py)

        if (!isDarkTheme) {
            drawCircle(
                color = rimColor.copy(alpha = alpha * 0.35f),
                radius = rPx * 1.65f,
                center = center,
            )
        }
        drawCircle(
            color = particleColor.copy(alpha = alpha),
            radius = rPx,
            center = center,
        )
    }
}
