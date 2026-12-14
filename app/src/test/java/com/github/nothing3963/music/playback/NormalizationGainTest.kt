package com.github.nothing3963.music.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class NormalizationGainTest {

    @Test fun gainLinearIdentityAtZeroDb() {
        assertEquals(1f, StreamResolver.gainLinearForDb(0.0), 0.0001f)
    }

    @Test fun gainLinearAttenuatesLoudTracks() {
        assertEquals(0.5012f, StreamResolver.gainLinearForDb(-6.0), 0.001f)
        assertEquals(0.2512f, StreamResolver.gainLinearForDb(-12.0), 0.001f)
    }

    @Test fun gainLinearBoostsQuietTracksClamped() {
        assertEquals(1.9953f, StreamResolver.gainLinearForDb(6.0), 0.001f)
        // Beyond +6 dB the boost is clamped.
        assertEquals(1.9953f, StreamResolver.gainLinearForDb(20.0), 0.001f)
        // Beyond -12 dB the cut is clamped.
        assertEquals(0.2512f, StreamResolver.gainLinearForDb(-30.0), 0.001f)
    }

    @Test fun gainLinearDegenerateValuesAreUnity() {
        assertEquals(1f, StreamResolver.gainLinearForDb(Double.NaN), 0.0001f)
        assertEquals(1f, StreamResolver.gainLinearForDb(Double.POSITIVE_INFINITY), 0.0001f)
    }

    @Test fun normalizationGainForRecordedTrack() {
        StreamResolver.recordLoudness("YT:testvid", -6.0)
        assertEquals(0.5012f, StreamResolver.normalizationGainFor("YT:testvid"), 0.001f)
    }

    @Test fun normalizationGainForUnknownTrackIsUnity() {
        assertEquals(1f, StreamResolver.normalizationGainFor("KUWO:123"), 0.0001f)
        assertEquals(1f, StreamResolver.normalizationGainFor(null), 0.0001f)
        StreamResolver.recordLoudness("YT:nanvid", Double.NaN)
        assertEquals(1f, StreamResolver.normalizationGainFor("YT:nanvid"), 0.0001f)
    }
}
