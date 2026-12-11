package com.alraad.core.addon

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Telling a challenge page apart from a site's real answer. */
class AddonChallengesTest {
    @Test
    fun `a mitigated response is a challenge whatever the body says`() {
        assertTrue(
            AddonChallenges.isChallenge(
                403,
                mapOf("cf-mitigated" to listOf("challenge")),
                "<html></html>",
            ),
        )
    }

    @Test
    fun `the usual cloudflare pages are recognised`() {
        assertTrue(AddonChallenges.isChallenge(403, emptyMap(), "<title>Just a moment...</title>"))
        assertTrue(AddonChallenges.isChallenge(503, emptyMap(), "checking your browser before accessing"))
        assertTrue(AddonChallenges.isChallenge(429, emptyMap(), "Attention Required! | Cloudflare"))
    }

    @Test
    fun `a real page is not a challenge even when it talks about one`() {
        assertFalse(AddonChallenges.isChallenge(200, emptyMap(), "<title>أخبار</title> تقرير عن challenge-platform"))
        assertFalse(AddonChallenges.isChallenge(404, emptyMap(), "Just a moment"))
        assertFalse(AddonChallenges.isChallenge(200, mapOf("Server" to listOf("cloudflare")), "ok"))
    }
}
