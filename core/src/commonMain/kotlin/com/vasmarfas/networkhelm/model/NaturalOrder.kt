package com.vasmarfas.networkhelm.model

val naturalOrder: Comparator<String> = Comparator { a, b ->
    when {
        a.isEmpty() && b.isEmpty() -> 0
        a.isEmpty() -> 1
        b.isEmpty() -> -1
        else -> compareRuns(a, b)
    }
}

private fun compareRuns(a: String, b: String): Int {
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        if (a[i].isDigit() && b[j].isDigit()) {
            val endA = digitsEnd(a, i)
            val endB = digitsEnd(b, j)
            val result = compareNumbers(a, i, endA, b, j, endB)
            if (result != 0) return result
            i = endA
            j = endB
        } else {
            val result = a[i].lowercaseChar().compareTo(b[j].lowercaseChar())
            if (result != 0) return result
            i++
            j++
        }
    }
    return (a.length - i) - (b.length - j)
}

private fun digitsEnd(text: String, from: Int): Int {
    var at = from
    while (at < text.length && text[at].isDigit()) at++
    return at
}

// the runs are compared where they stand: leading zeros skipped, the longer number the greater, then digit by digit
private fun compareNumbers(a: String, fromA: Int, endA: Int, b: String, fromB: Int, endB: Int): Int {
    var i = fromA
    var j = fromB
    while (i < endA && a[i] == '0') i++
    while (j < endB && b[j] == '0') j++
    if (endA - i != endB - j) return (endA - i) - (endB - j)
    while (i < endA) {
        if (a[i] != b[j]) return a[i].compareTo(b[j])
        i++
        j++
    }
    return 0
}
