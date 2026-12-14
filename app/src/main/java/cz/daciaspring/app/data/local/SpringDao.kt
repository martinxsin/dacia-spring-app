package cz.daciaspring.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface SpringDao {

    @Query("SELECT * FROM accounts ORDER BY createdAtEpochMs ASC")
    fun observeAccounts(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts ORDER BY createdAtEpochMs ASC")
    suspend fun getAllAccounts(): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE localId = :localId")
    suspend fun getAccountById(localId: String): AccountEntity?

    @Query("SELECT * FROM accounts WHERE LOWER(email) = LOWER(:email) LIMIT 1")
    suspend fun getAccountByEmail(email: String): AccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAccount(account: AccountEntity)

    @Query("UPDATE accounts SET needsReauth = :needsReauth, lastError = :lastError WHERE localId = :localId")
    suspend fun updateAccountAuthState(localId: String, needsReauth: Boolean, lastError: String?)

    @Query("DELETE FROM accounts WHERE localId = :localId")
    suspend fun deleteAccount(localId: String)

    @Transaction
    @Query("SELECT * FROM vehicles ORDER BY sortOrder ASC, vin ASC")
    fun observeVehiclesWithSnapshots(): Flow<List<VehicleWithSnapshot>>

    @Transaction
    @Query("SELECT * FROM vehicles ORDER BY sortOrder ASC, vin ASC")
    suspend fun getVehiclesWithSnapshots(): List<VehicleWithSnapshot>

    @Transaction
    @Query("SELECT * FROM vehicles WHERE vin = :vin LIMIT 1")
    suspend fun getVehicleWithSnapshot(vin: String): VehicleWithSnapshot?

    @Query("SELECT * FROM vehicles WHERE vin = :vin LIMIT 1")
    suspend fun getVehicleByVin(vin: String): VehicleEntity?

    @Query("SELECT * FROM vehicles WHERE accountLocalId = :accountLocalId")
    suspend fun getVehiclesForAccount(accountLocalId: String): List<VehicleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVehicles(vehicles: List<VehicleEntity>)

    @Query("UPDATE vehicles SET customName = :customName WHERE vin = :vin")
    suspend fun updateVehicleCustomName(vin: String, customName: String?)

    @Query("SELECT * FROM vehicle_snapshots WHERE vin = :vin LIMIT 1")
    suspend fun getSnapshot(vin: String): VehicleSnapshotEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSnapshot(snapshot: VehicleSnapshotEntity)

    // Local telemetry history (0 extra API calls)
    @Query("SELECT * FROM vehicle_history WHERE vin = :vin ORDER BY recordedAtEpochMs ASC")
    fun observeHistory(vin: String): Flow<List<VehicleHistoryPointEntity>>

    @Query("SELECT * FROM vehicle_history WHERE vin = :vin ORDER BY recordedAtEpochMs DESC LIMIT 1")
    suspend fun getLatestHistoryPoint(vin: String): VehicleHistoryPointEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHistoryPoint(point: VehicleHistoryPointEntity)

    @Query("DELETE FROM vehicle_history WHERE recordedAtEpochMs < :olderThanEpochMs")
    suspend fun pruneHistoryOlderThan(olderThanEpochMs: Long)

    // One-click charging schedule profiles
    @Query("SELECT * FROM schedule_profiles ORDER BY createdAtEpochMs ASC")
    fun observeScheduleProfiles(): Flow<List<ScheduleProfileEntity>>

    @Query("SELECT COUNT(*) FROM schedule_profiles")
    suspend fun countScheduleProfiles(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertScheduleProfile(profile: ScheduleProfileEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertScheduleProfiles(profiles: List<ScheduleProfileEntity>)

    @Query("DELETE FROM schedule_profiles WHERE id = :id")
    suspend fun deleteScheduleProfile(id: String)
}

