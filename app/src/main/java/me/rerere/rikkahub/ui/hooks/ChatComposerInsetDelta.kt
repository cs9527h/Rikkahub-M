package me.rerere.rikkahub.ui.hooks

/**
 * Tracks the composer inset, not the keyboard's raw height. The first frame establishes the
 * baseline (including when the list is attached with the keyboard already open). A pin still
 * advances the baseline so its deferred frames are never replayed when scrolling resumes.
 */
internal class ChatComposerInsetDelta {
    private var previousInset: Int? = null

    fun update(bottomInset: Int, compensate: Boolean): Int {
        val current = bottomInset.coerceAtLeast(0)
        val before = previousInset
        previousInset = current
        return if (compensate && before != null) current - before else 0
    }
}
