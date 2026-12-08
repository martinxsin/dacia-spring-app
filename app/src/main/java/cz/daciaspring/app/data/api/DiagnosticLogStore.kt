package cz.daciaspring.app.data.api

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

enum class LogCategory {
    API,
    COMMAND,
    AUTH,
    ERROR
}

data class DiagnosticEntry(
    val id: Long,
    val timestampEpochMs: Long,
    val category: LogCategory,
    val method: String,
    val endpoint: String,
    val statusCode: Int?,
    val durationMs: Long?,
    val requestBody: String? = null,
    val responseBody: String? = null,
    val message: String? = null
)

data class HourlyRequestStats(
    val total: Int,
    val kamereonCount: Int,
    val authCount: Int,
    val errorCount: Int
)

class DiagnosticLogStore(
    private val maxEntries: Int = 200
) {
    private val lock = Any()
    private var nextId = 1L
    private val buffer = ArrayDeque<DiagnosticEntry>(maxEntries)
    private val _entries = MutableStateFlow<List<DiagnosticEntry>>(emptyList())
    val entries: StateFlow<List<DiagnosticEntry>> = _entries.asStateFlow()

    fun getLastHourStats(nowMs: Long = System.currentTimeMillis()): HourlyRequestStats {
        val cutoff = nowMs - 3_600_000L
        val recent = entries.value.filter { it.timestampEpochMs >= cutoff && it.method != "QUEUE" }
        val auth = recent.count { it.category == LogCategory.AUTH }
        val errors = recent.count { it.category == LogCategory.ERROR }
        val kamereon = recent.count { it.category == LogCategory.API || it.category == LogCategory.COMMAND }
        return HourlyRequestStats(
            total = recent.size,
            kamereonCount = kamereon,
            authCount = auth,
            errorCount = errors
        )
    }

    fun log(
        category: LogCategory,
        method: String,
        endpoint: String,
        statusCode: Int? = null,
        durationMs: Long? = null,
        requestBody: String? = null,
        responseBody: String? = null,
        message: String? = null
    ) {
        val sanitizedEndpoint = sanitizeUrl(endpoint)
        val sanitizedReq = requestBody?.let { sanitizePayload(it) }?.take(MAX_BODY_CHARS)
        val sanitizedRes = responseBody?.let { sanitizePayload(it) }?.take(MAX_BODY_CHARS)
        val sanitizedMsg = message?.let { sanitizePayload(it) }

        synchronized(lock) {
            if (buffer.size >= maxEntries) {
                buffer.removeLast()
            }
            buffer.addFirst(
                DiagnosticEntry(
                    id = nextId++,
                    timestampEpochMs = System.currentTimeMillis(),
                    category = category,
                    method = method,
                    endpoint = sanitizedEndpoint,
                    statusCode = statusCode,
                    durationMs = durationMs,
                    requestBody = sanitizedReq,
                    responseBody = sanitizedRes,
                    message = sanitizedMsg
                )
            )
            _entries.value = buffer.toList()
        }
    }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            _entries.value = emptyList()
        }
    }

    fun formatEntry(entry: DiagnosticEntry): String = buildString {
        val timeStr = TIME_FORMATTER.format(Instant.ofEpochMilli(entry.timestampEpochMs))
        append("[$timeStr] [${entry.category}] ${entry.method} ${entry.endpoint}")
        if (entry.statusCode != null) append(" -> HTTP ${entry.statusCode}")
        if (entry.durationMs != null) append(" (${entry.durationMs} ms)")
        if (!entry.message.isNullOrBlank()) {
            appendLine()
            append("  Info: ${entry.message}")
        }
        if (!entry.requestBody.isNullOrBlank()) {
            appendLine()
            append("  Req: ${entry.requestBody}")
        }
        if (!entry.responseBody.isNullOrBlank()) {
            appendLine()
            append("  Res: ${entry.responseBody}")
        }
    }

    fun exportAll(): String {
        val snapshot = entries.value
        if (snapshot.isEmpty()) return "(Diagnostický log je prázdný)"
        return snapshot.joinToString("\n\n") { formatEntry(it) }
    }

    companion object {
        private const val MAX_BODY_CHARS = 4000
        private const val REDACTED = "***REDACTED***"

        private val TIME_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())

        private val SENSITIVE_JSON_REGEX = Regex(
            pattern = """("(?:password|login_token|id_token|cookieValue|regToken|gigyaAssertion|phvToken|providerAssertion|ApiKey|APIKey|apikey|x-gigya-id_token|gmid|ucid|sessionToken|sessionSecret|loginID)"\s*:\s*")([^"]*)(")""",
            option = RegexOption.IGNORE_CASE
        )

        private val SENSITIVE_QUERY_OR_FORM_REGEX = Regex(
            pattern = """((?:^|[?&])(?:password|login_token|id_token|regToken|gigyaAssertion|phvToken|providerAssertion|ApiKey|APIKey|apikey|gmid|ucid|code|loginID)=)([^&\s]*)""",
            option = RegexOption.IGNORE_CASE
        )

        private val JWT_REGEX = Regex("""eyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}""")

        fun sanitizeUrl(url: String): String {
            return SENSITIVE_QUERY_OR_FORM_REGEX.replace(url) { match ->
                "${match.groupValues[1]}$REDACTED"
            }
        }

        fun sanitizePayload(text: String): String {
            var out = SENSITIVE_JSON_REGEX.replace(text) { match ->
                "${match.groupValues[1]}$REDACTED${match.groupValues[3]}"
            }
            out = SENSITIVE_QUERY_OR_FORM_REGEX.replace(out) { match ->
                "${match.groupValues[1]}$REDACTED"
            }
            out = JWT_REGEX.replace(out, REDACTED)
            return out
        }
    }
}
