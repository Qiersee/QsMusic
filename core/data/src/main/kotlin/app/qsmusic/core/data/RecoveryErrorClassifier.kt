package app.qsmusic.core.data

import androidx.media3.datasource.HttpDataSource
import app.qsmusic.core.data.Failure
import app.qsmusic.core.data.ProviderException
import app.qsmusic.core.data.SourceTimeoutException
import app.qsmusic.core.model.DiagnosticDetail
import app.qsmusic.core.model.FailureKind
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.classifyHttpStatus
import app.qsmusic.core.model.classifyThrowable

fun classifyDataError(error: Throwable, source: Source? = null): DiagnosticDetail {
    val seen = HashSet<Throwable>()
    var cur: Throwable? = error
    var depth = 0
    while (cur != null && depth < 10 && seen.add(cur)) {
        when (cur) {
            is SourceTimeoutException -> return DiagnosticDetail(source = source, kind = FailureKind.Timeout)
            is HttpDataSource.InvalidResponseCodeException -> {
                val code = cur.responseCode.takeIf { it in 100..599 }
                return DiagnosticDetail(
                    source = source,
                    kind = code?.let(::classifyHttpStatus) ?: FailureKind.Unknown,
                    httpCode = code,
                )
            }
            is ProviderException -> {
                val kind = when (cur.failure) {
                    Failure.PermissionRequired -> FailureKind.PermissionRequired
                    Failure.SignInRequired -> FailureKind.AuthRequired
                    Failure.Timeout -> FailureKind.Timeout
                    Failure.InvalidResponse -> FailureKind.ParseError
                    Failure.NotFound -> FailureKind.NotFound
                    Failure.Unsupported, Failure.UnknownProvider -> FailureKind.Unsupported
                    Failure.Unavailable -> FailureKind.ServerUnavailable
                }
                return DiagnosticDetail(source = source, kind = kind)
            }
        }
        cur = cur.cause
        depth++
    }
    val cause = classifyThrowable(error, source = source)
    if (cause.kind != FailureKind.Unknown) return cause
    val media = error as? androidx.media3.common.PlaybackException ?: return cause
    return DiagnosticDetail(source, mediaFailure(media.errorCode), errorCode = media.errorCode.toString())
}

internal fun mediaFailure(code: Int): FailureKind = when (code) {
    1003, 2002 -> FailureKind.Timeout
    2001 -> FailureKind.Network
    2005 -> FailureKind.NotFound
    2006 -> FailureKind.PermissionRequired
    2003, 3001, 3002 -> FailureKind.ParseError
    3003, 3004, in 4000..4999, in 6000..6999 -> FailureKind.Unsupported
    else -> FailureKind.Unknown
}

internal enum class Failure { PermissionRequired, SignInRequired, Timeout, InvalidResponse, NotFound, Unsupported, UnknownProvider, Unavailable }
internal class ProviderException(val failure: Failure) : Exception(failure.name)
internal class SourceTimeoutException(val timeoutMs: Long) : Exception()
