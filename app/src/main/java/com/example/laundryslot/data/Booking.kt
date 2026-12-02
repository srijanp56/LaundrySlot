package com.example.laundryslot.data

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class ServiceType {
    SELF_SERVICE,
    FULL_SERVICE
}

enum class PaymentMethod {
    UPI,
    CASH_ON_DELIVERY,
    HOSTEL_WALLET
}

enum class PaymentStatus {
    PAID,
    PENDING
}

enum class BookingStatus {
    UPCOMING,
    IN_PROGRESS,
    COMPLETED,
    CANCELLED
}

@Entity(tableName = "bookings")
data class Booking(
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,
    val serviceType: ServiceType = ServiceType.SELF_SERVICE,
    val machineId: Int = 0,
    val machineName: String = "",
    val studentName: String,
    val roomNumber: String,
    val date: String,
    val timeSlot: String,
    val status: BookingStatus = BookingStatus.UPCOMING,

    val packageType: String = "Self Wash",
    val clothesCount: Int = 0,
    val totalAmount: Double = 0.0,
    val paymentMethod: PaymentMethod = PaymentMethod.CASH_ON_DELIVERY,
    val paymentStatus: PaymentStatus = PaymentStatus.PENDING,
    val instructions: String = "",
    val createdAt: Long = System.currentTimeMillis()
)
