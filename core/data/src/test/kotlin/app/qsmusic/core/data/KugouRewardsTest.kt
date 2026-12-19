package app.qsmusic.core.data

import app.qsmusic.core.data.kugou.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class KugouRewardsTest {
    private fun json(raw: String) = Json.parseToJsonElement(raw).jsonObject

    @Test fun beijingMidnight() {
        val midnight = Instant.parse("2026-12-19T16:00:00Z").toEpochMilli()
        assertEquals("2026-12-19", rewardDay(midnight - 1))
        assertEquals("2026-12-20", rewardDay(midnight))
    }

    @Test fun manualAndAutomaticEligibility() {
        assertFalse(shouldClaim(true, false, "a", null, null, 0, 1))
        assertTrue(shouldClaim(false, false, "a", null, null, 2, 1))
        assertFalse(shouldClaim(true, true, "a", null, null, 2, 1))
        assertTrue(shouldClaim(true, true, "a", "y", null, 2, 2))
        for (automatic in listOf(true, false)) {
            assertFalse(shouldClaim(automatic, true, "a", "a", null, 0, 1))
            assertFalse(shouldClaim(automatic, true, "a", null, "a", 0, 1))
        }
    }

    @Test fun serverDecidesClaimStatus() {
        assertEquals(RewardStatus.Received, rewardResult(json("""{"status":1}""")))
        assertEquals(RewardStatus.Received, rewardResult(json("""{"error_code":131001}""")))
        assertEquals(RewardStatus.OfficialApp, rewardResult(json("""{"error_code":20028}""")))
        assertEquals(RewardStatus.Login, rewardResult(json("""{"errcode":"20018"}""")))
        assertEquals(RewardStatus.Failed, rewardResult(json("{}")))
    }

    @Test fun listeningOnlyAndExpiredConcept() {
        val m = requireNotNull(ConceptMembership.from(json("""{"data":{"vip_type":0,"vip_token":"active","busi_vip":[
            {"product_type":"svip","vip_type":6,"vip_end_time":"1700000000"},
            {"product_type":"tvip","vip_type":2,"expire_time":1900000000000}]}}"""), 1800000000000L))
        assertEquals(KugouPass(false,1700000000000L), m.concept)
        assertEquals(KugouPass(true,1900000000000L), m.listening)
        assertEquals(2, m.type)
        assertEquals("active", m.ticket)
    }

    @Test fun noInventedCredentials() {
        val m = requireNotNull(ConceptMembership.from(json("""{"data":{"busi_vip":[{"product_type":"svip","is_vip":1}]}}""")))
        assertTrue(m.active)
        assertNull(m.privilegeBody("id","session","file",null,"128","key"))
        val inactive = requireNotNull(ConceptMembership.from(json("""{"data":{"vip_type":6,"vip_token":"old","busi_vip":[{"product_type":"tvip","is_vip":0}]}}""")))
        assertFalse(inactive.active)
        assertNull(inactive.ticket)
    }

    @Test fun bothProductsCanCoexistWithoutMixingTheirTickets() {
        val m = requireNotNull(ConceptMembership.from(json("""{"data":{"busi_vip":[
            {"product_type":"svip","is_vip":1},
            {"product_type":"tvip","vip_type":2,"vip_token":"listen"}]}}""")))
        assertTrue(m.concept!!.active && m.listening!!.active)
        assertEquals("listen", m.ticket)
        assertEquals(2, m.type)
        assertNull(ConceptMembership.from(json("""{"is_vip":1,"vip_token":"untyped"}"""))?.ticket)
    }
}
