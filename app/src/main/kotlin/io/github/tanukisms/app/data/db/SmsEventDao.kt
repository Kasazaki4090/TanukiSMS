package io.github.tanukisms.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SmsEventDao {

    @Query(
        """
        SELECT * FROM sms_events
        WHERE eventType = 'OTP_EXTRACTED'
          AND (:query = '' OR sender LIKE '%' || :query || '%' OR body LIKE '%' || :query || '%' OR otpCode LIKE '%' || :query || '%' OR otpCompany LIKE '%' || :query || '%')
        ORDER BY timestamp DESC
        """,
    )
    fun observeOtpRecords(query: String = ""): Flow<List<SmsEventEntity>>

    @Query(
        """
        SELECT * FROM sms_events
        WHERE eventType IN ('BLOCKED', 'OTP_BLOCKED')
          AND (:query = '' OR sender LIKE '%' || :query || '%' OR body LIKE '%' || :query || '%' OR matchedRuleNote LIKE '%' || :query || '%')
        ORDER BY timestamp DESC
        """,
    )
    fun observeSpamRecords(query: String = ""): Flow<List<SmsEventEntity>>

    @Query("SELECT COUNT(*) FROM sms_events WHERE eventType = 'OTP_EXTRACTED' AND timestamp >= :sinceMs")
    fun observeOtpCountSince(sinceMs: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM sms_events WHERE eventType IN ('BLOCKED', 'OTP_BLOCKED') AND timestamp >= :sinceMs")
    fun observeSpamCountSince(sinceMs: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM sms_events WHERE eventType = 'OTP_EXTRACTED'")
    fun observeTotalOtpCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM sms_events WHERE eventType IN ('BLOCKED', 'OTP_BLOCKED')")
    fun observeTotalSpamCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(events: List<SmsEventEntity>)

    @Query("DELETE FROM sms_events WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM sms_events WHERE eventType = 'OTP_EXTRACTED'")
    suspend fun clearAllOtp()

    @Query("DELETE FROM sms_events WHERE eventType IN ('BLOCKED', 'OTP_BLOCKED')")
    suspend fun clearAllSpam()

    @Query("UPDATE sms_events SET restoredToWhitelist = 1 WHERE id = :id")
    suspend fun markRestored(id: Long)
}
