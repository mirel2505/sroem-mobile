package com.opensro.mobile.ui

import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode

object Format {
    private val THOUSAND = BigInteger.valueOf(1_000)

    /** 1234 -> "1.2K", 15_300_000 -> "15.3M", 2_000_000_000 -> "2B". */
    fun compact(value: BigInteger): String {
        val negative = value.signum() < 0
        val abs = value.abs()
        if (abs < THOUSAND) return (if (negative) "-" else "") + abs.toString()
        val units = listOf("K", "M", "B", "T")
        var scaled = BigDecimal(abs)
        var unit = ""
        for (u in units) {
            if (scaled < BigDecimal(THOUSAND)) break
            scaled = scaled.divide(BigDecimal(THOUSAND))
            unit = u
        }
        val digits = if (scaled >= BigDecimal.TEN.pow(2)) 0 else 1
        val text = scaled.setScale(digits, RoundingMode.DOWN).stripTrailingZeros().toPlainString()
        return (if (negative) "-" else "") + text + unit
    }

    fun compact(value: Long): String = compact(BigInteger.valueOf(value))

    /** 3_725_000 ms -> "1h 2m". */
    fun duration(ms: Long): String {
        val totalMinutes = (ms / 60_000).coerceAtLeast(0)
        val h = totalMinutes / 60
        val m = totalMinutes % 60
        return when {
            h > 0 -> "${h}h ${m}m"
            else -> "${m}m"
        }
    }
}
