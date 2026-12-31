package com.kshitijai.echoflow.screen

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

enum class OverlayAnimationStyle {
    SCREEN_CAPTURED,
    RECORDING_STARTED,
    RECORDING_STOPPED,
    BLOCKED_GUARDRAIL
}

/**
 * High-craft Doctor Strange / Arcane-Sci-Fi Mandala + MindSpace perimeter overlay.
 *
 * Uses [WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY] from [EchoFlowAccessibilityService],
 * requiring zero extra SYSTEM_ALERT_WINDOW permission and remaining strictly non-touchable.
 *
 * Slow, deliberate cinematic choreography (~2.4–2.8 seconds) so transitions glide smoothly and
 * the centered "KSHITIJ AI" status card stays held and crystal-readable for a full second.
 */
class SciFiCaptureOverlay(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var activeView: View? = null

    fun showCaptureSuccess(appLabel: String? = null) {
        mainHandler.post {
            dismissInternal()
            val sub = appLabel?.takeIf { it.isNotBlank() }?.let { "$it · Saved & Syncing to EchoLog" }
                ?: "Saved in Gallery · Syncing to EchoLog"
            attachAndAnimate(
                view = ArcaneSciFiOverlayView(
                    context = context,
                    style = OverlayAnimationStyle.SCREEN_CAPTURED,
                    eyebrowText = "✦  KSHITIJ AI  ✦",
                    titleText = "SCREEN CAPTURED",
                    subtitleText = sub
                ),
                durationMs = 2750L
            )
        }
    }

    fun showRecordingStarted() {
        mainHandler.post {
            dismissInternal()
            attachAndAnimate(
                view = ArcaneSciFiOverlayView(
                    context = context,
                    style = OverlayAnimationStyle.RECORDING_STARTED,
                    eyebrowText = "●  KSHITIJ AI · MIC LIVE",
                    titleText = "RECORDING STARTED",
                    subtitleText = "Say \"EchoFlow, stop\" when done"
                ),
                durationMs = 2450L
            )
        }
    }

    fun showRecordingStopped(durationSeconds: Int) {
        mainHandler.post {
            dismissInternal()
            val durLabel = if (durationSeconds > 0) "${durationSeconds}s Audio" else "Audio Clip"
            attachAndAnimate(
                view = ArcaneSciFiOverlayView(
                    context = context,
                    style = OverlayAnimationStyle.RECORDING_STOPPED,
                    eyebrowText = "✦  KSHITIJ AI  ✦",
                    titleText = "RECORDING SAVED",
                    subtitleText = "$durLabel · Syncing to EchoLog"
                ),
                durationMs = 2450L
            )
        }
    }

    fun showBlockedRefusal(reason: String = "Protected App · Zero Image Saved") {
        mainHandler.post {
            dismissInternal()
            attachAndAnimate(
                view = ArcaneSciFiOverlayView(
                    context = context,
                    style = OverlayAnimationStyle.BLOCKED_GUARDRAIL,
                    eyebrowText = "KSHITIJ AI · GUARDRAIL",
                    titleText = "CAPTURE BLOCKED",
                    subtitleText = reason
                ),
                durationMs = 1750L
            )
        }
    }

    fun dismiss() {
        mainHandler.post { dismissInternal() }
    }

    private fun attachAndAnimate(view: ArcaneSciFiOverlayView, durationMs: Long) {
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
}

/**
 * Reusable Doctor Strange Eldritch Mandala + Sci-Fi Perimeter Canvas View.
 * Used BOTH by the live system-wide Accessibility overlay and the in-app Dashboard preview
 * so what you preview is 100% identical to the live trigger animation.
 */
class ArcaneSciFiOverlayView(
    context: Context,
    private val style: OverlayAnimationStyle,
    private val eyebrowText: String,
    private val titleText: String,
    private val subtitleText: String
) : View(context) {

    var progress: Float = 0f

    private val density = resources.displayMetrics.density
    private val sweepMatrix = Matrix()
    private val frameRect = RectF()
    private val cardRect = RectF()
    private val arcRect = RectF()

    private var cachedW = 0
    private var cachedH = 0
    private var sweepShader: SweepGradient? = null

    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    private val primaryHex: Int
    private val secondaryHex: Int
    private val highlightHex: Int
    private val deepGlowHex: Int

    init {
        when (style) {
            OverlayAnimationStyle.SCREEN_CAPTURED -> {
                // Doctor Strange Eldritch Gold + Starlight + Cosmic Indigo
                primaryHex = Color.parseColor("#FFB800")
                secondaryHex = Color.parseColor("#EA580C")
                highlightHex = Color.parseColor("#FEF08A")
                deepGlowHex = Color.parseColor("#6366F1")
            }
            OverlayAnimationStyle.RECORDING_STARTED -> {
                // Live Crimson + Eldritch Gold
                primaryHex = Color.parseColor("#F43F5E")
                secondaryHex = Color.parseColor("#F59E0B")
                highlightHex = Color.parseColor("#FDA4AF")
                deepGlowHex = Color.parseColor("#BE123C")
            }
            OverlayAnimationStyle.RECORDING_STOPPED -> {
                // Arcane Emerald + Eldritch Gold
                primaryHex = Color.parseColor("#10B981")
                secondaryHex = Color.parseColor("#F59E0B")
                highlightHex = Color.parseColor("#A7F3D0")
                deepGlowHex = Color.parseColor("#047857")
            }
            OverlayAnimationStyle.BLOCKED_GUARDRAIL -> {
                // Guardrail Crimson Alert
                primaryHex = Color.parseColor("#F43F5E")
                secondaryHex = Color.parseColor("#9F1239")
                highlightHex = Color.parseColor("#FECDD3")
                deepGlowHex = Color.parseColor("#881337")
            }
        }
        // Software layer guarantees crisp BlurMaskFilter neon & eldritch bloom across all GPUs
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    private val veilPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val outerAuraPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        maskFilter = BlurMaskFilter(24f * density, BlurMaskFilter.Blur.NORMAL)
    }

    private val midBloomPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        maskFilter = BlurMaskFilter(10f * density, BlurMaskFilter.Blur.NORMAL)
    }

    private val filamentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val dashedRunePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        pathEffect = DashPathEffect(floatArrayOf(10f * density, 7f * density, 3f * density, 7f * density), 0f)
    }

    private val mandalaGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        maskFilter = BlurMaskFilter(12f * density, BlurMaskFilter.Blur.NORMAL)
    }

    private val sparkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        maskFilter = BlurMaskFilter(4f * density, BlurMaskFilter.Blur.NORMAL)
    }

    private val scanVeilPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val cardBackdropPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#EB0A0C12")
    }

    private val cardGlowBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f * density
        maskFilter = BlurMaskFilter(8f * density, BlurMaskFilter.Blur.NORMAL)
    }

    private val cardSharpBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * density
    }

    private val eyebrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = sp(11.5f)
        letterSpacing = 0.22f
        isFakeBoldText = true
    }

    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F9FAFB")
        textAlign = Paint.Align.CENTER
        textSize = sp(19f)
        letterSpacing = 0.08f
        isFakeBoldText = true
    }

    private val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D1D5DB")
        textAlign = Paint.Align.CENTER
        textSize = sp(12.5f)
        letterSpacing = 0.03f
    }

    private val waveBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 3f * density
    }

    private fun ensureShaders(w: Int, h: Int) {
        if (w == cachedW && h == cachedH && sweepShader != null) return
        cachedW = w
        cachedH = h
        sweepShader = SweepGradient(
            w * 0.5f,
            h * 0.5f,
            intArrayOf(primaryHex, highlightHex, secondaryHex, deepGlowHex, primaryHex),
            floatArrayOf(0f, 0.22f, 0.50f, 0.76f, 1f)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        ensureShaders(width, height)

        val t = progress.coerceIn(0f, 1f)
        val cx = w * 0.5f
        val cy = h * 0.5f
        val shader = sweepShader ?: return

        // Slow, majestic rotation (Doctor Strange portal spin — never frantic)
        sweepMatrix.setRotate(t * 210f, cx, cy)
        shader.setLocalMatrix(sweepMatrix)

        // Smooth ambient vignette so glowing runes & centered text pop effortlessly
        val veilFactor = when {
            t < 0.14f -> easeOutCubic(t / 0.14f)
            t < 0.84f -> 1f
            else -> 1f - easeInCubic((t - 0.84f) / 0.16f)
        }.coerceIn(0f, 1f)
        val maxVeilAlpha = if (style == OverlayAnimationStyle.BLOCKED_GUARDRAIL) 96f else 118f
        veilPaint.color = Color.argb((veilFactor * maxVeilAlpha).toInt(), 5, 7, 13)
        canvas.drawRect(0f, 0f, w, h, veilPaint)

        // Phase 1 & 2: Luminous Perimeter Frame -> Smooth Inward Convergence into Mystic Mandala
        val borderVisibleEnd = if (style == OverlayAnimationStyle.BLOCKED_GUARDRAIL) 0.88f else 0.58f
        if (t <= borderVisibleEnd) {
            val ignite = easeOutCubic((t / 0.16f).coerceIn(0f, 1f))
            val implodeRaw = if (style == OverlayAnimationStyle.BLOCKED_GUARDRAIL) {
                0f
            } else {
                ((t - 0.26f) / 0.26f).coerceIn(0f, 1f)
            }
            val implode = easeInOutQuart(implodeRaw)
            val borderFadeOut = if (style == OverlayAnimationStyle.BLOCKED_GUARDRAIL) {
                val pulse = 0.55f + 0.45f * sin(t * 4f * PI).toFloat()
                veilFactor * pulse
            } else {
                if (t > 0.48f) (1f - (t - 0.48f) / 0.10f).coerceIn(0f, 1f) else 1f
            }
            val alpha = (ignite * borderFadeOut * 255f).toInt().coerceIn(0, 255)

            val targetHalf = min(w, h) * 0.28f
            val insetX = lerp(4f * density, cx - targetHalf, implode)
            val insetY = lerp(4f * density, cy - targetHalf, implode)
            val corner = lerp(40f * density, targetHalf, implode)
            frameRect.set(insetX, insetY, w - insetX, h - insetY)

            outerAuraPaint.shader = shader
            outerAuraPaint.strokeWidth = lerp(24f * density, 16f * density, implode)
            outerAuraPaint.alpha = (alpha * 0.72f).toInt()
            canvas.drawRoundRect(frameRect, corner, corner, outerAuraPaint)

            midBloomPaint.shader = shader
            midBloomPaint.strokeWidth = lerp(9.5f * density, 6.5f * density, implode)
            midBloomPaint.alpha = (alpha * 0.92f).toInt()
            canvas.drawRoundRect(frameRect, corner, corner, midBloomPaint)

            filamentPaint.shader = shader
            filamentPaint.strokeWidth = lerp(2.8f * density, 2.0f * density, implode)
            filamentPaint.alpha = alpha
            canvas.drawRoundRect(frameRect, corner, corner, filamentPaint)

            // Slow, graceful vertical golden scanner veil during Screen Capture Phase 1
            if (style == OverlayAnimationStyle.SCREEN_CAPTURED && t in 0.04f..0.34f) {
                val scanT = easeInOutCubic(((t - 0.04f) / 0.30f).coerceIn(0f, 1f))
                val scanY = lerp(0f, h, scanT)
                val halfBand = 64f * density
                val scanAlpha = (sin(scanT * PI).toFloat() * 95f).toInt().coerceIn(0, 255)
                scanVeilPaint.shader = LinearGradient(
                    0f,
                    scanY - halfBand,
                    0f,
                    scanY + halfBand,
                    intArrayOf(
                        Color.TRANSPARENT,
                        Color.argb(scanAlpha, Color.red(deepGlowHex), Color.green(deepGlowHex), Color.blue(deepGlowHex)),
                        Color.argb((scanAlpha * 1.4f).toInt().coerceAtMost(195), Color.red(primaryHex), Color.green(primaryHex), Color.blue(primaryHex)),
                        Color.TRANSPARENT
                    ),
                    floatArrayOf(0f, 0.38f, 0.56f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, scanY - halfBand, w, scanY + halfBand, scanVeilPaint)
            }
        }

        // Phase 2, 3 & 4: Doctor Strange Sacred Geometry Mandala + Slow Breathing Hold + Smooth Fade
        val mandalaStart = if (style == OverlayAnimationStyle.BLOCKED_GUARDRAIL) 0.12f else 0.34f
        if (t >= mandalaStart) {
            val mT = ((t - mandalaStart) / (1f - mandalaStart)).coerceIn(0f, 1f)
            val appear = easeOutQuart((mT / 0.22f).coerceIn(0f, 1f))
            val dissolve = if (mT > 0.78f) easeInCubic(((mT - 0.78f) / 0.22f).coerceIn(0f, 1f)) else 0f
            val alphaFloat = (appear * (1f - dissolve)).coerceIn(0f, 1f)
            val masterAlpha = (alphaFloat * 255f).toInt().coerceIn(0, 255)

            // Gentle breathing + slight stardust expansion on exit
            val breath = 1f + 0.025f * sin(mT * 2.5f * PI).toFloat()
            val scale = lerp(0.76f, 1f, appear) * breath * lerp(1f, 1.12f, dissolve)
            val baseRadius = min(w, h) * 0.34f

            drawDoctorStrangeMandala(
                canvas = canvas,
                cx = cx,
                cy = cy,
                radius = baseRadius * scale,
                time = mT,
                shader = shader,
                alpha = masterAlpha
            )

            // Soft expanding shockwave ripple as the mandala locks into place
            if (mT < 0.38f) {
                val waveT = easeOutQuart((mT / 0.38f).coerceIn(0f, 1f))
                val waveRadius = lerp(baseRadius * 0.55f, baseRadius * 1.42f, waveT)
                val waveAlpha = ((1f - waveT) * 165f).toInt().coerceIn(0, 255)
                midBloomPaint.shader = shader
                midBloomPaint.strokeWidth = lerp(5.5f * density, 1.2f * density, waveT)
                midBloomPaint.alpha = waveAlpha
                canvas.drawCircle(cx, cy, waveRadius, midBloomPaint)
            }

            // Crystal-readable Obsidian Glass Center Card (held steady ~1.0+ second!)
            val cardAppear = easeOutCubic(((mT - 0.08f) / 0.18f).coerceIn(0f, 1f))
            val cardAlpha = (cardAppear * (1f - dissolve) * 255f).toInt().coerceIn(0, 255)
            val cardScale = lerp(0.90f, 1f, cardAppear) * lerp(1f, 1.04f, dissolve)
            drawCenterTelemetryCard(
                canvas = canvas,
                cx = cx,
                cy = cy,
                shader = shader,
                scale = cardScale,
                alpha = cardAlpha,
                time = mT
            )
        }
    }

    private fun drawDoctorStrangeMandala(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        time: Float,
        shader: Shader,
        alpha: Int
    ) {
        if (alpha <= 4) return
        val slowSpinCw = time * 48f
        val slowSpinCcw = -time * 36f

        // 1. Outer soft eldritch ring glow
        mandalaGlowPaint.shader = shader
        mandalaGlowPaint.strokeWidth = 6f * density
        mandalaGlowPaint.alpha = (alpha * 0.52f).toInt()
        canvas.drawCircle(cx, cy, radius, mandalaGlowPaint)

        // 2. Crisp concentric rune circles
        filamentPaint.shader = shader
        filamentPaint.strokeWidth = 1.9f * density
        filamentPaint.alpha = (alpha * 0.90f).toInt()
        canvas.drawCircle(cx, cy, radius, filamentPaint)
        canvas.drawCircle(cx, cy, radius * 0.88f, filamentPaint)

        // 3. Dashed arcane rune track rotating clockwise
        canvas.save()
        canvas.rotate(slowSpinCw, cx, cy)
        dashedRunePaint.shader = shader
        dashedRunePaint.strokeWidth = 2.6f * density
        dashedRunePaint.alpha = (alpha * 0.85f).toInt()
        canvas.drawCircle(cx, cy, radius * 0.94f, dashedRunePaint)

        // 24 geometric eldritch radial ticks between outer & inner rings
        filamentPaint.strokeWidth = 1.4f * density
        filamentPaint.alpha = (alpha * 0.70f).toInt()
        for (i in 0 until 24) {
            val angle = (i * 15.0) * PI / 180.0
            val cosA = cos(angle).toFloat()
            val sinA = sin(angle).toFloat()
            val rInner = if (i % 3 == 0) radius * 0.83f else radius * 0.88f
            canvas.drawLine(
                cx + cosA * rInner,
                cy + sinA * rInner,
                cx + cosA * radius,
                cy + sinA * radius,
                filamentPaint
            )
        }
        canvas.restore()

        // 4. Dual interlocking sacred squares (classic 8-point Doctor Strange mystic star)
        val sqHalf = radius * 0.62f
        val sqRect = RectF(cx - sqHalf, cy - sqHalf, cx + sqHalf, cy + sqHalf)

        canvas.save()
        canvas.rotate(slowSpinCcw, cx, cy)
        mandalaGlowPaint.strokeWidth = 4f * density
        mandalaGlowPaint.alpha = (alpha * 0.45f).toInt()
        canvas.drawRect(sqRect, mandalaGlowPaint)
        filamentPaint.strokeWidth = 1.7f * density
        filamentPaint.alpha = (alpha * 0.78f).toInt()
        canvas.drawRect(sqRect, filamentPaint)
        canvas.restore()

        canvas.save()
        canvas.rotate(slowSpinCcw + 45f, cx, cy)
        canvas.drawRect(sqRect, mandalaGlowPaint)
        canvas.drawRect(sqRect, filamentPaint)
        canvas.restore()

        // 5. Segmented outer holographic orbit arcs
        val orbitR = radius * 1.10f
        arcRect.set(cx - orbitR, cy - orbitR, cx + orbitR, cy + orbitR)
        filamentPaint.strokeWidth = 2.2f * density
        filamentPaint.alpha = (alpha * 0.68f).toInt()
        canvas.drawArc(arcRect, slowSpinCw * 1.5f, 52f, false, filamentPaint)
        canvas.drawArc(arcRect, slowSpinCw * 1.5f + 120f, 52f, false, filamentPaint)
        canvas.drawArc(arcRect, slowSpinCw * 1.5f + 240f, 52f, false, filamentPaint)

        // 6. Floating golden spark embers orbiting gently around the portal rim
        val sparkCount = 16
        for (i in 0 until sparkCount) {
            val baseAngle = (i.toDouble() / sparkCount) * 2.0 * PI + (time * 1.35)
            val radialDrift = 1f + 0.09f * sin(time * 4.0 + i * 1.7).toFloat()
            val sr = radius * radialDrift
            val sx = cx + cos(baseAngle).toFloat() * sr
            val sy = cy + sin(baseAngle).toFloat() * sr
            val sparkSize = (if (i % 2 == 0) 3.0f else 1.8f) * density
            sparkPaint.color = if (i % 3 == 0) highlightHex else primaryHex
            sparkPaint.alpha = (alpha * (0.55f + 0.45f * sin(time * 6.0 + i).toFloat())).toInt().coerceIn(0, 255)
            canvas.drawCircle(sx, sy, sparkSize, sparkPaint)
        }
    }

    private fun drawCenterTelemetryCard(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        shader: Shader,
        scale: Float,
        alpha: Int,
        time: Float
    ) {
        if (alpha <= 4) return

        val padX = 28f * density
        val maxTextW = maxOf(
            eyebrowPaint.measureText(eyebrowText),
            titlePaint.measureText(titleText),
            subtitlePaint.measureText(subtitleText)
        )
        val showWaveBars = style == OverlayAnimationStyle.RECORDING_STARTED ||
            style == OverlayAnimationStyle.RECORDING_STOPPED
        val cardW = maxOf(maxTextW + padX * 2f, 240f * density).coerceAtMost(width * 0.86f)
        val cardH = if (showWaveBars) 114f * density else 94f * density
        val corner = 22f * density

        canvas.save()
        canvas.scale(scale, scale, cx, cy)
        cardRect.set(cx - cardW * 0.5f, cy - cardH * 0.5f, cx + cardW * 0.5f, cy + cardH * 0.5f)

        // Glowing border halo
        cardGlowBorderPaint.shader = shader
        cardGlowBorderPaint.alpha = (alpha * 0.65f).toInt()
        canvas.drawRoundRect(cardRect, corner, corner, cardGlowBorderPaint)

        // Deep obsidian frosted interior
        cardBackdropPaint.alpha = (alpha * 0.94f).toInt()
        canvas.drawRoundRect(cardRect, corner, corner, cardBackdropPaint)

        // Crisp illuminated rim
        cardSharpBorderPaint.shader = shader
        cardSharpBorderPaint.alpha = alpha
        canvas.drawRoundRect(cardRect, corner, corner, cardSharpBorderPaint)

        val topBaseY = cardRect.top + 28f * density

        eyebrowPaint.color = primaryHex
        eyebrowPaint.alpha = alpha
        canvas.drawText(eyebrowText, cx, topBaseY, eyebrowPaint)

        titlePaint.alpha = alpha
        canvas.drawText(titleText, cx, topBaseY + 26f * density, titlePaint)

        subtitlePaint.alpha = (alpha * 0.92f).toInt()
        canvas.drawText(subtitleText, cx, topBaseY + 48f * density, subtitlePaint)

        if (showWaveBars) {
            val waveY = cardRect.bottom - 18f * density
            val barCount = 9
            val spacing = 10f * density
            val startX = cx - ((barCount - 1) * spacing) * 0.5f
            waveBarPaint.color = primaryHex
            waveBarPaint.alpha = alpha
            for (i in 0 until barCount) {
                val centerBias = 1f - (kotlin.math.abs(i - (barCount - 1) * 0.5f) / (barCount * 0.5f))
                val amp = (3f + 9f * centerBias * (0.4f + 0.6f * kotlin.math.abs(sin(time * 9.0 + i * 0.8)).toFloat())) * density
                val x = startX + i * spacing
                canvas.drawLine(x, waveY - amp, x, waveY + amp, waveBarPaint)
            }
        }

        canvas.restore()
    }

    private fun lerp(start: Float, end: Float, fraction: Float): Float =
        start + (end - start) * fraction

    private fun easeOutCubic(x: Float): Float = 1f - (1f - x).pow(3)

    private fun easeInCubic(x: Float): Float = x * x * x

    private fun easeOutQuart(x: Float): Float = 1f - (1f - x).pow(4)

    private fun easeInOutCubic(x: Float): Float =
        if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).pow(3) / 2f

    private fun easeInOutQuart(x: Float): Float =
        if (x < 0.5f) 8f * x * x * x * x else 1f - (-2f * x + 2f).pow(4) / 2f
}
