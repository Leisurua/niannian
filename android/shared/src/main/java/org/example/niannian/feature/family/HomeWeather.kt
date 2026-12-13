package org.example.niannian.feature.family

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.example.niannian.ui.*
import org.json.JSONObject
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class WeatherCity(val label: String, val latitude: Double, val longitude: Double, val id: Int? = null) {
    fun json(): String = JSONObject().put("label", label).put("latitude", latitude).put("longitude", longitude)
        .apply { id?.let { put("id", it) } }.toString()
    companion object {
        fun parse(value: JSONObject): WeatherCity {
            val city = WeatherCity(value.getString("label"), value.getDouble("latitude"), value.getDouble("longitude"),
                if (value.has("id")) value.getInt("id").also { require(it > 0) } else null)
            require(city.label.isNotBlank() && city.latitude in -90.0..90.0 && city.longitude in -180.0..180.0)
            return city
        }
    }
}

internal data class HomeWeather(val temperature: Double, val code: Int, val time: Instant, val offset: Int) {
    val condition: WeatherCondition get() = WeatherCondition.fromWmoCode(code)
}

internal data class HourlyWeatherPoint(
    val time: Instant,
    val temperature: Double,
    val code: Int,
    val precipitationProbability: Int,
)

internal data class DailyWeatherPoint(
    val date: LocalDate,
    val code: Int,
    val tempMin: Double,
    val tempMax: Double,
)

internal data class WeatherDetail(
    val apparentTemperature: Double? = null,
    val humidity: Int? = null,
    val windSpeedKmh: Double? = null,
    val hourly: List<HourlyWeatherPoint> = emptyList(),
    val daily: List<DailyWeatherPoint> = emptyList(),
)

internal data class WeatherForecastResult(
    val current: HomeWeather,
    val detail: WeatherDetail? = null,
)

internal data class WeatherState(
    val city: WeatherCity? = null,
    val weather: HomeWeather? = null,
    val detail: WeatherDetail? = null,
    val matches: List<WeatherCity> = emptyList(),
    val busy: Boolean = false,
    val error: String = "",
)

internal fun weatherDescription(code: Int): String = when (code) {
    0 -> "晴"; 1 -> "大部晴朗"; 2 -> "多云"; 3 -> "阴"; 45, 48 -> "雾"
    51, 53, 55 -> "毛毛雨"; 56, 57, 66, 67 -> "冻雨"; 61, 63, 65 -> "雨"
    71, 73, 75, 77 -> "雪"; 80, 81, 82 -> "阵雨"; 85, 86 -> "阵雪"
    95 -> "雷雨"; 96, 99 -> "雷雨伴冰雹"; else -> "天气状态未知"
}

internal fun parseHomeWeather(json: JSONObject, now: Instant = Instant.now()): HomeWeather {
    val current = json.getJSONObject("current")
    require(json.getJSONObject("current_units").getString("temperature_2m") == "°C")
    val result = HomeWeather(current.getDouble("temperature_2m"), current.getInt("weather_code"),
        Instant.ofEpochSecond(current.getLong("time")), json.getInt("utc_offset_seconds"))
    require(result.temperature.isFinite() && result.time.isAfter(now.minusSeconds(10800)) &&
        !result.time.isAfter(now.plusSeconds(1800)))
    ZoneOffset.ofTotalSeconds(result.offset)
    return result
}

internal fun parseWeatherDetail(json: JSONObject, current: HomeWeather): WeatherDetail? {
    val currentObj = json.optJSONObject("current")
    val apparent = currentObj?.takeIf { it.has("apparent_temperature") && !it.isNull("apparent_temperature") }
        ?.optDouble("apparent_temperature")?.takeIf { it.isFinite() }
    val humidity = currentObj?.takeIf { it.has("relative_humidity_2m") && !it.isNull("relative_humidity_2m") }
        ?.optInt("relative_humidity_2m")?.takeIf { it in 0..100 }
    val wind = currentObj?.takeIf { it.has("wind_speed_10m") && !it.isNull("wind_speed_10m") }
        ?.optDouble("wind_speed_10m")?.takeIf { it.isFinite() && it >= 0.0 }

    val hourlyObj = json.optJSONObject("hourly")
    val hourly = buildList {
        if (hourlyObj != null) {
            val times = hourlyObj.optJSONArray("time")
            val temps = hourlyObj.optJSONArray("temperature_2m")
            val codes = hourlyObj.optJSONArray("weather_code")
            val precips = hourlyObj.optJSONArray("precipitation_probability")
            if (times != null && temps != null && codes != null) {
                val count = minOf(times.length(), temps.length(), codes.length())
                val floor = current.time.minusSeconds(1800)
                for (i in 0 until count) {
                    val epoch = times.optLong(i, -1L)
                    val temp = temps.optDouble(i, Double.NaN)
                    val code = codes.optInt(i, -1)
                    if (epoch <= 0L || !temp.isFinite() || code < 0) continue
                    val instant = Instant.ofEpochSecond(epoch)
                    if (instant.isBefore(floor)) continue
                    val prob = precips?.optInt(i, 0)?.coerceIn(0, 100) ?: 0
                    add(HourlyWeatherPoint(instant, temp, code, prob))
                    if (size >= 24) break
                }
            }
        }
    }

    val zoneOffset = ZoneOffset.ofTotalSeconds(current.offset)
    val dailyObj = json.optJSONObject("daily")
    val daily = buildList {
        if (dailyObj != null) {
            val times = dailyObj.optJSONArray("time")
            val codes = dailyObj.optJSONArray("weather_code")
            val mins = dailyObj.optJSONArray("temperature_2m_min")
            val maxs = dailyObj.optJSONArray("temperature_2m_max")
            if (times != null && codes != null && mins != null && maxs != null) {
                val count = minOf(times.length(), codes.length(), mins.length(), maxs.length(), 7)
                for (i in 0 until count) {
                    val epoch = times.optLong(i, -1L)
                    val code = codes.optInt(i, -1)
                    val tMin = mins.optDouble(i, Double.NaN)
                    val tMax = maxs.optDouble(i, Double.NaN)
                    if (epoch <= 0L || code < 0 || !tMin.isFinite() || !tMax.isFinite()) continue
                    val date = Instant.ofEpochSecond(epoch).atOffset(zoneOffset).toLocalDate()
                    add(DailyWeatherPoint(date, code, minOf(tMin, tMax), maxOf(tMin, tMax)))
                }
            }
        }
    }

    if (apparent == null && humidity == null && wind == null && hourly.isEmpty() && daily.isEmpty()) return null
    return WeatherDetail(apparent, humidity, wind, hourly, daily)
}

internal interface WeatherGateway {
    suspend fun search(name: String): List<WeatherCity>
    suspend fun forecast(city: WeatherCity): HomeWeather
    suspend fun forecastFull(city: WeatherCity): WeatherForecastResult =
        WeatherForecastResult(forecast(city), null)
}

internal class OpenMeteoWeather : WeatherGateway {
    private val client = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()
    private suspend fun get(url: HttpUrl): JSONObject = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(Request.Builder().url(url).build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { continuation.resumeWithException(e) }
            override fun onResponse(call: Call, response: Response) {
                try {
                    val value = response.use { check(it.isSuccessful); JSONObject(it.body!!.string()) }
                    continuation.resume(value)
                } catch (error: Exception) { continuation.resumeWithException(error) }
            }
        })
    }
    override suspend fun search(name: String): List<WeatherCity> {
        val json = get("https://geocoding-api.open-meteo.com/v1/search".toHttpUrl().newBuilder()
            .addQueryParameter("name", name).addQueryParameter("language", "zh")
            .addQueryParameter("count", "6").build())
        val rows = json.optJSONArray("results") ?: return emptyList()
        return (0 until rows.length()).map { index ->
            val row = rows.getJSONObject(index)
            WeatherCity.parse(JSONObject().put("label", listOf(row.getString("name"), row.optString("admin1"),
                row.optString("country")).filter { it.isNotBlank() }.distinct().joinToString(" · "))
                .put("latitude", row.getDouble("latitude")).put("longitude", row.getDouble("longitude")).put("id", row.getInt("id")))
        }
    }
    override suspend fun forecast(city: WeatherCity): HomeWeather = forecastFull(city).current
    override suspend fun forecastFull(city: WeatherCity): WeatherForecastResult {
        val json = get(
            "https://api.open-meteo.com/v1/forecast".toHttpUrl().newBuilder()
                .addQueryParameter("latitude", city.latitude.toString())
                .addQueryParameter("longitude", city.longitude.toString())
                .addQueryParameter("current", "temperature_2m,relative_humidity_2m,apparent_temperature,wind_speed_10m,weather_code")
                .addQueryParameter("hourly", "temperature_2m,weather_code,precipitation_probability")
                .addQueryParameter("daily", "weather_code,temperature_2m_max,temperature_2m_min")
                .addQueryParameter("temperature_unit", "celsius")
                .addQueryParameter("wind_speed_unit", "kmh")
                .addQueryParameter("timezone", "auto")
                .addQueryParameter("timeformat", "unixtime")
                .addQueryParameter("forecast_days", "7")
                .build()
        )
        val current = parseHomeWeather(json)
        val detail = runCatching { parseWeatherDetail(json, current) }.getOrNull()
        return WeatherForecastResult(current, detail)
    }
}

internal class HomeWeatherModel(private val gateway: WeatherGateway, private val scope: CoroutineScope,
    city: WeatherCity? = null) {
    private val current = MutableStateFlow(WeatherState(city = city))
    val state = current.asStateFlow()
    private var job: Job? = null
    private var generation = 0
    fun pause() {
        generation++; job?.cancel()
        current.value = current.value.copy(weather = null, detail = null, matches = emptyList(), busy = false, error = "")
    }
    private fun action(work: suspend (Int) -> Unit) {
        job?.cancel(); val stamp = ++generation
        current.value = current.value.copy(busy = true, error = "")
        job = scope.launch {
            try { work(stamp) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (stamp == generation) current.value = current.value.copy(weather = null,
                detail = null, matches = emptyList(), error = "天气暂时不可用，请检查网络后重试。") }
            finally { if (stamp == generation) current.value = current.value.copy(busy = false) }
        }
    }
    fun search(name: String) {
        current.value = current.value.copy(matches = emptyList())
        action { stamp ->
            require(name.trim().length >= 2)
            val matches = gateway.search(name.trim())
            if (stamp == generation) current.value = current.value.copy(matches = matches,
                error = if (matches.isEmpty()) "未找到城市，请试试完整城市名或拼音。" else "")
        }
    }
    fun quickSelect(name: String, onPicked: (WeatherCity) -> Unit) {
        current.value = current.value.copy(matches = emptyList())
        action { stamp ->
            val matches = gateway.search(name.trim())
            val first = matches.firstOrNull()
            if (stamp != generation) return@action
            if (first == null) {
                current.value = current.value.copy(error = "未找到城市，请试试其他城市。")
            } else {
                onPicked(first)
                val result = gateway.forecastFull(first)
                if (stamp == generation) {
                    current.value = current.value.copy(
                        city = first,
                        weather = result.current,
                        detail = result.detail,
                        matches = emptyList(),
                        error = "",
                    )
                }
            }
        }
    }
    fun select(city: WeatherCity?) {
        pause(); current.value = WeatherState(city = city); refresh()
    }
    fun refresh() {
        val city = current.value.city ?: return
        current.value = current.value.copy(weather = null, detail = null)
        action { stamp ->
            val result = gateway.forecastFull(city)
            if (stamp == generation) current.value = current.value.copy(weather = result.current, detail = result.detail)
        }
    }
}

@Composable
internal fun HomeWeatherContent(
    profile: String,
    online: Boolean,
    onDetailVisibleChange: (Boolean) -> Unit = {},
    content: @Composable (WeatherCity?, HomeWeather?, WeatherCondition?, Boolean, () -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("home-weather", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    val model = remember(profile) {
        HomeWeatherModel(
            OpenMeteoWeather(),
            scope,
            runCatching { WeatherCity.parse(JSONObject(prefs.getString(profile, null) ?: "")) }.getOrNull(),
        )
    }
    val state by model.state.collectAsState()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var foreground by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    var detailOpen by remember(profile) { mutableStateOf(false) }
    val currentDetailChange by rememberUpdatedState(onDetailVisibleChange)
    LaunchedEffect(detailOpen) { currentDetailChange(detailOpen) }
    DisposableEffect(Unit) { onDispose { currentDetailChange(false) } }
    DisposableEffect(lifecycle, model) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) foreground = true
            if (event == Lifecycle.Event.ON_STOP) {
                foreground = false
                model.pause()
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); model.pause() }
    }
    LaunchedEffect(foreground, model, state.city, online) {
        if (!online) model.pause()
        else if (foreground) while (true) { model.refresh(); delay(900_000) }
    }
    val weather = state.weather?.takeIf { online && foreground }
    val detail = state.detail?.takeIf { online && foreground }
    var background by remember(profile) { mutableStateOf<WeatherCondition?>(null) }
    content(state.city, weather, background ?: weather?.condition, online && foreground && state.error.isBlank()) {
        detailOpen = true
    }
    if (detailOpen) {
        WeatherDetailPage(
            city = state.city,
            weather = weather,
            detail = detail,
            sceneOverride = background,
            online = online,
            busy = state.busy,
            error = state.error,
            matches = state.matches,
            onSearch = model::search,
            onQuickPick = { cityName ->
                model.quickSelect(cityName) { chosen ->
                    prefs.edit().putString(profile, chosen.json()).apply()
                }
            },
            onSelectCity = { chosen ->
                prefs.edit().putString(profile, chosen.json()).apply()
                model.select(chosen)
            },
            onRefresh = model::refresh,
            onClearCity = {
                prefs.edit().remove(profile).apply()
                model.select(null)
            },
            onSceneOverride = { background = it },
            onBack = { detailOpen = false },
        )
    }
}
