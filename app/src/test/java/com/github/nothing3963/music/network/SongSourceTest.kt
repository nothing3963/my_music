package com.github.nothing3963.music.network

import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.playback.SourceClients
import com.github.nothing3963.music.playback.StreamResolver
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Offline checks for the SongSource declarations on the clients themselves:
 *  capability sets declared next to the implementations, default-empty
 *  behaviour for unsupported kinds (no network involved). */
class SongSourceTest {

    @Test
    fun capabilities() {
        assertEquals(
            setOf(
                Capability.SONGS, Capability.ARTISTS, Capability.PLAYLISTS, Capability.PLAY_URL,
                Capability.SUGGESTIONS, Capability.HOT_WORDS, Capability.RECOMMENDED,
                Capability.RANKINGS, Capability.CATEGORIES, Capability.LYRICS
            ),
            KuwoClient().capabilities
        )
        assertEquals(
            setOf(Capability.SONGS, Capability.ARTISTS, Capability.PLAYLISTS, Capability.PLAY_URL, Capability.LYRICS),
            KugouClient().capabilities
        )
        assertEquals(
            setOf(
                Capability.SONGS, Capability.ARTISTS, Capability.PLAYLISTS, Capability.ALBUMS,
                Capability.PLAY_URL, Capability.LYRICS
            ),
            QQClient().capabilities
        )
        assertEquals(
            setOf(
                Capability.SONGS, Capability.ARTISTS, Capability.PLAYLISTS, Capability.ALBUMS,
                Capability.PLAY_URL, Capability.RECOMMENDED, Capability.LYRICS,
                Capability.RANKINGS, Capability.CATEGORIES
            ),
            NetEaseClient().capabilities
        )
        assertEquals(
            setOf(
                Capability.SONGS, Capability.ARTISTS, Capability.PLAYLISTS, Capability.ALBUMS,
                Capability.PLAY_URL, Capability.SUGGESTIONS, Capability.EXPLICIT
            ),
            InnertubeClient().capabilities
        )
    }

    @Test
    fun unsupportedKindsReturnEmpty() = runBlocking {
        val kuwo: SongSource = KuwoClient()
        assertTrue(kuwo.searchAlbums("x").isEmpty())
        assertTrue(kuwo.albumDetail("1", "").second.isEmpty())

        val kugou: SongSource = KugouClient()
        assertTrue(kugou.searchPlaylists("x").isEmpty())
        assertTrue(kugou.searchAlbums("x").isEmpty())
        assertTrue(kugou.playlistDetail("1", "").second.isEmpty())
        assertTrue(kugou.suggestions("x").isEmpty())

        val qq: SongSource = QQClient()
        assertTrue(qq.hotWords().isEmpty())
        assertTrue(qq.suggestions("x").isEmpty())
        assertTrue(qq.rankingList().isEmpty())
        assertTrue(qq.recommendedPlaylists().isEmpty())

        val yt: SongSource = InnertubeClient()
        assertTrue(yt.hotWords().isEmpty())
        assertTrue(yt.rankingList().isEmpty())
        assertTrue(yt.tagGroups().isEmpty())
        // Null artist id short-circuits before any network call.
        assertTrue(yt.artistDetail(null, "x").second.isEmpty())
        assertTrue(yt.artistSongs(null, "x").isEmpty())
    }

    @Test
    fun sourceConfigParsing() {
        val all = ALL_SOURCES.toSet()
        // Unset -> default; explicitly empty -> empty; unknown names ignored.
        assertEquals(all, parseSourceSet(null, all))
        assertEquals(emptySet<Source>(), parseSourceSet("", all))
        assertEquals(setOf(Source.KUWO, Source.QQ), parseSourceSet("KUWO,QQ", all))
        assertEquals(setOf(Source.KUWO), parseSourceSet("kuwo,LOCAL,BOGUS", all))
        // Order: parsed first, missing appended in default order, distinct.
        assertEquals(
            listOf(Source.QQ, Source.KUWO, Source.NETEASE, Source.KUGOU, Source.YOUTUBE),
            parseSourceOrder("QQ,KUWO,QQ")
        )
        assertEquals(DEFAULT_CANDIDATE_ORDER, parseSourceOrder(null))
        assertEquals("KUWO,QQ", formatSources(listOf(Source.KUWO, Source.QQ)))
        assertEquals("", formatSources(emptyList()))
    }

    @Test
    fun orderedRecommendationSourcesFiltering() {
        val cfg = SourceConfig(
            searchEnabled = ALL_SOURCES.toSet(),
            rankingsEnabled = setOf(Source.KUWO),
            candidatesEnabled = ALL_SOURCES.toSet(),
            candidateOrder = listOf(Source.NETEASE, Source.KUWO, Source.QQ, Source.YOUTUBE, Source.KUGOU),
            globalEnabled = setOf(Source.KUWO, Source.NETEASE, Source.YOUTUBE),
            recommendationsEnabled = setOf(Source.NETEASE, Source.YOUTUBE)
        )
        // Candidate order preserved, restricted to global ∩ recommendations.
        assertEquals(
            listOf(Source.NETEASE, Source.YOUTUBE),
            orderedRecommendationSources(cfg)
        )
        // Default config: capable sources in default candidate order.
        val default = SourceConfig(
            searchEnabled = ALL_SOURCES.toSet(),
            rankingsEnabled = setOf(Source.KUWO),
            candidatesEnabled = ALL_SOURCES.toSet(),
            candidateOrder = DEFAULT_CANDIDATE_ORDER
        )
        assertEquals(
            listOf(Source.KUWO, Source.NETEASE, Source.YOUTUBE),
            orderedRecommendationSources(default)
        )
        // All recommendations off -> empty.
        assertEquals(
            emptyList<Source>(),
            orderedRecommendationSources(default.copy(recommendationsEnabled = emptySet()))
        )
    }

    @Test
    fun qualityMapsAndDefaults() {
        // Unset source quality falls back to the global-derived default.
        val eff = effectiveQualities(mapOf(Source.KUWO to "SUPER"), "LOW")
        assertEquals("SUPER", eff[Source.KUWO])
        assertEquals("STANDARD", eff[Source.QQ])       // LOW -> STANDARD tier
        assertEquals("standard", eff[Source.NETEASE])  // LOW -> standard
        assertEquals("LOW", eff[Source.YOUTUBE])       // passthrough when valid
        assertEquals("STANDARD", eff[Source.KUGOU])    // LOW -> STANDARD tier
        val effHigh = effectiveQualities(emptyMap(), "ULTRA")
        assertEquals("SUPER", effHigh[Source.KUWO])
        assertEquals("lossless", effHigh[Source.NETEASE])
        assertEquals("LOSSLESS", effHigh[Source.QQ])
        assertEquals("ULTRA", effHigh[Source.YOUTUBE])
        // Round-trip + tolerant parsing.
        val stored = mapOf(Source.QQ to "LOSSLESS", Source.KUWO to "HIGH")
        assertEquals(stored, parseQualityMap(formatQualityMap(stored)))
        assertEquals(mapOf(Source.KUWO to "HIGH"), parseQualityMap("kuwo=HIGH;BOGUS=X;LOCAL=Y"))
        assertEquals(emptyMap<Source, String>(), parseQualityMap(""))
        assertEquals(emptyMap<Source, String>(), parseQualityMap(null))
    }

    @Test
    fun registryIsTheClientsThemselves() {
        val bySource = StreamResolver.sources.associateBy { it.source }
        assertEquals(
            setOf(Source.KUWO, Source.YOUTUBE, Source.KUGOU, Source.QQ, Source.NETEASE),
            bySource.keys
        )
        // No adapter layer: registry entries are the client instances.
        assertSame(SourceClients.find<KuwoClient>(StreamResolver.sources), StreamResolver.sourceOf(Source.KUWO))
        assertSame(SourceClients.find<InnertubeClient>(StreamResolver.sources), StreamResolver.sourceOf(Source.YOUTUBE))
        assertTrue(StreamResolver.sourceOf(Source.QQ) is QQClient)
        assertTrue(Capability.ALBUMS in bySource.getValue(Source.QQ).capabilities)
        assertTrue(Capability.ALBUMS !in bySource.getValue(Source.KUWO).capabilities)
        assertTrue(Capability.PLAYLISTS in bySource.getValue(Source.KUGOU).capabilities)
    }
}
