package com.example.laundryslot

import com.example.laundryslot.chatbot.ChatAction
import com.example.laundryslot.chatbot.ChatbotContext
import com.example.laundryslot.chatbot.LaundryChatbot
import com.example.laundryslot.data.Booking
import com.example.laundryslot.data.BookingStatus
import com.example.laundryslot.data.Machine
import com.example.laundryslot.data.MachineStatus
import com.example.laundryslot.data.ServiceType
import com.example.laundryslot.navigation.Screen
import com.example.laundryslot.navigation.bottomNavScreens
import com.example.laundryslot.viewmodel.LaundryPackage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LaundryChatbotTest {

    private fun sampleContext(
        upcomingBookings: List<Booking> = emptyList()
    ) = ChatbotContext(
        studentName = "Rahul Sharma",
        hostelName = "LPU BH-1",
        roomNumber = "204",
        machines = listOf(
            Machine(id = 1, name = "Machine 1", location = "Ground Floor - Room A", status = MachineStatus.AVAILABLE, capacity = "7 kg"),
            Machine(id = 2, name = "Machine 2", location = "Ground Floor - Room B", status = MachineStatus.OCCUPIED, capacity = "9 kg"),
            Machine(id = 3, name = "Machine 3", location = "First Floor - Room C", status = MachineStatus.MAINTENANCE, capacity = "9 kg")
        ),
        upcomingBookings = upcomingBookings,
        pastBookingsCount = 1,
        packages = listOf(
            LaundryPackage("wash_iron", "Wash & Steam Iron", "Complete wash", 15.0, "Next day delivery"),
            LaundryPackage("iron_only", "Steam Iron Only", "Steam press", 8.0, "Same day delivery")
        ),
        selfWashSlots = listOf("06:00 - 07:00", "20:00 - 21:00"),
        fullServiceSlots = listOf("Morning Pickup (07:00 - 09:00)")
    )

    @Test
    fun `bottomNavScreens contains Chatbot and excludes location route`() {
        assertTrue(bottomNavScreens.contains(Screen.Chatbot))
        assertFalse(bottomNavScreens.any { it.route.equals("location", ignoreCase = true) })
        assertEquals(6, bottomNavScreens.size)
    }

    @Test
    fun `machines query reports live availability and open booking action`() {
        val reply = LaundryChatbot.generateReply("Available machines?", sampleContext())

        assertTrue(reply.text.contains("Available: 1"))
        assertTrue(reply.text.contains("Occupied: 1"))
        assertTrue(reply.text.contains("Under Maintenance: 1"))
        assertTrue(reply.text.contains("Machine 1"))
        assertEquals(ChatAction.OPEN_BOOKING, reply.action)
    }

    @Test
    fun `bookings query lists upcoming booking when present`() {
        val booking = Booking(
            id = 1,
            serviceType = ServiceType.FULL_SERVICE,
            studentName = "Rahul Sharma",
            roomNumber = "204",
            date = "02/12/2026",
            timeSlot = "Morning Pickup (07:00 - 09:00)",
            status = BookingStatus.UPCOMING,
            packageType = "Wash & Steam Iron",
            clothesCount = 10,
            totalAmount = 150.0
        )

        val reply = LaundryChatbot.generateReply("My upcoming booking", sampleContext(listOf(booking)))

        assertTrue(reply.text.contains("1 upcoming booking"))
        assertTrue(reply.text.contains("Wash & Steam Iron"))
        assertTrue(reply.text.contains("150"))
        assertEquals(ChatAction.VIEW_BOOKINGS, reply.action)
    }

    @Test
    fun `bookings query offers booking action when none exist`() {
        val reply = LaundryChatbot.generateReply("My upcoming booking", sampleContext())

        assertTrue(reply.text.contains("no upcoming bookings"))
        assertEquals(ChatAction.OPEN_BOOKING, reply.action)
    }

    @Test
    fun `pricing query lists packages and payment methods`() {
        val reply = LaundryChatbot.generateReply("Wash & Iron pricing", sampleContext())

        assertTrue(reply.text.contains("Wash & Steam Iron"))
        assertTrue(reply.text.contains("₹15/cloth"))
        assertTrue(reply.text.contains("UPI"))
        assertEquals(ChatAction.OPEN_BOOKING, reply.action)
    }

    @Test
    fun `timings query mentions hours and peak times`() {
        val reply = LaundryChatbot.generateReply("Peak hours & timings", sampleContext())

        assertTrue(reply.text.contains("6:00 AM"))
        assertTrue(reply.text.contains("Peak Hours"))
        assertEquals(ChatAction.NONE, reply.action)
    }

    @Test
    fun `cancel query points to My Bookings`() {
        val reply = LaundryChatbot.generateReply("Cancel a booking", sampleContext())

        assertTrue(reply.text.contains("My Bookings"))
        assertEquals(ChatAction.VIEW_BOOKINGS, reply.action)
    }

    @Test
    fun `unknown query returns helpful fallback suggestions`() {
        val reply = LaundryChatbot.generateReply("xyzzy quantum", sampleContext())

        assertTrue(reply.text.contains("Available machines?"))
        assertEquals(ChatAction.NONE, reply.action)
    }
}
