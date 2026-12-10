package app.ownapps.models

import android.app.ActivityManager
import android.content.Context

/** "Will it run on your phone": yes / slowly / no. */
enum class Fit { GOOD, SLOW, NO }

object DeviceFit {
    /** Physical RAM as Android reports it (a bit below the number on the box). */
    fun totalRamMb(context: Context): Int {
        val am = context.getSystemService(ActivityManager::class.java) ?: return 0
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        return (mi.totalMem / 1_048_576).toInt()
    }

    /**
     * RAM limits in the catalog are for the box number ("8 GB phone"); Android shows less
     * (kernel and firmware reserve), so allow 10 % below the limit.
     */
    fun of(entry: ModelEntry, totalRamMb: Int): Fit {
        if (totalRamMb <= 0) return Fit.GOOD // unknown: do not scare people off
        val min = entry.minRamMb * 0.9
        val rec = (if (entry.recRamMb > 0) entry.recRamMb else entry.minRamMb) * 0.9
        return when {
            totalRamMb < min -> Fit.NO
            totalRamMb < rec -> Fit.SLOW
            else -> Fit.GOOD
        }
    }
}
