package com.nuvio.app.features.playback

/** A rectangle in pixels, measured from the top-left of the player. */
data class PostPlayRect(val left: Int, val top: Int, val width: Int, val height: Int) {
    val right: Int get() = left + width
    val bottom: Int get() = top + height
}

/**
 * Where the video goes while the credits of a film roll beside what to watch next. The same video surface is resized to this
 * rectangle (it is the picture that is already playing, not a second one), and the Post-Play panel is laid out around it from the
 * same numbers, so the two always agree.
 *
 * A wide player puts the window at the top-left with the featured title beside it; a tall one puts it across the top with the
 * featured title underneath.
 */
object PostPlayWindow {
    private const val WIDE_WINDOW_FRACTION = 0.34f
    private const val ASPECT = 9f / 16f

    fun isWide(widthPx: Int, heightPx: Int): Boolean = widthPx >= heightPx

    fun rect(widthPx: Int, heightPx: Int, marginPx: Int): PostPlayRect {
        if (widthPx <= 0 || heightPx <= 0) return PostPlayRect(0, 0, widthPx.coerceAtLeast(0), heightPx.coerceAtLeast(0))
        val width = if (isWide(widthPx, heightPx)) {
            (widthPx * WIDE_WINDOW_FRACTION).toInt()
        } else {
            widthPx - 2 * marginPx
        }.coerceAtLeast(1)
        val height = (width * ASPECT).toInt().coerceAtLeast(1)
        return PostPlayRect(marginPx, marginPx, width, height)
    }

    /** The rectangle part of the way from the full player (0) to the window (1). */
    fun lerp(widthPx: Int, heightPx: Int, window: PostPlayRect, progress: Float): PostPlayRect {
        val p = progress.coerceIn(0f, 1f)
        fun mix(from: Int, to: Int) = (from + (to - from) * p).toInt()
        return PostPlayRect(mix(0, window.left), mix(0, window.top), mix(widthPx, window.width), mix(heightPx, window.height))
    }
}
