package dev.rouzbeh.hybridvpn.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import dev.rouzbeh.hybridvpn.feature.dashboard.SingleLinksCleanupCandidateRow
import dev.rouzbeh.hybridvpn.feature.dashboard.SingleLinksCleanupPolicy
import kotlinx.coroutines.flow.Flow

@Dao
interface VpnProfileDao {
    // گرفتن لیست تمام سرورهایی که کاربر ذخیره کرده
    @Query("SELECT * FROM vpn_profiles")
    fun getAllProfiles(): Flow<List<VpnProfile>>

    @Query("SELECT * FROM vpn_profiles WHERE isActive = 1 LIMIT 1")
    suspend fun getActiveProfileSnapshot(): VpnProfile?

    @Query("SELECT * FROM vpn_profiles WHERE protocol = 'v2rayNG' AND username = :groupKey ORDER BY id")
    suspend fun getSubscriptionGroup(groupKey: String): List<VpnProfile>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRefreshedSubscriptionRows(profiles: List<VpnProfile>): List<Long>

    @Delete
    suspend fun deleteProfiles(profiles: List<VpnProfile>)

    @Update(onConflict = OnConflictStrategy.ABORT)
    suspend fun updateRefreshedSubscriptionRows(profiles: List<VpnProfile>)

    // گرفتن اون سروری که کاربر برای وصل شدن تیک زده (انتخاب کرده)
    @Query("SELECT * FROM vpn_profiles WHERE isActive = 1 LIMIT 1")
    fun getActiveProfile(): Flow<VpnProfile?>

    // ذخیره یک سرور جدید
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProfile(profile: VpnProfile)

    // آپدیت کردن اطلاعات یک سرور
    @Update
    suspend fun updateProfile(profile: VpnProfile)

    // پاک کردن یک سرور
    @Delete
    suspend fun deleteProfile(profile: VpnProfile)

    // این دو تابع برای وقتیه که کاربر یه سرور جدید رو برای اتصال انتخاب می‌کنه
    @Query("UPDATE vpn_profiles SET isActive = 0")
    suspend fun deactivateAll()

    @Query("UPDATE vpn_profiles SET isActive = 1 WHERE id = :id")
    suspend fun setActiveProfile(id: Int)

    @Query("UPDATE vpn_profiles SET ping = :ping WHERE id = :id")
    suspend fun updatePing(id: Int, ping: Long)

    @Query(
        "UPDATE vpn_profiles SET ping = :ping " +
            "WHERE id = :id AND protocol = :expectedProtocol AND serverAddress = :expectedServerAddress AND ping != :ping"
    )
    suspend fun updatePingIfConfigMatchesAndChanged(
        id: Int,
        expectedProtocol: String,
        expectedServerAddress: String,
        ping: Long
    ): Int

    @Query(
        "UPDATE vpn_profiles SET name = :name " +
            "WHERE id = :id AND protocol = 'v2rayNG' AND username = :expectedUsername AND serverAddress = :expectedServerAddress"
    )
    suspend fun updateV2rayProfileName(
        id: Int,
        name: String,
        expectedUsername: String,
        expectedServerAddress: String
    ): Int

    @Query(
        "UPDATE vpn_profiles SET name = :name, serverAddress = :newServerAddress, ping = 0 " +
            "WHERE id = :id AND protocol = 'v2rayNG' AND username = :expectedUsername AND serverAddress = :expectedServerAddress"
    )
    suspend fun updateV2rayProfileConfigAndResetPing(
        id: Int,
        name: String,
        newServerAddress: String,
        expectedUsername: String,
        expectedServerAddress: String
    ): Int

    @Transaction
    suspend fun setExclusiveActiveProfile(id: Int) {
        deactivateAll()
        setActiveProfile(id)
    }

    @Query("SELECT * FROM vpn_profiles WHERE id = :id LIMIT 1")
    suspend fun getProfileById(id: Int): VpnProfile?

    @Query(
        "SELECT id, protocol, username, serverAddress, ping, isActive " +
            "FROM vpn_profiles WHERE id IN (:ids)"
    )
    suspend fun getCleanupCandidatesByIds(ids: List<Int>): List<SingleLinksCleanupCandidateRow>

    @Query(
        "DELETE FROM vpn_profiles " +
            "WHERE id IN (:ids) " +
            "AND protocol = 'v2rayNG' " +
            "AND ping = -1 " +
            "AND isActive = 0 " +
            "AND LOWER(LTRIM(username, ' ' || CHAR(9) || CHAR(10) || CHAR(13))) NOT LIKE 'sub:%'"
    )
    suspend fun deleteRevalidatedFailedSingleLinksChunk(ids: List<Int>): Int

    @Transaction
    suspend fun deleteEligibleFailedSingleLinks(
        candidateIds: List<Int>,
        protectedIds: Set<Int>,
        expectedConfigDigests: Map<Int, String>
    ): Int = SingleLinksCleanupPolicy.executeChunkedDeletion(
        candidateIds = candidateIds,
        protectedIds = protectedIds,
        expectedConfigDigests = expectedConfigDigests,
        loadRowsByIds = { chunk -> getCleanupCandidatesByIds(chunk) },
        deleteChunkByIds = { eligibleChunk -> deleteRevalidatedFailedSingleLinksChunk(eligibleChunk) }
    )
}