package com.lumaos.pro.launcher.focus

/**
 * Optional, after-the-fact usage summary for the apps a mode plans around.
 *
 * Pure arithmetic over Android's own usage-event history (read through
 * [android.app.usage.UsageStatsManager] only when the user has granted Usage
 * Access *and* turned the summary on). It answers "how long were these apps
 * in the foreground between two times", for display on this device only. It
 * is never used to detect, react to or block anything in real time, and the
 * result is never stored or sent anywhere.
 */
object FocusUsage {

    /** A foreground (true) or background (false) transition reported by Android. */
    data class Event(val packageName: String, val timeMillis: Long, val foreground: Boolean)

    /**
     * Foreground time per package in [packages] within [[start], [end]).
     *
     * Events must be in time order (Android delivers them that way). A
     * package already in the foreground at [start] is detected from its first
     * event being a background transition; one still in the foreground at
     * [end] is counted until [end]. Duplicate foreground events (two
     * activities of one app) do not double-count.
     */
    fun foregroundMillis(events: List<Event>, packages: Set<String>, start: Long, end: Long): Map<String, Long> {
        if (end <= start || packages.isEmpty()) return emptyMap()
        val openSince = HashMap<String, Long>()
        val seen = HashSet<String>()
        val totals = HashMap<String, Long>()
        for (event in events) {
            val pkg = event.packageName
            if (pkg !in packages) continue
            val t = event.timeMillis.coerceIn(start, end)
            if (event.foreground) {
                openSince.putIfAbsent(pkg, t)
            } else {
                val since = openSince.remove(pkg) ?: if (pkg !in seen) start else null
                if (since != null) totals[pkg] = (totals[pkg] ?: 0L) + (t - since).coerceAtLeast(0L)
            }
            seen += pkg
        }
        openSince.forEach { (pkg, since) -> totals[pkg] = (totals[pkg] ?: 0L) + (end - since).coerceAtLeast(0L) }
        return totals.filterValues { it > 0L }
    }
}
