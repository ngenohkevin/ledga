package com.ledga.app.data.derive

import com.ledga.app.data.room.BalanceCheckSms
import com.ledga.app.data.room.BalanceReading
import com.ledga.app.data.room.TxRow
import com.ledga.app.data.room.toDerived
import com.ledga.core.derive.BalanceStep
import com.ledga.core.derive.MinuteBalance
import com.ledga.core.parse.BalanceCheck
import com.ledga.core.parse.MpesaParser
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * Each line's latest balance: what its last minute of payments ended at (`MinuteBalance`), or a newer balance check's
 * answer, which also covers a payment whose message Ledga never saw.
 */
object BalanceReadings {
    /** [latest]: each line's payments from the minute of its latest one (`TransactionsDao.observeLatestMinutes`). */
    fun of(latest: List<TxRow>, checks: List<BalanceCheckSms>): List<BalanceReading> {
        val payments = latest.groupBy { it.lineId }
        val checked = checks.groupBy({ it.lineId }) { sms -> MpesaParser.balanceCheck(sms.body, sms.receivedAt)?.let { it to sms.receivedAt } }
            .mapValues { (_, found) -> found.filterNotNull().maxWithOrNull(compareBy({ it.first.at }, { it.second }))?.first }
        return (payments.keys + checked.keys).mapNotNull { line -> reading(line, payments[line].orEmpty(), checked[line]) }
    }

    private fun reading(line: Long?, rows: List<TxRow>, check: BalanceCheck?): BalanceReading? {
        val steps = rows.mapNotNull { BalanceStep.of(it.toDerived()) }
        val paidAt = rows.maxOfOrNull { it.occurredAt }
        if (check != null && (paidAt == null || minute(check.at) > minute(paidAt))) return BalanceReading(line, check.balance.cents, check.at)
        if (paidAt == null) return null
        val sameMinute = check?.takeIf { minute(it.at) == minute(paidAt) }
        val end = if (sameMinute != null) MinuteBalance.endWithCheck(steps, sameMinute.balance) else MinuteBalance.end(steps)
        return end?.let { BalanceReading(line, it.cents, paidAt) }
    }

    private fun minute(at: Instant): Instant = at.truncatedTo(ChronoUnit.MINUTES)
}
