package com.aalyrics.car

import android.os.SystemClock

/**
 * Per-frame timings of the car renderer, split by layer, for the benchmark in the debug
 * preview (tools/bench.sh). Costs nothing unless [enabled].
 */
object FramePerf {
    const val LOCK = 0
    const val BACKDROP = 1
    const val PANEL = 2
    const val CONTROLS = 3
    const val LYRICS = 4
    const val POST = 5
    const val TOTAL = 6
    val NAMES = arrayOf("lock surface", "background", "song panel or header", "controls and progress", "lyrics text", "post frame", "total per frame")

    @Volatile var enabled = false
    private const val MAX = 12_000
    val samples = Array(NAMES.size) { LongArray(MAX) }
    var frames = 0
    var fullFrames = 0
    var firstFrameAtMs = 0L
    /** Why frames were drawn: counts of frames that asked for another one, by cause, and of data updates. */
    var animFrames = 0
    var backdropAnim = 0
    var footerAnim = 0
    var updates = 0
    var kickTimer = 0
    var kickMissing = 0
    var kickFade = 0
    /** Background pictures composed off the drawing thread, and the time they took. */
    val compositions = java.util.concurrent.atomic.AtomicInteger()
    val compositionNanos = java.util.concurrent.atomic.AtomicLong()
    fun composed(nanos: Long) { compositions.incrementAndGet(); compositionNanos.addAndGet(nanos) }
    private var start = 0L
    private var last = 0L

    fun reset() {
        frames = 0
        fullFrames = 0
        firstFrameAtMs = 0L
        animFrames = 0
        backdropAnim = 0
        footerAnim = 0
        updates = 0
        kickTimer = 0
        kickMissing = 0
        kickFade = 0
        compositions.set(0)
        compositionNanos.set(0)
    }

    fun begin(startNanos: Long) {
        if (!enabled || frames >= MAX) return
        start = startNanos
        last = System.nanoTime()
        samples[LOCK][frames] = last - start
        for (slot in BACKDROP..LYRICS) samples[slot][frames] = 0L
    }

    /** Charges the time since the previous mark to [slot]. */
    fun mark(slot: Int) {
        if (!enabled || frames >= MAX) return
        val now = System.nanoTime()
        samples[slot][frames] += now - last
        last = now
    }

    fun end(full: Boolean) {
        if (!enabled || frames >= MAX) return
        val now = System.nanoTime()
        samples[POST][frames] = now - last
        samples[TOTAL][frames] = now - start
        if (frames == 0) firstFrameAtMs = SystemClock.elapsedRealtime()
        if (full) fullFrames++
        frames++
    }
}
