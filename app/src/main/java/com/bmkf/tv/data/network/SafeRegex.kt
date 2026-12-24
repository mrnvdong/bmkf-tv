package com.bmkf.tv.data.network

import java.util.regex.Matcher

/**
 * Android 9 (API 28) Native-Heap-safe regex & HTML scanning utilities.
 *
 * Kotlin's `Regex.findAll(input)` creates a brand-new `java.util.regex.Matcher` for EVERY match
 * (`MatcherMatchResult.next()`). On Android 9 (ICU `RegexMatcher`), each `Matcher` copies the
 * entire `input` into a native C++ UTF-16 `UChar[]` buffer (`2 * input.length` bytes) tracked only
 * via `NativeAllocationRegistry`. On a 1.8 MB HTML page with 127 matches, `findAll().toList()`
 * allocates ~461 MB of Native Heap invisible to ART GC until `lowmemorykiller` kills the app.
 *
 * Every helper here reuses a SINGLE `Matcher` (cutting peak ICU native UTF-16 copies from
 * `O(matches)` down to 1) and invokes `matcher.reset("")` in `finally` to detach the large input
 * buffer immediately before returning.
 */
object SafeRegex {

    inline fun forEachMatch(
        regex: Regex,
        input: CharSequence,
        action: (Matcher) -> Unit
    ) {
        if (input.isEmpty()) return
        val matcher = regex.toPattern().matcher(input)
        try {
            while (matcher.find()) {
                action(matcher)
            }
        } finally {
            matcher.reset("")
        }
    }

    inline fun forEachMatchIndexed(
        regex: Regex,
        input: CharSequence,
        action: (index: Int, matcher: Matcher) -> Unit
    ) {
        if (input.isEmpty()) return
        val matcher = regex.toPattern().matcher(input)
        var index = 0
        try {
            while (matcher.find()) {
                action(index++, matcher)
            }
        } finally {
            matcher.reset("")
        }
    }

    fun countMatches(regex: Regex, input: CharSequence): Int {
        if (input.isEmpty()) return 0
        val matcher = regex.toPattern().matcher(input)
        var count = 0
        try {
            while (matcher.find()) {
                count++
            }
        } finally {
            matcher.reset("")
        }
        return count
    }

    fun findFirstGroup(regex: Regex, input: CharSequence, group: Int = 1): String? {
        if (input.isEmpty()) return null
        val matcher = regex.toPattern().matcher(input)
        return try {
            if (matcher.find() && group in 0..matcher.groupCount()) matcher.group(group) else null
        } finally {
            matcher.reset("")
        }
    }

    fun findFirstGroups(regex: Regex, input: CharSequence, vararg groups: Int): List<String>? {
        if (input.isEmpty()) return null
        val matcher = regex.toPattern().matcher(input)
        return try {
            if (!matcher.find()) {
                null
            } else {
                groups.map { g -> if (g in 0..matcher.groupCount()) matcher.group(g).orEmpty() else "" }
            }
        } finally {
            matcher.reset("")
        }
    }

    fun containsMatch(regex: Regex, input: CharSequence): Boolean {
        if (input.isEmpty()) return false
        val matcher = regex.toPattern().matcher(input)
        return try {
            matcher.find()
        } finally {
            matcher.reset("")
        }
    }

    fun group(matcher: Matcher, index: Int): String {
        return if (index in 0..matcher.groupCount()) matcher.group(index).orEmpty() else ""
    }

    /**
     * Zero-native-heap HTML `<div ... class="...<classToken>...">` opening-tag offset scanner.
     * Uses pure `String.indexOf` + bounded backward scan (max 512 chars) so scanning 1-2 MB SSR
     * pages is strictly linear `O(N)` and allocates 0 bytes of ICU Native Heap.
     */
    fun findDivStartIndicesByClassToken(
        html: String,
        classToken: String,
        requireWordBoundary: Boolean = true
    ): IntArray {
        if (html.isEmpty() || classToken.isEmpty()) return IntArray(0)
        val starts = IntArrayList(128)
        var searchFrom = 0
        val len = html.length
        val tokenLen = classToken.length

        while (searchFrom < len) {
            val tokenIdx = html.indexOf(classToken, searchFrom)
            if (tokenIdx < 0) break
            searchFrom = tokenIdx + tokenLen

            if (requireWordBoundary) {
                val beforeOk = tokenIdx == 0 || !isCssClassChar(html[tokenIdx - 1])
                val afterIdx = tokenIdx + tokenLen
                val afterOk = afterIdx >= len || !isCssClassChar(html[afterIdx])
                if (!beforeOk || !afterOk) continue
            }

            if (tokenIdx <= 0) continue

            // Bounded backward scan (<= 512 chars) to locate enclosing `<div ...` without crossing `>` or another `<`
            val floor = (tokenIdx - MAX_OPEN_TAG_LOOKBACK).coerceAtLeast(0)
            var divIdx = -1
            var i = tokenIdx - 1
            while (i >= floor) {
                val ch = html[i]
                if (ch == '>') break
                if (ch == '<') {
                    if (i + 4 < len &&
                        html[i + 1] == 'd' &&
                        html[i + 2] == 'i' &&
                        html[i + 3] == 'v' &&
                        html[i + 4].isWhitespace()
                    ) {
                        divIdx = i
                    }
                    break
                }
                i--
            }
            if (divIdx < 0) continue

            // Locate `class="` strictly inside [divIdx + 5 .. tokenIdx)
            val classAttrIdx = findClassAttrBackward(html, divIdx + 5, tokenIdx)
            if (classAttrIdx < 0) continue
            val classEndQuote = html.indexOf('"', classAttrIdx + 7)
            if (classEndQuote < tokenIdx + tokenLen) continue

            if (starts.isEmpty() || starts.last() != divIdx) {
                starts.add(divIdx)
            }
        }
        return starts.toIntArray()
    }

    private fun findClassAttrBackward(html: String, minStart: Int, exclusiveEnd: Int): Int {
        var idx = exclusiveEnd - 7
        while (idx >= minStart) {
            if (html[idx] == 'c' &&
                html.regionMatches(idx, "class=\"", 0, 7, ignoreCase = false) &&
                html[idx - 1].isWhitespace()
            ) {
                return idx
            }
            idx--
        }
        return -1
    }

    private const val MAX_OPEN_TAG_LOOKBACK = 512

    private fun isCssClassChar(c: Char): Boolean {
        return c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_' || c == '-'
    }

    private class IntArrayList(initialCapacity: Int) {
        private var data = IntArray(initialCapacity.coerceAtLeast(8))
        var size = 0
            private set

        fun isEmpty(): Boolean = size == 0
        fun last(): Int = data[size - 1]

        fun add(value: Int) {
            if (size == data.size) {
                data = data.copyOf(data.size * 2)
            }
            data[size++] = value
        }

        fun toIntArray(): IntArray = data.copyOf(size)
    }
}
