package com.example.laundryslot.data

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class MachineStatus {
    AVAILABLE,
    OCCUPIED,
    MAINTENANCE
}

@Entity(tableName = "machines")
data class Machine(
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,
    val name: String,
    val location: String,
    val status: MachineStatus,
    val capacity: String = "7 kg",
    val lastServiced: String = "N/A"
)
