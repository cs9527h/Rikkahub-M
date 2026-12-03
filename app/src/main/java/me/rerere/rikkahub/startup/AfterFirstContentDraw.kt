package me.rerere.rikkahub.startup

import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import androidx.core.view.doOnAttach

/** A posted draw callback runs outside the current content traversal, not before it. */
internal fun View.afterFirstContentDraw(
    readDrawUptime: () -> Long = SystemClock::uptimeMillis,
    onDrawn: (drawnAtUptimeMillis: Long) -> Unit,
) {
    doOnAttach { content ->
        val observer = content.viewTreeObserver
        val handler = content.handler ?: return@doOnAttach
        var posted = false
        var detached = false
        lateinit var listener: ViewTreeObserver.OnDrawListener
        lateinit var attachment: View.OnAttachStateChangeListener
        fun removeListeners() {
            if (observer.isAlive) observer.removeOnDrawListener(listener)
            content.removeOnAttachStateChangeListener(attachment)
        }
        attachment = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) = Unit
            override fun onViewDetachedFromWindow(view: View) {
                detached = true
                handler.post { removeListeners() }
            }
        }
        listener = ViewTreeObserver.OnDrawListener {
            if (!posted && !detached && content.isShown && content.width > 0 && content.height > 0) {
                posted = true
                val drawnAt = readDrawUptime()
                // ViewTreeObserver does not permit removing a listener during the draw callback.
                handler.post {
                    removeListeners()
                    if (!detached && content.isAttachedToWindow) onDrawn(drawnAt)
                }
            }
        }
        content.addOnAttachStateChangeListener(attachment)
        observer.addOnDrawListener(listener)
    }
}
