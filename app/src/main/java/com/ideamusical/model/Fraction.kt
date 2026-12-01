package com.ideamusical.model

/** Fracción exacta (en redondas). Evita errores de redondeo con grupos irregulares. */
class Fraction private constructor(val n: Long, val d: Long) : Comparable<Fraction> {

    operator fun plus(o: Fraction) = of(n * o.d + o.n * d, d * o.d)
    operator fun minus(o: Fraction) = of(n * o.d - o.n * d, d * o.d)
    operator fun times(o: Fraction) = of(n * o.n, d * o.d)
    operator fun times(k: Long) = of(n * k, d)
    operator fun div(o: Fraction) = of(n * o.d, d * o.n)

    /** Parte entera (hacia abajo) del cociente. */
    fun floor(): Long = Math.floorDiv(n, d)

    fun toDouble(): Double = n.toDouble() / d.toDouble()

    override fun compareTo(other: Fraction): Int = (n * other.d).compareTo(other.n * d)
    override fun equals(other: Any?) = other is Fraction && other.n == n && other.d == d
    override fun hashCode() = 31 * n.hashCode() + d.hashCode()
    override fun toString() = "$n/$d"

    companion object {
        val ZERO = Fraction(0, 1)

        fun of(n: Long, d: Long): Fraction {
            require(d != 0L) { "denominador 0" }
            if (n == 0L) return ZERO
            val g = gcd(Math.abs(n), Math.abs(d))
            val s = if (d < 0) -1 else 1
            return Fraction(s * n / g, s * d / g)
        }

        fun of(n: Int, d: Int) = of(n.toLong(), d.toLong())

        private tailrec fun gcd(a: Long, b: Long): Long = if (b == 0L) a else gcd(b, a % b)

        fun max(a: Fraction, b: Fraction) = if (a >= b) a else b
        fun min(a: Fraction, b: Fraction) = if (a <= b) a else b
    }
}
