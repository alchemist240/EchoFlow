package com.kshitijai.echoflow.screen

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Production-grade sci-fi edge-to-center screen capture overlay (Gemini / MindSpace inspired).
 *
 * Uses [WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY] from [EchoFlowAccessibilityService],
 * requiring zero extra SYSTEM_ALERT_WINDOW permission and staying strictly non-touchable.
 *
 * Choreography (Capture Success — 1450 ms):
 *  - Phase 1 (0.00 -> 0.34): Rotating neon Amber -> Indigo -> Cyan perimeter aura sweeps all 4 borders
 *                            with inner ambient bloom and corner energy flares.
 *  - Phase 2 (0.34 -> 0.72): The luminous energy frame detaches from the screen edges and implodes
 *                            smoothly into the center with orbiting sci-fi reticle arcs & particles.
 *  - Phase 3 (0.72 -> 1.00): Center core shockwave ring + sleek obsidian-glass "CAPTURED · KSHITIJ AI"
 *                            badge pulses and dissolves cleanly.
 *
 * Choreography (Guardrail Blocked — 680 ms):
 *  - Crisp crimson perimeter double-pulse + center shield badge ("PROTECTED · BLOCKED").
 */
class SciFiCaptureOverlay(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var activeView: View? = null

    fun showCaptureSuccess(appLabel: String? = null) {
        mainHandler.post {
            dismissInternal()
            val subtitle = appLabel?.takeIf { it.isNotBlank() }?.let { "SYNCING $it → ECHOLOG" }
                ?: "SYNCING TO ECHOLOG"
            attachAndAnimate(
                SciFiOverlayView(
                    context = context,
                    mode = Mode.CAPTURE_SUCCESS,
                    titleText = "CAPTURED · KSHITIJ AI",
                    subtitleText = subtitle
                ),
                durationMs = 1480L
            )
        }
    }

    fun showBlockedRefusal(reason: String = "SENSITIVE APP GUARDRAIL") {
        mainHandler.post {
            dismissInternal()
            attachAndAnimate(
                SciFiOverlayView(
                    context = context,
                    mode = Mode.BLOCKED_GUARDRAIL,
                    titleText = "CAPTURE BLOCKED",
                    subtitleText = reason.uppercase()
                ),
                durationMs = 720L
            )
        }
    }

    fun dismiss() {
        mainHandler.post { dismissInternal() }
    }

    private fun attachAndAnimate(view: SciFiOverlayView, durationMs: Long) {
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        val added = runCatching {
            windowManager.addView(view, params)
            activeView = view
            true
        }.getOrDefault(false)

        if (!added) return

        val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                view.progress = anim.animatedValue as Float
                view.invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    dismissInternal()
                }

                override fun onAnimationCancel(animation: Animator) {
                    dismissInternal()
                }
            })
        }
        view.tag = animator
        animator.start()
    }

    private fun dismissInternal() {
        val view = activeView ?: return
        activeView = null
        (view.tag as? ValueAnimator)?.cancel()
        runCatching { windowManager.removeViewImmediate(view) }
    }

    private enum class Mode {
        CAPTURE_SUCCESS,
        BLOCKED_GUARDRAIL
    }

    private class SciFiOverlayView(
        context: Context,
        private val mode: Mode,
        private val titleText: String,
        private val subtitleText: String
    ) : View(context) {

        var progress: Float = 0f

        private val density = resources.displayMetrics.density
        private val spScale = resources.displayMetrics.scaledDensity
        private val sweepMatrix = Matrix()
        private val frameRect = RectF()
        private val pillRect = RectF()
        private val arcRect = RectF()

        private var cachedW = 0
        private var cachedH = 0
        private var successSweepShader: SweepGradient? = null
        private var blockedSweepShader: SweepGradient? = null

        private val outerGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            maskFilter = BlurMaskFilter(22f * density, BlurMaskFilter.Blur.NORMAL)
        }

        private val midGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            maskFilter = BlurMaskFilter(9f * density, BlurMaskFilter.Blur.NORMAL)
        }

        private val crispEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }

        private val veilPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }

        private val scanlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }

        private val reticlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }

        private val coreGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            maskFilter = BlurMaskFilter(28f * density, BlurMaskFilter.Blur.NORMAL)
        }

        private val coreShockwavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            maskFilter = BlurMaskFilter(6f * density, BlurMaskFilter.Blur.NORMAL)
        }

        private val pillFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#E60B0C10")
        }

        private val pillBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f * density
        }

        private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F9FAFB")
            textAlign = Paint.Align.CENTER
            textSize = 13.5f * spScale
            letterSpacing = 0.14f
            isFakeBoldText = true
        }

        private val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F59E0B")
            textAlign = Paint.Align.CENTER
            textSize = 10.5f * spScale
            letterSpacing = 0.10f
            isFakeBoldText = true
        }

        init {
            // Software layer guarantees crisp BlurMaskFilter neon bloom across all Android GPUs
            setLayerType(LAYER_TYPE_SOFTWARE, null)
        }

        private fun ensureShaders(w: Int, h: Int) {
            if (w == cachedW && h == cachedH && successSweepShader != null) return
            cachedW = w
            cachedH = h
            val cx = w * 0.5f
            val cy = h * 0.5f

            successSweepShader = SweepGradient(
                cx,
                cy,
                intArrayOf(
                    Color.parseColor("#F59E0B"), // Kshitij AI Amber
                    Color.parseColor("#6366F1"), // EchoFlow Indigo
                    Color.parseColor("#38BDF8"), // Neural Cyan
                    Color.parseColor("#A855F7"), // Violet Pulse
                    Color.parseColor("#F59E0B")  // Seamless loop
                ),
                floatArrayOf(0f, 0.28f, 0.54f, 0.78f, 1f)
            )

            blockedSweepShader = SweepGradient(
                cx,
                cy,
                intArrayOf(
                    Color.parseColor("#F43F5E"),
                    Color.parseColor("#FB7185"),
                    Color.parseColor("#9F1239"),
                    Color.parseColor("#F43F5E")
                ),
                floatArrayOf(0f, 0.35f, 0.70f, 1f)
            )
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            ensureShaders(width, height)

            when (mode) {
                Mode.CAPTURE_SUCCESS -> drawCaptureSuccess(canvas, w, h)
                Mode.BLOCKED_GUARDRAIL -> drawBlockedGuardrail(canvas, w, h)
            }
        }

        private fun drawCaptureSuccess(canvas: Canvas, w: Float, h: Float) {
            val t = progress.coerceIn(0f, 1f)
            val cx = w * 0.5f
            val cy = h * 0.5f

            // Rotate sweep gradient continuously for high-energy MindSpace/Gemini feel
            val shader = successSweepShader ?: return
            sweepMatrix.setRotate(t * 420f, cx, cy)
            shader.setLocalMatrix(sweepMatrix)

            // Subtle dark vignette breath during capture
            val veilAlpha = when {
                t < 0.15f -> (t / 0.15f) * 34f
                t < 0.72f -> 34f
                else -> (1f - (t - 0.72f) / 0.28f).coerceIn(0f, 1f) * 34f
            }.toInt()
            veilPaint.color = Color.argb(veilAlpha, 6, 8, 16)
            canvas.drawRect(0f, 0f, w, h, veilPaint)

            // Phase 1 (0.00..0.34): Perimeter Edge Glow Illumination + Vertical Neural Scan Sweep
            if (t <= 0.76f) {
                val implodeRaw = ((t - 0.32f) / 0.40f).coerceIn(0f, 1f)
                val implode = easeInOutCubic(implodeRaw)

                val entryAlpha = (t / 0.12f).coerceIn(0f, 1f)
                val exitAlpha = if (t > 0.64f) (1f - (t - 0.64f) / 0.12f).coerceIn(0f, 1f) else 1f
                val borderAlpha = (entryAlpha * exitAlpha * 255f).toInt().coerceIn(0, 255)

                // Contract from full display edge -> luminous central orb
                val targetHalfSize = 18f * density
                val insetX = lerp(3f * density, cx - targetHalfSize, implode)
                val insetY = lerp(3f * density, cy - targetHalfSize, implode)
                val cornerRadius = lerp(38f * density, targetHalfSize, implode)

                frameRect.set(insetX, insetY, w - insetX, h - insetY)

                // Layer 1: Wide outer neon aura
                outerGlowPaint.shader = shader
                outerGlowPaint.strokeWidth = lerp(26f * density, 14f * density, implode)
                outerGlowPaint.alpha = (borderAlpha * 0.78f).toInt()
                canvas.drawRoundRect(frameRect, cornerRadius, cornerRadius, outerGlowPaint)

                // Layer 2: Mid bloom stroke
                midGlowPaint.shader = shader
                midGlowPaint.strokeWidth = lerp(11f * density, 7f * density, implode)
                midGlowPaint.alpha = (borderAlpha * 0.92f).toInt()
                canvas.drawRoundRect(frameRect, cornerRadius, cornerRadius, midGlowPaint)

                // Layer 3: Crisp luminous filament
                crispEdgePaint.shader = shader
                crispEdgePaint.strokeWidth = lerp(3.5f * density, 2.5f * density, implode)
                crispEdgePaint.alpha = borderAlpha
                canvas.drawRoundRect(frameRect, cornerRadius, cornerRadius, crispEdgePaint)

                // Subtle holographic scanline sweep across the screen during Phase 1
                if (t in 0.05f..0.42f) {
                    val scanT = ((t - 0.05f) / 0.37f).coerceIn(0f, 1f)
                    val scanY = lerp(0f, h, easeOutQuart(scanT))
                    val bandHalf = 42f * density
                    val scanAlpha = (sin(scanT * PI).toFloat() * 115f).toInt().coerceIn(0, 255)
                    scanlinePaint.shader = LinearGradient(
                        0f,
                        scanY - bandHalf,
                        0f,
                        scanY + bandHalf,
                        intArrayOf(
                            Color.TRANSPARENT,
                            Color.argb(scanAlpha, 99, 102, 241),
                            Color.argb((scanAlpha * 1.35f).toInt().coerceAtMost(220), 245, 158, 11),
                            Color.TRANSPARENT
                        ),
                        floatArrayOf(0f, 0.42f, 0.55f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    canvas.drawRect(0f, scanY - bandHalf, w, scanY + bandHalf, scanlinePaint)
                }

                // Converging sci-fi energy streaks flying from corners into center during implosion
                if (implodeRaw > 0.02f && implodeRaw < 0.98f) {
                    drawConvergingParticles(canvas, cx, cy, min(w, h) * 0.46f, implode, shader, borderAlpha)
                }
            }

            // Phase 2.5 & 3 (0.58..1.00): Center Holographic Reticle, Shockwave & Kshitij AI Badge
            if (t >= 0.56f) {
                val coreT = ((t - 0.56f) / 0.44f).coerceIn(0f, 1f)
                val fadeOut = if (coreT > 0.72f) (1f - (coreT - 0.72f) / 0.28f).coerceIn(0f, 1f) else 1f
                val fadeIn = (coreT / 0.16f).coerceIn(0f, 1f)
                val masterAlpha = (fadeIn * fadeOut * 255f).toInt().coerceIn(0, 255)

                // Expanding shockwave ring right as the border hits center
                if (coreT < 0.55f) {
                    val waveT = easeOutQuart(coreT / 0.55f)
                    val radius = lerp(16f * density, 118f * density, waveT)
                    val waveAlpha = ((1f - waveT) * 210f).toInt().coerceIn(0, 255)
                    coreShockwavePaint.shader = shader
                    coreShockwavePaint.strokeWidth = lerp(6f * density, 1.5f * density, waveT)
                    coreShockwavePaint.alpha = waveAlpha
                    canvas.drawCircle(cx, cy, radius, coreShockwavePaint)
                }

                // Ambient core glow behind the center badge
                coreGlowPaint.color = Color.argb((masterAlpha * 0.55f).toInt(), 99, 102, 241)
                canvas.drawCircle(cx, cy, 56f * density * lerp(0.6f, 1.05f, fadeIn), coreGlowPaint)

                // Dual counter-rotating sci-fi reticle arcs around center
                val ringRadius = 46f * density
                arcRect.set(cx - ringRadius, cy - ringRadius, cx + ringRadius, cy + ringRadius)
                reticlePaint.shader = shader
                reticlePaint.strokeWidth = 2.4f * density
                reticlePaint.alpha = (masterAlpha * 0.85f).toInt()
                val spin = coreT * 210f
                canvas.drawArc(arcRect, spin, 78f, false, reticlePaint)
                canvas.drawArc(arcRect, spin + 180f, 78f, false, reticlePaint)

                val innerRadius = 36f * density
                arcRect.set(cx - innerRadius, cy - innerRadius, cx + innerRadius, cy + innerRadius)
                reticlePaint.strokeWidth = 1.6f * density
                reticlePaint.alpha = (masterAlpha * 0.65f).toInt()
                canvas.drawArc(arcRect, -spin * 1.4f + 45f, 65f, false, reticlePaint)
                canvas.drawArc(arcRect, -spin * 1.4f + 225f, 65f, false, reticlePaint)

                // Sleek Obsidian-Glass Telemetry Pill in the center
                drawCenterBadge(
                    canvas = canvas,
                    cx = cx,
                    cy = cy,
                    shader = shader,
                    accentColor = Color.parseColor("#F59E0B"),
                    scale = lerp(0.84f, 1.0f, easeOutQuart(fadeIn)),
                    alpha = masterAlpha
                )
            }
        }

        private fun drawBlockedGuardrail(canvas: Canvas, w: Float, h: Float) {
            val t = progress.coerceIn(0f, 1f)
            val cx = w * 0.5f
            val cy = h * 0.5f
            val shader = blockedSweepShader ?: return
            sweepMatrix.setRotate(t * 240f, cx, cy)
            shader.setLocalMatrix(sweepMatrix)

            // Double-flash synchronized with the double-buzz refusal haptic
            val pulse = when {
                t < 0.35f -> sin((t / 0.35f) * PI).toFloat()
                t < 0.78f -> sin(((t - 0.35f) / 0.43f) * PI).toFloat()
                else -> 0f
            }.coerceIn(0f, 1f)

            val alpha = (pulse * 245f).toInt().coerceIn(0, 255)
            val inset = 4f * density
            val corner = 38f * density
            frameRect.set(inset, inset, w - inset, h - inset)

            outerGlowPaint.shader = shader
            outerGlowPaint.strokeWidth = 24f * density
            outerGlowPaint.alpha = (alpha * 0.85f).toInt()
            canvas.drawRoundRect(frameRect, corner, corner, outerGlowPaint)

            crispEdgePaint.shader = shader
            crispEdgePaint.strokeWidth = 4f * density
            crispEdgePaint.alpha = alpha
            canvas.drawRoundRect(frameRect, corner, corner, crispEdgePaint)

            val badgeAlpha = (sin(t * PI).toFloat() * 255f).toInt().coerceIn(0, 255)
            drawCenterBadge(
                canvas = canvas,
                cx = cx,
                cy = cy,
                shader = shader,
                accentColor = Color.parseColor("#FB7185"),
                scale = 1f,
                alpha = badgeAlpha
            )
        }

        private fun drawConvergingParticles(
            canvas: Canvas,
            cx: Float,
            cy: Float,
            maxDist: Float,
            implode: Float,
            shader: Shader,
            alpha: Int
        ) {
            reticlePaint.shader = shader
            reticlePaint.strokeWidth = 2.5f * density
            reticlePaint.alpha = (alpha * 0.85f).toInt()

            val particleCount = 12
            val headDist = lerp(maxDist, 12f * density, implode)
            val tailDist = lerp(maxDist * 1.18f, 34f * density, implode)
            for (i in 0 until particleCount) {
                val angle = (i.toFloat() / particleCount) * (2.0 * PI) + (implode * 0.9)
                val cosA = cos(angle).toFloat()
                val sinA = sin(angle).toFloat()
                canvas.drawLine(
                    cx + cosA * tailDist,
                    cy + sinA * tailDist,
                    cx + cosA * headDist,
                    cy + sinA * headDist,
                    reticlePaint
                )
            }
        }

        private fun drawCenterBadge(
            canvas: Canvas,
            cx: Float,
            cy: Float,
            shader: Shader,
            accentColor: Int,
            scale: Float,
            alpha: Int
        ) {
            if (alpha <= 4) return
            val padX = 24f * density
            val titleW = titlePaint.measureText(titleText)
            val subW = subtitlePaint.measureText(subtitleText)
            val pillW = maxOf(titleW, subW) + padX * 2f
            val pillH = 60f * density

            canvas.save()
            canvas.scale(scale, scale, cx, cy)

            pillRect.set(cx - pillW * 0.5f, cy - pillH * 0.5f, cx + pillW * 0.5f, cy + pillH * 0.5f)
            val pillRadius = 18f * density

            pillFillPaint.alpha = (alpha * 0.92f).toInt()
            canvas.drawRoundRect(pillRect, pillRadius, pillRadius, pillFillPaint)

            pillBorderPaint.shader = shader
            pillBorderPaint.alpha = alpha
            canvas.drawRoundRect(pillRect, pillRadius, pillRadius, pillBorderPaint)

            titlePaint.alpha = alpha
            canvas.drawText(titleText, cx, cy - 4f * density, titlePaint)

            subtitlePaint.color = accentColor
            subtitlePaint.alpha = alpha
            canvas.drawText(subtitleText, cx, cy + 15f * density, subtitlePaint)

            canvas.restore()
        }

        private fun lerp(start: Float, end: Float, fraction: Float): Float =
            start + (end - start) * fraction

        private fun easeOutQuart(x: Float): Float = 1f - (1f - x).pow(4)

        private fun easeInOutCubic(x: Float): Float =
            if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).pow(3) / 2f
    }
}
