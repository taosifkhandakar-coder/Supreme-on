package com.example.overlay

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.example.domain.MobileDataCycleEngine
import com.example.domain.TimeAndFormatUtils

/**
 * Compact, minimal, non-focusable side-edge overlay displayed when the user consumes
 * a relative mobile data milestone (e.g., every +100 MB used in the current billing cycle).
 *
 * Strict UX guarantees:
 * - Never changes screen orientation (works identically in portrait & landscape games).
 * - Never covers full screen or enters the center of the screen; docks flush to LEFT or RIGHT edge.
 * - Persists for exactly [AUTO_DISMISS_MS] (10 seconds) unless dismissed immediately by tap or '×'.
 * - Non-focusable & non-modal so touch input outside the pill passes directly to active games/apps.
 */
class MobileDataWarningOverlayController(context: Context) {

    private val appContext: Context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager: WindowManager? =
        appContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager

    private var rootView: View? = null
    private var rootParams: WindowManager.LayoutParams? = null
    private var dismissRunnable: Runnable? = null
    private var countdownAnimator: ValueAnimator? = null
    private var isDismissing: Boolean = false
    private var currentSide: String = MobileDataCycleEngine.SIDE_RIGHT

    companion object {
        const val AUTO_DISMISS_MS = 10_000L
        private const val ENTER_ANIM_MS = 220L
        private const val EXIT_ANIM_MS = 180L
        private const val OVERLAY_WIDTH_DP = 188
        private const val SIDE_ACCENT_WIDTH_DP = 3
    }

    /**
     * Shows or replaces the side overlay warning. Returns true if attached to WindowManager.
     */
    fun show(
        stepDeltaBytes: Long,
        cycleUsedBytes: Long,
        todayMobileBytes: Long = 0L,
        remainingBytes: Long,
        side: String = MobileDataCycleEngine.SIDE_RIGHT
    ): Boolean {
        if (!Settings.canDrawOverlays(appContext) || windowManager == null) {
            return false
        }
        val normalizedSide = MobileDataCycleEngine.normalizeSide(side)
        mainHandler.post {
            showOnMainThread(
                stepDeltaBytes = stepDeltaBytes.coerceAtLeast(0L),
                cycleUsedBytes = cycleUsedBytes.coerceAtLeast(0L),
                todayMobileBytes = todayMobileBytes.coerceAtLeast(0L),
                remainingBytes = remainingBytes.coerceAtLeast(0L),
                side = normalizedSide
            )
        }
        return true
    }

    fun dismiss() {
        mainHandler.post {
            dismissOnMainThread(animate = true, side = currentSide)
        }
    }

    private fun showOnMainThread(
        stepDeltaBytes: Long,
        cycleUsedBytes: Long,
        todayMobileBytes: Long,
        remainingBytes: Long,
        side: String
    ) {
        val wm = windowManager ?: return
        if (!Settings.canDrawOverlays(appContext)) {
            removeViewImmediately()
            return
        }

        // Cleanly replace any existing warning pill
        removeViewImmediately()
        isDismissing = false

        val isLeft = side == MobileDataCycleEngine.SIDE_LEFT
        val dm = appContext.resources.displayMetrics
        val isLandscape = dm.widthPixels > dm.heightPixels
        val topOffsetDp = if (isLandscape) 44 else 92
        val maxSafeWidthPx = (dm.widthPixels * 0.44f).toInt().coerceAtLeast(dp(156))
        val targetWidthPx = dp(OVERLAY_WIDTH_DP).coerceAtMost(maxSafeWidthPx)

        val exceeded = remainingBytes <= 0L
        val accentColor = when {
            exceeded -> Color.parseColor("#FFFF5C75")
            remainingBytes < 500L * MobileDataCycleEngine.BYTES_PER_MB -> Color.parseColor("#FFFFB74D")
            else -> Color.parseColor("#FF2DD4BF")
        }

        val container = FrameLayout(appContext).apply {
            clipToPadding = false
            clipChildren = false
        }

        val pill = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            val innerR = dp(14).toFloat()
            val radii = if (isLeft) {
                floatArrayOf(0f, 0f, innerR, innerR, innerR, innerR, 0f, 0f)
            } else {
                floatArrayOf(innerR, innerR, 0f, 0f, 0f, 0f, innerR, innerR)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(Color.parseColor("#EB0F141D"))
                cornerRadii = radii
                setStroke(dp(1), Color.argb(95, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)))
            }
            elevation = dp(8).toFloat()
            contentDescription = "Mobile data warning overlay. Tap to dismiss."
            setOnClickListener {
                dismissOnMainThread(animate = true, side = side)
            }
        }

        // Body row with inner-edge accent bar
        val bodyRow = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val accentBar = View(appContext).apply {
            setBackgroundColor(accentColor)
        }
        val accentBarLp = LinearLayout.LayoutParams(dp(SIDE_ACCENT_WIDTH_DP), ViewGroup.LayoutParams.MATCH_PARENT)

        val contentCol = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(7), dp(8), dp(6))
        }
        val contentColLp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)

        // Row 1: [data icon] "100 MB" [×] — strictly icon + value/unit, no text words
        val headerRow = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val deltaIcon = ImageView(appContext).apply {
            setImageResource(android.R.drawable.stat_sys_download_done)
            setColorFilter(accentColor)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Data milestone"
        }
        headerRow.addView(
            deltaIcon,
            LinearLayout.LayoutParams(dp(13), dp(13)).apply { marginEnd = dp(5) }
        )

        val deltaText = TextView(appContext).apply {
            text = TimeAndFormatUtils.formatBytes(stepDeltaBytes)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        headerRow.addView(deltaText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val closeBtn = TextView(appContext).apply {
            text = "×"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(Color.parseColor("#B8C4D4"))
            gravity = Gravity.CENTER
            setPadding(dp(6), 0, dp(2), 0)
            contentDescription = "Dismiss mobile data warning"
            setOnClickListener {
                dismissOnMainThread(animate = true, side = side)
            }
        }
        headerRow.addView(closeBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        contentCol.addView(headerRow)

        // Row 2: [cycle icon] "1.24 GB"  "+335.8 MB" (green = Today mobile data used)
        val cycleRow = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(3), 0, 0)
        }
        val cycleIcon = View(appContext).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#94A3B8"))
            }
        }
        cycleRow.addView(cycleIcon, LinearLayout.LayoutParams(dp(6), dp(6)).apply { marginEnd = dp(5) })

        val cycleVal = TextView(appContext).apply {
            text = TimeAndFormatUtils.formatBytes(cycleUsedBytes)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setTextColor(Color.parseColor("#CBD5E1"))
            typeface = Typeface.MONOSPACE
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        cycleRow.addView(cycleVal, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val todayVal = TextView(appContext).apply {
            text = " +${TimeAndFormatUtils.formatBytes(todayMobileBytes)}"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setTextColor(Color.parseColor("#FF34D399"))
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        cycleRow.addView(todayVal, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        contentCol.addView(cycleRow)

        // Row 3: [remaining icon] "18.76 GB"
        val remRow = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, 0)
        }
        val remDot = View(appContext).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(accentColor)
            }
        }
        remRow.addView(remDot, LinearLayout.LayoutParams(dp(6), dp(6)).apply { marginEnd = dp(5) })

        val leftVal = TextView(appContext).apply {
            text = TimeAndFormatUtils.formatBytes(remainingBytes)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setTextColor(accentColor)
            typeface = Typeface.MONOSPACE
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        remRow.addView(leftVal, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        contentCol.addView(remRow)

        if (isLeft) {
            bodyRow.addView(contentCol, contentColLp)
            bodyRow.addView(accentBar, accentBarLp)
        } else {
            bodyRow.addView(accentBar, accentBarLp)
            bodyRow.addView(contentCol, contentColLp)
        }

        pill.addView(
            bodyRow,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        // Thin 2dp countdown bar draining smoothly across 10 seconds
        val progressTrack = FrameLayout(appContext).apply {
            setBackgroundColor(Color.argb(40, 255, 255, 255))
        }
        val progressFill = View(appContext).apply {
            setBackgroundColor(accentColor)
            pivotX = if (isLeft) 0f else targetWidthPx.toFloat()
        }
        progressTrack.addView(
            progressFill,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        pill.addView(progressTrack, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2)))

        container.addView(
            pill,
            FrameLayout.LayoutParams(targetWidthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        val windowType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        // Start non-touchable during slide-in animation so the animating/translucent margin never swallows touches.
        val animatingFlags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        val settledFlags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN

        val screenLeft = if (isLeft) 0 else (dm.widthPixels - targetWidthPx).coerceAtLeast(0)
        val estTop = dp(topOffsetDp)
        val estBounds = Rect(screenLeft, estTop, screenLeft + targetWidthPx, estTop + dp(72))
        val initialAlpha = OverlayOpacityCoordinator.registerOrUpdate(
            context = appContext,
            id = OverlayOpacityCoordinator.ID_MOBILE_WARNING,
            rectPx = estBounds,
            requestedAlpha = 1.0f,
            touchThrough = true
        ) { nextAlpha ->
            mainHandler.post {
                val curView = rootView
                val curLp = rootParams
                if (curView != null && curLp != null && kotlin.math.abs(curLp.alpha - nextAlpha) > 0.005f) {
                    curLp.alpha = nextAlpha
                    runCatching { wm.updateViewLayout(curView, curLp) }
                }
            }
        }

        val lp = WindowManager.LayoutParams(
            targetWidthPx,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            windowType,
            animatingFlags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or if (isLeft) Gravity.START else Gravity.END
            x = 0
            y = estTop
            alpha = initialAlpha
            // Explicitly NEVER alter orientation
            screenOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }

        try {
            wm.addView(container, lp)
            rootView = container
            rootParams = lp
            currentSide = side
        } catch (_: Exception) {
            OverlayOpacityCoordinator.unregister(appContext, OverlayOpacityCoordinator.ID_MOBILE_WARNING)
            rootView = null
            rootParams = null
            return
        }

        // Slide-in animation from chosen side edge; become touchable only once fully settled on screen.
        val startTx = if (isLeft) -targetWidthPx.toFloat() else targetWidthPx.toFloat()
        pill.translationX = startTx
        pill.alpha = 0f
        pill.animate()
            .translationX(0f)
            .alpha(1f)
            .setDuration(ENTER_ANIM_MS)
            .setInterpolator(DecelerateInterpolator())
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    val curView = rootView
                    val curLp = rootParams
                    if (!isDismissing && curView === container && curLp != null) {
                        val settledBounds = Rect(
                            screenLeft,
                            curLp.y,
                            screenLeft + curView.width.coerceAtLeast(targetWidthPx),
                            curLp.y + curView.height.coerceAtLeast(dp(64))
                        )
                        curLp.flags = settledFlags
                        curLp.alpha = OverlayOpacityCoordinator.registerOrUpdate(
                            context = appContext,
                            id = OverlayOpacityCoordinator.ID_MOBILE_WARNING,
                            rectPx = settledBounds,
                            requestedAlpha = 1.0f,
                            touchThrough = false
                        ) { _ -> }
                        runCatching { wm.updateViewLayout(curView, curLp) }
                    }
                }
            })
            .start()

        // 10-second linear countdown bar
        countdownAnimator = ValueAnimator.ofFloat(1f, 0f).apply {
            duration = AUTO_DISMISS_MS
            addUpdateListener { anim ->
                val f = anim.animatedValue as Float
                progressFill.scaleX = f
            }
            start()
        }

        val runnable = Runnable {
            dismissOnMainThread(animate = true, side = side)
        }
        dismissRunnable = runnable
        mainHandler.postDelayed(runnable, AUTO_DISMISS_MS)
    }

    private fun dismissOnMainThread(animate: Boolean, side: String) {
        val current = rootView ?: return
        if (isDismissing) return
        isDismissing = true

        dismissRunnable?.let { mainHandler.removeCallbacks(it) }
        dismissRunnable = null
        countdownAnimator?.cancel()
        countdownAnimator = null

        // Immediately drop touch interception as exit begins so the sliding-out pill never blocks taps.
        val lp = rootParams
        val wm = windowManager
        if (lp != null && wm != null) {
            lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            runCatching { wm.updateViewLayout(current, lp) }
        }

        val pill = (current as? FrameLayout)?.getChildAt(0)
        if (!animate || pill == null) {
            removeViewImmediately()
            return
        }

        val isLeft = side == MobileDataCycleEngine.SIDE_LEFT
        val exitTx = if (isLeft) -(pill.width.coerceAtLeast(dp(180))).toFloat() else (pill.width.coerceAtLeast(dp(180))).toFloat()
        pill.animate()
            .setListener(null)
            .translationX(exitTx)
            .alpha(0f)
            .setDuration(EXIT_ANIM_MS)
            .setInterpolator(AccelerateInterpolator())
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    removeViewImmediately()
                }

                override fun onAnimationCancel(animation: Animator) {
                    removeViewImmediately()
                }
            })
            .start()
    }

    private fun removeViewImmediately() {
        dismissRunnable?.let { mainHandler.removeCallbacks(it) }
        dismissRunnable = null
        countdownAnimator?.cancel()
        countdownAnimator = null
        OverlayOpacityCoordinator.unregister(appContext, OverlayOpacityCoordinator.ID_MOBILE_WARNING)
        val v = rootView
        rootView = null
        rootParams = null
        isDismissing = false
        if (v != null && windowManager != null) {
            ((v as? FrameLayout)?.getChildAt(0))?.animate()?.setListener(null)?.cancel()
            try {
                windowManager.removeViewImmediate(v)
            } catch (_: Exception) {
                try {
                    windowManager.removeView(v)
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        appContext.resources.displayMetrics
    ).toInt()
}
