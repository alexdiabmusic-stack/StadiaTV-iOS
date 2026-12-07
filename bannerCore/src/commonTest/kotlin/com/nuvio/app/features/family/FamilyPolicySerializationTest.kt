package com.nuvio.app.features.family

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Stored policies must keep decoding as fields are added, and display-only fields must never change a decision. */
class FamilyPolicySerializationTest {
    // The same settings the app uses to read policies from the household backend.
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true; explicitNulls = false }

    @Test
    fun policySavedBeforeTitleNamesStillDecodes() {
        val stored = """{"profileIndex":4,"kind":"Teen","maturity":"Age13","approved":[{"kind":"Movie","key":"movie:1084242"}]}"""
        val p = json.decodeFromString(ProfilePolicy.serializer(), stored)
        assertEquals(emptyMap(), p.titleNames)
        assertEquals(setOf(ContentRef.movie(1084242)), p.approved)
    }

    @Test
    fun titleNamesRoundTrip() {
        val p = ProfilePolicy(
            profileIndex = 4,
            blocked = setOf(ContentRef.movie(269149)),
            titleNames = mapOf(ContentRef.movie(269149).toString() to "Zootopia"),
        )
        val back = json.decodeFromString(ProfilePolicy.serializer(), json.encodeToString(ProfilePolicy.serializer(), p))
        assertEquals(p, back)
        assertEquals("Zootopia", back.titleNames["Movie:movie:269149"])
    }

    @Test
    fun titleNamesNeverChangeADecision() {
        val teen = ProfilePresets.forKind(ProfileKind.Teen, 4)
        val pg = ContentFacts(
            ref = ContentRef.movie(269149),
            mediaClass = MediaClass.Movie,
            rating = Certifications.normalize(listOf(ContentCertification("US", "PG", CertificationMedium.Movie)), "US"),
            advisories = SensitivityTopic.entries.associateWith { AdvisoryEvidence.Absent },
        )
        fun allowed(p: ProfilePolicy) = ParentalPolicyEngine.evaluateContentAccess(
            pg, PolicyContext(profile = p, household = HouseholdPolicy(), device = null, approvals = emptyList(), nowMs = 1_765_000_000_000L, surface = Surface.Browse, time = null),
        ).allowed
        assertTrue(allowed(teen))
        // A name alone neither blocks nor approves anything.
        assertTrue(allowed(teen.copy(titleNames = mapOf(pg.ref.toString() to "Zootopia"))))
        val blocked = teen.copy(blocked = setOf(pg.ref))
        assertFalse(allowed(blocked))
        assertFalse(allowed(blocked.copy(titleNames = mapOf(pg.ref.toString() to "Something else"))))
    }
}
