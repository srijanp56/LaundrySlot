package com.example.laundryslot.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.example.laundryslot.BuildConfig
import com.example.laundryslot.chatbot.ChatMessage
import com.example.laundryslot.chatbot.ChatbotContext
import com.example.laundryslot.chatbot.GeminiChatService
import com.example.laundryslot.chatbot.LaundryChatbot
import com.example.laundryslot.data.Booking
import com.example.laundryslot.data.BookingStatus
import com.example.laundryslot.data.CloudUserProfile
import com.example.laundryslot.data.FirebaseManager
import com.example.laundryslot.data.LaundryDatabase
import com.example.laundryslot.data.LaundryRepository
import com.example.laundryslot.data.Machine
import com.example.laundryslot.data.MachineStatus
import com.example.laundryslot.data.PaymentMethod
import com.example.laundryslot.data.PaymentStatus
import com.example.laundryslot.data.ServiceType
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val TAG = "LaundryViewModel"

data class LaundryPackage(
    val id: String,
    val name: String,
    val description: String,
    val pricePerCloth: Double,
    val estimatedTime: String
)

class LaundryViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle
) : AndroidViewModel(application) {

    private val repository: LaundryRepository
    private val firebaseManager = FirebaseManager(application)
    private val geminiChatService = GeminiChatService(
        apiKey = BuildConfig.GEMINI_API_KEY,
        primaryModel = BuildConfig.GEMINI_MODEL
    )

    val isFirebaseConfigured: Boolean
        get() = firebaseManager.isConfigured()

    val isGeminiEnabled: Boolean
        get() = geminiChatService.isConfigured

    init {
        val dao = LaundryDatabase.getDatabase(application).laundryDao()
        repository = LaundryRepository(dao)

        viewModelScope.launch {
            try {
                repository.ensureMachinesSeeded()
                val today = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date())
                repository.markPastBookingsCompleted(today)

                val uid = firebaseManager.getCurrentUserId()
                if (uid != null) {
                    _isLoggedIn.update { true }
                    savedStateHandle["isLoggedIn"] = true
                    firebaseManager.fetchUserProfile(uid)?.let { profile ->
                        applyProfileLocally(profile)
                    }
                    _cloudSyncStatus.update { "Synced with Firebase" }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error during startup sync: ${e.message}")
            }
        }
    }

    val machines: StateFlow<List<Machine>> = repository.allMachines
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val availableCount: StateFlow<Int> = repository.availableCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val occupiedCount: StateFlow<Int> = repository.occupiedCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val totalMachineCount: StateFlow<Int> = repository.totalMachineCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val upcomingBookings: StateFlow<List<Booking>> = repository.upcomingBookings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pastBookings: StateFlow<List<Booking>> = repository.pastBookings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val nextUpcomingBooking: StateFlow<Booking?> = repository.nextUpcomingBooking
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _selectedMachineId = MutableStateFlow<Int?>(
        savedStateHandle.get("selectedMachineId")
    )
    val selectedMachineId: StateFlow<Int?> = _selectedMachineId.asStateFlow()

    private val _selectedDate = MutableStateFlow(
        savedStateHandle.get("selectedDate") ?: ""
    )
    val selectedDate: StateFlow<String> = _selectedDate.asStateFlow()

    private val _selectedTimeSlot = MutableStateFlow(
        savedStateHandle.get("selectedTimeSlot") ?: ""
    )
    val selectedTimeSlot: StateFlow<String> = _selectedTimeSlot.asStateFlow()

    val availablePackages = listOf(
        LaundryPackage(
            id = "wash_iron",
            name = "Wash & Steam Iron",
            description = "Complete wash, tumble dry & crisp steam iron",
            pricePerCloth = 15.0,
            estimatedTime = "Next day delivery"
        ),
        LaundryPackage(
            id = "iron_only",
            name = "Steam Iron Only",
            description = "Heavy steam press & hanger fold",
            pricePerCloth = 8.0,
            estimatedTime = "Same day delivery (4 hrs)"
        ),
        LaundryPackage(
            id = "wash_fold",
            name = "Wash & Fold Only",
            description = "Gentle wash, fragrance softener & neatly folded",
            pricePerCloth = 10.0,
            estimatedTime = "Next day delivery"
        )
    )

    private val _selectedPackage = MutableStateFlow(availablePackages[0])
    val selectedPackage: StateFlow<LaundryPackage> = _selectedPackage.asStateFlow()

    private val _clothesCount = MutableStateFlow(10)
    val clothesCount: StateFlow<Int> = _clothesCount.asStateFlow()

    private val _selectedPaymentMethod = MutableStateFlow(PaymentMethod.UPI)
    val selectedPaymentMethod: StateFlow<PaymentMethod> = _selectedPaymentMethod.asStateFlow()

    private val _instructions = MutableStateFlow("")
    val instructions: StateFlow<String> = _instructions.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _uiEvent = MutableSharedFlow<UiEvent>()
    val uiEvent = _uiEvent.asSharedFlow()

    private val _isLoggedIn = MutableStateFlow(
        (savedStateHandle.get<Boolean>("isLoggedIn") ?: false) || firebaseManager.isSignedIn()
    )
    val isLoggedIn: StateFlow<Boolean> = _isLoggedIn.asStateFlow()

    private val _studentEmail = MutableStateFlow(
        savedStateHandle.get<String>("studentEmail") ?: firebaseManager.getCurrentUserEmail() ?: ""
    )
    val studentEmail: StateFlow<String> = _studentEmail.asStateFlow()

    private val _cloudSyncStatus = MutableStateFlow(
        if (firebaseManager.isConfigured()) "Cloud Ready" else "Local Room DB (Offline)"
    )
    val cloudSyncStatus: StateFlow<String> = _cloudSyncStatus.asStateFlow()

    private val _studentRollNumber = MutableStateFlow(
        savedStateHandle.get("rollNumber") ?: "12204567"
    )
    val studentRollNumber: StateFlow<String> = _studentRollNumber.asStateFlow()

    private val _studentName = MutableStateFlow(
        savedStateHandle.get("studentName") ?: "Rahul Sharma"
    )
    val studentName: StateFlow<String> = _studentName.asStateFlow()

    private val _hostelName = MutableStateFlow(
        savedStateHandle.get("hostelName") ?: "LPU BH-1"
    )
    val hostelName: StateFlow<String> = _hostelName.asStateFlow()

    private val _roomNumber = MutableStateFlow(
        savedStateHandle.get("roomNumber") ?: "204"
    )
    val roomNumber: StateFlow<String> = _roomNumber.asStateFlow()

    private val chatTimeFormat = SimpleDateFormat("hh:mm a", Locale.getDefault())
    private var nextChatId = 1L

    private val _chatMessages = MutableStateFlow(
        listOf(
            ChatMessage(
                id = 0L,
                text = LaundryChatbot.welcomeMessage(_studentName.value),
                isFromUser = false,
                timestamp = chatTimeFormat.format(Date())
            )
        )
    )
    val chatMessages: StateFlow<List<ChatMessage>> = _chatMessages.asStateFlow()

    private val _isChatLoading = MutableStateFlow(false)
    val isChatLoading: StateFlow<Boolean> = _isChatLoading.asStateFlow()

    private fun applyProfileLocally(profile: CloudUserProfile) {
        if (profile.name.isNotBlank()) {
            _studentName.update { profile.name }
            savedStateHandle["studentName"] = profile.name
        }
        if (profile.rollNumber.isNotBlank()) {
            _studentRollNumber.update { profile.rollNumber }
            savedStateHandle["rollNumber"] = profile.rollNumber
        }
        if (profile.hostelName.isNotBlank()) {
            _hostelName.update { profile.hostelName }
            savedStateHandle["hostelName"] = profile.hostelName
        }
        if (profile.roomNumber.isNotBlank()) {
            _roomNumber.update { profile.roomNumber }
            savedStateHandle["roomNumber"] = profile.roomNumber
        }
        if (profile.email.isNotBlank()) {
            _studentEmail.update { profile.email }
            savedStateHandle["studentEmail"] = profile.email
        }
    }

    fun authenticate(
        email: String,
        password: String,
        name: String,
        roll: String,
        hostel: String,
        room: String,
        isSignUp: Boolean,
        onSuccess: () -> Unit
    ) {

        if (firebaseManager.isConfigured()) {
            if (email.isBlank() || !email.contains("@")) {
                notifyError("Please enter a valid email address.")
                return
            }
            if (password.length < 6) {
                notifyError("Password must be at least 6 characters.")
                return
            }
            if (isSignUp && (name.isBlank() || roll.isBlank() || room.isBlank())) {
                notifyError("Please fill Name, Reg. No., and Room No. to register.")
                return
            }

            viewModelScope.launch {
                _isLoading.update { true }
                try {
                    val result = if (isSignUp) {
                        firebaseManager.signUp(
                            email = email,
                            password = password,
                            name = name,
                            rollNumber = roll,
                            hostelName = hostel,
                            roomNumber = room
                        )
                    } else {
                        firebaseManager.signIn(email = email, password = password)
                    }

                    result.onSuccess { profile ->
                        applyProfileLocally(profile)
                        _isLoggedIn.update { true }
                        savedStateHandle["isLoggedIn"] = true
                        _cloudSyncStatus.update { "Synced with Firebase" }
                        syncCloudStorageInternal(showToast = false)
                        _uiEvent.emit(
                            UiEvent.ShowMessage(
                                if (isSignUp) "Account created & synced to Firebase!"
                                else "Signed in as ${profile.email}"
                            )
                        )
                        onSuccess()
                    }.onFailure { err ->
                        _uiEvent.emit(UiEvent.ShowError(err.localizedMessage ?: "Authentication failed."))
                    }
                } finally {
                    _isLoading.update { false }
                }
            }
            return
        }

        if (name.isBlank() || roll.isBlank() || room.isBlank()) {
            notifyError("Please fill Name, Reg. No., and Room No.")
            return
        }
        _studentName.update { name.trim() }
        _studentRollNumber.update { roll.trim() }
        _hostelName.update { if (hostel.isBlank()) "LPU BH-1" else hostel.trim() }
        _roomNumber.update { room.trim() }
        _studentEmail.update { email.trim() }
        _isLoggedIn.update { true }

        savedStateHandle["studentName"] = name.trim()
        savedStateHandle["rollNumber"] = roll.trim()
        savedStateHandle["hostelName"] = if (hostel.isBlank()) "LPU BH-1" else hostel.trim()
        savedStateHandle["roomNumber"] = room.trim()
        savedStateHandle["studentEmail"] = email.trim()
        savedStateHandle["isLoggedIn"] = true

        viewModelScope.launch {
            _uiEvent.emit(UiEvent.ShowMessage("Welcome, ${name.trim().split(" ").first()}! (Offline Room Mode)"))
        }
        onSuccess()
    }

    fun syncWithCloud() {
        if (!firebaseManager.isConfigured() || !firebaseManager.isSignedIn()) {
            notifyError("Add app/google-services.json and sign in with Firebase to sync.")
            return
        }
        viewModelScope.launch {
            _isLoading.update { true }
            try {
                syncCloudStorageInternal(showToast = true)
            } finally {
                _isLoading.update { false }
            }
        }
    }

    private suspend fun syncCloudStorageInternal(showToast: Boolean) {
        val uid = firebaseManager.getCurrentUserId() ?: return

        val localBookings = repository.allBookings.first()
        localBookings.forEach { booking ->
            firebaseManager.syncBookingToCloud(booking, booking.id.toLong())
        }

        val cloudResult = firebaseManager.fetchBookingsFromCloud()
        cloudResult.onSuccess { cloudList ->
            val existingKeys = localBookings.map { "${it.date}_${it.timeSlot}_${it.packageType}" }.toSet()
            var imported = 0
            cloudList.forEach { cloudBooking ->
                val key = "${cloudBooking.date}_${cloudBooking.timeSlot}_${cloudBooking.packageType}"
                if (key !in existingKeys) {
                    repository.insertBooking(cloudBooking.copy(id = 0))
                    imported++
                }
            }
            _cloudSyncStatus.update { "Synced (${localBookings.size + imported} bookings)" }
            if (showToast) {
                _uiEvent.emit(UiEvent.ShowMessage("Cloud storage synced! (${localBookings.size} uploaded, $imported restored)"))
            }
        }.onFailure { err ->
            _cloudSyncStatus.update { "Sync failed" }
            if (showToast) {
                _uiEvent.emit(UiEvent.ShowError("Cloud sync error: ${err.localizedMessage}"))
            }
        }
    }

    fun logout() {
        firebaseManager.signOut()
        _isLoggedIn.update { false }
        savedStateHandle["isLoggedIn"] = false
        viewModelScope.launch {
            _uiEvent.emit(UiEvent.ShowMessage("Logged out successfully."))
        }
    }

    fun deleteAccount(onDeleted: () -> Unit) {
        viewModelScope.launch {
            _isLoading.update { true }
            try {
                val cloudResult = firebaseManager.deleteAccount()
                cloudResult.onFailure { err ->
                    _uiEvent.emit(
                        UiEvent.ShowError(
                            err.localizedMessage ?: "Please sign in again before deleting your account."
                        )
                    )
                    return@launch
                }
                repository.deleteAllBookings()
                clearBookingForm()
                _studentEmail.update { "" }
                _isLoggedIn.update { false }
                savedStateHandle["isLoggedIn"] = false
                savedStateHandle.remove<String>("studentEmail")
                _uiEvent.emit(UiEvent.ShowMessage("Account and all bookings deleted."))
                onDeleted()
            } finally {
                _isLoading.update { false }
            }
        }
    }

    fun selectMachine(machineId: Int) {
        _selectedMachineId.update { machineId }
        savedStateHandle["selectedMachineId"] = machineId
        Log.d(TAG, "Machine selected: $machineId")
    }

    fun selectDate(date: String) {
        _selectedDate.update { date }
        savedStateHandle["selectedDate"] = date
    }

    fun selectTimeSlot(slot: String) {
        _selectedTimeSlot.update { slot }
        savedStateHandle["selectedTimeSlot"] = slot
    }

    fun selectPackage(pkg: LaundryPackage) {
        _selectedPackage.update { pkg }
    }

    fun setClothesCount(count: Int) {
        if (count in 1..50) {
            _clothesCount.update { count }
        }
    }

    fun setPaymentMethod(method: PaymentMethod) {
        _selectedPaymentMethod.update { method }
    }

    fun setInstructions(notes: String) {
        _instructions.update { notes }
    }

    fun notifyError(message: String) {
        viewModelScope.launch {
            _uiEvent.emit(UiEvent.ShowError(message))
        }
    }

    fun createBooking() {
        val machineId = _selectedMachineId.value
        val date      = _selectedDate.value
        val timeSlot  = _selectedTimeSlot.value

        if (machineId == null || date.isBlank() || timeSlot.isBlank()) {
            viewModelScope.launch {
                _uiEvent.emit(UiEvent.ShowError("Please select a machine, date and time slot."))
            }
            return
        }

        val machine = machines.value.find { it.id == machineId }
        if (machine == null) {
            viewModelScope.launch {
                _uiEvent.emit(UiEvent.ShowError("Selected machine not found."))
            }
            return
        }

        if (machine.status == MachineStatus.MAINTENANCE) {
            viewModelScope.launch {
                _uiEvent.emit(UiEvent.ShowError("This machine is under maintenance."))
            }
            return
        }

        viewModelScope.launch {
            _isLoading.update { true }
            try {
                val available = repository.isSlotAvailable(machineId, date, timeSlot)
                if (!available) {
                    _uiEvent.emit(UiEvent.ShowError("This slot is already booked. Please choose another."))
                    return@launch
                }

                val booking = Booking(
                    serviceType = ServiceType.SELF_SERVICE,
                    machineId   = machineId,
                    machineName = machine.name,
                    studentName = _studentName.value,
                    roomNumber  = _roomNumber.value,
                    date        = date,
                    timeSlot    = timeSlot,
                    status      = BookingStatus.UPCOMING,
                    packageType = "Self Wash Slot",
                    totalAmount = 0.0,
                    paymentStatus = PaymentStatus.PAID
                )

                val insertedId = repository.insertBooking(booking)
                if (firebaseManager.isSignedIn()) {
                    firebaseManager.syncBookingToCloud(booking, insertedId)
                }
                clearBookingForm()
                _uiEvent.emit(UiEvent.BookingSuccess("Slot confirmed for $date, $timeSlot"))
                Log.d(TAG, "Self-service booking created: $date $timeSlot for machine $machineId")

            } catch (e: Exception) {
                Log.e(TAG, "Error creating booking: ${e.message}")
                _uiEvent.emit(UiEvent.ShowError("Failed to create booking. Try again."))
            } finally {
                _isLoading.update { false }
            }
        }
    }

    fun createFullServiceBooking(
        pickupDate: String,
        timeSlot: String,
        simulatedPaymentSuccess: Boolean = true
    ) {
        if (pickupDate.isBlank() || timeSlot.isBlank()) {
            viewModelScope.launch {
                _uiEvent.emit(UiEvent.ShowError("Please select pickup date and time."))
            }
            return
        }

        val pkg = _selectedPackage.value
        val count = _clothesCount.value
        val total = pkg.pricePerCloth * count
        val method = _selectedPaymentMethod.value
        val paymentStatus = if (method == PaymentMethod.CASH_ON_DELIVERY) PaymentStatus.PENDING else PaymentStatus.PAID

        viewModelScope.launch {
            _isLoading.update { true }
            try {
                val booking = Booking(
                    serviceType   = ServiceType.FULL_SERVICE,
                    machineId     = 0,
                    machineName   = "Hostel Laundry Staff",
                    studentName   = _studentName.value,
                    roomNumber    = _roomNumber.value,
                    date          = pickupDate,
                    timeSlot      = timeSlot,
                    status        = BookingStatus.UPCOMING,
                    packageType   = pkg.name,
                    clothesCount  = count,
                    totalAmount   = total,
                    paymentMethod = method,
                    paymentStatus = paymentStatus,
                    instructions  = _instructions.value.trim()
                )

                val insertedId = repository.insertBooking(booking)
                if (firebaseManager.isSignedIn()) {
                    firebaseManager.syncBookingToCloud(booking, insertedId)
                }
                clearBookingForm()
                val paymentMsg = if (method == PaymentMethod.UPI) "Paid ₹${total.toInt()} via UPI"
                                 else if (method == PaymentMethod.HOSTEL_WALLET) "Deducted ₹${total.toInt()} from Hostel Wallet"
                                 else "Pay ₹${total.toInt()} on Pickup/Delivery"

                _uiEvent.emit(UiEvent.BookingSuccess("Order Confirmed! ($paymentMsg)"))
                Log.d(TAG, "Full-service booking created: ${pkg.name}, $count clothes, total ₹$total")

            } catch (e: Exception) {
                Log.e(TAG, "Error creating full service booking: ${e.message}")
                _uiEvent.emit(UiEvent.ShowError("Failed to place order. Try again."))
            } finally {
                _isLoading.update { false }
            }
        }
    }

    fun cancelBooking(bookingId: Int) {
        viewModelScope.launch {
            try {
                repository.cancelBooking(bookingId)
                if (firebaseManager.isSignedIn()) {
                    firebaseManager.cancelBookingInCloud(bookingId)
                }
                _uiEvent.emit(UiEvent.ShowMessage("Booking cancelled successfully."))
                Log.d(TAG, "Booking $bookingId cancelled")
            } catch (e: Exception) {
                Log.e(TAG, "Error cancelling booking: ${e.message}")
                _uiEvent.emit(UiEvent.ShowError("Failed to cancel booking."))
            }
        }
    }

    fun clearBookingForm() {
        _selectedMachineId.update { null }
        _selectedDate.update { "" }
        _selectedTimeSlot.update { "" }
        _instructions.update { "" }
        savedStateHandle.remove<Int>("selectedMachineId")
        savedStateHandle.remove<String>("selectedDate")
        savedStateHandle.remove<String>("selectedTimeSlot")
    }

    fun updateProfile(name: String, hostel: String, room: String) {
        _studentName.update { name }
        _hostelName.update { hostel }
        _roomNumber.update { room }
        savedStateHandle["studentName"] = name
        savedStateHandle["hostelName"]  = hostel
        savedStateHandle["roomNumber"]  = room
        viewModelScope.launch {
            firebaseManager.getCurrentUserId()?.let { uid ->
                firebaseManager.saveUserProfile(
                    CloudUserProfile(
                        uid        = uid,
                        email      = _studentEmail.value,
                        name       = name,
                        rollNumber = _studentRollNumber.value,
                        hostelName = hostel,
                        roomNumber = room
                    )
                )
            }
            _uiEvent.emit(UiEvent.ShowMessage("Profile updated successfully."))
        }
    }

    fun getTimeSlots(): List<String> = listOf(
        "06:00 - 07:00",
        "07:00 - 08:00",
        "08:00 - 09:00",
        "09:00 - 10:00",
        "10:00 - 11:00",
        "11:00 - 12:00",
        "14:00 - 15:00",
        "15:00 - 16:00",
        "16:00 - 17:00",
        "17:00 - 18:00",
        "19:00 - 20:00",
        "20:00 - 21:00"
    )

    fun getFullServiceSlots(): List<String> = listOf(
        "Morning Pickup (07:00 - 09:00)",
        "Afternoon Pickup (12:00 - 14:00)",
        "Evening Pickup (17:00 - 19:00)",
        "Night Drop (20:00 - 21:30)"
    )

    fun sendChatMessage(rawText: String) {
        val trimmed = rawText.trim()
        if (trimmed.isBlank() || _isChatLoading.value) return

        val priorHistory = _chatMessages.value
        val now = chatTimeFormat.format(Date())
        val userMsg = ChatMessage(
            id = nextChatId++,
            text = trimmed,
            isFromUser = true,
            timestamp = now
        )
        _chatMessages.update { it + userMsg }
        _isChatLoading.update { true }

        viewModelScope.launch {
            try {
                val currentMachines = try {
                    repository.allMachines.first()
                } catch (_: Exception) {
                    machines.value
                }
                val currentUpcoming = try {
                    repository.upcomingBookings.first()
                } catch (_: Exception) {
                    upcomingBookings.value
                }
                val currentPastCount = try {
                    repository.pastBookings.first().size
                } catch (_: Exception) {
                    pastBookings.value.size
                }

                val context = ChatbotContext(
                    studentName = _studentName.value,
                    hostelName = _hostelName.value,
                    roomNumber = _roomNumber.value,
                    machines = currentMachines,
                    upcomingBookings = currentUpcoming,
                    pastBookingsCount = currentPastCount,
                    packages = availablePackages,
                    selfWashSlots = getTimeSlots(),
                    fullServiceSlots = getFullServiceSlots()
                )
                val reply = geminiChatService.generateReply(trimmed, priorHistory, context)
                val botMsg = ChatMessage(
                    id = nextChatId++,
                    text = reply.text,
                    isFromUser = false,
                    timestamp = chatTimeFormat.format(Date()),
                    action = reply.action
                )
                _chatMessages.update { it + botMsg }
            } finally {
                _isChatLoading.update { false }
            }
        }
    }

    fun clearChat() {
        _isChatLoading.update { false }
        _chatMessages.value = listOf(
            ChatMessage(
                id = nextChatId++,
                text = LaundryChatbot.welcomeMessage(_studentName.value),
                isFromUser = false,
                timestamp = chatTimeFormat.format(Date())
            )
        )
    }

    companion object {
        val Factory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
                val application    = checkNotNull(extras[APPLICATION_KEY])
                val savedStateHandle = extras.createSavedStateHandle()
                return LaundryViewModel(application, savedStateHandle) as T
            }
        }
    }
}

sealed class UiEvent {
    data class ShowMessage(val message: String) : UiEvent()
    data class ShowError(val message: String)   : UiEvent()
    data class BookingSuccess(val message: String) : UiEvent()
}
