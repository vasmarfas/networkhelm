package com.vasmarfas.networkhelm.nettools

import com.vasmarfas.networkhelm.book.randomBytes
import kotlin.math.log2

const val PASSWORD_LOWER = "abcdefghijklmnopqrstuvwxyz"
const val PASSWORD_UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
const val PASSWORD_DIGITS = "0123456789"

// what the console of RouterOS and its scripts read in their own way stays out: the dollar, the question mark, quotes, the backslash,
// the semicolon, brackets, braces and the space
const val PASSWORD_SYMBOLS = "!#%&*+-.:=@^_~"
const val PASSWORD_LEFT_OUT = "$ ? \" ' ` \\ ; [ ] { }"

// a sign of each set and the rest from all of them, in an order drawn as well, every sign from the random source of the system
suspend fun password(length: Int, sets: List<String>): String {
    require(sets.isNotEmpty() && sets.none { it.isEmpty() } && length >= sets.size) { "$length signs from ${sets.size} sets" }
    val all = sets.joinToString("")
    val signs = (sets.map { it[below(it.length)] } + List(length - sets.size) { all[below(all.length)] }).toMutableList()
    for (i in signs.lastIndex downTo 1) {
        val j = below(i + 1)
        signs[i] = signs[j].also { signs[j] = signs[i] }
    }
    return signs.joinToString("")
}

fun passwordBits(length: Int, sets: List<String>): Int = (length * log2(sets.sumOf { it.length }.toDouble())).toInt()

// a number past the last whole run of the bound is drawn again, so that no sign comes more often than another
private suspend fun below(bound: Int): Int {
    val limit = (1L shl 32) / bound * bound
    while (true) {
        val value = randomBytes(4).fold(0L) { number, byte -> (number shl 8) or (byte.toLong() and 0xFF) }
        if (value < limit) return (value % bound).toInt()
    }
}
