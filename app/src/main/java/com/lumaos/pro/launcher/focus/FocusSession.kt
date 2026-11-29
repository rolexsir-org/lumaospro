package com.lumaos.pro.launcher.focus

import com.lumaos.pro.launcher.context.ComponentKeySetCodec
import com.lumaos.pro.launcher.context.ContextProfile
import com.lumaos.pro.launcher.context.ProfileSchedule
import com.lumaos.pro.launcher.core.model.ComponentKey
import java.net.URLDecoder
import java.net.URLEncoder
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Focus Protection session model. Pure Kotlin (no Android imports), so every
 * rule here is unit tested on the JVM.
 *
 * What a Focus Protection session is, honestly:
 *
 *  - a timer owned by LumaOS Pro, persisted as wall-clock timestamps in the
 *    launcher's existing DataStore, so it survives process death and reboot
 *    without a running service;
 *  - a record in the on-device session history once it ends;
 *  - for Study, Work and Sleep, the matching launcher context (layout,
 *    visible apps, theme, optional DND, optional launch pause) for as long as
 *    the session runs.
 *
 * It is not system-wide app blocking. LumaOS Pro cannot observe which app is
 * in the foreground, and nothing in this package tries to.
 */
enum class FocusMode(val title: String, val profile: ContextProfile?) {
    STUDY("Study", ContextProfile.STUDY),
    WORK("Work", ContextProfile.WORK),
    SLEEP("Sleep", ContextProfile.SLEEP),

    /** User-defined modes. They never switch the launcher context. */
    CUSTOM("Custom", null);

    companion object {
        val BUILT_IN: List<FocusMode> = listOf(STUDY, WORK, SLEEP)

        fun parse(raw: String?): FocusMode? = entries.firstOrNull { it.name == raw }

        fun forProfile(profile: ContextProfile): FocusMode? = BUILT_IN.firstOrNull { it.profile == profile }
    }
}

/** How a session began: the user pressed Start, or a schedule window opened. */
enum class SessionOrigin {
    MANUAL, SCHEDULED;

    companion object {
        fun parse(raw: String?): SessionOrigin = entries.firstOrNull { it.name == raw } ?: MANUAL
    }
}

/**
 * Settings for a built-in mode.
 *
 * @property durationMinutes length of a session started by hand.
 * @property reminderEveryMinutes Study: break reminder; Work: check-in
 *   reminder. Counted in focused (unpaused) time. 0 = off. Unused by Sleep.
 * @property bedtimeReminderMinutes Sleep only: minutes before the Sleep
 *   schedule starts. 0 = off.
 * @property sessionOnSchedule when the mode's context schedule begins, start a
 *   tracked session that lasts until the schedule window ends.
 */
data class FocusModeConfig(
    val durationMinutes: Int,
    val reminderEveryMinutes: Int = 0,
    val bedtimeReminderMinutes: Int = 0,
    val sessionOnSchedule: Boolean = false
) {
    companion object {
        const val MIN_DURATION = 5
        const val MAX_DURATION = 16 * 60

        fun defaults(mode: FocusMode): FocusModeConfig = when (mode) {
            FocusMode.STUDY -> FocusModeConfig(durationMinutes = 50)
            FocusMode.WORK -> FocusModeConfig(durationMinutes = 90)
            FocusMode.SLEEP -> FocusModeConfig(durationMinutes = 8 * 60)
            FocusMode.CUSTOM -> FocusModeConfig(durationMinutes = 30)
        }

        fun encode(config: FocusModeConfig): String = listOf(
            config.durationMinutes,
            config.reminderEveryMinutes,
            config.bedtimeReminderMinutes,
            if (config.sessionOnSchedule) 1 else 0
        ).joinToString("|")

        /** Tolerant: anything unreadable falls back to the mode's defaults. */
        fun decode(raw: String?, mode: FocusMode): FocusModeConfig {
            val fallback = defaults(mode)
            if (raw.isNullOrBlank()) return fallback
            val parts = raw.split('|')
            if (parts.size != 4) return fallback
            val numbers = parts.map { it.toIntOrNull() ?: return fallback }
            return FocusModeConfig(
                durationMinutes = numbers[0].coerceIn(MIN_DURATION, MAX_DURATION),
                reminderEveryMinutes = numbers[1].coerceIn(0, 240),
                bedtimeReminderMinutes = numbers[2].coerceIn(0, 180),
                sessionOnSchedule = numbers[3] == 1
            )
        }
    }
}

/**
 * A user-defined focus mode: a name, a session length, an optional weekly
 * schedule, and the apps the user wants to plan around. The app list is for
 * personal planning and the optional usage summary only; it never controls,
 * pauses or monitors those apps.
 */
data class CustomFocusMode(
    val id: String,
    val name: String,
    val durationMinutes: Int = 30,
    val schedule: ProfileSchedule = DEFAULT_SCHEDULE,
    val apps: Set<ComponentKey> = emptySet(),
    val reminderEveryMinutes: Int = 0
) {
    companion object {
        const val MAX_MODES = 4
        const val MAX_NAME_LENGTH = 24

        /** Custom ids share the schedule-marker map with built-in mode names; the prefix keeps them apart. */
        const val ID_PREFIX = "c_"

        val DEFAULT_SCHEDULE = ProfileSchedule(
            enabled = false,
            start = LocalTime.of(18, 0),
            end = LocalTime.of(19, 0),
            days = DayOfWeek.entries.toSet()
        )

        /** Trims, collapses whitespace and bounds the length; blank becomes [fallback]. */
        fun cleanName(raw: String, fallback: String): String {
            val cleaned = raw.replace(Regex("\\s+"), " ").trim().take(MAX_NAME_LENGTH)
            return cleaned.ifBlank { fallback }
        }
    }
}

/**
 * The running session. Timing is derived from timestamps only, so a process
 * restart reconstructs exactly the same state: nothing ticks in memory.
 *
 * @property pausedAt non-null while paused (a break); paused time never
 *   counts as focused time.
 * @property remindersSent how many interval reminders have been delivered, so
 *   a delayed alarm can never repeat one.
 */
data class ActiveFocusSession(
    val mode: FocusMode,
    val customId: String?,
    val label: String,
    val origin: SessionOrigin,
    val startedAt: Long,
    val plannedMillis: Long,
    val pausedAt: Long? = null,
    val pausedTotalMillis: Long = 0L,
    val remindersSent: Int = 0
) {
    val isPaused: Boolean get() = pausedAt != null

    /**
     * Focused (unpaused) time at [now]. A wall clock moved backwards never
     * produces negative time, and focused time never exceeds the plan.
     */
    fun focusedMillis(now: Long): Long {
        val until = pausedAt ?: now
        return (until - startedAt - pausedTotalMillis).coerceIn(0L, plannedMillis)
    }

    fun remainingMillis(now: Long): Long = (plannedMillis - focusedMillis(now)).coerceAtLeast(0L)

    /** Within [COMPLETION_TOLERANCE_MILLIS] of the plan counts as complete. */
    fun isComplete(now: Long): Boolean = !isPaused && remainingMillis(now) <= COMPLETION_TOLERANCE_MILLIS

    fun progress(now: Long): Float =
        if (plannedMillis <= 0L) 1f else (focusedMillis(now).toFloat() / plannedMillis).coerceIn(0f, 1f)

    /** Wall-clock moment the plan is reached if nothing pauses it; null while paused. */
    fun plannedEndAt(now: Long): Long? = if (isPaused) null else now + remainingMillis(now)

    fun pause(now: Long): ActiveFocusSession = if (isPaused) this else copy(pausedAt = now.coerceAtLeast(startedAt))

    fun resume(now: Long): ActiveFocusSession {
        val since = pausedAt ?: return this
        return copy(pausedAt = null, pausedTotalMillis = pausedTotalMillis + (now - since).coerceAtLeast(0L))
    }

    companion object {
        /** Absorbs alarm/receiver jitter at the planned end (and at a schedule boundary). */
        const val COMPLETION_TOLERANCE_MILLIS = 60_000L
    }
}

/** One finished session in the on-device history. */
data class FocusSessionRecord(
    val mode: FocusMode,
    val label: String,
    val origin: SessionOrigin,
    val startedAt: Long,
    val endedAt: Long,
    val plannedMillis: Long,
    val focusedMillis: Long,
    val completed: Boolean
)

/** Session lifecycle rules. */
object FocusSessions {

    const val HISTORY_LIMIT = 60

    fun start(
        mode: FocusMode,
        label: String,
        origin: SessionOrigin,
        now: Long,
        plannedMillis: Long,
        customId: String? = null
    ): ActiveFocusSession = ActiveFocusSession(
        mode = mode,
        customId = customId.takeIf { mode == FocusMode.CUSTOM },
        label = label,
        origin = origin,
        startedAt = now,
        plannedMillis = plannedMillis.coerceAtLeast(60_000L)
    )

    /**
     * Ends [session] at [now]. A session that reached its plan is recorded as
     * completed and ends at the moment the plan was reached, not when a
     * delayed alarm happened to run; anything else is recorded as ended early.
     */
    fun finish(session: ActiveFocusSession, now: Long): FocusSessionRecord {
        val completed = session.isComplete(now)
        val focused = if (completed) session.plannedMillis else session.focusedMillis(now)
        val endedAt = when {
            completed -> minOf(now, session.startedAt + session.pausedTotalMillis + session.plannedMillis)
            else -> session.pausedAt ?: now
        }.coerceAtLeast(session.startedAt)
        return FocusSessionRecord(
            mode = session.mode,
            label = session.label,
            origin = session.origin,
            startedAt = session.startedAt,
            endedAt = endedAt,
            plannedMillis = session.plannedMillis,
            focusedMillis = focused,
            completed = completed
        )
    }

    /** Newest first, bounded so the preferences file stays small. */
    fun appendHistory(history: List<FocusSessionRecord>, record: FocusSessionRecord): List<FocusSessionRecord> =
        (listOf(record) + history).take(HISTORY_LIMIT)
}

/** Progress figures shown in Settings, computed in the device's local time zone. */
data class FocusProgress(
    val todayFocusedMillis: Long,
    val completedLast7Days: Int,
    val streakDays: Int,
    val totalCompleted: Int
) {
    companion object {
        /**
         * @param active the running session, whose focused time so far counts
         *   toward today.
         */
        fun compute(
            history: List<FocusSessionRecord>,
            active: ActiveFocusSession?,
            now: Long,
            zone: ZoneId
        ): FocusProgress {
            fun day(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
            val today = day(now)
            val todayFocused = history.filter { day(it.startedAt) == today }.sumOf { it.focusedMillis } +
                (active?.takeIf { day(it.startedAt) == today }?.focusedMillis(now) ?: 0L)
            val completed = history.filter { it.completed }
            val weekStart = today.minusDays(6)
            val last7 = completed.count { val d = day(it.endedAt); !d.isBefore(weekStart) && !d.isAfter(today) }
            val completedDays = completed.mapTo(HashSet()) { day(it.endedAt) }
            // A streak is still alive if today has no completed session yet but
            // yesterday did; it is broken only by a whole missed day.
            var cursor = if (today in completedDays) today else today.minusDays(1)
            var streak = 0
            while (cursor in completedDays) {
                streak++
                cursor = cursor.minusDays(1)
            }
            return FocusProgress(todayFocused, last7, streak, completed.size)
        }
    }
}

/**
 * Text codecs for the DataStore values. Fields are URL-encoded so names and
 * component keys containing separators round-trip safely; a corrupt entry is
 * skipped rather than discarding the whole list.
 */
object FocusCodec {
    private const val FIELD = ";"
    private const val ENTRY = "\n"

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
    private fun dec(value: String): String = URLDecoder.decode(value, "UTF-8")

    fun encodeSession(session: ActiveFocusSession?): String? = session?.let {
        listOf(
            it.mode.name, enc(it.customId.orEmpty()), enc(it.label), it.origin.name,
            it.startedAt.toString(), it.plannedMillis.toString(), (it.pausedAt ?: -1L).toString(),
            it.pausedTotalMillis.toString(), it.remindersSent.toString()
        ).joinToString(FIELD)
    }

    fun decodeSession(raw: String?): ActiveFocusSession? = runCatching {
        if (raw.isNullOrBlank()) return null
        val p = raw.split(FIELD)
        if (p.size != 9) return null
        val mode = FocusMode.parse(p[0]) ?: return null
        val started = p[4].toLong()
        val planned = p[5].toLong()
        if (started <= 0L || planned <= 0L) return null
        ActiveFocusSession(
            mode = mode,
            customId = dec(p[1]).ifBlank { null },
            label = dec(p[2]).ifBlank { mode.title },
            origin = SessionOrigin.parse(p[3]),
            startedAt = started,
            plannedMillis = planned,
            pausedAt = p[6].toLong().takeIf { it > 0L },
            pausedTotalMillis = p[7].toLong().coerceAtLeast(0L),
            remindersSent = p[8].toInt().coerceAtLeast(0)
        )
    }.getOrNull()

    fun encodeHistory(history: List<FocusSessionRecord>): String = history.joinToString(ENTRY) {
        listOf(
            it.mode.name, enc(it.label), it.origin.name, it.startedAt.toString(), it.endedAt.toString(),
            it.plannedMillis.toString(), it.focusedMillis.toString(), if (it.completed) "1" else "0"
        ).joinToString(FIELD)
    }

    fun decodeHistory(raw: String?): List<FocusSessionRecord> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(ENTRY).mapNotNull { line ->
            runCatching {
                val p = line.split(FIELD)
                if (p.size != 8) return@runCatching null
                val mode = FocusMode.parse(p[0]) ?: return@runCatching null
                FocusSessionRecord(
                    mode = mode,
                    label = dec(p[1]).ifBlank { mode.title },
                    origin = SessionOrigin.parse(p[2]),
                    startedAt = p[3].toLong(),
                    endedAt = p[4].toLong(),
                    plannedMillis = p[5].toLong(),
                    focusedMillis = p[6].toLong().coerceAtLeast(0L),
                    completed = p[7] == "1"
                )
            }.getOrNull()
        }.take(FocusSessions.HISTORY_LIMIT)
    }

    fun encodeCustomModes(modes: List<CustomFocusMode>): String = modes.joinToString(ENTRY) {
        listOf(
            enc(it.id), enc(it.name), it.durationMinutes.toString(), enc(ProfileSchedule.encode(it.schedule)),
            enc(ComponentKeySetCodec.encode(it.apps)), it.reminderEveryMinutes.toString()
        ).joinToString(FIELD)
    }

    fun decodeCustomModes(raw: String?): List<CustomFocusMode> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(ENTRY).mapNotNull { line ->
            runCatching {
                val p = line.split(FIELD)
                if (p.size != 6) return@runCatching null
                val id = dec(p[0]).takeIf { it.startsWith(CustomFocusMode.ID_PREFIX) } ?: return@runCatching null
                CustomFocusMode(
                    id = id,
                    name = CustomFocusMode.cleanName(dec(p[1]), FocusMode.CUSTOM.title),
                    durationMinutes = p[2].toInt().coerceIn(FocusModeConfig.MIN_DURATION, FocusModeConfig.MAX_DURATION),
                    schedule = ProfileSchedule.decode(dec(p[3]), CustomFocusMode.DEFAULT_SCHEDULE),
                    apps = ComponentKeySetCodec.decode(dec(p[4])),
                    reminderEveryMinutes = p[5].toInt().coerceIn(0, 240)
                )
            }.getOrNull()
        }.distinctBy { it.id }.take(CustomFocusMode.MAX_MODES)
    }

    fun encodeLongMap(map: Map<String, Long>): String =
        map.entries.joinToString(",") { "${enc(it.key)}=${it.value}" }

    fun decodeLongMap(raw: String?): Map<String, Long> {
        if (raw.isNullOrBlank()) return emptyMap()
        return raw.split(',').mapNotNull { entry ->
            val i = entry.lastIndexOf('=')
            if (i <= 0) return@mapNotNull null
            val value = entry.substring(i + 1).toLongOrNull() ?: return@mapNotNull null
            runCatching { dec(entry.substring(0, i)) }.getOrNull()?.let { it to value }
        }.toMap()
    }
}

/** Compact, locale-neutral duration text ("1 h 25 min", "40 min"). */
object FocusFormat {
    fun duration(millis: Long): String {
        val minutes = ((millis + 30_000L) / 60_000L).coerceAtLeast(0L)
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0L -> "$m min"
            m == 0L -> "$h h"
            else -> "$h h $m min"
        }
    }

    /** "mm:ss" or "h:mm:ss" countdown text. */
    fun clock(millis: Long): String {
        val total = (millis.coerceAtLeast(0L) + 999L) / 1000L
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    }
}
