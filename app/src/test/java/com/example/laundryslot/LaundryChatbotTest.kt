package com.example.laundryslot

import com.example.laundryslot.chatbot.ChatAction
import com.example.laundryslot.chatbot.ChatMessage
import com.example.laundryslot.chatbot.ChatbotContext
import com.example.laundryslot.chatbot.GeminiChatService
import com.example.laundryslot.chatbot.LaundryChatbot
import kotlinx.coroutines.runBlocking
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

    @Test
    fun `gemini service falls back to local chatbot when api key is blank`() = runBlocking {
        val service = GeminiChatService(apiKey = "")
        assertFalse(service.isConfigured)

        val reply = service.generateReply("Available machines?", emptyList(), sampleContext())

        assertTrue(reply.text.contains("Machine 1"))
        assertEquals(ChatAction.OPEN_BOOKING, reply.action)
    }

    @Test
    fun `gemini response parser extracts text strips markdown and parses action tag`() {
        val service = GeminiChatService(apiKey = "test-key")
        val mockJson = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      {
                        "text": "**Machine 1** is currently free on Ground Floor.\n[ACTION:OPEN_BOOKING]"
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val reply = service.parseReply("free machine?", mockJson)

        assertTrue(reply != null)
        assertEquals("Machine 1 is currently free on Ground Floor.", reply!!.text)
        assertEquals(ChatAction.OPEN_BOOKING, reply.action)
    }

    @Test
    fun `gemini request builder includes system context and escaped conversation history`() {
        val service = GeminiChatService(apiKey = "test-key")
        val history = listOf(
            ChatMessage(id = 0L, text = "Welcome", isFromUser = false, timestamp = "09:00 AM"),
            ChatMessage(id = 1L, text = "Check \"Machine 1\"\nnow", isFromUser = true, timestamp = "09:01 AM")
        )

        val payload = service.buildRequestBody("How much for 5 clothes?", history, sampleContext())

        assertTrue(payload.contains("Rahul Sharma"))
        assertTrue(payload.contains("LPU BH-1"))
        assertTrue(payload.contains("""Check \"Machine 1\"\nnow"""))
        assertTrue(payload.contains("How much for 5 clothes?"))
        assertFalse(payload.contains("Welcome"))
    }

    @Test
    fun `gemini system prompt trains model on exact app rules payment modes and limits`() {
        val service = GeminiChatService(apiKey = "test-key")

        val prompt = service.buildSystemPrompt(sampleContext())

        assertTrue(prompt.contains("1 to 50 clothes"))
        assertTrue(prompt.contains("Hinglish"))
        assertTrue(prompt.contains("lpu.bh1.laundry@okhdfcbank"))
        assertTrue(prompt.contains("My Bookings Tab"))
        assertTrue(prompt.contains("12:00-14:00 & 18:00-19:00"))
    }
}
