package org.example.niannian.feature.family

import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class HomeWeatherTest {
    private val now = Instant.parse("2026-10-23T06:00:00Z")
    private val first = WeatherCity("测试城市一", 30.0, 120.0)
    private val second = WeatherCity("测试城市二", 40.0, 116.0)
    private val weather = HomeWeather(16.5, 3, now, 28800)
    private fun payload(time: Instant = now) = JSONObject().put("utc_offset_seconds", 28800)
        .put("current_units", JSONObject().put("temperature_2m", "°C"))
        .put("current", JSONObject().put("temperature_2m", 16.5).put("weather_code", 3).put("time", time.epochSecond))

    @Test fun forecastUsesServerTimeAndRejectsMissingOrStaleData() {
        assertEquals(weather, parseHomeWeather(payload(), now))
        assertEquals("阴", weatherDescription(weather.code))
        assertEquals("天气状态未知", weatherDescription(1000))
        for (invalid in listOf(payload(now.minusSeconds(10801)), payload(now.plusSeconds(1801)),
            payload().apply { getJSONObject("current").put("temperature_2m", JSONObject.NULL) },
            payload().apply { getJSONObject("current_units").put("temperature_2m", "°F") })) {
            assertTrue(runCatching { parseHomeWeather(invalid, now) }.isFailure)
        }
    }

    @Test fun cityPreferenceRoundTripsWithoutInventingLocation() {
        assertEquals(first, WeatherCity.parse(JSONObject(first.json())))
        assertTrue(runCatching { WeatherCity.parse(JSONObject(first.json()).put("latitude", 100)) }.isFailure)
        assertEquals(first.copy(id = 1816670), WeatherCity.parse(JSONObject(first.copy(id = 1816670).json())))
        assertNull(WeatherCity.parse(JSONObject(first.json())).id)
    }

    @Test fun noDefaultCityAndFailureNeverFallsBackToSampleWeather() = runBlocking {
        var calls = 0
        var fail = false
        val gateway = object : WeatherGateway {
            override suspend fun search(name: String) = emptyList<WeatherCity>()
            override suspend fun forecast(city: WeatherCity): HomeWeather {
                calls++; if (fail) error("offline"); return weather
            }
        }
        val model = HomeWeatherModel(gateway, this)
        model.refresh(); yield(); assertEquals(0, calls)
        model.select(first); yield(); assertEquals(weather, model.state.value.weather)
        fail = true; model.refresh(); yield()
        assertNull(model.state.value.weather); assertTrue(model.state.value.error.isNotBlank())
        fail = false; model.refresh(); yield()
        assertEquals(weather, model.state.value.weather); assertEquals("", model.state.value.error)
        model.search("不存在的城市"); yield()
        assertTrue(model.state.value.matches.isEmpty()); assertTrue(model.state.value.error.contains("未找到"))
        model.select(null); yield(); assertNull(model.state.value.city); assertNull(model.state.value.weather)
    }

    @Test fun switchingCityAndStoppingDiscardEvenNonCancellableLateResults() = runBlocking {
        val delayed = CompletableDeferred<Unit>()
        val gateway = object : WeatherGateway {
            override suspend fun search(name: String) = listOf(first)
            override suspend fun forecast(city: WeatherCity): HomeWeather {
                if (city == first) withContext(NonCancellable) { delayed.await() }
                return weather.copy(temperature = if (city == first) 10.0 else 20.0)
            }
        }
        val model = HomeWeatherModel(gateway, this)
        model.select(first); yield()
        model.select(second); yield()
        delayed.complete(Unit); yield(); yield()
        assertEquals(second, model.state.value.city)
        assertEquals(20.0, model.state.value.weather!!.temperature, 0.01)
        model.pause(); assertNull(model.state.value.weather); assertNull(model.state.value.detail)
    }

    @Test fun parseWeatherDetailExtractsComfortHourlyAndSevenDayForecast() {
        val currentJson = payload()
        currentJson.getJSONObject("current")
            .put("apparent_temperature", 14.2)
            .put("relative_humidity_2m", 78)
            .put("wind_speed_10m", 11.4)
        val hourlyTimes = JSONArray()
        val hourlyTemps = JSONArray()
        val hourlyCodes = JSONArray()
        val hourlyPrecip = JSONArray()
        for (h in 0 until 26) {
            hourlyTimes.put(now.plusSeconds(h * 3600L).epochSecond)
            hourlyTemps.put(16.0 + h * 0.2)
            hourlyCodes.put(if (h % 2 == 0) 3 else 51)
            hourlyPrecip.put(if (h % 2 == 0) 10 else 45)
        }
        currentJson.put("hourly", JSONObject()
            .put("time", hourlyTimes)
            .put("temperature_2m", hourlyTemps)
            .put("weather_code", hourlyCodes)
            .put("precipitation_probability", hourlyPrecip))

        val dailyTimes = JSONArray()
        val dailyCodes = JSONArray()
        val dailyMin = JSONArray()
        val dailyMax = JSONArray()
        for (d in 0 until 7) {
            dailyTimes.put(now.plusSeconds(d * 86400L).epochSecond)
            dailyCodes.put(if (d == 0) 51 else 1)
            dailyMin.put(9.0 + d)
            dailyMax.put(18.0 + d)
        }
        currentJson.put("daily", JSONObject()
            .put("time", dailyTimes)
            .put("weather_code", dailyCodes)
            .put("temperature_2m_min", dailyMin)
            .put("temperature_2m_max", dailyMax))

        val parsed = requireNotNull(parseWeatherDetail(currentJson, weather))
        assertEquals(14.2, parsed.apparentTemperature!!, 0.01)
        assertEquals(78, parsed.humidity)
        assertEquals(11.4, parsed.windSpeedKmh!!, 0.01)
        assertEquals(24, parsed.hourly.size)
        assertEquals(45, parsed.hourly[1].precipitationProbability)
        assertEquals(7, parsed.daily.size)
        assertEquals(LocalDate.of(2026, 10, 23), parsed.daily.first().date)
        assertEquals(9.0, parsed.daily.first().tempMin, 0.01)
        assertEquals(18.0, parsed.daily.first().tempMax, 0.01)
    }
}
