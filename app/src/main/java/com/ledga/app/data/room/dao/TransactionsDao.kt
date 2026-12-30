package com.ledga.app.data.room.dao

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.ledga.app.data.room.FulizaReading
import com.ledga.app.data.room.LineCount
import com.ledga.app.data.room.TxRow
import com.ledga.app.data.room.TxSpan
import com.ledga.core.model.FlowKind
import kotlinx.coroutines.flow.Flow
import java.time.Instant

@Dao
interface TransactionsDao {
    @Upsert
    suspend fun upsertAll(rows: List<TxRow>)

    @Query("DELETE FROM transactions WHERE code IN (:codes)")
    suspend fun deleteCodes(codes: List<String>)

    @Query("SELECT reversesCode FROM transactions WHERE code IN (:codes) AND reversesCode IS NOT NULL")
    suspend fun reversesCodesOf(codes: List<String>): List<String>

    @Query("DELETE FROM transactions WHERE code NOT IN (SELECT code FROM sms WHERE status = 'PARSED' AND code IS NOT NULL)")
    suspend fun deleteWithoutSms(): Int

    /** A transaction is reversed when another one's reversesCode equals its code (`:core` Reversals). */
    @Query("UPDATE transactions SET isReversed = EXISTS(SELECT 1 FROM transactions r WHERE r.reversesCode = transactions.code) WHERE code IN (:codes)")
    suspend fun refreshReversed(codes: List<String>)

    @Query("UPDATE transactions SET isReversed = EXISTS(SELECT 1 FROM transactions r WHERE r.reversesCode = transactions.code)")
    suspend fun refreshAllReversed()

    @Query("SELECT * FROM transactions WHERE code = :code")
    suspend fun get(code: String): TxRow?

    /** One transaction, live: the sheet follows every edit. */
    @Query("SELECT * FROM transactions WHERE code = :code")
    fun observe(code: String): Flow<TxRow?>

    /** Candidates for a name rule: a LIKE pre-filter ([like] from `LedgerQueries.likePattern`); `RuleEngine.matches` decides. */
    @Query("SELECT * FROM transactions WHERE counterpartyName LIKE :like ESCAPE '\\'")
    suspend fun named(like: String): List<TxRow>

    @Query("SELECT * FROM transactions")
    suspend fun all(): List<TxRow>

    @Query("UPDATE transactions SET flow = :flow, categoryKey = :categoryKey WHERE code = :code")
    suspend fun updateClassification(code: String, flow: FlowKind, categoryKey: String)

    @Query("SELECT COUNT(*) FROM transactions")
    suspend fun count(): Int

    /** Payments that show (spec §12.1: a snapshot's "N payments"). */
    @Query("SELECT COUNT(*) FROM transactions WHERE isHidden = 0")
    suspend fun countShown(): Int

    /** Spec §12.2: every payment that shows, oldest first, for the export's spreadsheet. */
    @Query("SELECT * FROM transactions WHERE isHidden = 0 ORDER BY occurredAt, code")
    suspend fun exportRows(): List<TxRow>

    /** R128: which of [codes] are still not on a line. */
    @Query("SELECT code FROM transactions WHERE lineId IS NULL AND code IN (:codes)")
    suspend fun unassignedAmong(codes: List<String>): List<String>

    /** R128: payments not on a line in [from, to), hidden ones too (they moved the wallet). */
    @Query("SELECT code FROM transactions WHERE lineId IS NULL AND occurredAt >= :from AND occurredAt < :to")
    suspend fun unassignedIn(from: Instant, to: Instant): List<String>

    /** R129: how many payments aren't on a line, hidden ones included. */
    @Query("SELECT COUNT(*) FROM transactions WHERE lineId IS NULL")
    fun observeUnassigned(): Flow<Int>

    /** You → M-Pesa lines (R65): payments that show, per line. */
    @Query("SELECT lineId, COUNT(*) AS count FROM transactions WHERE isHidden = 0 GROUP BY lineId")
    fun observeCountsByLine(): Flow<List<LineCount>>

    /** A category's screen (R72's archive question): its payments that show. */
    @Query("SELECT COUNT(*) FROM transactions WHERE categoryKey = :categoryKey AND isHidden = 0")
    fun observeCountInCategory(categoryKey: String): Flow<Int>

    /** How much history there is (the interim Home now, You's profile counts in 4d). */
    @Query("SELECT COUNT(*) AS count, MIN(occurredAt) AS firstAt, MAX(occurredAt) AS lastAt FROM transactions WHERE isHidden = 0")
    fun observeSpan(): Flow<TxSpan>

    /** Activity › Transactions (§7.5, R38): newest first, through the shared `TX_FILTER`. */
    @Query("SELECT t.* FROM transactions t WHERE " + TX_FILTER + " ORDER BY t.occurredAt DESC, t.code DESC")
    fun page(
        includeHidden: Boolean,
        lineId: Long?,
        like: String?,
        flow: String,
        anyCategory: Boolean,
        categories: List<String>,
        from: Instant?,
        to: Instant?,
        minCents: Long?,
        counterpartyKey: String?,
    ): PagingSource<Int, TxRow>

    /**
     * Each line's payments that state a balance, from the minute of its latest one (the null line included), live.
     * `BalanceReadings` works out which came last: M-Pesa's times stop at the minute. Hidden payments count: the balance
     * is the wallet's. The unary + keeps SQLite on the time index, a minute's rows, not a line's whole history.
     */
    @Query(
        "SELECT t.* FROM (SELECT lineId, MAX(occurredAt) AS lastAt FROM transactions WHERE balanceCents IS NOT NULL GROUP BY lineId) l " +
            "JOIN transactions t ON +t.lineId IS l.lineId AND t.balanceCents IS NOT NULL " +
            "AND t.occurredAt BETWEEN l.lastAt - l.lastAt % 60000 AND l.lastAt",
    )
    fun observeLatestMinutes(): Flow<List<TxRow>>

    /** [fulizaReadings], live for Home's Fuliza strip (R58). */
    @Query(
        "SELECT code, lineId, kind, occurredAt, amountCents, fulizaOutstandingCents, fulizaLimitCents, fulizaDueDate FROM transactions " +
            "WHERE fulizaOutstandingCents IS NOT NULL OR fulizaLimitCents IS NOT NULL " +
            "OR kind IN ('FULIZA_REPAY_AUTO', 'FULIZA_REPAY_MANUAL') ORDER BY occurredAt, code",
    )
    fun observeFulizaReadings(): Flow<List<FulizaReading>>

    /** Home's Recent and Tracker detail's payments: newest first, in Activity's order; hidden ones left out. */
    @Query(
        "SELECT * FROM transactions WHERE isHidden = 0 AND (:lineId IS NULL OR lineId = :lineId) " +
            "AND (:categoryKey IS NULL OR categoryKey = :categoryKey) ORDER BY occurredAt DESC, code DESC LIMIT :limit",
    )
    fun recent(lineId: Long?, categoryKey: String?, limit: Int): Flow<List<TxRow>>

    @Query(
        "SELECT code, lineId, kind, occurredAt, amountCents, fulizaOutstandingCents, fulizaLimitCents, fulizaDueDate FROM transactions " +
            "WHERE fulizaOutstandingCents IS NOT NULL OR fulizaLimitCents IS NOT NULL " +
            "OR kind IN ('FULIZA_REPAY_AUTO', 'FULIZA_REPAY_MANUAL') ORDER BY occurredAt, code",
    )
    suspend fun fulizaReadings(): List<FulizaReading>

    /** The line's payments that state a balance in the minute of its first one. */
    @Query(
        "SELECT * FROM transactions WHERE lineId = :lineId AND balanceCents IS NOT NULL AND occurredAt / 60000 = " +
            "(SELECT MIN(occurredAt) / 60000 FROM transactions WHERE lineId = :lineId AND balanceCents IS NOT NULL)",
    )
    suspend fun firstMinute(lineId: Long): List<TxRow>

    /** The same for its last one. */
    @Query(
        "SELECT * FROM transactions WHERE lineId = :lineId AND balanceCents IS NOT NULL AND occurredAt / 60000 = " +
            "(SELECT MAX(occurredAt) / 60000 FROM transactions WHERE lineId = :lineId AND balanceCents IS NOT NULL)",
    )
    suspend fun lastMinute(lineId: Long): List<TxRow>

    @Query("SELECT COUNT(*) FROM transactions WHERE lineId = :lineId AND occurredAt <= :at")
    suspend fun countOnLineThrough(lineId: Long, at: Instant): Int
}
