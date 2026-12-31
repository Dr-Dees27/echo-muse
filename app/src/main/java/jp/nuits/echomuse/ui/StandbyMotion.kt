package jp.nuits.echomuse.ui

import android.animation.ValueAnimator
import android.os.SystemClock
import android.view.View
import kotlin.random.Random

internal class StandbyMotion(
    private val panel: View,
    private val lake: View,
    private val shade: View,
    private val portrait: View,
    private val clock: View,
    private val talk: View,
    private val icons: List<View>,
) {
    private var left = false
    private var held = false
    private var heldSince = 0L
    private var nextWalk = 0L
    private var nextShift = 0L
    private var drift = 0
    private val shifts = listOf(4f to -3f, -3f to 4f, 3f to 3f, -4f to -4f)
    private val animator = ValueAnimator.ofFloat(0f, 1f)

    fun touch(down: Boolean) {
        held = down
        if (down) {
            heldSince = SystemClock.elapsedRealtime()
            animator.pause()
        } else {
            animator.resume()
        }
    }

    fun stop() {
        panel.animate().cancel()
        if (animator.isStarted) animator.end()
        held = false
        nextWalk = 0L
    }

    fun tick(active: Boolean, night: Boolean) {
        if (!active) {
            stop()
            return
        }
        // A touch DOWN whose UP was swallowed (e.g. screen locked mid-tap)
        // would otherwise pause the walk forever with icons bunched up.
        val now = SystemClock.uptimeMillis()
        if (held && SystemClock.elapsedRealtime() - heldSince > 10_000) {
            held = false
            animator.resume()
        }
        if (held || animator.isStarted) return
        if (nextWalk == 0L) {
            nextWalk = now + Random.nextLong(300_000, 600_001)
            nextShift = now + 30_000
        }
        if (now >= nextWalk) {
            nextWalk = now + Random.nextLong(300_000, 600_001)
            start(night)
        } else if (now >= nextShift) {
            val (x, y) = shifts[drift]
            drift = (drift + 1) % shifts.size
            panel.animate().translationX(x).translationY(y).setDuration(2000).start()
            nextShift = now + 30_000
        }
    }

    private fun start(night: Boolean) {
        left = !left
        animator.duration = if (night) 4200 else 3200
        animator.removeAllUpdateListeners()
        animator.addUpdateListener {
            val t = it.animatedFraction
            val x = if (left) t else 1f - t
            val lift = (minOf(t, 1 - t) * 3.8f).coerceAtMost(1f)
            val hop = if (night) 0f else kotlin.math.sin(t * Math.PI * 6).toFloat() * lift
            lake.translationX = 55 - 110 * x
            shade.alpha = x
            portrait.move(-480 * x, 48 * lift + 12 * hop, 1 - .49f * lift, 3 * hop)
            clock.move(442 * x, -104 * lift, 1 - .48f * lift, -3 * hop)
            talk.move(442 * x, 35 * lift, 1 - .4f * lift, 0f)
            // Icons move together so their spacing never collapses into overlap.
            icons.forEach { icon ->
                icon.move(442 * x, -14 * lift + 5 * hop,
                    1 - .2f * lift, 6 * hop)
            }
        }
        animator.start()
    }

    private fun View.move(x: Float, y: Float, scale: Float, angle: Float) {
        translationX = x
        translationY = y
        scaleX = scale
        scaleY = scale
        rotation = angle
    }
}
