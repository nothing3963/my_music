package com.github.nothing3963.music.network

import kotlin.random.Random

/**
 * Port of the Kuwo web "Secret" header algorithm (as used by public Kuwo API
 * clients): derive a hex secret from the Hm_Iuvt analytics cookie value and
 * cookie name. Reproduces the JavaScript number semantics
 * (parseInt / double arithmetic) required by the server side.
 */
object KuwoSecret {
    fun compute(value: String, cookieName: String): String? {
        val d = (Random.nextDouble() * 1e9).toLong() % 100000000L
        return computeWithSeed(value, cookieName, d)
    }

    internal fun computeWithSeed(value: String, cookieName: String, seed: Long): String? {
        if (cookieName.isEmpty()) return null
        var n = StringBuilder()
        for (ch in cookieName) n.append(ch.code.toString())
        var numStr = n.toString()
        val r = numStr.length / 5
        fun charAt(s: String, idx: Int): String = if (idx in s.indices) s[idx].toString() else ""
        val oStr = charAt(numStr, r) + charAt(numStr, 2 * r) + charAt(numStr, 3 * r) +
            charAt(numStr, 4 * r) + charAt(numStr, 5 * r)
        val o = jsParseInt(oStr)
        if (o.isNaN() || o < 2) return null
        val l = (cookieName.length + 1) / 2
        val c = 2147483647.0
        var d = seed
        numStr += d.toString()
        while (numStr.length > 10) {
            val a = jsParseInt(numStr.substring(0, 10))
            val b = jsParseInt(numStr.substring(10))
            numStr = jsNumToString(a + b)
        }
        var nVal = numStr.toDoubleOrNull() ?: return null
        nVal = (o * nVal + l) % c
        val f = StringBuilder()
        for (ch in value) {
            val hv = ch.code xor Math.floor(nVal / c * 255).toInt()
            if (hv < 16) f.append('0')
            f.append(hv.toString(16))
            nVal = (o * nVal + l) % c
        }
        var ds = d.toString(16)
        while (ds.length < 8) ds = "0" + ds
        return f.toString() + ds
    }

    /** JS parseInt: skip spaces, optional sign, then digits until first non-digit. */
    private fun jsParseInt(s: String): Double {
        var i = 0
        while (i < s.length && s[i] == ' ') i++
        var sign = 1.0
        if (i < s.length && (s[i] == '-' || s[i] == '+')) {
            if (s[i] == '-') sign = -1.0
            i++
        }
        val start = i
        while (i < s.length && s[i].isDigit()) i++
        if (i == start) return Double.NaN
        val digits = s.substring(start, i)
        return sign * digits.toDouble()
    }

    /** JS Number.prototype.toString (shortest round-trip; plain integer below 1e21). */
    private fun jsNumToString(x: Double): String {
        if (x.isNaN()) return "NaN"
        if (x.isInfinite()) return if (x > 0) "Infinity" else "-Infinity"
        if (x == Math.floor(x) && Math.abs(x) < 1e21) {
            // integral value within safe decimal range: print as integer
            return x.toBigDecimal().toPlainString().substringBefore('.')
        }
        return x.toString()
    }
}
