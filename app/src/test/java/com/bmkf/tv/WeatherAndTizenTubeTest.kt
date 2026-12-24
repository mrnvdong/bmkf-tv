package com.bmkf.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.bmkf.tv.data.daily.TizenTubeSuggestRepository
import com.bmkf.tv.data.daily.TizenTubeVideoItem
import com.bmkf.tv.data.daily.WeatherForecastRepository
import com.bmkf.tv.data.livetv.LiveChannelAggregator
import com.bmkf.tv.data.model.VoiceIntent
import com.bmkf.tv.data.voice.VietnameseIntentParser

class WeatherAndTizenTubeTest {

    @Test
    fun parsesOpenMeteoVietnamForecastJsonCleanly() {
        val sampleJson = """
            {
              "current": {
                "temperature_2m": 19.4,
                "apparent_temperature": 19.8,
                "relative_humidity_2m": 71,
                "weather_code": 3,
                "wind_speed_10m": 6.7
              },
              "daily": {
                "time": ["2026-12-24","2026-12-25","2026-12-26","2026-12-27","2026-12-28"],
                "weather_code": [3, 61, 0, 2, 80],
                "temperature_2m_max": [22.1, 20.4, 24.0, 25.2, 21.8],
                "temperature_2m_min": [15.2, 14.9, 16.1, 17.0, 15.5],
                "precipitation_probability_max": [20, 75, 5, 15, 60]
              }
            }
        """.trimIndent()
        val hanoi = WeatherForecastRepository.CITIES.first()
        val snap = WeatherForecastRepository.parseOpenMeteoJson(sampleJson, hanoi, 1_798_000_000_000L)
        assertNotNull(snap)
        snap!!
        assertEquals("Hà Nội", snap.cityName)
        assertEquals(19, snap.tempC)
        assertEquals(20, snap.feelsLikeC)
        assertEquals(71, snap.humidityPct)
        assertEquals(7, snap.windKmh)
        assertEquals(5, snap.daily.size)
        assertEquals("Hôm nay", snap.daily[0].dayLabel)
        assertEquals("24/12", snap.daily[0].dateShort)
        assertEquals("Ngày mai", snap.daily[1].dayLabel)
        assertEquals(75, snap.daily[1].rainChancePct)
        assertEquals("Nhiều mây", WeatherForecastRepository.shortConditionVi(3))
        assertEquals("Mưa nhẹ", WeatherForecastRepository.shortConditionVi(61))
    }

    @Test
    fun parsesTizenTubeInnerTubeJsonAndAtomFallbackAndInterleavesUniquely() {
        val sampleInnerTube = """
            {
              "contents": {
                "twoColumnSearchResultsRenderer": {
                  "primaryContents": {
                    "sectionListRenderer": {
                      "contents": [
                        {
                          "itemSectionRenderer": {
                            "contents": [
                              {
                                "videoRenderer": {
                                  "videoId": "N34c2XJY3NQ",
                                  "title": {"runs": [{"text": "Thời sự toàn cảnh trưa 24/12"}]},
                                  "ownerText": {"runs": [{"text": "VTV24"}]},
                                  "lengthText": {"simpleText": "29:55"}
                                }
                              },
                              {
                                "videoRenderer": {
                                  "videoId": "bad_id",
                                  "title": {"runs": [{"text": "Should ignore"}]},
                                  "ownerText": {"runs": [{"text": "X"}]}
                                }
                              }
                            ]
                          }
                        }
                      ]
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val parsed = TizenTubeSuggestRepository.parseInnerTubeSearchJson(sampleInnerTube, "Thời sự")
        assertEquals(1, parsed.size)
        assertEquals("N34c2XJY3NQ", parsed[0].videoId)
        assertEquals("VTV24", parsed[0].channelName)
        assertEquals("29:55", parsed[0].durationText)
        assertTrue(parsed[0].thumbnailUrl.contains("N34c2XJY3NQ"))

        val sampleAtom = """
            <feed>
              <entry>
                <yt:videoId>ad6t1EdWjuY</yt:videoId>
                <title>Tin nhanh &amp; Thời tiết</title>
                <author><name>VTV24</name></author>
              </entry>
            </feed>
        """.trimIndent()
        val rss = TizenTubeSuggestRepository.parseYouTubeAtomXml(sampleAtom, "VTV24")
        assertEquals(1, rss.size)
        assertEquals("ad6t1EdWjuY", rss[0].videoId)
        assertEquals("Tin nhanh & Thời tiết", rss[0].title)

        val interleaved = TizenTubeSuggestRepository.interleaveUnique(
            listOf(parsed, rss, listOf(TizenTubeVideoItem("N34c2XJY3NQ", "Dup", "Ch"))),
            maxTotal = 10
        )
        assertEquals(2, interleaved.size)
        assertTrue(TizenTubeSuggestRepository.isValidVideoId("ad6t1EdWjuY"))
        assertFalse(TizenTubeSuggestRepository.isValidVideoId("short"))
    }

    @Test
    fun parsesWeatherVoiceCommandsWithMovieGuard() {
        val seeds = LiveChannelAggregator.buildSeedChannels()
        assertEquals(VoiceIntent.OpenWeather, VietnameseIntentParser.parse("dự báo thời tiết hôm nay", seeds))
        assertEquals(VoiceIntent.OpenWeather, VietnameseIntentParser.parse("thời tiết miền bắc hôm nay", seeds))
        assertEquals(VoiceIntent.OpenWeather, VietnameseIntentParser.parse("hôm nay có mưa không", seeds))
        val movie = VietnameseIntentParser.parse("tìm phim thời tiết", seeds)
        assertTrue(movie is VoiceIntent.SearchMovies)
        val song = VietnameseIntentParser.parse("bài hát có mưa không", seeds)
        assertFalse(song is VoiceIntent.OpenWeather)
    }

    @Test
    fun openMeteoParserSurvivesNullAndMalformedJsonNodes() {
        val hanoi = WeatherForecastRepository.CITIES.first()
        assertNull(WeatherForecastRepository.parseOpenMeteoJson("""{"current": null, "daily": null}""", hanoi, 1L))
        assertNull(WeatherForecastRepository.parseOpenMeteoJson("""{"current": {"temperature_2m": null}, "daily": {}}""", hanoi, 1L))
        assertNull(WeatherForecastRepository.parseOpenMeteoJson("""not json""", hanoi, 1L))
    }
}
