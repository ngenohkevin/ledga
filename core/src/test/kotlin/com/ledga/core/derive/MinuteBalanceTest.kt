package com.ledga.core.derive

import com.ledga.core.money.Money
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Payments M-Pesa printed the same minute on: their balances give the order, not their codes. Synthetic figures. */
class MinuteBalanceTest {
    private fun ksh(s: String) = Money.parse(s)!!
    private fun step(code: String, before: String?, after: String) = BalanceStep(code, before?.let(::ksh), ksh(after))

    @Test
    fun `a payment out right after money in is the latest, though its code sorts first`() {
        val minute = listOf(step("TJK4AB2PAA", "300", "1300"), step("TJK4AB1PAB", "1300", "250"))
        assertEquals(ksh("250"), MinuteBalance.end(minute))
        assertEquals(ksh("300"), MinuteBalance.start(minute))
        assertEquals(ksh("250"), MinuteBalance.end(minute.reversed()), "the rows' own order doesn't matter")
    }

    @Test
    fun `three payments chain in any order`() {
        val minute = listOf(step("C", "1000", "900"), step("A", "900", "1400"), step("B", "1400", "1100"))
        assertEquals(ksh("1100"), MinuteBalance.end(minute))
        assertEquals(ksh("1000"), MinuteBalance.start(minute))
    }

    @Test
    fun `payments Fuliza covered leave the wallet at zero until money comes in`() {
        val minute = listOf(step("C", "0", "0"), step("B", "0", "0"), step("A", "0", "500"))
        assertEquals(ksh("500"), MinuteBalance.end(minute))
    }

    @Test
    fun `an unknown start still chains by the balance after`() {
        assertEquals(ksh("400"), MinuteBalance.end(listOf(step("B", null, "500"), step("A", "500", "400"))))
    }

    @Test
    fun `with a message missing between them the codes decide, as before`() {
        val minute = listOf(step("A", "1000", "900"), step("B", "700", "600"))
        assertEquals(ksh("600"), MinuteBalance.end(minute))
        assertEquals(ksh("1000"), MinuteBalance.start(minute))
    }

    @Test
    fun `a minute that ends where it began falls back to the codes, and no payments say nothing`() {
        assertEquals(ksh("1000"), MinuteBalance.end(listOf(step("A", "1000", "900"), step("B", "900", "1000"))))
        assertNull(MinuteBalance.end(emptyList()))
        assertNull(MinuteBalance.start(listOf(step("A", null, "900"))))
    }

    @Test
    fun `a balance check in the same minute counts unless a payment started from it`() {
        val minute = listOf(step("B", "300", "1300"), step("A", "1300", "250"))
        assertEquals(ksh("250"), MinuteBalance.endWithCheck(minute, ksh("1300")), "checked between the two payments")
        assertEquals(ksh("250"), MinuteBalance.endWithCheck(minute, ksh("250")), "checked after both")
        assertEquals(ksh("90"), MinuteBalance.endWithCheck(minute, ksh("90")), "a payment without a message, then the check")
    }
}
