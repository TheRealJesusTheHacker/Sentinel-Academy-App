package net.sentinelsafeguard.academyapp

import net.sentinelsafeguard.academyapp.data.EXPERT_UNLOCK_URL
import net.sentinelsafeguard.academyapp.data.isPaywallRefusal
import net.sentinelsafeguard.academyapp.data.priceLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Expert paywall pure logic (1.4.0): the refusal detector and
 * the price formatter. The rules that matter:
 *
 * - A refusal is the server's 402 or its machine error name —
 *   nothing else. A 403 sign-in gate, a 404 and a transport
 *   failure (status 0) must never be dressed as a paywall.
 * - The price shown is always the server's own number,
 *   formatted without a locale: whole dollars drop the
 *   decimals, cents show exactly, and a missing or broken
 *   value shows NO figure rather than an invented one.
 * - The unlock destination is the server's own unlock page,
 *   a constant — never a URL taken from a payload.
 */
class PaywallLogicTest {

    @Test
    fun refusalByStatus() {
        assertTrue(isPaywallRefusal(402, null))
        assertTrue(isPaywallRefusal(402, "anything"))
    }

    @Test
    fun refusalByErrorName() {
        assertTrue(isPaywallRefusal(200, "expert_locked"))
        assertTrue(isPaywallRefusal(0, "expert_locked"))
    }

    @Test
    fun otherFailuresAreNotPaywalls() {
        assertFalse(isPaywallRefusal(401, null))
        assertFalse(isPaywallRefusal(403, "sign_in_required"))
        assertFalse(isPaywallRefusal(404, "not_found"))
        assertFalse(isPaywallRefusal(0, null))
        assertFalse(isPaywallRefusal(500, "boom"))
        assertFalse(isPaywallRefusal(200, null))
    }

    @Test
    fun wholeDollarPricesDropDecimals() {
        assertEquals("$99", priceLabel(9900))
        assertEquals("$0", priceLabel(0))
        assertEquals("$120", priceLabel(12000))
    }

    @Test
    fun centPricesShowExactly() {
        assertEquals("$99.50", priceLabel(9950))
        assertEquals("$99.05", priceLabel(9905))
        assertEquals("$0.99", priceLabel(99))
    }

    @Test
    fun missingOrBrokenPricesShowNothing() {
        assertNull(priceLabel(null))
        assertNull(priceLabel(-1))
    }

    @Test
    fun unlockUrlIsTheServerUnlockPage() {
        assertEquals(
            "https://academy.sentinelsafeguard.net/expert/unlock",
            EXPERT_UNLOCK_URL,
        )
    }
}
