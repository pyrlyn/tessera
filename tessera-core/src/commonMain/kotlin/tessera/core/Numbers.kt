package tessera.core

import kotlin.math.abs
import kotlin.math.round

/** Formats with exactly [decimals] digits after the point (no locale, no scientific notation). */
public fun Double.toFixed(decimals: Int): String {
    require(decimals in 0..9) { "decimals must be in 0..9" }
    if (isNaN()) return "NaN"
    if (isInfinite()) return if (this > 0) "∞" else "-∞"
    var factor = 1L
    repeat(decimals) { factor *= 10 }
    val scaled = round(abs(this) * factor).toLong()
    val whole = scaled / factor
    val frac = scaled % factor
    val body = if (decimals == 0) whole.toString() else "$whole." + frac.toString().padStart(decimals, '0')
    return if (this < 0 && scaled != 0L) "-$body" else body
}

public fun Float.toFixed(decimals: Int): String = toDouble().toFixed(decimals)
