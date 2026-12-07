package com.nuvio.app.features.family

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FamilyPolicyEngineTest {
    private val now = 1_765_000_000_000L // 2025-12-06
    private val kids = ProfilePresets.forKind(ProfileKind.Kids, 2)
    private val little = ProfilePresets.forKind(ProfileKind.LittleKids, 3)
    private val teen = ProfilePresets.forKind(ProfileKind.Teen, 4)
    private val adult = ProfilePresets.forKind(ProfileKind.Adult, 1)

    private fun movie(id: Int, cert: String?, country: String = "US", vararg parents: ContentRef) = ContentFacts(
        ref = ContentRef.movie(id),
        mediaClass = MediaClass.Movie,
        parents = parents.toSet(),
        rating = Certifications.normalize(listOfNotNull(cert?.let { ContentCertification(country, it, CertificationMedium.Movie) }), "US"),
        advisories = SensitivityTopic.entries.associateWith { AdvisoryEvidence.Absent },
    )

    private fun ctx(p: ProfilePolicy, vararg approvals: ContentApproval, surface: Surface = Surface.Browse, time: ScreenTimeStatus? = null, household: HouseholdPolicy = HouseholdPolicy(), device: DevicePolicy? = null) =
        PolicyContext(profile = p, household = household, device = device, approvals = approvals.toList(), nowMs = now, surface = surface, time = time)

    // ------------------------------------------------------------------------------------------------ certifications

    @Test fun certificatesMapToTiers() {
        assertEquals(MaturityTier.Preschool, Certifications.tierFor("US", "G", CertificationMedium.Movie))
        assertEquals(MaturityTier.Age7, Certifications.tierFor("US", "PG", CertificationMedium.Movie))
        assertEquals(MaturityTier.Age13, Certifications.tierFor("US", "PG-13", CertificationMedium.Movie))
        assertEquals(MaturityTier.Adult, Certifications.tierFor("US", "R", CertificationMedium.Movie))
        assertEquals(MaturityTier.Age7, Certifications.tierFor("US", "TV-Y7-FV", CertificationMedium.Tv))
        assertEquals(MaturityTier.Age16, Certifications.tierFor("US", "TV-14", CertificationMedium.Tv))
        assertEquals(MaturityTier.Adult, Certifications.tierFor("US", "TV-MA", CertificationMedium.Tv))
        assertEquals(MaturityTier.Age16, Certifications.tierFor("CA", "14A", CertificationMedium.Movie))
        assertEquals(MaturityTier.Age13, Certifications.tierFor("CA", "13+", CertificationMedium.Movie))
        assertEquals(MaturityTier.Age10, Certifications.tierFor("CA", "C8", CertificationMedium.Tv))
        assertEquals(MaturityTier.Age13, Certifications.tierFor("GB", "12A", CertificationMedium.Movie))
        assertEquals(MaturityTier.Age16, Certifications.tierFor("GB", "15", CertificationMedium.Movie))
        assertEquals(MaturityTier.Age10, Certifications.tierFor("FR", "10", CertificationMedium.Tv))
        assertEquals(MaturityTier.Preschool, Certifications.tierFor("FR", "Tous publics", CertificationMedium.Movie))
        assertEquals(MaturityTier.Age7, Certifications.tierFor("DE", "6", CertificationMedium.Movie))
        assertNull(Certifications.tierFor("US", "NR", CertificationMedium.Movie))
        assertNull(Certifications.tierFor("US", "", CertificationMedium.Movie))
    }

    @Test fun preferredRegionWinsElseStrictest() {
        val certs = listOf(
            ContentCertification("US", "PG-13", CertificationMedium.Movie),
            ContentCertification("CA", "PG", CertificationMedium.Movie),
            ContentCertification("GB", "15", CertificationMedium.Movie),
        )
        val ca = Certifications.normalize(certs, "CA")
        assertEquals(MaturityTier.Age7, ca.tier); assertEquals(RatingConfidence.Verified, ca.confidence)
        val fr = Certifications.normalize(certs, "FR")
        assertEquals(MaturityTier.Age16, fr.tier); assertEquals(RatingConfidence.OtherRegion, fr.confidence)
        assertFalse(Certifications.normalize(listOf(ContentCertification("US", "NR", CertificationMedium.Movie)), "US").isKnown)
    }

    @Test fun seriesRatingOnEpisodeIsMarkedSeriesLevel() {
        val series = Certifications.normalize(listOf(ContentCertification("US", "TV-Y", CertificationMedium.Tv)), "US")
        assertEquals(RatingConfidence.SeriesLevel, Certifications.forEpisode(series).confidence)
    }

    // ------------------------------------------------------------------------------------------------ maturity & unknown

    @Test fun kidsSeeTheirTierOnly() {
        assertTrue(ParentalPolicyEngine.evaluateContentAccess(movie(1, "PG"), ctx(kids)).allowed)
        val d = ParentalPolicyEngine.evaluateContentAccess(movie(2, "PG-13"), ctx(kids))
        assertFalse(d.allowed); assertEquals(ReasonCode.AboveMaturity, d.reason)
        assertTrue(ParentalPolicyEngine.evaluateContentAccess(movie(3, "R"), ctx(adult)).allowed)
    }

    @Test fun unknownRatingFollowsProfilePolicy() {
        val unrated = movie(4, null)
        assertEquals(AccessOutcome.MetadataUnavailable, ParentalPolicyEngine.evaluateContentAccess(unrated, ctx(kids)).outcome)
        assertEquals(AccessOutcome.RequiresParentApproval, ParentalPolicyEngine.evaluateContentAccess(unrated, ctx(teen)).outcome)
        assertTrue(ParentalPolicyEngine.evaluateContentAccess(unrated, ctx(adult)).allowed)
    }

    @Test fun unidentifiedContentIsNotAssumedSafe() {
        val raw = ContentFacts(ContentRef(ContentKind.Source, "addon:x/item"), MediaClass.Unidentified, identified = false)
        assertFalse(ParentalPolicyEngine.evaluateContentAccess(raw, ctx(kids)).allowed)
    }

    // ------------------------------------------------------------------------------------------------ precedence

    @Test fun blockBeatsApproval() {
        val title = movie(5, "G")
        val p = kids.copy(blocked = setOf(title.ref))
        val a = ContentApproval("a", 2, title.ref, ApprovalScope.Always, createdAtMs = now)
        assertEquals(ReasonCode.ProfileBlock, ParentalPolicyEngine.evaluateContentAccess(title, ctx(p, a)).reason)
    }

    @Test fun blockingASeriesBlocksItsEpisodes() {
        val series = ContentRef.series(100)
        val ep = ContentFacts(ContentRef.episode(100, 1, 2), MediaClass.Episode, parents = setOf(series, ContentRef.season(100, 1)),
            rating = Certifications.normalize(listOf(ContentCertification("US", "TV-Y", CertificationMedium.Tv)), "US"))
        assertFalse(ParentalPolicyEngine.evaluateContentAccess(ep, ctx(kids.copy(blocked = setOf(series)))).allowed)
    }

    @Test fun householdBlockBeatsEverythingAndBlocksAcrossHubs() {
        val title = movie(6, "G").copy(viaHub = "netflix")
        val household = HouseholdPolicy(blocked = setOf(title.ref))
        val d = ParentalPolicyEngine.evaluateContentAccess(title, ctx(adult, household = household))
        assertEquals(ReasonCode.HouseholdBlock, d.reason)
        assertEquals(ReasonCode.HouseholdBlock, ParentalPolicyEngine.evaluateContentAccess(title.copy(viaHub = null), ctx(adult, household = household)).reason)
    }

    @Test fun approvalLiftsMaturityButNotHubOrScreenTime() {
        val title = movie(7, "PG-13").copy(viaHub = "netflix")
        val a = ContentApproval("a", 2, title.ref, ApprovalScope.Always, createdAtMs = now)
        assertTrue(ParentalPolicyEngine.evaluateContentAccess(title, ctx(kids, a)).allowed)
        assertEquals(ReasonCode.HubDisabled, ParentalPolicyEngine.evaluateContentAccess(title, ctx(kids.copy(blockedHubs = setOf("netflix")), a)).reason)
        val out = ScreenTimeStatus(false, ReasonCode.AllowanceExhausted)
        val d = ParentalPolicyEngine.evaluatePlaybackAccess(title, ctx(kids, a, time = out))
        assertEquals(AccessOutcome.AllowanceExhausted, d.outcome)
    }

    @Test fun disabledHubDoesNotBlockSameTitleElsewhere() {
        val p = kids.copy(blockedHubs = setOf("netflix"))
        assertFalse(ParentalPolicyEngine.evaluateContentAccess(movie(8, "G").copy(viaHub = "netflix"), ctx(p)).allowed)
        assertTrue(ParentalPolicyEngine.evaluateContentAccess(movie(8, "G"), ctx(p)).allowed)
    }

    @Test fun approvedOnlyHubShowsOnlyApprovedTitles() {
        val p = kids.copy(approvedOnlyHubs = setOf("disney"))
        val viaHub = movie(9, "G").copy(viaHub = "disney")
        assertEquals(ReasonCode.HubApprovedOnly, ParentalPolicyEngine.evaluateContentAccess(viaHub, ctx(p)).reason)
        // The same title outside the hub, and other hubs, follow the usual rules.
        assertTrue(ParentalPolicyEngine.evaluateContentAccess(viaHub.copy(viaHub = null), ctx(p)).allowed)
        assertTrue(ParentalPolicyEngine.evaluateContentAccess(viaHub.copy(viaHub = "netflix"), ctx(p)).allowed)
        // A permanent approval or an approval for the title lets it through the hub.
        assertTrue(ParentalPolicyEngine.evaluateContentAccess(viaHub, ctx(p.copy(approved = setOf(viaHub.ref)))).allowed)
        val a = ContentApproval("a", 2, viaHub.ref, ApprovalScope.Always, createdAtMs = now)
        assertTrue(ParentalPolicyEngine.evaluateContentAccess(viaHub, ctx(p, a)).allowed)
    }

    @Test fun approvedOnlyModeNeedsApproval() {
        val p = little.copy(catalogMode = CatalogMode.ApprovedOnly)
        val t = movie(9, "G")
        assertEquals(ReasonCode.NotApproved, ParentalPolicyEngine.evaluateContentAccess(t, ctx(p)).reason)
        assertTrue(ParentalPolicyEngine.evaluateContentAccess(t, ctx(p.copy(approved = setOf(t.ref)))).allowed)
    }

    @Test fun householdMinorsCapAppliesToMinorsOnly() {
        val h = HouseholdPolicy(maxTierForMinors = MaturityTier.Age13)
        val r = movie(10, "R")
        assertEquals(ReasonCode.HouseholdMaturity, ParentalPolicyEngine.evaluateContentAccess(r, ctx(teen.copy(maturity = MaturityTier.Unrestricted), household = h)).reason)
        assertTrue(ParentalPolicyEngine.evaluateContentAccess(r, ctx(adult, household = h)).allowed)
    }

    // ------------------------------------------------------------------------------------------------ approvals

    @Test fun approvalsAreScopedAndExpire() {
        val series = ContentRef.series(200)
        val s1 = ContentRef.season(200, 1)
        val ep = ContentFacts(ContentRef.episode(200, 1, 3), MediaClass.Episode, parents = setOf(series, s1),
            rating = Certifications.normalize(listOf(ContentCertification("US", "TV-14", CertificationMedium.Tv)), "US"))
        val ep2 = ep.copy(ref = ContentRef.episode(200, 2, 1), parents = setOf(series, ContentRef.season(200, 2)))
        val season = ContentApproval("s", 4, s1, ApprovalScope.Season, createdAtMs = now)
        assertTrue(ParentalPolicyEngine.evaluateContentAccess(ep, ctx(teen, season)).allowed)
        assertFalse(ParentalPolicyEngine.evaluateContentAccess(ep2, ctx(teen, season)).allowed)
        val expired = ContentApproval("e", 4, series, ApprovalScope.For24Hours, createdAtMs = now - 2 * 86_400_000L, expiresAtMs = now - 1)
        assertFalse(ParentalPolicyEngine.evaluateContentAccess(ep, ctx(teen, expired)).allowed)
        val used = ContentApproval("u", 4, ep.ref, ApprovalScope.OneViewing, createdAtMs = now, usesLeft = 0)
        assertFalse(ParentalPolicyEngine.evaluateContentAccess(ep, ctx(teen, used)).allowed)
        val revoked = ContentApproval("r", 4, series, ApprovalScope.Series, createdAtMs = now, revoked = true)
        assertFalse(ParentalPolicyEngine.evaluateContentAccess(ep, ctx(teen, revoked)).allowed)
    }

    @Test fun approvalForOneProfileDoesNotWorkForAnother() {
        val t = movie(11, "PG-13")
        val forTeen = ContentApproval("a", 4, t.ref, ApprovalScope.Always, createdAtMs = now)
        assertFalse(ParentalPolicyEngine.evaluateContentAccess(t, ctx(kids, forTeen)).allowed)
    }

    @Test fun eventExceptionCoversChannelOnlyDuringGame() {
        val start = now + 60 * 60_000L
        val ex = ApprovalFactory.eventException("g", 2, ContentRef.event("nhl:2025-12-06:ott-tor"), "tsn4", start, start + 3 * 3_600_000L,
            overtimeMinutes = 30, postGameMinutes = 15, allowPastBedtime = true, exemptFromAllowance = true, extraMinutes = 0, nowMs = now, parentDevice = "p", title = "Senators")
        val channel = ContentFacts(ContentRef.channel("tsn4"), MediaClass.LiveChannel, rating = NormalizedRating.Unknown)
        val p = kids.copy(features = kids.features.copy(liveTv = LiveTvAccess.ApprovedOnly))
        // before the window: not allowed
        assertFalse(ParentalPolicyEngine.evaluateContentAccess(channel, PolicyContext(p, approvals = listOf(ex), nowMs = now)).allowed)
        // during the game: allowed, even past bedtime
        val during = start + 3_600_000L
        val bedtime = ScreenTimeStatus(false, ReasonCode.Bedtime)
        assertTrue(ParentalPolicyEngine.evaluatePlaybackAccess(channel, PolicyContext(p, approvals = listOf(ex), nowMs = during, time = bedtime)).allowed)
        // after overtime and post-game: back to normal
        val after = start + 3 * 3_600_000L + 46 * 60_000L
        assertFalse(ParentalPolicyEngine.evaluateContentAccess(channel, PolicyContext(p, approvals = listOf(ex), nowMs = after)).allowed)
    }

    // ------------------------------------------------------------------------------------------------ live TV & sports

    @Test fun adultChannelsAndGroupsAreFiltered() {
        val ch = ContentFacts(ContentRef.channel("xxx1"), MediaClass.LiveChannel, parents = setOf(ContentRef.channelGroup("Adult")), flaggedAdult = true)
        assertEquals(ReasonCode.AdultChannel, ParentalPolicyEngine.evaluateContentAccess(ch, ctx(teen)).reason)
        val news = ContentFacts(ContentRef.channel("cnn"), MediaClass.LiveChannel, parents = setOf(ContentRef.channelGroup("News")), news = true)
        assertEquals(ReasonCode.NewsHidden, ParentalPolicyEngine.evaluateContentAccess(news, ctx(kids.copy(features = kids.features.copy(liveTv = LiveTvAccess.Filtered)))).reason)
        val blockedGroup = adult.copy(liveTv = adult.liveTv.copy(blockedGroups = setOf("sports | ppv")))
        val ppv = ContentFacts(ContentRef.channel("ppv1"), MediaClass.LiveChannel, parents = setOf(ContentRef.channelGroup("Sports | PPV")))
        assertEquals(ReasonCode.ChannelGroupBlocked, ParentalPolicyEngine.evaluateContentAccess(ppv, ctx(blockedGroup)).reason)
    }

    @Test fun kidsChannelNameIsNotEvidence() {
        val kidsNamed = ContentFacts(ContentRef.channel("kids-fun"), MediaClass.LiveChannel, parents = setOf(ContentRef.channelGroup("Kids")))
        assertEquals(ReasonCode.LiveTvApprovedOnly, ParentalPolicyEngine.evaluateContentAccess(kidsNamed, ctx(kids)).reason)
        val p = kids.copy(liveTv = kids.liveTv.copy(allowedChannels = setOf("kids-fun")))
        // approved channel, but programme has no rating: the profile's unknown policy (Block) still applies
        assertEquals(AccessOutcome.MetadataUnavailable, ParentalPolicyEngine.evaluateContentAccess(kidsNamed, ctx(p)).outcome)
        val rated = kidsNamed.copy(rating = Certifications.normalize(listOf(ContentCertification("US", "TV-Y", CertificationMedium.Tv, source = "xmltv")), "US"))
        assertTrue(ParentalPolicyEngine.evaluateContentAccess(rated, ctx(p)).allowed)
    }

    @Test fun sportsLeaguesAndCombat() {
        fun game(league: String, combat: Boolean = false) = ContentFacts(ContentRef.event("$league:g1"), MediaClass.SportsEvent,
            parents = setOf(ContentRef.league(league)), combatSport = combat, rating = NormalizedRating(MaturityTier.Preschool, RatingConfidence.ParentSet))
        val p = teen.copy(sports = SportsAccess(allLeagues = false, allowedLeagues = setOf("nhl"), combatSports = false))
        assertTrue(ParentalPolicyEngine.evaluateContentAccess(game("nhl"), ctx(p)).allowed)
        assertEquals(ReasonCode.LeagueNotApproved, ParentalPolicyEngine.evaluateContentAccess(game("nfl"), ctx(p)).reason)
        assertEquals(ReasonCode.CombatSportsOff, ParentalPolicyEngine.evaluateContentAccess(game("ufc", true), ctx(teen.copy(sports = SportsAccess(combatSports = false)))).reason)
    }

    @Test fun gamblingHiddenForMinors() {
        assertFalse(ParentalPolicyEngine.evaluateFeatureAccess(Feature.Gambling, teen).allowed)
        assertTrue(ParentalPolicyEngine.evaluateFeatureAccess(Feature.Gambling, adult).allowed)
        val bettingShow = movie(12, "PG").copy(gambling = true)
        assertEquals(ReasonCode.GamblingHidden, ParentalPolicyEngine.evaluateContentAccess(bettingShow, ctx(teen)).reason)
    }

    // ------------------------------------------------------------------------------------------------ sensitivity

    @Test fun sensitivityUsesOnlyKnownEvidence() {
        val horror = movie(13, "PG").copy(advisories = mapOf(SensitivityTopic.Horror to AdvisoryEvidence.Present))
        assertEquals(ReasonCode.Sensitivity, ParentalPolicyEngine.evaluateContentAccess(horror, ctx(kids)).reason)
        val unknown = movie(14, "PG").copy(advisories = emptyMap())
        val strict = teen.copy(sensitivity = mapOf(SensitivityTopic.SexualContent to SensitivityLevel.RequireApprovalWhenUnknown))
        assertEquals(AccessOutcome.RequiresParentApproval, ParentalPolicyEngine.evaluateContentAccess(unknown, ctx(strict)).outcome)
        // Block alone does not treat "unknown" as present
        assertTrue(ParentalPolicyEngine.evaluateContentAccess(unknown, ctx(kids)).allowed)
    }

    // ------------------------------------------------------------------------------------------------ devices, profiles, admin

    @Test fun deviceRulesApply() {
        val dev = DevicePolicy("tv", kidsOnly = true, allowedProfiles = setOf(2))
        assertEquals(AccessOutcome.DeviceProhibited, ParentalPolicyEngine.evaluateContentAccess(movie(15, "G"), ctx(adult, device = dev)).outcome)
        assertEquals(AccessOutcome.RequiresAdminAuth, ParentalPolicyEngine.evaluateProfileAccess(adult, kids, dev, now).outcome)
        assertTrue(ParentalPolicyEngine.evaluateProfileAccess(kids, null, dev, now).allowed)
        assertEquals(ReasonCode.DeviceCastingOff, ParentalPolicyEngine.evaluatePlaybackAccess(movie(16, "G"), ctx(adult, device = DevicePolicy("ipad", castingAllowed = false)), PlaybackRoute.Casting).reason)
    }

    @Test fun leavingKidsProfileNeedsParent() {
        assertEquals(AccessOutcome.RequiresAdminAuth, ParentalPolicyEngine.evaluateProfileAccess(adult, kids, null, now).outcome)
        assertTrue(ParentalPolicyEngine.evaluateProfileAccess(kids, adult, null, now).allowed)
        val guest = ProfilePresets.forKind(ProfileKind.Guest, 5, nowMs = now)
        assertEquals(ReasonCode.GuestExpired, ParentalPolicyEngine.evaluateProfileAccess(guest, adult, null, now + 25 * 3_600_000L).reason)
    }

    @Test fun adminActionsNeedRoleAndSession() {
        assertEquals(AccessOutcome.RequiresAdminAuth, ParentalPolicyEngine.evaluateAdministrativeAccess(AdminAction.ChangeMaturity, HouseholdRole.Owner, false).outcome)
        assertEquals(ReasonCode.RoleTooLow, ParentalPolicyEngine.evaluateAdministrativeAccess(AdminAction.DeleteProfile, HouseholdRole.Admin, true).reason)
        assertTrue(ParentalPolicyEngine.evaluateAdministrativeAccess(AdminAction.AddTime, HouseholdRole.Caregiver, true).allowed)
        assertFalse(ParentalPolicyEngine.evaluateAdministrativeAccess(AdminAction.AddTime, HouseholdRole.KidsDevice, true).allowed)
    }

    @Test fun featureSwitchesForLittleKids() {
        for (f in listOf(Feature.TextSearch, Feature.AutoplayNextEpisode, Feature.AutoplayPreviews, Feature.Trailers, Feature.ExternalPlayers, Feature.ThirdPartySync, Feature.Downloads, Feature.LiveTv)) {
            assertFalse(ParentalPolicyEngine.evaluateFeatureAccess(f, little).allowed, "$f should be off")
        }
        assertTrue(ParentalPolicyEngine.evaluateFeatureAccess(Feature.TextSearch, adult).allowed)
        assertFalse(ParentalPolicyEngine.evaluateFeatureAccess(Feature.Settings, kids).allowed)
    }

    @Test fun bedtimeAndCalmModesStopAutoplay() {
        val kidsFeaturesOn = kids.copy(features = kids.features.copy(autoplayNextEpisode = true, autoplayNextMovie = true, autoplayPreviews = true))
        assertTrue(ParentalPolicyEngine.evaluateFeatureAccess(Feature.AutoplayNextEpisode, kidsFeaturesOn).allowed)
        val bedtime = kidsFeaturesOn.copy(bedtimeMode = true)
        for (f in listOf(Feature.AutoplayNextEpisode, Feature.AutoplayNextMovie, Feature.AutoplayPreviews)) {
            assertFalse(ParentalPolicyEngine.evaluateFeatureAccess(f, bedtime).allowed, "$f should be off at bedtime")
        }
        val calm = kidsFeaturesOn.copy(sensoryFriendly = true)
        assertFalse(ParentalPolicyEngine.evaluateFeatureAccess(Feature.AutoplayPreviews, calm).allowed)
        assertTrue(ParentalPolicyEngine.evaluateFeatureAccess(Feature.AutoplayNextEpisode, calm).allowed)
    }

    @Test fun adultPresetIsUnrestricted() {
        assertFalse(adult.isRestricted)
        assertTrue(kids.isRestricted)
        assertTrue(kids.usesKidsInterface && little.usesKidsInterface && !teen.usesKidsInterface)
    }

    @Test fun childTextNeverNamesTheTitle() {
        for (code in ReasonCode.entries) assertFalse(ReasonText.child(code).contains("PG"))
    }
}
