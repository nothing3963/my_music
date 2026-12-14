package com.github.nothing3963.music.network

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InnertubeParseTest {
    private val client = InnertubeClient()
    private val json = Json { ignoreUnknownKeys = true }

    private fun obj(s: String) = json.parseToJsonElement(s) as kotlinx.serialization.json.JsonObject

    @Test fun parseSearchItem() {
        val resp = kotlinx.serialization.json.buildJsonObject {
            put("contents", kotlinx.serialization.json.buildJsonObject {
                put("tabbedSearchResultsRenderer", kotlinx.serialization.json.buildJsonObject {
                    put("tabs", kotlinx.serialization.json.buildJsonArray {
                        add(kotlinx.serialization.json.buildJsonObject {
                            put("tabRenderer", kotlinx.serialization.json.buildJsonObject {
                                put("content", kotlinx.serialization.json.buildJsonObject {
                                    put("sectionListRenderer", kotlinx.serialization.json.buildJsonObject {
                                        put("contents", kotlinx.serialization.json.buildJsonArray {
                                            add(kotlinx.serialization.json.buildJsonObject {
                                                put("musicShelfRenderer", kotlinx.serialization.json.buildJsonObject {
                                                    put("contents", kotlinx.serialization.json.buildJsonArray {
                                                        add(itemJson())
                                                    })
                                                })
                                            })
                                        })
                                    })
                                })
                            })
                        })
                    })
                })
            })
        }
        val results = client.parseSearch(resp)
        assertEquals(1, results.songs.size)
        val song = results.songs[0]
        assertEquals("dQw4w9WgXcQ", song.id)
        assertEquals("Never Gonna Give You Up", song.title)
        assertEquals("Rick Astley", song.artists.firstOrNull()?.name)
        assertEquals("MPREb9nMjKcPpoxYs", song.album?.id)
        assertEquals(213L, song.duration)
        assertTrue(song.thumbnailUrl?.contains("ytimg") == true)
    }

    private fun itemJson() = kotlinx.serialization.json.buildJsonObject {
        put("musicResponsiveListItemRenderer", kotlinx.serialization.json.buildJsonObject {
            put("thumbnail", kotlinx.serialization.json.buildJsonObject {
                put("thumbnails", kotlinx.serialization.json.buildJsonArray {
                    add(kotlinx.serialization.json.buildJsonObject {
                        put("url", kotlinx.serialization.json.JsonPrimitive("http://i.ytimg.com/vi/x/default.jpg"))
                    })
                })
            })
            put("flexColumns", kotlinx.serialization.json.buildJsonArray {
                add(kotlinx.serialization.json.buildJsonObject {
                    put("musicResponsiveListItemFlexColumnRenderer", kotlinx.serialization.json.buildJsonObject {
                        put("text", kotlinx.serialization.json.buildJsonObject {
                            put("runs", kotlinx.serialization.json.buildJsonArray {
                                add(kotlinx.serialization.json.buildJsonObject {
                                    put("text", kotlinx.serialization.json.JsonPrimitive("Never Gonna Give You Up"))
                                    put("navigationEndpoint", kotlinx.serialization.json.buildJsonObject {
                                        put("watchEndpoint", kotlinx.serialization.json.buildJsonObject {
                                            put("videoId", kotlinx.serialization.json.JsonPrimitive("dQw4w9WgXcQ"))
                                        })
                                    })
                                })
                            })
                        })
                    })
                })
                add(kotlinx.serialization.json.buildJsonObject {
                    put("musicResponsiveListItemFlexColumnRenderer", kotlinx.serialization.json.buildJsonObject {
                        put("text", kotlinx.serialization.json.buildJsonObject {
                        put("runs", kotlinx.serialization.json.buildJsonArray {
                            add(runJson("Rick Astley", browseId = "UC2XBssdT2CD4i8GWdYlwmA"))
                            add(runJson(" \u2022 "))
                            add(runJson("Whenever You Need Somebody", browseId = "MPREb9nMjKcPpoxYs"))
                            add(runJson(" \u2022 "))
                            add(runJson("3:33"))
                        })
                        })
                    })
                })
            })
        })
    }

    private fun runJson(text: String, browseId: String? = null) =
        kotlinx.serialization.json.buildJsonObject {
            put("text", kotlinx.serialization.json.JsonPrimitive(text))
            if (browseId != null) {
                put("navigationEndpoint", kotlinx.serialization.json.buildJsonObject {
                    put("browseEndpoint", kotlinx.serialization.json.buildJsonObject {
                        put("browseId", kotlinx.serialization.json.JsonPrimitive(browseId))
                    })
                })
            }
        }

    @Test fun parsePlayerFiltersAudioAndSorts() {
        val resp = obj(
            """{"streamingData":{"adaptiveFormats":[
              {"itag":140,"mimeType":"audio/mp4","codecs":"mp4a.40.2","bitrate":128000,"url":"http://example.com/a140","contentLength":"1000"},
              {"itag":251,"mimeType":"audio/webm","codecs":"opus","bitrate":160000,"url":"http://example.com/a251","contentLength":"2000"},
              {"itag":137,"mimeType":"video/mp4","codecs":"avc1","bitrate":4000000,"url":"http://example.com/v137"}
            ]},"playerConfig":{"audioConfig":{"loudnessDb":-7.5}}}"""
        )
        val formats = client.parsePlayer(resp)
        assertEquals(2, formats.size)
        assertEquals(251, formats[0].itag)
        assertEquals(140, formats[1].itag)
        assertEquals(-7.5, formats[0].loudnessDb!!, 0.001)
    }

    private fun listItemJson(title: String, byline: List<Pair<String, String?>>, navBrowseId: String?) =
        kotlinx.serialization.json.buildJsonObject {
            put("musicResponsiveListItemRenderer", kotlinx.serialization.json.buildJsonObject {
                put("thumbnail", kotlinx.serialization.json.buildJsonObject {
                    put("thumbnails", kotlinx.serialization.json.buildJsonArray {
                        add(kotlinx.serialization.json.buildJsonObject {
                            put("url", kotlinx.serialization.json.JsonPrimitive("http://i.ytimg.com/vi/x/default.jpg"))
                        })
                    })
                })
                if (navBrowseId != null) {
                    put("navigationEndpoint", kotlinx.serialization.json.buildJsonObject {
                        put("browseEndpoint", kotlinx.serialization.json.buildJsonObject {
                            put("browseId", kotlinx.serialization.json.JsonPrimitive(navBrowseId))
                        })
                    })
                }
                put("flexColumns", kotlinx.serialization.json.buildJsonArray {
                    add(kotlinx.serialization.json.buildJsonObject {
                        put("musicResponsiveListItemFlexColumnRenderer", kotlinx.serialization.json.buildJsonObject {
                            put("text", kotlinx.serialization.json.buildJsonObject {
                                put("runs", kotlinx.serialization.json.buildJsonArray {
                                    add(runJson(title))
                                })
                            })
                        })
                    })
                    add(kotlinx.serialization.json.buildJsonObject {
                        put("musicResponsiveListItemFlexColumnRenderer", kotlinx.serialization.json.buildJsonObject {
                            put("text", kotlinx.serialization.json.buildJsonObject {
                                put("runs", kotlinx.serialization.json.buildJsonArray {
                                    byline.forEach { (txt, bid) -> add(runJson(txt, bid)) }
                                })
                            })
                        })
                    })
                })
            })
        }

    @Test fun searchChipsExtractsTitlesAndParams() {
        val resp = obj(
            """{"contents":{"sectionListRenderer":{"contents":[{"musicResponsiveListItemRenderer":{}}]},"header":{"chipCloudRenderer":{"chips":[
              {"chipCloudChipRenderer":{"text":{"runs":[{"text":"Artists"}]},"navigationEndpoint":{"searchEndpoint":{"params":"EgWKAQIgXWo="}}}},
              {"chipCloudChipRenderer":{"text":{"runs":[{"text":"Songs"}]},"navigationEndpoint":{"searchEndpoint":{"params":"EgWKAQIIAWo="}}}}
            ]}}}}"""
        )
        val chips = client.searchChips(resp)
        assertEquals(listOf("Artists" to "EgWKAQIgXWo=", "Songs" to "EgWKAQIIAWo="), chips)
    }

    @Test fun parseArtistItems() {
        val resp = kotlinx.serialization.json.buildJsonObject {
            put("contents", kotlinx.serialization.json.buildJsonArray {
                add(listItemJson("Taylor Swift", listOf("Artist" to null, " • " to null, "459M monthly audience" to null), "UCPC0L1d253x-KuMNwa05TpA"))
            })
        }
        val artists = client.parseArtistItems(resp)
        assertEquals(1, artists.size)
        assertEquals("UCPC0L1d253x-KuMNwa05TpA", artists[0].id)
        assertEquals("Taylor Swift", artists[0].name)
        assertEquals("459M monthly audience", artists[0].songCountText)
    }

    @Test fun parsePlaylistItems() {
        val resp = kotlinx.serialization.json.buildJsonObject {
            put("contents", kotlinx.serialization.json.buildJsonArray {
                add(listItemJson("Top Songs", listOf("YouTube Music" to null, " • " to null, "44 songs" to null), "VLRDCLAK5uy_test"))
            })
        }
        val playlists = client.parsePlaylistItems(resp)
        assertEquals(1, playlists.size)
        assertEquals("VLRDCLAK5uy_test", playlists[0].id)
        assertEquals("Top Songs", playlists[0].title)
        assertEquals(44, playlists[0].songCount)
    }
}
