package com.example.laundryslot.chatbot

import com.example.laundryslot.data.Booking
import com.example.laundryslot.data.Machine
import com.example.laundryslot.data.MachineStatus
import com.example.laundryslot.data.ServiceType
import com.example.laundryslot.viewmodel.LaundryPackage

enum class ChatAction {
    NONE,
    OPEN_BOOKING,
    VIEW_MACHINES,
    VIEW_BOOKINGS
}

data class ChatMessage(
    val id: Long,
    val text: String,
    val isFromUser: Boolean,
    val timestamp: String,
    val action: ChatAction = ChatAction.NONE
)

data class ChatbotContext(
    val studentName: String,
    val hostelName: String,
    val roomNumber: String,
    val machines: List<Machine>,
    val upcomingBookings: List<Booking>,
    val pastBookingsCount: Int,
    val packages: List<LaundryPackage>,
    val selfWashSlots: List<String>,
    val fullServiceSlots: List<String>
)

data class ChatbotReply(
    val text: String,
    val action: ChatAction = ChatAction.NONE
)

object LaundryChatbot {

    val suggestedPrompts = listOf(
        "Available machines?",
        "My upcoming booking",
        "Price for 10 clothes",
        "Coffee stain tip",
        "Peak hours & timings",
        "How to book a slot?",
        "Laundry room info"
    )

    fun welcomeMessage(studentName: String): String {
        val firstName = studentName.trim().split(" ").firstOrNull()?.ifBlank { "there" } ?: "there"
        return "Hi $firstName! I'm LaundryBot.\n\n" +
            "Ask me about live machine availability, your bookings, Wash + Iron prices, time slots, or how to cancel an order."
    }

    fun generateReply(rawQuery: String, context: ChatbotContext): ChatbotReply {
        val query = rawQuery.trim().lowercase()
        if (query.isBlank()) {
            return ChatbotReply("Please type a question or tap one of the quick suggestions below.")
        }

        return when {
            query.containsAny("cancel", "refund", "delete booking", "remove booking") ->
                cancelReply(context)

            query.containsAny("my booking", "upcoming", "order status", "schedule", "reserved", "history", "next booking") ->
                bookingsReply(context)

            query.containsAny("machine ", "available", "free", "occupied", "maintenance", "washer", "status") ->
                machinesReply(context)

            query.containsAny("price", "cost", "rate", "package", "iron", "fold", "upi", "pay", "wallet", "fee", "charge", "cloth", "clothes", "kitna") ->
                pricingReply(query, context)

            query.containsAny("stain", "coffee", "tea", "ink", "oil", "grease", "haldi", "curry", "blood", "jeans", "white", "wool", "hoodie", "shrink", "detergent") ->
                careAndStainReply(query)

            query.containsAny("how to book", "book a slot", "how do i book", "reserve", "book now", "steps") ->
                howToBookReply()

            query.containsAny("time", "slot", "hour", "peak", "open", "close", "timing", "when") ->
                timingsReply(context)

            query.containsAny("where", "room", "location", "wing", "floor", "hostel", "contact", "warden", "phone") ->
                laundryRoomInfoReply(context)

            query.containsAny("profile", "sync", "firebase", "cloud", "account", "logout", "edit") ->
                profileReply(context)

            query.containsAny("hello", "hi", "hey", "help", "what can you do", "menu", "start") ->
                ChatbotReply(
                    text = welcomeMessage(context.studentName) +
                        "\n\nYou can ask about:\n" +
                        "• Live machine availability\n" +
                        "• Your upcoming & past bookings\n" +
                        "• Package rates & payment options\n" +
                        "• Time slots, peak hours & room info"
                )

            else ->
                ChatbotReply(
                    text = "I didn't quite catch that. Try asking about:\n" +
                        "• \"Available machines?\"\n" +
                        "• \"My upcoming booking\"\n" +
                        "• \"Wash & Iron pricing\"\n" +
                        "• \"Peak hours & timings\"\n" +
                        "• \"How to book a slot?\"\n" +
                        "• \"Laundry room info\""
                )
        }
    }

    private fun machinesReply(context: ChatbotContext): ChatbotReply {
        val machines = context.machines
        if (machines.isEmpty()) {
            return ChatbotReply(
                text = "Machine data is still loading. Open the Machines tab to view live status.",
                action = ChatAction.VIEW_MACHINES
            )
        }

        val available = machines.filter { it.status == MachineStatus.AVAILABLE }
        val occupied = machines.filter { it.status == MachineStatus.OCCUPIED }
        val maintenance = machines.filter { it.status == MachineStatus.MAINTENANCE }

        val sb = StringBuilder()
        sb.append("Live Machine Summary (${machines.size} total):\n")
        sb.append("• Available: ${available.size}\n")
        sb.append("• Occupied: ${occupied.size}\n")
        sb.append("• Under Maintenance: ${maintenance.size}\n")

        if (available.isNotEmpty()) {
            sb.append("\nReady to book:\n")
            available.forEach { m ->
                sb.append("• ${m.name} — ${m.location} (${m.capacity})\n")
            }
        } else {
            sb.append("\nAll machines are currently busy. You can still reserve a future slot or book Wash + Iron full service.")
        }

        return ChatbotReply(
            text = sb.toString().trim(),
            action = if (available.isNotEmpty()) ChatAction.OPEN_BOOKING else ChatAction.VIEW_MACHINES
        )
    }

    private fun bookingsReply(context: ChatbotContext): ChatbotReply {
        val upcoming = context.upcomingBookings
        if (upcoming.isEmpty()) {
            val pastNote = if (context.pastBookingsCount > 0) {
                " You have ${context.pastBookingsCount} past booking(s) in My Bookings."
            } else {
                ""
            }
            return ChatbotReply(
                text = "You have no upcoming bookings right now.$pastNote\n\nWould you like to book a self-wash slot or Wash + Iron pickup?",
                action = ChatAction.OPEN_BOOKING
            )
        }

        val sb = StringBuilder("You have ${upcoming.size} upcoming booking(s):\n\n")
        upcoming.take(3).forEachIndexed { idx, booking ->
            val title = if (booking.serviceType == ServiceType.FULL_SERVICE) {
                "${booking.packageType} (${booking.clothesCount} clothes • ₹${booking.totalAmount.toInt()})"
            } else {
                "${booking.machineName} (Self-Wash • Free)"
            }
            sb.append("${idx + 1}. $title\n")
            sb.append("   ${booking.date} • ${booking.timeSlot}\n")
        }
        if (upcoming.size > 3) {
            sb.append("\n...and ${upcoming.size - 3} more in My Bookings.")
        }

        return ChatbotReply(
            text = sb.toString().trim(),
            action = ChatAction.VIEW_BOOKINGS
        )
    }

    private fun pricingReply(query: String, context: ChatbotContext): ChatbotReply {
        val count = Regex("\\d+").find(query)?.value?.toIntOrNull()?.coerceIn(1, 50)
        val sb = StringBuilder()
        if (count != null) {
            sb.append("Estimated Bill for $count Clothes:\n\n")
            context.packages.forEach { pkg ->
                val total = (pkg.pricePerCloth * count).toInt()
                sb.append("• ${pkg.name}: ₹$total (₹${pkg.pricePerCloth.toInt()}/cloth • ${pkg.estimatedTime})\n")
            }
        } else {
            sb.append("Laundry Packages & Pricing:\n\n")
            sb.append("• Self-Service Machine Slot: FREE (1-hour wash slot)\n")
            context.packages.forEach { pkg ->
                sb.append("• ${pkg.name}: ₹${pkg.pricePerCloth.toInt()}/cloth (${pkg.estimatedTime})\n")
            }
            sb.append("\nTip: Ask 'price for 12 clothes' to calculate your exact bill!\n")
        }
        sb.append("\nAccepted Payment Methods:\n")
        sb.append("• UPI (GPay / PhonePe / Paytm / BHIM)\n")
        sb.append("• Hostel Student ID Wallet\n")
        sb.append("• Cash on Delivery / Pay at Desk")

        return ChatbotReply(
            text = sb.toString().trim(),
            action = ChatAction.OPEN_BOOKING
        )
    }

    private fun careAndStainReply(query: String): ChatbotReply {
        val replyText = when {
            query.containsAny("coffee", "tea") ->
                "Coffee / Tea Stain Tip:\n• Rinse from the back immediately with cold water.\n• Rub liquid detergent gently, soak 15 mins, then wash cold (never use hot water first)."
            query.containsAny("oil", "grease", "haldi", "curry") ->
                "Oil / Curry Stain Tip:\n• Blot excess oil with tissue.\n• Apply liquid dish soap for 10–15 mins before washing in warm water."
            query.contains("ink") ->
                "Ink Stain Tip:\n• Place a tissue under the fabric and dab gently with rubbing alcohol or hand sanitizer, then wash normally."
            query.contains("blood") ->
                "Blood Stain Tip:\n• Soak and rinse strictly in cold water with mild soap before machine washing."
            query.contains("white") ->
                "Whites Care:\n• Wash whites separately in warm water and add 1–2 tbsp baking soda to keep brightness."
            query.containsAny("jeans", "wool", "hoodie", "shrink") ->
                "Denim & Woolens Care:\n• Turn jeans and hoodies inside out and wash cold.\n• Dry woolens flat on a towel to avoid stretching."
            else ->
                "Smart Wash Tips:\n• Separate lights, darks, and towels.\n• Don't overload the drum (~3/4 full max) and treat stains before tumble drying."
        }
        return ChatbotReply(text = replyText)
    }

    private fun timingsReply(context: ChatbotContext): ChatbotReply {
        val firstSelf = context.selfWashSlots.firstOrNull() ?: "06:00 - 07:00"
        val lastSelf = context.selfWashSlots.lastOrNull() ?: "20:00 - 21:00"
        val pickupList = context.fullServiceSlots.joinToString("\n") { "• $it" }

        return ChatbotReply(
            text = "Laundry Room Hours: 6:00 AM – 9:00 PM (Daily)\n\n" +
                "Self-Wash Slots (${context.selfWashSlots.size} slots): $firstSelf to $lastSelf\n" +
                "Full-Service Pickup Windows:\n$pickupList\n\n" +
                "Peak Hours: 7:00–9:00 AM & 7:00–9:00 PM. Book a day ahead to avoid queues!"
        )
    }

    private fun howToBookReply(): ChatbotReply {
        return ChatbotReply(
            text = "How to book in LaundrySlot:\n\n" +
                "1. Open the Book tab.\n" +
                "2. Choose Wash + Iron (full service) or Self Wash (machine slot).\n" +
                "3. For Self Wash: pick an available machine, date, and 1-hour slot.\n" +
                "4. For Wash + Iron: pick a package, garment count, pickup slot, and payment method.\n" +
                "5. Confirm — your booking appears immediately in My Bookings.",
            action = ChatAction.OPEN_BOOKING
        )
    }

    private fun cancelReply(context: ChatbotContext): ChatbotReply {
        val countNote = if (context.upcomingBookings.isNotEmpty()) {
            "You currently have ${context.upcomingBookings.size} upcoming booking(s). "
        } else {
            ""
        }
        return ChatbotReply(
            text = "${countNote}To cancel a booking:\n" +
                "1. Open the My Bookings tab.\n" +
                "2. Tap Cancel on the upcoming booking.\n" +
                "3. Confirm cancellation — paid UPI/Wallet orders show instant refund status, and the slot is freed immediately.",
            action = ChatAction.VIEW_BOOKINGS
        )
    }

    private fun laundryRoomInfoReply(context: ChatbotContext): ChatbotReply {
        return ChatbotReply(
            text = "Laundry Room Information:\n" +
                "• Location: LPU BH-1 (Ground Floor Wing A & Room B, First Floor Wing C)\n" +
                "• Hours: 6:00 AM – 9:00 PM (Daily)\n" +
                "• Total Machines: ${context.machines.size.coerceAtLeast(5)}\n" +
                "• Warden Office Contact: +91 98765 43210\n\n" +
                "Your Profile: ${context.hostelName}, Room ${context.roomNumber}."
        )
    }

    private fun profileReply(context: ChatbotContext): ChatbotReply {
        return ChatbotReply(
            text = "You're signed in as ${context.studentName} (${context.hostelName}, Room ${context.roomNumber}).\n\n" +
                "Visit the Profile tab to edit your hostel/room details, sync bookings to Firebase Firestore, or sign out."
        )
    }

    private fun String.containsAny(vararg keywords: String): Boolean =
        keywords.any { this.contains(it) }
}
