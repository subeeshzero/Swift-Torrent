package com.swifttorrent.app.engine

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToLong

/**
 * Exponential Moving Average (EMA) speed smoother so ETA never jumps erratically
 * when individual peer speeds fluctuate.
 */
class EtaCalculator(private val alpha: Double = 0.25) {

    private val emaSpeedMap = ConcurrentHashMap<String, Double>()

    fun computeEtaSeconds(
        infoHash: String,
        remainingBytes: Long,
        currentDownloadBps: Long,
        isPaused: Boolean
    ): Long {
        if (remainingBytes <= 0L) return 0L
        if (isPaused) {
            emaSpeedMap.remove(infoHash)
            return -1L
        }
        val prev = emaSpeedMap[infoHash]
        val smoothed = if (prev == null || prev <= 0.0) {
            currentDownloadBps.toDouble()
        } else {
            alpha * currentDownloadBps.toDouble() + (1.0 - alpha) * prev
        }
        emaSpeedMap[infoHash] = smoothed
        if (smoothed < 100.0) return -1L
        return (remainingBytes.toDouble() / smoothed).roundToLong().coerceAtLeast(1L)
    }

    fun reset(infoHash: String) {
        emaSpeedMap.remove(infoHash)
    }

    fun clearAll() {
        emaSpeedMap.clear()
    }
}
