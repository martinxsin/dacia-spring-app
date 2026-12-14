package cz.daciaspring.app.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey
    val localId: String,
    val email: String,
    val displayName: String,
    val locale: String,
    val country: String,
    val needsReauth: Boolean = false,
    val lastError: String? = null,
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "vehicles",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["localId"],
            childColumns = ["accountLocalId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("accountLocalId")]
)
data class VehicleEntity(
    @PrimaryKey
    val vin: String,
    val accountLocalId: String,
    val kamereonAccountId: String,
    val customName: String? = null,
    val brandLabel: String? = null,
    val modelLabel: String? = null,
    val modelCode: String? = null,
    val registrationNumber: String? = null,
    val sortOrder: Int = 0
) {
    val effectiveName: String
        get() = customName?.takeIf { it.isNotBlank() }
            ?: listOfNotNull(
                brandLabel?.takeIf { it.isNotBlank() },
                modelLabel?.takeIf { it.isNotBlank() }
            ).joinToString(" ").ifBlank { "Dacia Spring" }
}

@Entity(
    tableName = "vehicle_snapshots",
    foreignKeys = [
        ForeignKey(
            entity = VehicleEntity::class,
            parentColumns = ["vin"],
            childColumns = ["vin"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class VehicleSnapshotEntity(
    @PrimaryKey
    val vin: String,
    val batteryLevel: Int? = null,
    val batteryAutonomyKm: Int? = null,
    val batteryTemperatureC: Int? = null,
    val batteryCapacityKwh: Int? = null,
    val batteryAvailableEnergyKwh: Int? = null,
    val plugStatus: Int? = null,
    val chargingStatus: Double? = null,
    val chargingInstantaneousPowerKw: Double? = null,
    val chargingRemainingTimeMin: Int? = null,
    val batteryTimestamp: String? = null,
    val socMin: Int? = null,
    val socTarget: Int? = null,
    val socTimestamp: String? = null,
    val totalMileageKm: Double? = null,
    val gpsLatitude: Double? = null,
    val gpsLongitude: Double? = null,
    val locationTimestamp: String? = null,
    val hvacStatus: String? = null,
    val internalTemperatureC: Double? = null,
    val externalTemperatureC: Double? = null,
    val hvacTimestamp: String? = null,
    val evSettingsJson: String? = null,
    val lastFetchedEpochMs: Long = 0L,
    val lastRefreshError: String? = null,
    val lastRefreshErrorIsNetwork: Boolean = false
)

data class VehicleWithSnapshot(
    @Embedded val vehicle: VehicleEntity,
    @Relation(
        parentColumn = "vin",
        entityColumn = "vin"
    )
    val snapshot: VehicleSnapshotEntity?,
    @Relation(
        parentColumn = "accountLocalId",
        entityColumn = "localId"
    )
    val account: AccountEntity?
)

@Entity(
    tableName = "vehicle_history",
    foreignKeys = [
        ForeignKey(
            entity = VehicleEntity::class,
            parentColumns = ["vin"],
            childColumns = ["vin"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["vin", "recordedAtEpochMs"])]
)
data class VehicleHistoryPointEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val vin: String,
    val recordedAtEpochMs: Long,
    val batteryLevel: Int?,
    val batteryAutonomyKm: Int?,
    val totalMileageKm: Double?,
    val estimatedFullRangeKm: Int?
)

@Entity(tableName = "schedule_profiles")
data class ScheduleProfileEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    val chargeModeRq: String,
    val chargeTimeStart: String,
    val chargeDuration: Int,
    val programsJson: String,
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

