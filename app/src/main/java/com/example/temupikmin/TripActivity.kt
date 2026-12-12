package com.example.temupikmin

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.core.app.NotificationCompat
import androidx.lifecycle.lifecycleScope
import androidx.work.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.TimeUnit

class TripActivity : ComponentActivity() {
    private lateinit var panel: LinearLayout
    private val diary by lazy { getSharedPreferences("trip_diary", MODE_PRIVATE) }
    private var origin: JSONObject? = null
    private var destination: JSONObject? = null
    private var mode = "Public transport"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 48, 32, 32)
        }
        val header = Button(this).apply { text = "🌐 " + uiText(R.string.msg_62_language) }
        header.setOnClickListener {
            chooseLanguage {
                header.text = "🌐 " + uiText(R.string.msg_62_language)
                home()
            }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            addView(header, LinearLayout.LayoutParams(-2, -2).apply { gravity = android.view.Gravity.END })
            addView(ScrollView(this@TripActivity).apply { addView(panel) })
        })
        home()
    }

    private fun label(value: String) {
        panel.addView(TextView(this).apply { text = value })
    }

    private fun button(value: String, action: () -> Unit) {
        panel.addView(Button(this).apply { text = value; setOnClickListener { action() } })
    }

    private fun choice(value: String): String = when (value) {
        "Public transport" -> uiText(R.string.msg_6_public_transport)
        "Bus" -> uiText(R.string.msg_7_bus)
        "Rail" -> uiText(R.string.msg_8_rail)
        "Walk" -> uiText(R.string.msg_9_walk)
        "Cycle" -> uiText(R.string.msg_10_cycle)
        "Drive" -> uiText(R.string.msg_11_drive)
        "Seats available" -> uiText(R.string.msg_23_seats_available)
        "Standing room" -> uiText(R.string.msg_24_standing_room)
        "Very crowded" -> uiText(R.string.msg_25_very_crowded)
        "Not on the bus yet" -> uiText(R.string.msg_26_not_on_the_bus_yet)
        else -> value
    }

    private fun localSummary(summary: String) = summary.lines().mapIndexed { index, line ->
        if (index == 1 && " · " in line) {
            choice(line.substringBefore(" · ")) + " · " + line.substringAfter(" · ").removeSuffix(" min") + " " + uiText(R.string.msg_29_min)
        } else if (index > 1) {
            val prefix = line.substringBefore(' ')
            val mode = mapOf("WALK" to "Walk", "BUS" to "Bus", "SUBWAY" to "Rail", "RAIL" to "Rail")[prefix]
            if (mode == null) line else choice(mode) + line.removePrefix(prefix)
        } else line
    }.joinToString("\n")

    private fun home() {
        panel.removeAllViews()
        if (BuildConfig.ROUTE_SERVICE.isNotEmpty()) button(uiText(R.string.carbon_board)) { board() }
        val id = diary.getString("active", null)
        if (id != null) {
            val trip = JSONObject(diary.getString(id, "{}")!!)
            if (trip.has("stopped")) { review(id, trip); return }
            label(localSummary(trip.getString("summary")))
            if (intent.getStringExtra("question") == id && !trip.has("answer")) {
                label(uiText(R.string.msg_22_how_crowded_is_your_bus))
                for (answer in listOf("Seats available", "Standing room", "Very crowded", "Not on the bus yet")) {
                    button(choice(answer)) {
                        val current = JSONObject(diary.getString(id, "{}")!!).put("answer", answer)
                        diary.edit().putString(id, current.toString()).apply()
                        home()
                    }
                }
            }
            button(uiText(R.string.msg_14_end_trip)) {
                if (trip.has("legs")) {
                    review(id, JSONObject(diary.getString(id, "{}")!!))
                    return@button
                }
                trip.put("ended", true).put("id", id)
                diary.edit().putString(id, trip.toString()).remove("active").apply()
                WorkManager.getInstance(this).cancelUniqueWork(id)
                getSystemService(NotificationManager::class.java)?.cancel(id, 1)
                home()
            }
            return
        }
        label(uiText(R.string.msg_0_plan_a_singapore_trip))
        if (BuildConfig.ROUTE_SERVICE.isEmpty()) {
            label(uiText(R.string.msg_1_route_planning_needs_a_configured_r))
        } else {
            button(uiText(R.string.msg_2_from) + (origin?.optString("label") ?: uiText(R.string.msg_4_choose_starting_point))) { search(true) }
            button(uiText(R.string.msg_3_to) + (destination?.optString("label") ?: uiText(R.string.msg_5_choose_destination))) { search(false) }
            val modes = listOf("Public transport", "Bus", "Rail", "Walk", "Cycle", "Drive")
            val picker = Spinner(this)
            picker.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, modes.map { choice(it) })
            picker.setSelection(modes.indexOf(mode))
            panel.addView(picker)
            if (origin != null && destination != null) button(uiText(R.string.msg_12_find_routes)) {
                mode = modes[picker.selectedItemPosition]
                load("options", mapOf("start" to origin!!.getString("point"),
                    "end" to destination!!.getString("point"), "mode" to mode)) { option ->
                    val steps = option.getJSONArray("steps")
                    val summary = listOf(origin!!.getString("label") + " → " + destination!!.getString("label"),
                        "$mode · " + option.getInt("minutes") + " min",
                        (0 until steps.length()).joinToString("\n") { steps.getString(it) }).joinToString("\n")
                    label(localSummary(summary))
                    button(uiText(R.string.msg_13_start_this_trip)) { askGps(summary, option) }
                }
            }
        }
        diary.all.filterKeys { it != "active" }.values.map { JSONObject(it as String) }
            .sortedByDescending { it.optLong("started") }.forEach {
                label(localSummary(it.getString("summary")) + "\n" + choice(it.optString("answer")))
                it.optJSONArray("confirmed")?.let { rows ->
                    for (i in 0 until rows.length()) {
                        val row = rows.getJSONObject(i)
                        val source = if (row.getString("source") == "gps") R.string.gps_measured else R.string.gps_plan
                        val mode = when (row.getString("mode")) {
                            "WALK" -> choice("Walk")
                            "BUS" -> choice("Bus")
                            "RAIL" -> choice("Rail")
                            "BICYCLE" -> choice("Cycle")
                            "DRIVE" -> choice("Drive")
                            else -> uiText(R.string.gps_skip)
                        }
                        label("$mode · " + uiText(source) + " · " + row.getInt("metres") + " m")
                    }
                    if (it.has("scenarioGrams")) label(uiText(R.string.carbon_result, it.getInt("scenarioGrams") / 1000.0))
                }
                if (it.optBoolean("reviewV2") && it.has("confirmed") && it.optBoolean("ended") && it.optString("ticket").isNotEmpty() && !it.optBoolean("shared")) {
                    button(uiText(R.string.carbon_share)) { share(it) }
                }
            }
    }

    private fun search(start: Boolean) {
        panel.removeAllViews()
        val input = EditText(this).apply { hint = uiText(R.string.msg_15_place_name_or_postal_code); isSingleLine = true }
        panel.addView(input)
        button(uiText(R.string.msg_16_search_onemap)) {
            if (input.text.isNotBlank()) load("places", mapOf("q" to input.text.toString())) { place ->
                button(place.getString("label")) {
                    if (start) origin = place else destination = place
                    home()
                }
            }
        }
        button(uiText(R.string.msg_17_back)) { home() }
    }

    private var sessionCode: String?
        get() = com.example.temupikmin.data.StudyCode.read(this)
        set(value) {
            if (value == null) com.example.temupikmin.data.StudyCode.clear(this)
            else com.example.temupikmin.data.StudyCode.save(this, value)
        }

    private fun signIn(resume: () -> Unit) {
        val input = EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSingleLine = true
        }
        AlertDialog.Builder(this).setTitle(uiText(R.string.msg_46_participant_code)).setView(input)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val code = input.text.toString().trim()
                if (com.example.temupikmin.data.CloudCheckInSettings.isValidCode(code)) {
                    sessionCode = code
                    resume()
                } else {
                    Toast.makeText(this, uiText(R.string.carbon_error), Toast.LENGTH_LONG).show()
                }
            }.show()
    }

    private fun authorise(connection: HttpURLConnection, code: String) {
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("Authorization", "Bearer " + code)
    }

    private fun load(path: String, params: Map<String, String>, show: (JSONObject) -> Unit) {
        val credential = sessionCode ?: return signIn { load(path, params, show) }
        panel.removeAllViews()
        label(uiText(R.string.msg_18_searching_onemap))
        lifecycleScope.launch {
            try {
                val items = withContext(Dispatchers.IO) {
                    val uri = Uri.parse(BuildConfig.ROUTE_SERVICE + "/v1/routes/" + path).buildUpon()
                    params.forEach { (key, value) -> uri.appendQueryParameter(key, value) }
                    val connection = URL(uri.toString()).openConnection() as HttpURLConnection
                    try {
                        authorise(connection, credential)
                        connection.connectTimeout = 15000
                        connection.readTimeout = 20000
                        if (connection.responseCode == 401) sessionCode = null
                        connection.inputStream.bufferedReader().use { JSONObject(it.readText()).getJSONArray("items") }
                    } finally { connection.disconnect() }
                }
                panel.removeAllViews()
                if (items.length() == 0) label(uiText(R.string.msg_19_no_results_try_another_place_or_mod))
                for (i in 0 until items.length()) show(items.getJSONObject(i))
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                panel.removeAllViews()
                label(uiText(R.string.msg_20_onemap_is_unavailable_please_try_ag))
            }
            button(uiText(R.string.msg_21_back_to_trip_planner)) { home() }
        }
    }

    private val memberPrefs by lazy { getSharedPreferences("carbon_board", MODE_PRIVATE) }

    private suspend fun carbonRequest(code: String? = null, ticket: String? = null, confirmed: org.json.JSONArray? = null): JSONObject = withContext(Dispatchers.IO) {
        val connection = URL(BuildConfig.ROUTE_SERVICE + "/v1/carbon").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 12000
            connection.readTimeout = 15000
            connection.instanceFollowRedirects = false
            authorise(connection, code ?: requireNotNull(sessionCode))
            if (ticket != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(JSONObject().put("ticket", ticket).put("confirmed", confirmed).toString().toByteArray()) }
            }
            if (connection.responseCode == 401) sessionCode = null
            connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
        } finally { connection.disconnect() }
    }

    private fun board() {
        if (sessionCode == null) return signIn { board() }
        panel.removeAllViews()
        label("🌱 …")
        lifecycleScope.launch {
            try {
                val json = carbonRequest().getJSONArray("rows")
                val rows = (0 until json.length()).map { i ->
                    val row = json.getJSONObject(i)
                    BoardRow(row.getInt("rank"), row.getLong("member"), row.getLong("grams"))
                }
                panel.removeAllViews()
                panel.addView(LeaderboardView.build(this@TripActivity, rows, memberPrefs.getLong("member", -1L)) { home() })
            } catch (error: java.io.IOException) {
                panel.removeAllViews()
                label(uiText(R.string.carbon_error))
                button(uiText(R.string.msg_17_back)) { home() }
            } catch (error: org.json.JSONException) {
                panel.removeAllViews()
                label(uiText(R.string.carbon_error))
                button(uiText(R.string.msg_17_back)) { home() }
            }
        }
    }

    private fun share(trip: JSONObject) {
        val code = sessionCode ?: return signIn { share(trip) }
        lifecycleScope.launch {
            try {
                val response = carbonRequest(code, trip.getString("ticket"), trip.getJSONArray("confirmed"))
                val member = response.getLong("member")
                trip.put("scenarioGrams", response.getInt("scenario_grams"))
                memberPrefs.edit().putLong("member", member).apply()
                trip.put("shared", true)
                diary.edit().putString(trip.getString("id"), trip.toString()).apply()
                board()
            } catch (error: java.io.IOException) {
                Toast.makeText(this@TripActivity, uiText(R.string.carbon_error), Toast.LENGTH_LONG).show()
            } catch (error: org.json.JSONException) {
                Toast.makeText(this@TripActivity, uiText(R.string.carbon_error), Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun askGps(summary: String, option: JSONObject) {
        val allowed = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!allowed || option.optJSONArray("legs") == null) {
            Toast.makeText(this, uiText(R.string.gps_plan), Toast.LENGTH_SHORT).show()
            startTrip(summary, option, false)
            return
        }
        AlertDialog.Builder(this).setMessage(uiText(R.string.gps_use))
            .setPositiveButton(uiText(R.string.gps_use)) { _, _ -> startTrip(summary, option, true) }
            .setNegativeButton(uiText(R.string.gps_plan)) { _, _ -> startTrip(summary, option, false) }.show()
    }

    private fun review(id: String, trip: JSONObject) {
        val stop = trip.optLong("stopped", System.currentTimeMillis())
        trip.put("stopped", stop)
        diary.edit().putString(id, trip.toString()).apply()
        stopService(Intent(this, TripGpsService::class.java))
        WorkManager.getInstance(this).cancelUniqueWork(id)
        getSystemService(NotificationManager::class.java)?.cancel(id, 1)
        panel.removeAllViews()
        label(uiText(R.string.gps_review))
        val legs = trip.getJSONArray("legs")
        val confirmed = org.json.JSONArray()
        val pickers = mutableListOf<Spinner>()
        val modes = listOf("WALK", "BICYCLE", "BUS", "RAIL", "DRIVE", "SKIP")
        val names = listOf("Walk", "Cycle", "Bus", "Rail", "Drive").map { choice(it) } + uiText(R.string.gps_skip)
        for (i in 0 until legs.length()) {
            val leg = legs.getJSONObject(i)
            val elapsed = stop - trip.getLong("started")
            val end = if (i == legs.length() - 1) elapsed else minOf(elapsed, leg.getLong("end"))
            val span = end - leg.getLong("start")
            val planned = leg.getInt("metres")
            val observed = kotlin.math.round(leg.optDouble("observed", 0.0)).toInt()
            val gps = trip.optBoolean("gps") && span > 0 && leg.optLong("covered") >= span * 0.8 &&
                observed <= maxOf(2000, planned * 3)
            val metres = if (gps) observed else planned
            val source = if (gps) uiText(R.string.gps_measured) else uiText(R.string.gps_plan)
            label("${i + 1}. $source · $metres m")
            confirmed.put(JSONObject().put("source", if (gps) "gps" else "plan").put("metres", metres))
            val picker = Spinner(this)
            picker.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, names)
            val initial = when (val mode = leg.getString("mode")) {
                "SUBWAY", "TRAM" -> "RAIL"
                else -> mode
            }
            picker.setSelection(if (span <= 0) modes.lastIndex else modes.indexOf(initial).coerceAtLeast(0))
            panel.addView(picker)
            pickers.add(picker)
        }
        button(uiText(R.string.gps_confirm)) {
            for (i in pickers.indices) {
                val index = pickers[i].selectedItemPosition
                confirmed.getJSONObject(i).put("mode", modes[index])
            }
            trip.put("confirmed", confirmed).put("ended", true).put("id", id)
            diary.edit().putString(id, trip.toString()).remove("active").apply()
            home()
        }
    }

    private fun startTrip(summary: String, option: JSONObject, gps: Boolean) {
        val prompt = option.getLong("prompt")
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val record = JSONObject().put("summary", summary).put("plannedMode", mode).put("started", now)
        option.optJSONArray("legs")?.let { record.put("legs", it) }
        record.put("gps", gps)
        record.put("reviewV2", option.optBoolean("reviewV2")).put("ticket", option.optString("ticket")).put("grams", option.optInt("grams"))
        diary.edit().putString(id, record.toString()).putString("active", id).apply()
        if (gps) {
            try {
                androidx.core.content.ContextCompat.startForegroundService(this, Intent(this, TripGpsService::class.java))
            } catch (error: RuntimeException) {
                Toast.makeText(this, uiText(R.string.gps_plan), Toast.LENGTH_LONG).show()
            }
        }
        if (prompt > now) {
            val work = OneTimeWorkRequestBuilder<BusQuestionWorker>()
                .setInputData(workDataOf("trip" to id))
                .setInitialDelay(prompt - now, TimeUnit.MILLISECONDS).build()
            WorkManager.getInstance(this).enqueueUniqueWork(id, ExistingWorkPolicy.KEEP, work)
        }
        home()
    }
}

class BusQuestionWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val ctx = applicationContext
        val id = inputData.getString("trip") ?: return Result.success()
        val diary = ctx.getSharedPreferences("trip_diary", Context.MODE_PRIVATE)
        if (diary.getString("active", null) != id) return Result.success()
        if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) return Result.success()
        val manager = ctx.getSystemService(NotificationManager::class.java) ?: return Result.success()
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
            NotificationChannel("bus_questions", ctx.uiText(R.string.msg_27_bus_trip_questions), NotificationManager.IMPORTANCE_DEFAULT))
        val intent = Intent(ctx, TripActivity::class.java).putExtra("question", id)
        val open = PendingIntent.getActivity(ctx, id.hashCode(), intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager.notify(id, 1, NotificationCompat.Builder(ctx, "bus_questions")
            .setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(ctx.uiText(R.string.msg_22_how_crowded_is_your_bus))
            .setContentText(ctx.uiText(R.string.msg_28_tap_to_answer_or_dismiss_to_skip)).setContentIntent(open).setAutoCancel(true).build())
        return Result.success()
    }
}
