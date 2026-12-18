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
    val rounded = round(abs(this) * factor)
    // toLong() saturates at Long.MAX_VALUE, so large magnitudes are computed exactly from the bits.
    if (rounded >= TWO_POW_63) return exactFixed(this, decimals)
    val scaled = rounded.toLong()
    val whole = scaled / factor
    val frac = scaled % factor
    val body = if (decimals == 0) whole.toString() else "$whole." + frac.toString().padStart(decimals, '0')
    return if (this < 0 && scaled != 0L) "-$body" else body
}

public fun Float.toFixed(decimals: Int): String = toDouble().toFixed(decimals)

private const val TWO_POW_63: Double = 9223372036854775808.0

/**
 * [Double.toFixed] for magnitudes whose scaled value does not fit in a Long: computes
 * round(|value| * 10^decimals) exactly from the IEEE-754 bits (ties to even, like
 * [round]) with decimal big-integer arithmetic.
 */
private fun exactFixed(value: Double, decimals: Int): String {
    val bits = abs(value).toRawBits()
    val biased = ((bits ushr 52) and 0x7FF).toInt()
    var mantissa = bits and ((1L shl 52) - 1)
    val exponent: Int
    if (biased == 0) {
        exponent = 1 - 1023 - 52
    } else {
        mantissa = mantissa or (1L shl 52)
        exponent = biased - 1023 - 52
    }
    // |value| * 10^decimals = mantissa * 2^exponent * 10^decimals
    val limbs = BigDecimalInt.of(mantissa)
    var shift = exponent
    repeat(decimals) { limbs.multiplySmall(5) }
    shift += decimals
    var roundUp = false
    if (shift >= 0) {
        repeat(shift) { limbs.multiplySmall(2) }
    } else {
        var sticky = false
        var lastBit = false
        repeat(-shift) {
            sticky = sticky || lastBit
            lastBit = limbs.divideByTwo()
        }
        // lastBit is the first dropped bit (1/2); round half to even.
        roundUp = lastBit && (sticky || limbs.isOdd())
    }
    if (roundUp) limbs.addOne()
    var digits = limbs.toString()
    val body = if (decimals == 0) {
        digits
    } else {
        if (digits.length <= decimals) digits = digits.padStart(decimals + 1, '0')
        val split = digits.length - decimals
        digits.substring(0, split) + "." + digits.substring(split)
    }
    return if (value < 0) "-$body" else body
}

/** Unsigned big integer stored as little-endian base-1e9 limbs, enough for [exactFixed]. */
private class BigDecimalInt private constructor(
    private val limbs: IntArray,
    private var size: Int,
) {
    fun multiplySmall(factor: Int) {
        var carry = 0L
        for (i in 0 until size) {
            val v = limbs[i].toLong() * factor + carry
            limbs[i] = (v % BASE).toInt()
            carry = v / BASE
        }
        if (carry != 0L) limbs[size++] = carry.toInt()
    }

    /** Halves the number and returns true when it was odd. */
    fun divideByTwo(): Boolean {
        val odd = limbs[0] and 1 == 1
        var carry = 0L
        for (i in size - 1 downTo 0) {
            val v = carry * BASE + limbs[i]
            limbs[i] = (v / 2).toInt()
            carry = v % 2
        }
        while (size > 1 && limbs[size - 1] == 0) size--
        return odd
    }

    fun isOdd(): Boolean = limbs[0] and 1 == 1

    fun addOne() {
        var i = 0
        while (i < size) {
            if (limbs[i] + 1 < BASE) {
                limbs[i]++
                return
            }
            limbs[i] = 0
            i++
        }
        limbs[size++] = 1
    }

    override fun toString(): String = buildString {
        append(limbs[size - 1])
        for (i in size - 2 downTo 0) append(limbs[i].toString().padStart(9, '0'))
    }

    companion object {
        private const val BASE = 1_000_000_000L

        fun of(v: Long): BigDecimalInt {
            val limbs = IntArray(64)
            limbs[0] = (v % BASE).toInt()
            limbs[1] = (v / BASE).toInt()
            return BigDecimalInt(limbs, if (limbs[1] != 0) 2 else 1)
        }
    }
}
