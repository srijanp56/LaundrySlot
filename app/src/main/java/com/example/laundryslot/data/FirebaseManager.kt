package com.example.laundryslot.data

import android.content.Context
import android.util.Log
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val TAG = "FirebaseManager"

data class CloudUserProfile(
    val uid: String = "",
    val email: String = "",
    val name: String = "",
    val rollNumber: String = "",
    val hostelName: String = "LPU BH-1",
    val roomNumber: String = ""
)

class FirebaseManager(private val context: Context) {

    fun isConfigured(): Boolean {
        return try {
            if (FirebaseApp.getApps(context).isNotEmpty()) {
                true
            } else {
                FirebaseApp.initializeApp(context) != null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Firebase not configured yet: ${e.message}")
            false
        }
    }

    fun getCurrentUserEmail(): String? {
        if (!isConfigured()) return null
        return FirebaseAuth.getInstance().currentUser?.email
    }

    fun getCurrentUserId(): String? {
        if (!isConfigured()) return null
        return FirebaseAuth.getInstance().currentUser?.uid
    }

    fun isSignedIn(): Boolean = getCurrentUserId() != null

    suspend fun signUp(
        email: String,
        password: String,
        name: String,
        rollNumber: String,
        hostelName: String,
        roomNumber: String
    ): Result<CloudUserProfile> {
        if (!isConfigured()) {
            return Result.failure(IllegalStateException("Add google-services.json to enable Firebase."))
        }
        return try {
            val authResult = FirebaseAuth.getInstance()
                .createUserWithEmailAndPassword(email.trim(), password)
                .awaitTask()

            val uid = authResult.user?.uid
                ?: return Result.failure(IllegalStateException("Failed to create user ID."))

            val profile = CloudUserProfile(
                uid        = uid,
                email      = email.trim(),
                name       = name.trim(),
                rollNumber = rollNumber.trim(),
                hostelName = hostelName.trim().ifBlank { "LPU BH-1" },
                roomNumber = roomNumber.trim()
            )
            saveUserProfile(profile)
            Result.success(profile)
        } catch (e: Exception) {
            Log.e(TAG, "Firebase signUp error: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun signIn(email: String, password: String): Result<CloudUserProfile> {
        if (!isConfigured()) {
            return Result.failure(IllegalStateException("Add google-services.json to enable Firebase."))
        }
        return try {
            val authResult = FirebaseAuth.getInstance()
                .signInWithEmailAndPassword(email.trim(), password)
                .awaitTask()

            val uid = authResult.user?.uid
                ?: return Result.failure(IllegalStateException("User not found."))

            val profile = fetchUserProfile(uid) ?: CloudUserProfile(
                uid   = uid,
                email = authResult.user?.email ?: email.trim()
            )
            Result.success(profile)
        } catch (e: Exception) {
            Log.e(TAG, "Firebase signIn error: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun fetchUserProfile(uid: String): CloudUserProfile? {
        if (!isConfigured()) return null
        return try {
            val snapshot = FirebaseFirestore.getInstance()
                .collection("users")
                .document(uid)
                .get()
                .awaitTask()

            if (!snapshot.exists()) return null
            CloudUserProfile(
                uid        = uid,
                email      = snapshot.getString("email") ?: "",
                name       = snapshot.getString("name") ?: "",
                rollNumber = snapshot.getString("rollNumber") ?: "",
                hostelName = snapshot.getString("hostelName") ?: "LPU BH-1",
                roomNumber = snapshot.getString("roomNumber") ?: ""
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching Firestore profile: ${e.message}")
            null
        }
    }

    suspend fun saveUserProfile(profile: CloudUserProfile) {
        if (!isConfigured() || profile.uid.isBlank()) return
        try {
            val data = mapOf(
                "uid"        to profile.uid,
                "email"      to profile.email,
                "name"       to profile.name,
                "rollNumber" to profile.rollNumber,
                "hostelName" to profile.hostelName,
                "roomNumber" to profile.roomNumber,
                "updatedAt"  to System.currentTimeMillis()
            )
            FirebaseFirestore.getInstance()
                .collection("users")
                .document(profile.uid)
                .set(data)
                .awaitTask()
            Log.d(TAG, "Profile saved to Firestore for uid=${profile.uid}")
        } catch (e: Exception) {
            Log.e(TAG, "Error saving profile to Firestore: ${e.message}")
        }
    }

    suspend fun syncBookingToCloud(booking: Booking, localOrDocId: Long) {
        val uid = getCurrentUserId() ?: return
        try {
            val docId = "${uid}_${localOrDocId}"
            val data = mapOf(
                "userId"        to uid,
                "localId"       to localOrDocId,
                "serviceType"   to booking.serviceType.name,
                "machineId"     to booking.machineId,
                "machineName"   to booking.machineName,
                "studentName"   to booking.studentName,
                "roomNumber"    to booking.roomNumber,
                "date"          to booking.date,
                "timeSlot"      to booking.timeSlot,
                "status"        to booking.status.name,
                "packageType"   to booking.packageType,
                "clothesCount"  to booking.clothesCount,
                "totalAmount"   to booking.totalAmount,
                "paymentMethod" to booking.paymentMethod.name,
                "paymentStatus" to booking.paymentStatus.name,
                "instructions"  to booking.instructions,
                "createdAt"     to booking.createdAt
            )
            FirebaseFirestore.getInstance()
                .collection("bookings")
                .document(docId)
                .set(data)
                .awaitTask()
            Log.d(TAG, "Synced booking $docId to Cloud Firestore")
        } catch (e: Exception) {
            Log.e(TAG, "Cloud sync booking failed: ${e.message}")
        }
    }

    suspend fun cancelBookingInCloud(bookingId: Int) {
        val uid = getCurrentUserId() ?: return
        try {
            val docId = "${uid}_${bookingId}"
            FirebaseFirestore.getInstance()
                .collection("bookings")
                .document(docId)
                .update("status", BookingStatus.CANCELLED.name)
                .awaitTask()
            Log.d(TAG, "Cancelled booking $docId in Cloud Firestore")
        } catch (e: Exception) {
            Log.e(TAG, "Cloud cancel booking failed: ${e.message}")
        }
    }

    suspend fun fetchBookingsFromCloud(): Result<List<Booking>> {
        val uid = getCurrentUserId()
            ?: return Result.failure(IllegalStateException("Not signed in to Firebase."))
        return try {
            val querySnapshot = FirebaseFirestore.getInstance()
                .collection("bookings")
                .whereEqualTo("userId", uid)
                .get()
                .awaitTask()

            val list = querySnapshot.documents.mapNotNull { doc ->
                try {
                    Booking(
                        id            = (doc.getLong("localId") ?: 0L).toInt(),
                        serviceType   = ServiceType.valueOf(doc.getString("serviceType") ?: ServiceType.SELF_SERVICE.name),
                        machineId     = (doc.getLong("machineId") ?: 0L).toInt(),
                        machineName   = doc.getString("machineName") ?: "",
                        studentName   = doc.getString("studentName") ?: "",
                        roomNumber    = doc.getString("roomNumber") ?: "",
                        date          = doc.getString("date") ?: "",
                        timeSlot      = doc.getString("timeSlot") ?: "",
                        status        = BookingStatus.valueOf(doc.getString("status") ?: BookingStatus.UPCOMING.name),
                        packageType   = doc.getString("packageType") ?: "Self Wash",
                        clothesCount  = (doc.getLong("clothesCount") ?: 0L).toInt(),
                        totalAmount   = doc.getDouble("totalAmount") ?: 0.0,
                        paymentMethod = PaymentMethod.valueOf(doc.getString("paymentMethod") ?: PaymentMethod.CASH_ON_DELIVERY.name),
                        paymentStatus = PaymentStatus.valueOf(doc.getString("paymentStatus") ?: PaymentStatus.PENDING.name),
                        instructions  = doc.getString("instructions") ?: "",
                        createdAt     = doc.getLong("createdAt") ?: System.currentTimeMillis()
                    )
                } catch (e: Exception) {
                    Log.w(TAG, "Skipping malformed cloud booking: ${e.message}")
                    null
                }
            }
            Result.success(list)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching cloud bookings: ${e.message}")
            Result.failure(e)
        }
    }

    fun signOut() {
        if (isConfigured()) {
            FirebaseAuth.getInstance().signOut()
        }
    }

    suspend fun deleteAccount(): Result<Unit> {
        if (!isConfigured()) return Result.success(Unit)
        val user = FirebaseAuth.getInstance().currentUser ?: return Result.success(Unit)
        return try {
            val uid = user.uid
            val db = FirebaseFirestore.getInstance()
            val bookingDocs = db.collection("bookings")
                .whereEqualTo("userId", uid)
                .get()
                .awaitTask()
            bookingDocs.documents.forEach { doc ->
                doc.reference.delete().awaitTask()
            }
            db.collection("users").document(uid).delete().awaitTask()
            user.delete().awaitTask()
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Account deletion failed: ${e.message}")
            Result.failure(e)
        }
    }

    private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result ->
            if (cont.isActive) cont.resume(result)
        }
        addOnFailureListener { exception ->
            if (cont.isActive) cont.resumeWithException(exception)
        }
        addOnCanceledListener {
            cont.cancel()
        }
    }
}
