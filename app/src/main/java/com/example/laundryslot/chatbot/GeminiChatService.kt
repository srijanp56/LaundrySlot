package com.example.laundryslot.chatbot

import com.example.laundryslot.data.ServiceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

class GeminiChatService(
    private val apiKey: String,
    private val primaryModel: String = DEFAULT_MODEL
) {

    val isConfigured: Boolean
        get() = apiKey.isNotBlank()

    suspend fun generateReply(
        query: String,
        history: List<ChatMessage>,
        context: ChatbotContext
    ): ChatbotReply {
        val trimmed = query.trim()
        if (trimmed.isBlank()) {
            return LaundryChatbot.generateReply(trimmed, context)
        }
        if (!isConfigured) {
            return LaundryChatbot.generateReply(trimmed, context)
        }

        return withContext(Dispatchers.IO) {
            val modelsToTry = candidateModels(primaryModel)
            val requestBody = buildRequestBody(trimmed, history, context)

            for (model in modelsToTry) {
                val result = callGenerateContent(model, requestBody)
                when (result) {
                    is ApiResult.Success -> {
                        val parsed = parseReply(trimmed, result.rawJson)
                        if (parsed != null) return@withContext parsed
                    }
                    is ApiResult.TryNextModel -> continue
                    is ApiResult.Failed -> break
                }
            }

            LaundryChatbot.generateReply(trimmed, context)
        }
    }

    internal fun candidateModels(configuredModel: String): List<String> {
        val defaults = listOf("gemini-3.5-flash-lite", "gemini-3.8-flash", "gemini-flash-latest")
        val preferred = configuredModel.trim().ifBlank { DEFAULT_MODEL }
        return (listOf(preferred) + defaults).distinct()
    }

    internal fun buildSystemPrompt(context: ChatbotContext): String {
        val machineSummary = if (context.machines.isEmpty()) {
            "No machine data loaded yet."
        } else {
            context.machines.joinToString("\n") { m ->
                "- ${m.name} | Location: ${m.location} | Capacity: ${m.capacity} | Status: ${m.status.name} | Last Serviced: ${m.lastServiced}"
            }
        }

        val upcomingSummary = if (context.upcomingBookings.isEmpty()) {
            "None"
        } else {
            context.upcomingBookings.take(5).joinToString("\n") { b ->
                if (b.serviceType == ServiceType.FULL_SERVICE) {
                    "- [ID ${b.id}] ${b.packageType}, ${b.clothesCount} clothes, ₹${b.totalAmount.toInt()} (${b.paymentMethod.name} / ${b.paymentStatus.name}), ${b.date} at ${b.timeSlot}"
                } else {
                    "- [ID ${b.id}] Self-Wash on ${b.machineName} (Free), ${b.date} at ${b.timeSlot}"
                }
            }
        }

        val packageSummary = context.packages.joinToString("\n") { pkg ->
            "- ${pkg.name}: ₹${pkg.pricePerCloth.toInt()}/cloth (${pkg.estimatedTime}) — ${pkg.description}"
        }

        return """
            You are LaundryBot, the official in-app assistant of LaundrySlot (hostel laundry & machine slot booking Android app).
            Reply in the SAME language the student uses (Hinglish if they ask in Hinglish/Hindi, English if they ask in English).
            Answer ONLY using the LaundrySlot app rules, live status, slots, and pricing below. Never invent outside prices, slots, or features.
            Use plain text without markdown asterisks (** or ##). Use short bullet points with "•" and ₹ for prices.

            APP TABS & EXACT WORKFLOWS:
            - Bottom Navigation Tabs: Home, Machines, Book, My Bookings, Profile, Chatbot.
            - Machines Tab: Lists all hostel washers with live status (AVAILABLE, OCCUPIED, MAINTENANCE), floor/room location, capacity (7 kg / 9 kg), and last serviced date. Machines in MAINTENANCE cannot be booked. Tapping an active machine opens Book.
            - Book Tab -> 2 sub-tabs:
              1) Wash + Iron (Full-Service):
                 • Choose package, garment count (allowed range: 1 to 50 clothes per order), collection date (today or future), pickup window, optional special instructions, and payment mode.
                 • Accepted payment modes: UPI (GPay/PhonePe/Paytm/BHIM QR via lpu.bh1.laundry@okhdfcbank + Confirm Desk UPI Receipt -> PAID), Pay at Laundry Desk / Cash (CASH_ON_DELIVERY -> PENDING), or Hostel Student Wallet Prepaid (HOSTEL_WALLET -> PAID).
              2) Self Wash (Machine Slot — FREE ₹0):
                 • Pick a non-maintenance machine, wash date (today or future), and one 1-hour time slot.
                 • Double-booking on the same machine + date + time slot is blocked automatically.
            - My Bookings Tab:
              • Active & Upcoming tab: track upcoming slots/orders and tap Cancel to cancel anytime (frees self-wash slots immediately).
              • Past History tab: past completed/cancelled orders.
            - Profile Tab: Edit Name, Hostel, Room No.; check Firebase Cloud Sync; Sync with Cloud; Logout; or Delete Account & Data permanently.

            STUDENT LIVE PROFILE:
            - Name: ${context.studentName}
            - Hostel: ${context.hostelName}
            - Room: ${context.roomNumber}
            - Past Bookings Count: ${context.pastBookingsCount}

            LIVE WASHING MACHINES:
            $machineSummary

            STUDENT UPCOMING BOOKINGS:
            $upcomingSummary

            WASH + IRON PACKAGES & EXACT PRICING (1 to 50 clothes per order):
            $packageSummary

            SELF-WASH 1-HOUR TIME SLOTS (FREE ₹0 — note: break hours 12:00-14:00 & 18:00-19:00 have NO self-wash slots):
            ${context.selfWashSlots.joinToString(", ")}

            FULL-SERVICE PICKUP WINDOWS:
            ${context.fullServiceSlots.joinToString(", ")}

            HOSTEL LAUNDRY ROOM INFO:
            - Hostel: LPU BH-1 (Ground Floor - Room A & Room B, First Floor - Room C)
            - Laundry Room Hours: 6:00 AM - 9:00 PM daily (Peak rush: 7:00-9:00 AM & 7:00-9:00 PM)
            - Support Contact: +91 98765 43210 | srijanp56@gmail.com

            STRICT CALCULATION & ANSWER RULES:
            - If asked price for N clothes, multiply N accurately for each package (if N > 50, explain single-order max is 50 clothes).
            - If asked about a time not in Self-Wash slots (like 12 PM, 1 PM, or 6 PM), clearly state there is no Self-Wash slot then and suggest the nearest valid slot or Full-Service pickup window.
            - Be concise (under ~8 lines unless listing full packages/slots).

            End your response with exactly one tag on its own final line when relevant:
            [ACTION:OPEN_BOOKING] if user wants to book a slot/service or asked for pricing to book
            [ACTION:VIEW_MACHINES] if user is asking which machines exist or their status
            [ACTION:VIEW_BOOKINGS] if user is asking about their bookings or how to cancel
            [ACTION:NONE] otherwise
        """.trimIndent()
    }

    internal fun buildRequestBody(
        query: String,
        history: List<ChatMessage>,
        context: ChatbotContext
    ): String {
        val systemText = jsonEscape(buildSystemPrompt(context))
        val recentTurns = history
            .filter { it.id > 0L && it.text.isNotBlank() }
            .takeLast(6)

        val contentsJson = buildString {
            append("[")
            recentTurns.forEach { msg ->
                val role = if (msg.isFromUser) "user" else "model"
                append("""{"role":"$role","parts":[{"text":"${jsonEscape(msg.text)}"}]},""")
            }
            append("""{"role":"user","parts":[{"text":"${jsonEscape(query)}"}]}""")
            append("]")
        }

        return """{"systemInstruction":{"parts":[{"text":"$systemText"}]},"contents":$contentsJson,"generationConfig":{"temperature":0.4,"maxOutputTokens":1024}}"""
    }

    internal fun parseReply(query: String, rawJson: String): ChatbotReply? {
        val rawText = extractCandidateText(rawJson) ?: return null
        return formatChatbotReply(query, rawText)
    }

    internal fun extractCandidateText(rawJson: String): String? {
        val root = SimpleJsonReader(rawJson).parseValue() as? Map<*, *> ?: return null
        val candidates = root["candidates"] as? List<*> ?: return null
        val firstCandidate = candidates.firstOrNull() as? Map<*, *> ?: return null
        val content = firstCandidate["content"] as? Map<*, *> ?: return null
        val parts = content["parts"] as? List<*> ?: return null
        val joined = parts
            .mapNotNull { (it as? Map<*, *>)?.get("text") as? String }
            .joinToString("\n")
            .trim()
        return joined.ifBlank { null }
    }

    internal fun formatChatbotReply(query: String, rawText: String): ChatbotReply {
        val actionMatch = ACTION_TAG_REGEX.find(rawText)
        val parsedAction = when (actionMatch?.groupValues?.getOrNull(1)?.uppercase()) {
            "OPEN_BOOKING" -> ChatAction.OPEN_BOOKING
            "VIEW_MACHINES" -> ChatAction.VIEW_MACHINES
            "VIEW_BOOKINGS" -> ChatAction.VIEW_BOOKINGS
            "NONE" -> ChatAction.NONE
            else -> inferAction(query)
        }

        val cleanedText = rawText
            .replace(ACTION_TAG_REGEX, "")
            .replace("**", "")
            .trim()

        if (cleanedText.isBlank()) {
            return ChatbotReply(
                text = "Please try asking that again.",
                action = ChatAction.NONE
            )
        }
        return ChatbotReply(text = cleanedText, action = parsedAction)
    }

    private fun inferAction(query: String): ChatAction {
        val q = query.lowercase()
        return when {
            q.contains("cancel") || q.contains("my booking") || q.contains("upcoming") ->
                ChatAction.VIEW_BOOKINGS
            q.contains("machine") || q.contains("available") || q.contains("free") ->
                ChatAction.VIEW_MACHINES
            q.contains("book") || q.contains("price") || q.contains("package") || q.contains("iron") ->
                ChatAction.OPEN_BOOKING
            else -> ChatAction.NONE
        }
    }

    private fun callGenerateContent(model: String, requestBody: String): ApiResult {
        var connection: HttpURLConnection? = null
        return try {
            val endpoint = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            connection = (endpoint.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 12_000
                readTimeout = 20_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("x-goog-api-key", apiKey)
            }

            OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(requestBody)
                writer.flush()
            }

            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.let {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { reader -> reader.readText() }
            }.orEmpty()

            when {
                code in 200..299 -> ApiResult.Success(body)
                code == 404 -> ApiResult.TryNextModel
                code == 400 && (body.contains("model", ignoreCase = true) || body.contains("not found", ignoreCase = true)) ->
                    ApiResult.TryNextModel
                else -> ApiResult.Failed
            }
        } catch (_: Exception) {
            ApiResult.Failed
        } finally {
            connection?.disconnect()
        }
    }

    private fun jsonEscape(value: String): String {
        val sb = StringBuilder(value.length + 16)
        for (ch in value) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> if (ch.code < 0x20) {
                    sb.append("\\u%04x".format(ch.code))
                } else {
                    sb.append(ch)
                }
            }
        }
        return sb.toString()
    }

    private sealed class ApiResult {
        data class Success(val rawJson: String) : ApiResult()
        data object TryNextModel : ApiResult()
        data object Failed : ApiResult()
    }

    companion object {
        const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
        private val ACTION_TAG_REGEX = Regex("\\[ACTION:(OPEN_BOOKING|VIEW_MACHINES|VIEW_BOOKINGS|NONE)]", RegexOption.IGNORE_CASE)
    }
}

private class SimpleJsonReader(private val input: String) {
    private var pos = 0

    fun parseValue(): Any? {
        skipWhitespace()
        if (pos >= input.length) return null
        return when (input[pos]) {
            '{' -> parseObject()
            '[' -> parseArray()
            '"' -> parseString()
            't', 'f' -> parseBoolean()
            'n' -> parseNull()
            '-', in '0'..'9' -> parseNumber()
            else -> null
        }
    }

    private fun parseObject(): Map<String, Any?> {
        val map = LinkedHashMap<String, Any?>()
        pos++
        skipWhitespace()
        if (pos < input.length && input[pos] == '}') {
            pos++
            return map
        }
        while (pos < input.length) {
            skipWhitespace()
            if (pos >= input.length || input[pos] != '"') break
            val key = parseString()
            skipWhitespace()
            if (pos >= input.length || input[pos] != ':') break
            pos++
            val value = parseValue()
            map[key] = value
            skipWhitespace()
            if (pos < input.length && input[pos] == ',') {
                pos++
            } else {
                if (pos < input.length && input[pos] == '}') pos++
                break
            }
        }
        return map
    }

    private fun parseArray(): List<Any?> {
        val list = ArrayList<Any?>()
        pos++
        skipWhitespace()
        if (pos < input.length && input[pos] == ']') {
            pos++
            return list
        }
        while (pos < input.length) {
            list.add(parseValue())
            skipWhitespace()
            if (pos < input.length && input[pos] == ',') {
                pos++
            } else {
                if (pos < input.length && input[pos] == ']') pos++
                break
            }
        }
        return list
    }

    private fun parseString(): String {
        pos++
        val sb = StringBuilder()
        while (pos < input.length) {
            val ch = input[pos++]
            when (ch) {
                '"' -> return sb.toString()
                '\\' -> {
                    if (pos >= input.length) break
                    when (val esc = input[pos++]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'u' -> {
                            if (pos + 4 <= input.length) {
                                val hex = input.substring(pos, pos + 4)
                                hex.toIntOrNull(16)?.let { sb.append(it.toChar()) }
                                pos += 4
                            }
                        }
                        else -> sb.append(esc)
                    }
                }
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun parseBoolean(): Boolean? {
        return if (input.startsWith("true", pos)) {
            pos += 4
            true
        } else if (input.startsWith("false", pos)) {
            pos += 5
            false
        } else {
            null
        }
    }

    private fun parseNull(): Any? {
        if (input.startsWith("null", pos)) pos += 4
        return null
    }

    private fun parseNumber(): Double? {
        val start = pos
        while (pos < input.length && input[pos] in "-+0123456789.eE") {
            pos++
        }
        return input.substring(start, pos).toDoubleOrNull()
    }

    private fun skipWhitespace() {
        while (pos < input.length && input[pos].isWhitespace()) {
            pos++
        }
    }
}
