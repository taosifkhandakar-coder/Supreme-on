package com.example.overlay

import android.content.Context
import android.graphics.Rect
import android.hardware.input.InputManager
import android.os.Build
import kotlin.math.abs
import kotlin.math.pow

/**
 * Shared Android 12+ touch-through opacity coordinator across ALL overlays owned by this UID.
 *
 * Android's InputDispatcher blocks untrusted pass-through touches whenever the multiplicative
 * combined obscuring opacity of overlapping same-UID windows exceeds
 * `InputManager.getMaximumObscuringOpacityForTouch()` (typically `0.80`).
 *
 * Two windows at `0.75` yield `1 - (1 - 0.75)^2 = 0.9375` (> 0.80), and three yield `0.9844`.
 * This coordinator tracks active touch-through overlay bounds and auto-scales each overlapping
 * cluster uniformly so `1 - ∏(1 - αᵢ) <= maxTouchOpacity - SAFETY_MARGIN`.
 */
object OverlayOpacityCoordinator {

    const val DEFAULT_MAX_OBSCURING_OPACITY = 0.80f
    const val SAFETY_MARGIN = 0.04f
    const val MIN_SCALED_ALPHA = 0.12f
    const val DEFAULT_SINGLE_TOUCH_THROUGH_CAP = 0.75f
    private const val ALPHA_EPSILON = 0.005f

    const val ID_TIMER = "floating_timer"
    const val ID_INFO = "floating_info"
    const val ID_NET_INFO = "floating_net_info"
    const val ID_NET_ACTIVITY = "floating_net_activity"
    const val ID_MOBILE_WARNING = "mobile_data_warning"

    data class WindowEntry(
        val id: String,
        val rectPx: Rect,
        val requestedAlpha: Float,
        val touchThrough: Boolean,
        val onEffectiveAlphaChanged: (Float) -> Unit
    )

    private data class SnapshotEntry(
        val id: String,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val requestedAlpha: Float,
        val touchThrough: Boolean
    )

    private val lock = Any()
    private val entries = LinkedHashMap<String, WindowEntry>()
    private val lastAppliedAlpha = HashMap<String, Float>()

    @Volatile
    private var cachedMaxOpacity: Float = DEFAULT_MAX_OBSCURING_OPACITY

    fun readMaxObscuringOpacity(context: Context): Float {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return 1.0f
        val v = runCatching {
            context.getSystemService(InputManager::class.java)?.maximumObscuringOpacityForTouch
                ?: DEFAULT_MAX_OBSCURING_OPACITY
        }.getOrDefault(DEFAULT_MAX_OBSCURING_OPACITY).coerceIn(0.25f, 1.0f)
        cachedMaxOpacity = v
        return v
    }

    fun effectiveBudget(maxObscuringOpacity: Float): Float =
        (maxObscuringOpacity - SAFETY_MARGIN).coerceIn(0.20f, 0.96f)

    fun registerOrUpdate(
        context: Context,
        id: String,
        rectPx: Rect,
        requestedAlpha: Float = 1.0f,
        touchThrough: Boolean,
        onEffectiveAlphaChanged: (Float) -> Unit
    ): Float {
        val maxOpacity = readMaxObscuringOpacity(context)
        val entry = WindowEntry(
            id = id,
            rectPx = Rect(rectPx),
            requestedAlpha = requestedAlpha.coerceIn(0f, 1f),
            touchThrough = touchThrough,
            onEffectiveAlphaChanged = onEffectiveAlphaChanged
        )
        return updateAndDispatch(entry, maxOpacity, isSdkSPlus = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
    }

    fun previewAlpha(
        context: Context,
        id: String,
        rectPx: Rect,
        requestedAlpha: Float = 1.0f,
        touchThrough: Boolean
    ): Float {
        if (!touchThrough || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return requestedAlpha.coerceIn(0f, 1f)
        val maxOpacity = readMaxObscuringOpacity(context)
        val snapshot = synchronized(lock) {
            val map = LinkedHashMap<String, SnapshotEntry>(entries.size + 1)
            for ((k, v) in entries) {
                map[k] = SnapshotEntry(
                    id = v.id,
                    left = v.rectPx.left,
                    top = v.rectPx.top,
                    right = v.rectPx.right,
                    bottom = v.rectPx.bottom,
                    requestedAlpha = v.requestedAlpha,
                    touchThrough = v.touchThrough
                )
            }
            map[id] = SnapshotEntry(
                id = id,
                left = rectPx.left,
                top = rectPx.top,
                right = rectPx.right,
                bottom = rectPx.bottom,
                requestedAlpha = requestedAlpha.coerceIn(0f, 1f),
                touchThrough = true
            )
            map.values.toList()
        }
        return computeScaledAlphas(snapshot, maxOpacity)[id]
            ?: minOf(requestedAlpha, DEFAULT_SINGLE_TOUCH_THROUGH_CAP, effectiveBudget(maxOpacity))
    }

    fun unregister(context: Context?, id: String) {
        val maxOpacity = if (context != null) readMaxObscuringOpacity(context) else cachedMaxOpacity
        val callbacks = mutableListOf<Pair<(Float) -> Unit, Float>>()
        synchronized(lock) {
            entries.remove(id)
            lastAppliedAlpha.remove(id)
            if (entries.isEmpty()) return
            val computed = computeForEntries(entries.values.toList(), maxOpacity, Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            for ((k, e) in entries) {
                val next = computed[k] ?: e.requestedAlpha
                val prev = lastAppliedAlpha[k]
                if (prev == null || abs(prev - next) > ALPHA_EPSILON) {
                    lastAppliedAlpha[k] = next
                    callbacks.add(e.onEffectiveAlphaChanged to next)
                }
            }
        }
        callbacks.forEach { (cb, alpha) -> cb(alpha) }
    }

    fun clearAll() {
        synchronized(lock) {
            entries.clear()
            lastAppliedAlpha.clear()
        }
    }

    private fun updateAndDispatch(
        entry: WindowEntry,
        maxOpacity: Float,
        isSdkSPlus: Boolean
    ): Float {
        val callbacks = mutableListOf<Pair<(Float) -> Unit, Float>>()
        val targetAlpha: Float
        synchronized(lock) {
            entries[entry.id] = entry
            val computed = computeForEntries(entries.values.toList(), maxOpacity, isSdkSPlus)
            targetAlpha = computed[entry.id] ?: entry.requestedAlpha
            lastAppliedAlpha[entry.id] = targetAlpha
            for ((k, e) in entries) {
                if (k == entry.id) continue
                val next = computed[k] ?: e.requestedAlpha
                val prev = lastAppliedAlpha[k]
                if (prev == null || abs(prev - next) > ALPHA_EPSILON) {
                    lastAppliedAlpha[k] = next
                    callbacks.add(e.onEffectiveAlphaChanged to next)
                }
            }
        }
        callbacks.forEach { (cb, alpha) -> cb(alpha) }
        return targetAlpha
    }

    private fun computeForEntries(
        list: List<WindowEntry>,
        maxOpacity: Float,
        isSdkSPlus: Boolean
    ): Map<String, Float> {
        if (!isSdkSPlus) {
            return list.associate { it.id to it.requestedAlpha.coerceIn(0f, 1f) }
        }
        val snapshots = list.map {
            SnapshotEntry(
                id = it.id,
                left = it.rectPx.left,
                top = it.rectPx.top,
                right = it.rectPx.right,
                bottom = it.rectPx.bottom,
                requestedAlpha = it.requestedAlpha,
                touchThrough = it.touchThrough
            )
        }
        return computeScaledAlphas(snapshots, maxOpacity)
    }

    /**
     * Pure JVM solver (unit-testable without Android framework).
     * Given a list of `(id, bounds, requestedAlpha, touchThrough)`, returns the safe alpha for each.
     * Non-touch-through windows keep `requestedAlpha`. Overlapping touch-through clusters are scaled
     * uniformly so combined opacity `1 - ∏(1 - αᵢ) <= maxObscuringOpacity - SAFETY_MARGIN`.
     */
    internal fun computeScaledAlphas(
        items: List<RawWindow>,
        maxObscuringOpacity: Float = DEFAULT_MAX_OBSCURING_OPACITY
    ): Map<String, Float> = computeScaledAlphas(
        items.map {
            SnapshotEntry(
                id = it.id,
                left = it.left,
                top = it.top,
                right = it.right,
                bottom = it.bottom,
                requestedAlpha = it.requestedAlpha,
                touchThrough = it.touchThrough
            )
        },
        maxObscuringOpacity
    )

    internal data class RawWindow(
        val id: String,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val requestedAlpha: Float = 1.0f,
        val touchThrough: Boolean = true
    )

    private fun computeScaledAlphas(
        items: List<SnapshotEntry>,
        maxObscuringOpacity: Float
    ): Map<String, Float> {
        val result = HashMap<String, Float>(items.size)
        val budget = effectiveBudget(maxObscuringOpacity)
        val singleCap = minOf(DEFAULT_SINGLE_TOUCH_THROUGH_CAP, budget)

        val touchThroughItems = items.filter { it.touchThrough }
        for (it in items) {
            if (!it.touchThrough) {
                result[it.id] = it.requestedAlpha.coerceIn(0f, 1f)
            }
        }

        // Partition touch-through windows into connected overlapping components
        val visited = BooleanArray(touchThroughItems.size)
        for (i in touchThroughItems.indices) {
            if (visited[i]) continue
            val cluster = mutableListOf<SnapshotEntry>()
            val queue = ArrayDeque<Int>()
            visited[i] = true
            queue.addLast(i)
            while (queue.isNotEmpty()) {
                val curIdx = queue.removeFirst()
                val cur = touchThroughItems[curIdx]
                cluster.add(cur)
                for (j in touchThroughItems.indices) {
                    if (visited[j]) continue
                    if (rectsOverlap(cur, touchThroughItems[j])) {
                        visited[j] = true
                        queue.addLast(j)
                    }
                }
            }

            if (cluster.size == 1) {
                val only = cluster[0]
                result[only.id] = minOf(only.requestedAlpha.coerceIn(0f, 1f), singleCap)
            } else {
                // Start with each window capped at singleCap; check combined multiplicative opacity
                val capped = cluster.map { minOf(it.requestedAlpha.coerceIn(0f, 1f), singleCap) }
                val combined = computeCombinedOpacity(capped)
                if (combined <= budget) {
                    cluster.forEachIndexed { idx, w -> result[w.id] = capped[idx] }
                } else {
                    // Uniform scaling to hit `1 - ∏(1 - αᵢ) = budget` safely (conservative bound).
                    // Exact per-window uniform cap for n windows: 1 - (1 - budget)^(1/n).
                    // Also handle mixed lower requested alphas by computing maximum safe uniform cap.
                    val targetUniform = solveUniformCap(capped, budget)
                    cluster.forEachIndexed { idx, w ->
                        result[w.id] = minOf(capped[idx], targetUniform).coerceAtLeast(MIN_SCALED_ALPHA)
                    }
                }
            }
        }
        return result
    }

    internal fun computeCombinedOpacity(alphas: List<Float>): Float {
        var transparency = 1.0
        for (a in alphas) {
            transparency *= (1.0 - a.coerceIn(0f, 1f).toDouble())
        }
        return (1.0 - transparency).toFloat().coerceIn(0f, 1f)
    }

    private fun solveUniformCap(requested: List<Float>, budget: Float): Float {
        val n = requested.size
        if (n <= 0) return budget
        val closedForm = (1.0 - (1.0 - budget.toDouble()).pow(1.0 / n.toDouble())).toFloat()
        // Binary search upward to avoid over-dimming when one window already has a low requested alpha
        var lo = closedForm
        var hi = budget
        repeat(16) {
            val mid = (lo + hi) * 0.5f
            val combined = computeCombinedOpacity(requested.map { minOf(it, mid) })
            if (combined <= budget) {
                lo = mid
            } else {
                hi = mid
            }
        }
        // Step down slightly for floating-point safety
        return (lo - 0.002f).coerceIn(MIN_SCALED_ALPHA, budget)
    }

    private fun rectsOverlap(a: SnapshotEntry, b: SnapshotEntry): Boolean {
        if (a.right <= a.left || a.bottom <= a.top) return false
        if (b.right <= b.left || b.bottom <= b.top) return false
        return a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom
    }
}
