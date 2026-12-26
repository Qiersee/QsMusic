package app.qsmusic.core.model

import kotlinx.coroutines.TimeoutCancellationException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

enum class FailureKind {
    Network,
    Timeout,
    AuthRequired,
    AuthExpired,
    PermissionRequired,
    RateLimited,
    ServerUnavailable,
    NotFound,
    Unsupported,
    ParseError,
    Unknown,
}

data class DiagnosticDetail(
    val source: Source? = null,
    val kind: FailureKind = FailureKind.Unknown,
    val httpCode: Int? = null,
    val errorCode: String? = null,
) {
    val sanitizedCode: String? get() = sanitizeErrorCode(errorCode)

    fun formatCompact(categoryLabel: String = kind.name): String = buildList {
        source?.let { add(it.label) }
        add(categoryLabel)
        httpCode?.takeIf { it in 100..599 }?.let { add("HTTP $it") }
        sanitizedCode?.let { add(it) }
    }.joinToString(" · ")
}

private val SAFE_ERROR_CODE = Regex("^[A-Za-z0-9_.-]{1,32}$")

fun sanitizeErrorCode(raw: String?): String? {
    val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (!SAFE_ERROR_CODE.matches(trimmed)) return null
    if (trimmed.contains("://") || trimmed.contains('/') || trimmed.contains('\\')) return null
    val lower = trimmed.lowercase()
    if (lower.endsWith(".com") || lower.endsWith(".net") || lower.endsWith(".org") || lower.endsWith(".cn") || lower.endsWith(".io")) return null
    if (lower.startsWith("http") || lower.startsWith("bearer") || lower.startsWith("token")) return null
    return trimmed
}

fun classifyHttpStatus(httpCode: Int): FailureKind = when (httpCode) {
    401 -> FailureKind.AuthExpired
    403 -> FailureKind.AuthRequired
    404 -> FailureKind.NotFound
    408 -> FailureKind.Timeout
    429 -> FailureKind.RateLimited
    in 500..599 -> FailureKind.ServerUnavailable
    else -> FailureKind.Unknown
}

fun classifyThrowable(
    error: Throwable,
    source: Source? = null,
    httpCode: Int? = null,
    overrideKind: FailureKind? = null,
    errorCode: String? = null,
): DiagnosticDetail {
    if (overrideKind != null) {
        return DiagnosticDetail(
            source = source,
            kind = overrideKind,
            httpCode = httpCode?.takeIf { it in 100..599 },
            errorCode = sanitizeErrorCode(errorCode),
        )
    }
    if (httpCode != null && httpCode in 100..599) {
        return DiagnosticDetail(
            source = source,
            kind = classifyHttpStatus(httpCode),
            httpCode = httpCode,
            errorCode = sanitizeErrorCode(errorCode),
        )
    }
    val seen = HashSet<Throwable>()
    var cur: Throwable? = error
    var depth = 0
    while (cur != null && depth < 10 && seen.add(cur)) {
        when (cur) {
            is TimeoutCancellationException,
            is SocketTimeoutException,
            -> return DiagnosticDetail(source = source, kind = FailureKind.Timeout, errorCode = sanitizeErrorCode(errorCode))

            is UnknownHostException,
            is ConnectException,
            is NoRouteToHostException,
            is SSLException,
            is SocketException,
            -> return DiagnosticDetail(source = source, kind = FailureKind.Network, errorCode = sanitizeErrorCode(errorCode))

            is SecurityException -> return DiagnosticDetail(source = source, kind = FailureKind.PermissionRequired, errorCode = sanitizeErrorCode(errorCode))

            is InterruptedIOException -> return DiagnosticDetail(source = source, kind = FailureKind.Timeout, errorCode = sanitizeErrorCode(errorCode))
        }
        cur = cur.cause
        depth++
    }
    return DiagnosticDetail(source = source, kind = FailureKind.Unknown, errorCode = sanitizeErrorCode(errorCode))
}
