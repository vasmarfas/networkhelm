package com.vasmarfas.networkhelm.nettools

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PasswordsTest {

    private val sets = listOf(PASSWORD_LOWER, PASSWORD_UPPER, PASSWORD_DIGITS, PASSWORD_SYMBOLS)

    @Test
    fun aPasswordHasItsLengthASignOfEachSetAndNothingElse() = runTest {
        repeat(200) {
            val made = password(8, sets)
            assertEquals(8, made.length)
            assertTrue(sets.all { set -> made.any { it in set } }, made)
            assertTrue(made.all { sign -> sets.any { sign in it } }, made)
        }
        assertEquals(setOf('7'), password(12, listOf("7")).toSet())
        assertFailsWith<IllegalArgumentException> { password(3, sets) }
        assertEquals(99, passwordBits(16, sets))
        assertTrue(PASSWORD_SYMBOLS.none { it in PASSWORD_LEFT_OUT })
    }

    @Test
    fun everySignComesAboutAsOftenAsAnother() = runTest {
        val counts = password(5_000, listOf(PASSWORD_DIGITS)).groupingBy { it }.eachCount()
        assertEquals(10, counts.size)
        assertTrue(counts.values.all { it in 400..600 }, counts.toString())
    }
}
