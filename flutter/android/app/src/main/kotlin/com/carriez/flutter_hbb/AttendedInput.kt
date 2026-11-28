package com.carriez.flutter_hbb

import android.os.SystemClock

internal class AttendedInput {
    data class Point(val x: Int, val y: Int)
    data class Gesture(val generation: Long, val start: Point, val end: Point)

    private var session: Int? = null
    private var localConsent = false
    private var peerEnabled = false
    private var geometry: Pair<Int, Int>? = null
    private var generation = 0L
    private var cursor: Point? = null
    private var start: Point? = null
    private var startedAt = 0L
    private var kind = -1
    private var queued = false
    private var queuedAt = 0L

    @Synchronized
    fun sessionId(): Int? = session

    @Synchronized
    fun open(id: Int): Boolean {
        if (id <= 0 || session != null) return false
        session = id
        geometry = null
        revoke()
        return true
    }

    @Synchronized
    fun close(id: Int?): Int? {
        if (id == null || session != id) return null
        session = null
        geometry = null
        revoke()
        return id
    }

    @Synchronized
    fun enabledId(): Int? = session.takeIf { localConsent && peerEnabled && geometry != null }

    @Synchronized
    fun setLocalConsent(id: Int, enabled: Boolean): Boolean {
        if (session != id || (enabled && geometry == null)) return false
        if (enabled) {
            localConsent = true
        } else {
            revoke()
        }
        return true
    }

    @Synchronized
    fun setPeerPermission(id: Int, enabled: Boolean) {
        if (session != id) return
        if (enabled) {
            peerEnabled = localConsent && geometry != null
        } else {
            revoke()
        }
    }

    @Synchronized
    fun updateGeometry(size: Pair<Int, Int>?): Int? {
        if (geometry == size) return null
        geometry = size
        return revoke()
    }

    @Synchronized
    fun revoke(): Int? {
        val revoked = session.takeIf { localConsent || peerEnabled }
        localConsent = false
        peerEnabled = false
        invalidateGesture()
        return revoked
    }

    @Synchronized
    fun invalidateGesture() {
        generation++
        cursor = null
        start = null
        queued = false
    }

    @Synchronized
    fun collect(id: Int, type: Int, mask: Int, x: Int, y: Int): Gesture? {
        if (id != enabledId() || queued) return null
        val size = geometry ?: return null
        val now = SystemClock.uptimeMillis()
        if (start != null && now - startedAt > 1_500) start = null
        when {
            type == 1 && (mask == 0 || mask == LEFT_MOVE) -> {
                cursor = point(x.toLong(), y.toLong(), size)
                if (cursor == null) start = null
            }
            type == 1 && mask == LEFT_DOWN || type == 0 && mask == TOUCH_PAN_START -> {
                val at = if (type == 1) cursor else point(x.toLong(), y.toLong(), size)
                start = at
                cursor = at
                kind = type
                startedAt = now
            }
            type == 0 && mask == TOUCH_PAN_UPDATE && kind == type && start != null -> {
                val previous = cursor ?: return null
                cursor = point(previous.x.toLong() - x, previous.y.toLong() - y, size)
                if (cursor == null) start = null
            }
            kind == type && (type == 1 && mask == LEFT_UP || type == 0 && mask == TOUCH_PAN_END) -> {
                val from = start ?: return null
                start = null
                val to = cursor ?: return null
                queued = true
                queuedAt = now
                return Gesture(++generation, from, to)
            }
        }
        return null
    }

    @Synchronized
    fun dispatch(gesture: Gesture, block: (Gesture) -> Unit) {
        if (generation != gesture.generation || !queued) return
        queued = false
        if (SystemClock.uptimeMillis() - queuedAt > 1_000) return
        if (enabledId() != null) block(gesture)
    }

    private fun point(x: Long, y: Long, size: Pair<Int, Int>): Point? =
        if (x >= 0 && y >= 0 && x < size.first && y < size.second) Point(x.toInt(), y.toInt()) else null
}
