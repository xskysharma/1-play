package com.streamtube.app.util

import android.app.ActivityManager
import android.content.Context
import com.streamtube.app.ui.isTelevision

/**
 * Whether this device needs the light version of things: fewer pictures in memory, smaller buffers and no effects that
 * redraw the screen for nothing. Few televisions say of themselves that they have little memory, and a 2 GB one gives
 * an app the same heap as a phone with 8 GB, so what counts is what is really built in.
 */
object DeviceMemory {
    @Volatile private var known: Boolean? = null

    fun isSmall(context: Context): Boolean = known ?: run {
        val manager = context.getSystemService(ActivityManager::class.java)
        val total = ActivityManager.MemoryInfo().also { runCatching { manager?.getMemoryInfo(it) } }.totalMem
        small(manager?.isLowRamDevice == true, manager?.memoryClass ?: 0, total, context.isTelevision()).also { known = it }
    }

    /** Built-in memory is told without what the system keeps for itself: "3 GB" is some 2.8. Zero is unknown. */
    internal fun small(flagged: Boolean, memoryClass: Int, totalBytes: Long, television: Boolean): Boolean =
        flagged || memoryClass in 1..128 || totalBytes in 1..(if (television) 3_300L else 2_300L) * 1_048_576

    /** How much of the player's heap may hold video that was read ahead. */
    internal fun videoBytes(maxHeap: Long, small: Boolean): Int =
        (if (small) (maxHeap / 5).coerceIn(16L shl 20, 48L shl 20) else (maxHeap / 4).coerceIn(24L shl 20, 112L shl 20)).toInt()
}
