package app.qsmusic.core.data

import app.qsmusic.core.data.log.ResultCode
import app.qsmusic.core.data.spotify.playbackDiagnostic
import app.qsmusic.core.model.FailureKind
import org.junit.Assert.*
import org.junit.Test

class InteractionFeedbackTest {
    @Test fun completeNotesOrderedWithoutDraftOrDuplicate() {
        val notes = "title" + "x".repeat(24000) + "end"
        val releases = AppUpdates.published("""[{"tag_name":"0.1.8.b2","body":"first"},
            {"tag_name":"v0.1.8.b10","body":"$notes"},
            {"tag_name":"0.1.8.b10","body":"duplicate"},
            {"tag_name":"0.1.8","draft":true,"body":"draft"}]""")
        assertEquals(listOf("v0.1.8.b10", "0.1.8.b2"), releases.map { it.tag })
        assertEquals(notes, releases.first().notes)
        assertEquals("first", releases.last().notes)
    }

    @Test fun feedKeepsNotesAttachedToTheirVersion() {
        val list = AppUpdates.publishedFeed("""<feed><entry><link href="${AppUpdates.PROJECT}/releases/tag/0.1.2"/>
            <content type="html">&lt;p&gt;Fix &amp; polish&lt;/p&gt;</content></entry>
            <entry><link href="${AppUpdates.PROJECT}/releases/tag/0.1.3"/><content>New</content></entry></feed>""")
        assertEquals(listOf("New", "Fix & polish"), list.map { it.notes })
    }

    @Test fun platformErrorsRetainTheirCategory() {
        assertEquals(FailureKind.Network, ResultCode.DNS.playbackDiagnostic().kind)
        assertEquals(FailureKind.AuthExpired, ResultCode.AUTH_FAILED.playbackDiagnostic().kind)
        assertEquals(FailureKind.RateLimited, ResultCode.RATE_LIMIT.playbackDiagnostic().kind)
        assertEquals(FailureKind.Timeout, ResultCode.TIMEOUT.playbackDiagnostic().kind)
        assertEquals(FailureKind.ServerUnavailable, ResultCode.SERVER.playbackDiagnostic().kind)
        assertEquals("ACCOUNT", ResultCode.ACCOUNT.playbackDiagnostic().sanitizedCode)
        assertEquals(FailureKind.Unknown, ResultCode.ERROR.playbackDiagnostic().kind)
    }

    @Test fun mediaErrorsSeparateMissingPermissionMalformedAndDecoder() {
        assertEquals(FailureKind.NotFound, mediaFailure(2005))
        assertEquals(FailureKind.PermissionRequired, mediaFailure(2006))
        assertEquals(FailureKind.ParseError, mediaFailure(3001))
        assertEquals(FailureKind.Unsupported, mediaFailure(4001))
        assertEquals(FailureKind.Unknown, mediaFailure(-1))
    }
}
