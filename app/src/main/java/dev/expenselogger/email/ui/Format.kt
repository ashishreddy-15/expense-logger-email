package dev.expenselogger.email.ui

import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

private val inr: NumberFormat = NumberFormat.getCurrencyInstance(Locale.Builder().setLanguage("en").setRegion("IN").build())
    .apply { maximumFractionDigits = 0 }

/** ₹1,23,456 (Indian grouping, no paise). */
fun money(v: Double): String = inr.format(v.roundToLong())

/** Compact for chart axes: ₹950, ₹12K, ₹1.2L. */
fun moneyShort(v: Double): String {
    val a = abs(v)
    val sign = if (v < 0) "-" else ""
    return sign + when {
        a >= 1_00_000 -> "₹" + trim(a / 1_00_000) + "L"
        a >= 1_000 -> "₹" + trim(a / 1_000) + "K"
        else -> "₹" + a.roundToLong()
    }
}

private fun trim(x: Double): String =
    if (x >= 10 || x == Math.floor(x)) x.roundToLong().toString() else String.format(Locale.US, "%.1f", x)

fun hours(h: Double): String = if (h < 10) String.format(Locale.US, "%.1f h", h) else "${h.roundToLong()} h"
