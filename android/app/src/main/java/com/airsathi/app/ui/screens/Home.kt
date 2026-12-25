package com.airsathi.app.ui.screens

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.airsathi.app.R
import com.airsathi.app.ui.MainViewModel
import com.airsathi.app.ui.UiState
import com.airsathi.app.ui.components.ForecastChart
import com.airsathi.app.ui.components.ForecastStrip
import com.airsathi.app.ui.components.LocationResult
import com.airsathi.app.ui.components.appLocale
import com.airsathi.app.ui.components.rememberLocationFinder
import com.airsathi.app.ui.components.clockLabel
import com.airsathi.app.ui.components.Pill
import com.airsathi.app.ui.components.Sathi
import com.airsathi.app.ui.components.SectionCard
import com.airsathi.app.ui.components.StationPicker
import com.airsathi.app.ui.components.categoryName
import com.airsathi.app.ui.components.niceDate
import com.airsathi.app.ui.components.pollutantName
import com.airsathi.app.ui.theme.aqiColor
import com.airsathi.app.ui.theme.onAqiColor
import com.airsathi.app.data.Now
import com.airsathi.app.util.Speaker
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/** Nearest station farther than this: say readings may differ. Farther than NONE_KM: no station is really near. */
private const val FAR_KM = 25.0
private const val NONE_KM = 80.0

@Composable
fun HomeScreen(vm: MainViewModel, st: UiState, openForecast: () -> Unit, openLogin: () -> Unit) {
    val ctx = LocalContext.current
    val speaker = remember { Speaker(ctx) }
    DisposableEffect(Unit) { onDispose { speaker.shutdown() } }
    val d = st.detail
    val now = d?.now
    val cat = now?.category
    val color = aqiColor(cat?.color)
    val adv = st.advice?.advice_now
    val who = st.member?.name ?: stringResource(R.string.guest)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).background(MaterialTheme.colorScheme.background)) {
        if (st.loading) LinearProgressIndicator(Modifier.fillMaxWidth())

        // banners: demo, offline, data source
        if (st.settings.demo && d != null) {
            Box(Modifier.fillMaxWidth().background(Color(0xFF37474F)).padding(8.dp)) {
                Text(stringResource(R.string.demo_banner, d.period_label ?: "", niceDate(now?.ts)), color = Color.White,
                    style = MaterialTheme.typography.labelLarge, modifier = Modifier.align(Alignment.Center))
            }
        }
        st.offlineSince?.let {
            Box(Modifier.fillMaxWidth().background(Color(0xFFB71C1C)).padding(8.dp)) {
                Text(stringResource(R.string.offline_banner, it), color = Color.White, modifier = Modifier.align(Alignment.Center))
            }
        }

        // who + station, with "Use my location"
        var locMsg by rememberSaveable { mutableStateOf<String?>(null) }
        val msgDenied = stringResource(R.string.location_denied)
        val msgOff = stringResource(R.string.location_off)
        val fmtNear = stringResource(R.string.location_near)
        val fmtFar = stringResource(R.string.location_far)
        val fmtNone = stringResource(R.string.location_none_near)
        val findMe = rememberLocationFinder(st.stations) { r ->
            locMsg = when (r) {
                is LocationResult.Found -> {
                    vm.setStation(r.station.id)
                    val km = if (r.km < 10) String.format(java.util.Locale.ROOT, "%.1f", r.km) else r.km.roundToInt().toString()
                    val name = "${r.station.name}, ${r.station.city}"
                    when {
                        r.km <= FAR_KM -> String.format(fmtNear, name, km)
                        r.km <= NONE_KM -> String.format(fmtFar, name, km)
                        else -> String.format(fmtNone, name, km)
                    }
                }
                LocationResult.Denied -> msgDenied
                LocationResult.Unavailable -> msgOff
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            StationPicker(st.stations, d?.station?.id ?: st.settings.station) { vm.setStation(it); locMsg = null }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = findMe) { Icon(Icons.Filled.MyLocation, contentDescription = stringResource(R.string.use_my_location)) }
            IconButton(onClick = { vm.refreshAll() }) { Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.retry)) }
        }
        locMsg?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp))
        }
        val members = st.me?.members.orEmpty()
        if (members.size > 1) {
            LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(members) { m ->
                    FilterChip(selected = m.id == st.member?.id, onClick = { vm.selectMember(m.id) }, label = { Text(m.name ?: "") })
                }
            }
        }

        if (d == null) {
            SectionCard {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Sathi(null, Color(0xFFB0BEC5), size = 110.dp, description = "Sathi")
                    Text(if (st.loading) stringResource(R.string.loading) else stringResource(R.string.error_network), textAlign = TextAlign.Center)
                    if (!st.loading) Button(onClick = { vm.refreshAll() }, modifier = Modifier.padding(top = 12.dp).height(48.dp)) {
                        Text(stringResource(R.string.retry))
                    }
                }
            }
            return@Column
        }

        // the big AQI card
        val locale = appLocale()
        val demo = st.settings.demo
        Column(
            Modifier.fillMaxWidth().padding(16.dp).background(color.copy(alpha = 0.22f), MaterialTheme.shapes.large).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.aqi_24h), style = MaterialTheme.typography.titleMedium)
            val catDesc = categoryName(cat?.key)
            Crossfade(targetState = cat?.index, animationSpec = tween(180), label = "sathi") { idx ->
                Sathi(idx, if (idx == null) Color(0xFFB0BEC5) else color, size = 150.dp, description = catDesc)
            }
            if (now?.aqi != null) {
                Crossfade(targetState = now.aqi.toInt(), animationSpec = tween(180), label = "aqi") { v ->
                    Text("$v", style = MaterialTheme.typography.displayLarge)
                }
                Pill(categoryName(cat?.key), color, onAqiColor(cat?.index))
                now.dominant?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(stringResource(R.string.main_pollutant, pollutantName(it)), style = MaterialTheme.typography.bodyLarge)
                }
                Text(stringResource(R.string.aqi_24h_note), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            } else {
                Text(stringResource(R.string.no_data), textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(8.dp))
            // where the number comes from and how old it is: always visible, in the person's language
            Text(sourceLine(now, demo), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, fontWeight = FontWeight.Medium)
            // the air this hour (the AQI above is an average, so it can lag behind)
            val pm = now?.pm25_hour
            val pmValue = pm?.value
            if (!demo && pm != null && pmValue != null) {
                val thisHour = try { LocalDateTime.parse(pm.ts) == LocalDateTime.now().truncatedTo(ChronoUnit.HOURS) } catch (e: Exception) { false }
                val head = if (thisHour) stringResource(R.string.pm25_now, pmValue)
                           else stringResource(R.string.pm25_at, clockLabel(pm.ts, locale), pmValue)
                val src = stringResource(if (pm.source == "station") R.string.pm25_src_station else R.string.pm25_src_model)
                Spacer(Modifier.height(6.dp))
                Text("$head ($src)", style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            }
            // a station that has gone quiet: say so plainly
            if (!demo && now != null && now.tier == "estimate") {
                Spacer(Modifier.height(8.dp))
                Text(
                    now.station_last_ts?.let { stringResource(R.string.station_silent_since, niceDate(it)) } ?: stringResource(R.string.station_silent),
                    style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
                    modifier = Modifier.border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp)).padding(10.dp),
                )
            }
            if (adv != null) {
                val catName = categoryName(cat?.key)
                val actions = adv.actions.orEmpty().filter { !it.text.isNullOrBlank() }
                var more by rememberSaveable { mutableStateOf(false) }
                Spacer(Modifier.height(14.dp))
                Text(stringResource(R.string.for_you, who), style = MaterialTheme.typography.titleMedium)
                adv.headline?.text?.let { Text(it, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center) }
                Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    // at most three things to do; the rest behind "More advice"
                    (if (more) actions else actions.take(3)).forEach { a ->
                        Text("• ${a.text}", style = MaterialTheme.typography.bodyLarge)
                        if (more && !a.source.isNullOrBlank()) Text(a.source ?: "", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 14.dp, bottom = 4.dp))
                    }
                    // see-a-doctor advice is never hidden behind "More advice"
                    adv.doctor?.text?.let { Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 6.dp)) }
                    if (more) {
                        adv.tip?.text?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp)) }
                    }
                }
                val hasMore = actions.size > 3 || adv.tip?.text != null || actions.any { !it.source.isNullOrBlank() }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (hasMore) TextButton(onClick = { more = !more }) { Text(stringResource(if (more) R.string.less_advice else R.string.more_advice)) }
                    FilledTonalButton(onClick = {
                        speaker.speak(
                            (listOfNotNull("AQI ${now?.aqi?.toInt() ?: ""}", catName, adv.headline?.text) + actions.take(3).mapNotNull { it.text })
                                .joinToString(". "), st.settings.lang)
                    }) {
                        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.listen))
                    }
                }
            }
        }

        // alert for the selected person in the next 12 h
        val next = st.advice?.advice_next12h
        val worst = st.advice?.worst_next12h
        if (next?.alert == true && worst != null) {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Warning, contentDescription = null, tint = aqiColor(worst.category?.color))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.alert_banner, who), style = MaterialTheme.typography.titleMedium)
                }
                Text("${stringResource(R.string.worst_next_12h)}: ${worst.aqi} (${categoryName(worst.category?.key)}), ${niceDate(worst.target)}")
                next.actions?.forEach { Text("• ${it.text}", style = MaterialTheme.typography.bodyMedium) }
            }
        }

        // forecast
        Text(stringResource(R.string.next_24h), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp))
        if (d.forecast.orEmpty().any { it.aqi != null }) {
            SectionCard { ForecastChart(now?.aqi, d.forecast.orEmpty()) }
        }
        ForecastStrip(d.forecast.orEmpty(), onClick = openForecast)
        TextButton(onClick = openForecast, modifier = Modifier.padding(start = 8.dp)) { Text(stringResource(R.string.how_accurate)) }

        // tip
        st.tip?.let { tip ->
            SectionCard(stringResource(R.string.tip_today)) {
                Text(tip.text ?: "", style = MaterialTheme.typography.bodyLarge)
                Text(tip.source ?: "", style = MaterialTheme.typography.bodySmall)
            }
        }
        if (!st.loggedIn) {
            SectionCard {
                AssistChip(onClick = openLogin, label = { Text(stringResource(R.string.sign_up)) })
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** One line saying where the AQI comes from and how old it is, in the app's own language (the server's label is English). */
@Composable
private fun sourceLine(now: Now?, demo: Boolean): String {
    val locale = appLocale()
    if (now == null) return ""
    if (demo) return now.label ?: ""
    if (now.forecast_now == true) {
        val late = try { ChronoUnit.HOURS.between(OffsetDateTime.parse(now.updated_at), OffsetDateTime.now()).toInt() } catch (e: Exception) { null }
        return if (late != null) stringResource(R.string.src_catchup, late) else now.label ?: ""
    }
    return when (now.tier) {
        "live" -> stringResource(R.string.src_live, clockLabel(now.ts, locale))
        "recent" -> stringResource(R.string.src_recent, clockLabel(now.ts, locale), (now.age_h ?: 0.0).toInt())
        "estimate" -> stringResource(R.string.src_estimate)
        "none" -> stringResource(R.string.no_data)
        else -> now.label ?: ""
    }
}
