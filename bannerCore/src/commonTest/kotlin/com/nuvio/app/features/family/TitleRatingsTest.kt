package com.nuvio.app.features.family

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TitleRatingsTest {
    private val movieJson = """
        {"id": 603, "adult": false, "genres": [{"id": 28, "name": "Action"}, {"id": 878, "name": "Science Fiction"}],
         "release_dates": {"results": [
           {"iso_3166_1": "US", "release_dates": [{"certification": "R", "type": 3}, {"certification": "", "type": 4}]},
           {"iso_3166_1": "CA", "release_dates": [{"certification": "14A", "type": 3}]},
           {"iso_3166_1": "GB", "release_dates": [{"certification": "15", "type": 3}]}
         ]},
         "keywords": {"keywords": [{"id": 1, "name": "Gore"}, {"id": 2, "name": "dystopia"}]}}
    """.trimIndent()

    private val seriesJson = """
        {"id": 1399, "genres": [{"id": 10765, "name": "Sci-Fi & Fantasy"}],
         "content_ratings": {"results": [{"iso_3166_1": "US", "rating": "TV-MA"}, {"iso_3166_1": "DE", "rating": "16"}]},
         "keywords": {"results": [{"id": 9, "name": "nudity"}]}}
    """.trimIndent()

    private fun parse(text: String, series: Boolean) =
        TitleRatings.parse(Json.parseToJsonElement(text).jsonObject, if (series) 1399 else 603, series, 1_000L)

    @Test fun movieCertificatesAndPreferredRegion() {
        val info = parse(movieJson, series = false)
        assertEquals(3, info.certifications.size) // the empty digital certificate is skipped
        val us = TitleRatings.facts(info, region = "US")
        assertEquals(MaturityTier.Adult, us.rating.tier)
        assertEquals(RatingConfidence.Verified, us.rating.confidence)
        val ca = TitleRatings.facts(info, region = "CA")
        assertEquals("14A", ca.rating.chosen?.certification)
        assertEquals(ContentRef.movie(603), us.ref)
    }

    @Test fun keywordsShowPresenceOnly() {
        val facts = TitleRatings.facts(parse(movieJson, series = false), region = "US")
        assertEquals(AdvisoryEvidence.Present, facts.advisories[SensitivityTopic.GraphicViolence])
        // No keyword is never proof of absence.
        assertFalse(SensitivityTopic.Nudity in facts.advisories)
    }

    @Test fun episodesUseTheSeriesCertificateAndLineage() {
        val info = parse(seriesJson, series = true)
        val ep = TitleRatings.facts(info, region = "US", season = 1, episode = 3)
        assertEquals(MediaClass.Episode, ep.mediaClass)
        assertEquals(ContentRef.episode(1399, 1, 3), ep.ref)
        assertTrue(ContentRef.series(1399) in ep.parents && ContentRef.season(1399, 1) in ep.parents)
        assertEquals(RatingConfidence.SeriesLevel, ep.rating.confidence)
        assertEquals(AdvisoryEvidence.Present, ep.advisories[SensitivityTopic.Nudity])
    }

    @Test fun unknownTitlesAreUnidentified() {
        val facts = TitleRatings.facts(null, region = "US", fallbackKey = "addon-item-1")
        assertFalse(facts.identified)
        val kids = ProfilePresets.forKind(ProfileKind.Kids, 2)
        assertFalse(ParentalPolicyEngine.evaluateContentAccess(facts, PolicyContext(kids, nowMs = 0)).allowed)
    }

    @Test fun channelNamesOnlyRestrict() {
        val adult = TitleRatings.channelFacts("x1", "XXX Hot", "Adult 18+")
        assertTrue(adult.flaggedAdult)
        val news = TitleRatings.channelFacts("n1", "CBC News Network", "Canada")
        assertTrue(news.news)
        val kidsNamed = TitleRatings.channelFacts("k1", "Kids Fun TV", "Kids")
        assertFalse(kidsNamed.flaggedAdult)
        // A kid-sounding name does not make it allowed on an approved-channels-only profile.
        val kids = ProfilePresets.forKind(ProfileKind.Kids, 2)
        assertFalse(ParentalPolicyEngine.evaluateContentAccess(kidsNamed, PolicyContext(kids, nowMs = 0)).allowed)
    }
}
