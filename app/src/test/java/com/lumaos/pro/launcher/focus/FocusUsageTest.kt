package com.lumaos.pro.launcher.focus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The optional usage summary's arithmetic over Android usage events. */
class FocusUsageTest {

    private val start = 1_000_000L
    private val end = 2_000_000L
    private val books = "com.example.books"
    private val game = "com.example.game"

    private fun fg(pkg: String, t: Long) = FocusUsage.Event(pkg, t, true)
    private fun bg(pkg: String, t: Long) = FocusUsage.Event(pkg, t, false)

    @Test fun `sums foreground intervals per planned package`() {
        val events = listOf(fg(books, 1_100_000), bg(books, 1_200_000), fg(books, 1_500_000), bg(books, 1_550_000))
        assertEquals(mapOf(books to 150_000L), FocusUsage.foregroundMillis(events, setOf(books), start, end))
    }

    @Test fun `ignores apps that are not planned`() {
        val events = listOf(fg(game, 1_100_000), bg(game, 1_900_000))
        assertTrue(FocusUsage.foregroundMillis(events, setOf(books), start, end).isEmpty())
    }

    @Test fun `an app open at the start counts from the start, one still open counts to the end`() {
        val events = listOf(bg(books, 1_050_000), fg(game, 1_900_000))
        assertEquals(
            mapOf(books to 50_000L, game to 100_000L),
            FocusUsage.foregroundMillis(events, setOf(books, game), start, end)
        )
    }

    @Test fun `duplicate foreground events do not double count`() {
        val events = listOf(fg(books, 1_100_000), fg(books, 1_150_000), bg(books, 1_200_000))
        assertEquals(mapOf(books to 100_000L), FocusUsage.foregroundMillis(events, setOf(books), start, end))
    }

    @Test fun `empty input, empty plan or an empty range give nothing`() {
        assertTrue(FocusUsage.foregroundMillis(emptyList(), setOf(books), start, end).isEmpty())
        assertTrue(FocusUsage.foregroundMillis(listOf(fg(books, 1_100_000)), emptySet(), start, end).isEmpty())
        assertTrue(FocusUsage.foregroundMillis(listOf(fg(books, 1_100_000)), setOf(books), end, start).isEmpty())
    }
}
