package com.nuvio.app.features.homeengine

import com.nuvio.app.features.explore.ExploreCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Phase 3 integrity: the catalogue, the verified seeds, the keyword ids and the universes. */
class HomeRegistryTest {
    private val defs = HomeRowRegistry.definitions

    @Test fun all110PrimaryDefinitionsAreNumberedOnceEach() {
        val primary = HomeRowRegistry.primary
        assertEquals((1..110).toList(), primary.map { it.number }.sorted(), "primary numbers")
        assertEquals(110, primary.size)
    }

    @Test fun definitionIdsAreUnique() {
        val dupes = defs.groupBy { it.id }.filterValues { it.size > 1 }.keys
        assertTrue(dupes.isEmpty(), "duplicate ids: $dupes")
    }

    @Test fun everyVariantHasAnExistingParentThatListsIt() {
        defs.filter { it.parent != null }.forEach { v ->
            val parent = HomeRowRegistry[v.parent!!]
            assertTrue(parent != null, "${v.id}: parent ${v.parent} missing")
            assertEquals(parent.number, v.number, "${v.id} shares its parent's number")
            val listed = parent.sources.filterIsInstance<CandidateSource.Variants>().flatMap { it.ids }
            assertTrue(v.id in listed || parent.sources.none { it is CandidateSource.Variants }, "${v.id} not listed by ${parent.id}")
        }
    }

    @Test fun everyKeywordTermResolvesToAVerifiedId() {
        val unresolved = KeywordRegistry.unresolved(HomeRowRegistry.keywordTerms())
        assertTrue(unresolved.isEmpty(), "unresolved keyword terms: $unresolved")
        assertTrue(HomeRowRegistry.keywordTerms().size >= 200, "keyword terms: ${HomeRowRegistry.keywordTerms().size}")
    }

    @Test fun everySeedReferenceIsAVerifiedTitle() {
        val missing = HomeRegistryData.seeds.flatMap { (list, keys) -> keys.filter { CuratedContentRegistry.title(it) == null }.map { "$list:$it" } }
        assertTrue(missing.isEmpty(), "seed keys without a verified title: $missing")
        assertTrue(CuratedContentRegistry.titleCount >= 400, "verified titles: ${CuratedContentRegistry.titleCount}")
        assertTrue(HomeRegistryData.titles.all { it.tmdbId > 0 && it.name.isNotBlank() })
        assertEquals(HomeRegistryData.titles.size, HomeRegistryData.titles.distinctBy { it.key }.size, "duplicate verified titles")
    }

    @Test fun curatedSourcesPointAtSeedListsAndExistingExploreCollections() {
        defs.forEach { d ->
            (d.sources + d.fallback).filterIsInstance<CandidateSource.Curated>().forEach { c ->
                c.exploreCollections.forEach { id -> assertTrue(ExploreCatalog[id] != null, "${d.id}: Explore collection $id missing") }
            }
            (d.sources + d.fallback).filterIsInstance<CandidateSource.Collections>().forEach { c ->
                c.ids.forEach { id -> assertTrue(ExploreCatalog[id] != null, "${d.id}: collection $id missing") }
            }
            d.viewAll?.let { assertTrue(ExploreCatalog[it] != null, "${d.id}: view-all $it missing") }
        }
    }

    @Test fun seasonalDefinitionsNameKnownEvents() {
        val known = SeasonalCalendar.events.map { it.id }.toSet()
        defs.flatMap { d -> d.context.seasonalEvents.map { d.id to it } }.forEach { (id, e) -> assertTrue(e in known, "$id: unknown event $e") }
        assertTrue(defs.count { it.family == RowFamily.Seasonal } >= 14)
    }

    @Test fun twentySpecUniversesResolve() {
        assertEquals(20, UniverseRegistry.specCount)
        UniverseRegistry.all.forEach { u -> assertTrue(u.members.isNotEmpty() || u.collectionIds.isNotEmpty(), "${u.id} is empty") }
        // Alien and Predator are a crossover family, not one flattened continuity.
        assertEquals(UniverseRelation.Crossover, UniverseRegistry.all.first { it.id == "alien" }.relation)
    }

    @Test fun holidayEpisodeRowsUseTheVerifiedEpisodeCatalog() {
        defs.flatMap { d -> d.sources.filterIsInstance<CandidateSource.Episodes>() }.forEach { e ->
            assertTrue(com.nuvio.app.features.explore.HolidayEpisodes.of(e.registryId).size >= 50, "${e.registryId} too small")
        }
    }

    @Test fun familyRowsAreFamilySafe() {
        defs.filter { it.id.contains("family") && it.family != RowFamily.Personal && it.id != "family-gatherings" }.forEach { d ->
            assertTrue(d.filter.familySafe, "${d.id} should be family safe")
        }
    }
}
