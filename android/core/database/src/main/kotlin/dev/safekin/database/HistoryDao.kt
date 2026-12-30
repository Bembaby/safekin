package dev.safekin.database

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import dev.safekin.domain.Metric
import kotlinx.coroutines.flow.Flow

internal data class ManualKey(val id: String, val cuff: Boolean)

@Dao
internal interface HistoryDao {
    @Query("SELECT * FROM WatchRow WHERE profile=1")
    suspend fun watch(): WatchRow?

    @Upsert suspend fun save(row: WatchRow)

    @Query("DELETE FROM WatchRow WHERE profile=1")
    suspend fun clearWatch()

    @Query("SELECT * FROM MomentRow WHERE id=:id")
    suspend fun moment(id: String): MomentRow?

    @Query("SELECT * FROM ProfileRow WHERE id=1")
    suspend fun profile(): ProfileRow?

    @Query("SELECT revision FROM ProfileRow WHERE id=1")
    fun revisions(): Flow<Long>

    @Upsert suspend fun save(row: ProfileRow)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun add(store: StoreRow)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun add(writer: WriterRow)

    @Query("SELECT * FROM CheckpointRow WHERE store=:store AND metric=:metric")
    suspend fun checkpoint(store: String, metric: Metric): CheckpointRow?

    @Query("SELECT * FROM CheckpointRow WHERE store=:store")
    suspend fun checkpoints(store: String): List<CheckpointRow>

    @Upsert suspend fun save(row: CheckpointRow)

    @Query("SELECT * FROM RecordRow WHERE store=:store AND metric=:metric AND sourceId=:id")
    suspend fun find(store: String, metric: Metric, id: String): RecordRow?

    // Stored Instants are UTC. Ignore the Z so a fractional second follows its whole second.
    @Query(
        """SELECT [end] FROM RecordRow WHERE store=:store AND metric=:metric AND [end] IS NOT NULL
        ORDER BY REPLACE([end], 'Z', '') DESC LIMIT 1"""
    )
    suspend fun latest(store: String, metric: Metric): String?

    @Query("UPDATE RecordRow SET lastScan=:scan WHERE id=:id")
    suspend fun seen(id: Long, scan: String)

    @Query(
        """SELECT * FROM RecordRow WHERE store=:store AND metric=:metric AND firstDay>=:first
        AND lastDay<:until AND (lastScan IS NULL OR lastScan!=:scan) AND start IS NOT NULL ORDER BY id LIMIT 400"""
    )
    suspend fun absent(
        store: String,
        metric: Metric,
        first: Long,
        until: Long,
        scan: String
    ): List<RecordRow>

    @Query(
        """SELECT * FROM RecordRow WHERE store=:store AND metric=:metric AND firstDay<=:last AND lastDay>=:first
        ORDER BY id LIMIT :max"""
    )
    suspend fun records(
        store: String,
        metric: Metric,
        first: Long,
        last: Long,
        max: Int
    ): List<RecordRow>

    @Query(
        """SELECT * FROM RecordRow WHERE metric=:metric AND lastDay<:cutoff AND start IS NOT NULL ORDER BY id LIMIT 250"""
    )
    suspend fun expired(metric: Metric, cutoff: Long): List<RecordRow>

    @Query(
        "SELECT DISTINCT writer FROM RecordRow WHERE store=:store AND metric='SLEEP' AND start IS NOT NULL ORDER BY writer"
    )
    suspend fun sleepWriters(store: String): List<String>

    @Query("SELECT * FROM PulseRow WHERE recordId IN (:ids) ORDER BY recordId, ordinal")
    suspend fun pulses(ids: List<Long>): List<PulseRow>

    @Query("SELECT * FROM SampleRow WHERE recordId IN (:ids) ORDER BY recordId, ordinal")
    suspend fun samples(ids: List<Long>): List<SampleRow>

    @Query("SELECT count(*) FROM SampleRow WHERE recordId IN (:ids)")
    suspend fun sampleCount(ids: List<Long>): Int

    @Insert suspend fun addSamples(children: List<SampleRow>)

    @Query("DELETE FROM SampleRow WHERE recordId=:recordId")
    suspend fun clearSamples(recordId: Long)

    @Query("DELETE FROM SampleRow WHERE day<:cutoff")
    suspend fun pruneSamples(cutoff: Long)

    @Query("SELECT * FROM StageRow WHERE sessionId IN (:ids) ORDER BY sessionId, ordinal")
    suspend fun stages(ids: List<Long>): List<StageRow>

    @Query("SELECT count(*) FROM PulseRow WHERE recordId IN (:ids)")
    suspend fun pulseCount(ids: List<Long>): Int

    @Query("SELECT count(*) FROM StageRow WHERE sessionId IN (:ids)")
    suspend fun stageCount(ids: List<Long>): Int

    @Query("SELECT dayKey FROM SummaryLink WHERE recordId=:id")
    suspend fun links(id: Long): List<String>

    @Insert suspend fun add(record: RecordRow): Long

    @Update suspend fun update(record: RecordRow)

    @Delete suspend fun remove(record: RecordRow)

    @Insert suspend fun addPulses(children: List<PulseRow>)

    @Insert suspend fun addStages(children: List<StageRow>)

    @Insert suspend fun add(row: SessionRow)

    @Query("DELETE FROM PulseRow WHERE recordId=:recordId")
    suspend fun clearPulses(recordId: Long)

    @Query("DELETE FROM SessionRow WHERE recordId=:recordId")
    suspend fun clearSleep(recordId: Long)

    @Query("DELETE FROM PulseRow WHERE day<:cutoff")
    suspend fun prunePulses(cutoff: Long)

    @Query(
        "DELETE FROM StageRow WHERE sessionId IN (SELECT id FROM RecordRow WHERE lastDay<:cutoff)"
    )
    suspend fun pruneStages(cutoff: Long)

    @Query(
        "UPDATE SessionRow SET stagesExpired=1 WHERE recordId IN (SELECT id FROM RecordRow WHERE lastDay<:cutoff)"
    )
    suspend fun markStages(cutoff: Long)

    @Query("SELECT * FROM DayRow WHERE `key`=:key")
    suspend fun day(key: String): DayRow?

    @Query(
        "SELECT * FROM DayRow WHERE zone=:zone AND day BETWEEN :first AND :last ORDER BY day, metric"
    )
    suspend fun days(zone: String, first: Long, last: Long): List<DayRow>

    @Query(
        """SELECT * FROM DayRow WHERE zone=:zone AND metric=:metric AND dirty=1
        ORDER BY day DESC LIMIT 400"""
    )
    suspend fun dirty(zone: String, metric: Metric): List<DayRow>

    @Query(
        """SELECT d.day FROM DayRow d JOIN SummaryRow s ON s.dayKey=d.`key`
        WHERE d.zone=:zone AND d.metric=:metric AND s.issue='PROVISIONAL' AND d.day<:today"""
    )
    suspend fun closedDays(zone: String, metric: Metric, today: Long): List<Long>

    @Upsert suspend fun save(row: DayRow)

    @Query("DELETE FROM SummaryRow WHERE dayKey=:key")
    suspend fun invalidate(key: String)

    @Query("SELECT * FROM SummaryRow WHERE dayKey IN (:keys)")
    suspend fun summaries(keys: List<String>): List<SummaryRow>

    @Upsert suspend fun save(row: SummaryRow)

    @Insert suspend fun addLinks(links: List<SummaryLink>)

    @Query("DELETE FROM DayRow WHERE day<:cutoff")
    suspend fun pruneTotals(cutoff: Long)

    @Query(
        """UPDATE SummaryRow SET expired=1, stageTotals=NULL, sampleTimes=NULL
           WHERE dayKey IN (SELECT `key` FROM DayRow WHERE day<:cutoff)"""
    )
    suspend fun expireDetail(cutoff: Long)

    @Query("DELETE FROM RecordRow WHERE start IS NULL AND lastDay<:cutoff")
    suspend fun pruneIndex(cutoff: Long)

    // Select only the page's keys first. Equal timestamps have a deterministic tie-breaker.
    @Query(
        """SELECT id, cuff FROM (
          SELECT id, at, 0 AS cuff FROM NoteRow WHERE profile=1 AND day BETWEEN :notesFrom AND :until
          UNION ALL
          SELECT id, at, 1 AS cuff FROM CuffRow WHERE profile=1 AND day BETWEEN :cuffsFrom AND :until
        ) ORDER BY REPLACE(at, 'Z', '') DESC, cuff, id LIMIT :size OFFSET :skip"""
    )
    suspend fun manualKeys(
        notesFrom: Long,
        cuffsFrom: Long,
        until: Long,
        size: Int,
        skip: Int
    ): List<ManualKey>

    @Query(
        """SELECT (SELECT COUNT(*) FROM NoteRow WHERE profile=1 AND day BETWEEN :notesFrom AND :until)
           + (SELECT COUNT(*) FROM CuffRow WHERE profile=1 AND day BETWEEN :cuffsFrom AND :until)"""
    )
    suspend fun manualCount(notesFrom: Long, cuffsFrom: Long, until: Long): Int

    @Query(
        "SELECT * FROM NoteRow WHERE profile=1 AND day BETWEEN :first AND :last AND id IN (:ids)"
    )
    suspend fun notes(first: Long, last: Long, ids: List<String>): List<NoteRow>

    @Query(
        "SELECT * FROM CuffRow WHERE profile=1 AND day BETWEEN :first AND :last AND id IN (:ids)"
    )
    suspend fun cuffPage(first: Long, last: Long, ids: List<String>): List<CuffRow>

    @Query(
        "SELECT * FROM CuffRow WHERE profile=1 AND day BETWEEN :first AND :last ORDER BY REPLACE(at,'Z',''), id LIMIT 1001"
    )
    suspend fun cuffs(first: Long, last: Long): List<CuffRow>

    @Query("SELECT COUNT(*) FROM MomentRow WHERE profile=1 AND day BETWEEN :first AND :last")
    suspend fun momentCount(first: Long, last: Long): Int

    @Query(
        "SELECT * FROM MomentRow WHERE profile=1 AND day BETWEEN :first AND :last ORDER BY REPLACE(at,'Z','') DESC, id LIMIT :size OFFSET :skip"
    )
    suspend fun moments(first: Long, last: Long, size: Int, skip: Int): List<MomentRow>

    @Upsert suspend fun save(row: NoteRow)

    @Upsert suspend fun save(row: CuffRow)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun add(row: MomentRow): Long

    @Query("DELETE FROM NoteRow WHERE id=:id")
    suspend fun removeNote(id: String)

    @Query("DELETE FROM CuffRow WHERE id=:id")
    suspend fun removeCuff(id: String)

    @Query("DELETE FROM MomentRow WHERE id=:id")
    suspend fun removeMoment(id: String)

    @Query("DELETE FROM NoteRow WHERE day<:cutoff")
    suspend fun pruneNotes(cutoff: Long)

    @Query("DELETE FROM CuffRow WHERE day<:cutoff")
    suspend fun pruneCuff(cutoff: Long)

    @Query("DELETE FROM MomentRow WHERE day<:cutoff")
    suspend fun pruneMoments(cutoff: Long)

    @Query("UPDATE DayRow SET dirty=1, inputVersion=inputVersion+1 WHERE metric='SLEEP'")
    suspend fun invalidateSleep()

    @Query(
        "UPDATE SummaryRow SET expired=1, stageTotals=NULL WHERE dayKey IN (SELECT `key` FROM DayRow WHERE metric='SLEEP' AND day<:cutoff)"
    )
    suspend fun expireSessions(cutoff: Long)

    @Query(
        """UPDATE RecordRow SET start=NULL, end=NULL, startOffset=NULL, endOffset=NULL,
         method='UNKNOWN', context='UNKNOWN', device=NULL, steps=NULL, modified=NULL, sourceVersion=NULL
         WHERE metric='STEPS' AND firstDay<:cutoff AND lastDay>=:cutoff"""
    )
    suspend fun pruneBoundarySteps(cutoff: Long)

    @Query("DELETE FROM CheckpointRow")
    suspend fun clearCheckpoints()

    @Query("DELETE FROM DayRow")
    suspend fun clearDays()

    @Query("DELETE FROM RecordRow")
    suspend fun clearRecords()

    @Query("DELETE FROM WriterRow")
    suspend fun clearWriters()
}
