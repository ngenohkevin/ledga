package com.ledga.core.derive

import com.ledga.core.money.Money

/** One payment's effect on the wallet: the balance it started from (null when the SMS can't tell) and the one it left. */
data class BalanceStep(val code: String, val before: Money?, val after: Money) {
    companion object {
        /** Null for a payment whose SMS states no balance. */
        fun of(tx: DerivedTx): BalanceStep? =
            tx.balance?.let { after -> BalanceStep(tx.code, BalanceChain.walletDelta(tx)?.let { after - it }, after) }
    }
}

/**
 * Where one minute's payments on one line started and ended. M-Pesa prints times to the minute, and codes don't follow
 * the order payments happened in, so "the latest payment" can't be read off (time, code). The balances can tell: each
 * payment starts from the balance the one before it left, so the minute's end is the balance left more often than it
 * was started from, and its start the other way round.
 *
 * When that doesn't name one balance (a message is missing between them, or the minute ended where it began), the
 * highest code decides the end and the lowest the start.
 */
object MinuteBalance {
    fun end(minute: List<BalanceStep>): Money? {
        val surplus = surplus(minute)
        val open = minute.filter { surplus.getValue(it.after) > 0 }.ifEmpty { minute }
        return open.maxByOrNull { it.code }?.after
    }

    fun start(minute: List<BalanceStep>): Money? {
        val surplus = surplus(minute)
        val known = minute.filter { it.before != null }
        return known.filter { surplus.getValue(it.before!!) < 0 }.ifEmpty { known }.minByOrNull { it.code }?.before
    }

    /** [end] when a balance check fell in the same minute: the check is the later word unless a payment started from it. */
    fun endWithCheck(minute: List<BalanceStep>, check: Money): Money? =
        if (minute.any { it.before == check }) end(minute) else check

    /** Per balance: how many payments left it, less how many started from it. */
    private fun surplus(minute: List<BalanceStep>): Map<Money, Int> = buildMap {
        for (s in minute) {
            merge(s.after, 1, Int::plus)
            s.before?.let { merge(it, -1, Int::plus) }
        }
    }
}
