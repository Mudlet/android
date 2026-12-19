package org.mudlet.android.engine

import android.app.ActivityManager
import android.content.Context
import org.mudlet.android.protocol.ScrollbackBudget

object EngineScrollback {
    /** The most lines a game's console keeps on this device, which the engine and the settings screen both take. */
    fun maxLines(context: Context): Int {
        val manager = context.getSystemService(ActivityManager::class.java)
        val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        return ScrollbackBudget.maxLines(memory.totalMem, manager.isLowRamDevice)
    }

    /**
     * The most of them the screen keeps for each game on this device, and the engine for a UI that attaches: the UI
     * process's heap is the app's, so the engine's process reads the same.
     */
    fun screenLines(context: Context): Int {
        val manager = context.getSystemService(ActivityManager::class.java)
        return minOf(ScrollbackBudget.screenLines(manager.memoryClass, manager.isLowRamDevice), maxLines(context))
    }
}
