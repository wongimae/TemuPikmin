package com.example.temupikmin

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.compose.ui.unit.dp
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.example.temupikmin.service.LocationTrackingService
import com.example.temupikmin.data.AppDatabase
import com.example.temupikmin.data.CloudCheckInSettings
import com.example.temupikmin.data.TrackingPreferences
import com.example.temupikmin.ui.theme.TemuPikminTheme
import com.example.temupikmin.work.EXTRA_ENTRY_ID
import com.example.temupikmin.work.GpsCheckInUploadWorker
import kotlinx.coroutines.launch

import org.osmdroid.config.Configuration

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Configuration.getInstance().userAgentValue = "Temupikmin-MoodTracker/1.0"

        val pendingEntryId = intent.getLongExtra(EXTRA_ENTRY_ID, -1L)
        if (CloudCheckInSettings.readCode(this) != null) {
            GpsCheckInUploadWorker.scheduleRetry(applicationContext)
            GpsCheckInUploadWorker.enqueue(applicationContext)
        }

        setContent {
            TemuPikminTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().systemBarsPadding()) {
                        TextButton(modifier = Modifier.align(androidx.compose.ui.Alignment.End), onClick = { chooseLanguage() }) {
                            Text("🌐 " + uiText(R.string.msg_62_language))
                        }
                        if (pendingEntryId != -1L) {
                        MoodPickerScreen(entryId = pendingEntryId)
                    } else {
                        PermissionScreen()
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MoodPickerScreen(entryId: Long) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var submitted by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        if (submitted) {
            Text(context.uiText(R.string.msg_37_record_logged), style = MaterialTheme.typography.headlineSmall)
        } else {
            Text(context.uiText(R.string.msg_38_how_are_you_feeling), style = MaterialTheme.typography.headlineSmall)
            Spacer(modifier = Modifier.height(24.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf("sad" to context.uiText(R.string.msg_39_sad), "neutral" to context.uiText(R.string.msg_40_neutral), "happy" to context.uiText(R.string.msg_41_happy))
                    .forEach { (mood, label) ->
                        Button(onClick = {
                            scope.launch {
                                val db = AppDatabase.getInstance(context.applicationContext)
                                val entry = db.moodEntryDao().getById(entryId)
                                if (entry != null) {
                                    db.moodEntryDao().update(entry.copy(mood = mood, answeredAt = entry.answeredAt ?: System.currentTimeMillis()))
                                }
                                submitted = true
                            }
                        }) {
                            Text(label)
                        }
                    }
            }
        }
    }
}

@Composable
fun PermissionScreen() {
    val context = androidx.compose.ui.platform.LocalContext.current
    fun has(permission: String) = androidx.core.content.ContextCompat.checkSelfPermission(
        context, permission) == android.content.pm.PackageManager.PERMISSION_GRANTED
    val setupPrefs = remember(context) { context.getSharedPreferences("setup", android.content.Context.MODE_PRIVATE) }

    // Read real permission state so setup is not repeated on every launch.
    var foregroundGranted by remember { mutableStateOf(has(Manifest.permission.ACCESS_FINE_LOCATION)) }
    var backgroundGranted by remember {
        mutableStateOf(Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || has(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
    }
    var backgroundSkipped by remember { mutableStateOf(setupPrefs.getBoolean("background_skipped", false)) }
    val notificationsOn = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || has(Manifest.permission.POST_NOTIFICATIONS)
    var tracking by remember { mutableStateOf(false) }

    // Mood reminders need notifications, not background location, so start them
    // as soon as foreground location is granted, on every Android version.
    LaunchedEffect(foregroundGranted) {
        if (foregroundGranted) com.example.temupikmin.work.ensureCheckInsScheduled(context)
    }

    val foregroundLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        foregroundGranted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true
    }

    val backgroundLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        backgroundGranted = granted
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(context.uiText(R.string.msg_30_gps_mood_tracker), style = MaterialTheme.typography.headlineSmall)
        Spacer(modifier = Modifier.height(24.dp))

        if (!foregroundGranted) {
            Button(onClick = {
                val permissions = mutableListOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    permissions.add(Manifest.permission.POST_NOTIFICATIONS)
                }
                foregroundLauncher.launch(permissions.toTypedArray())
            }) {
                Text(context.uiText(R.string.msg_31_grant_location_notification_access))
            }
        } else if (!backgroundGranted && !backgroundSkipped) {
            Button(onClick = {
                backgroundLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            }) {
                Text(context.uiText(R.string.msg_32_allow_background_location))
            }
            TextButton(onClick = {
                setupPrefs.edit().putBoolean("background_skipped", true).apply()
                backgroundSkipped = true
            }) {
                Text(context.uiText(R.string.setup_continue_without_background))
            }
        } else {
            var showMap by remember { mutableStateOf(false) }

            if (showMap) {
                MapScreen(onBack = { showMap = false})
            } else {
                Text(context.uiText(
                    if (notificationsOn) R.string.msg_33_all_set_hour_mood_check_ins_are_sch
                    else R.string.setup_notifications_off
                ))
                Spacer(modifier = Modifier.height(16.dp))

                Button(onClick = {
                    if (tracking) {
                        LocationTrackingService.stop(context)
                    } else {
                        LocationTrackingService.start(context)
                    }
                    tracking = !tracking
                }) {
                    Text(if (tracking) context.uiText(R.string.msg_34_stop_tracking) else context.uiText(R.string.msg_35_start_tracking_my_path))
                }

                Spacer(modifier = Modifier.height(16.dp))

                Button(onClick = { context.startActivity(android.content.Intent(context, TripActivity::class.java)) }) { Text(context.uiText(R.string.msg_0_plan_a_singapore_trip)) }

                MoodExport()
                RecordingIntervalSetting()

                Button(onClick = { showMap = true }) {
                    Text(context.uiText(R.string.msg_36_view_my_path))
                }
                if (CloudCheckInSettings.isAvailable) {
                    CloudCheckInSetting()
                }
            }
        }
    }
}

@Composable
private fun CloudCheckInSetting() {
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    var enabled by remember { mutableStateOf(CloudCheckInSettings.readCode(context) != null) }
    var editing by remember { mutableStateOf(false) }
    TextButton(onClick = { editing = true }) {
        Text(if (enabled) context.uiText(R.string.msg_42_cloud_gps_check_ins_on) else context.uiText(R.string.msg_43_set_up_cloud_gps_check_ins))
    }
    if (editing) {
        var input by remember { mutableStateOf("") }
        val code = input.trim()
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text(context.uiText(R.string.msg_44_cloud_gps_check_ins)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(context.uiText(R.string.msg_45_while_path_tracking_is_active_the_a))
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        label = { Text(context.uiText(R.string.msg_46_participant_code)) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true
                    )
                    if (enabled) {
                        TextButton(onClick = {
                            CloudCheckInSettings.setCode(context, null)
                            GpsCheckInUploadWorker.pause(context)
                            enabled = false
                            editing = false
                        }) { Text(context.uiText(R.string.msg_47_pause_cloud_sharing)) }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = CloudCheckInSettings.isValidCode(code),
                    onClick = {
                        CloudCheckInSettings.setCode(context, code)
                        com.example.temupikmin.data.StudyCode.save(context, code)
                        GpsCheckInUploadWorker.scheduleRetry(context)
                        GpsCheckInUploadWorker.enqueue(context)
                        enabled = true
                        editing = false
                    }
                ) { Text(context.uiText(R.string.msg_48_enable_sharing)) }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text(context.uiText(R.string.msg_49_close)) } }
        )
    }
}

@Composable
private fun RecordingIntervalSetting() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val preferences = remember(context) { TrackingPreferences.open(context) }
    var intervalSeconds by remember(preferences) {
        mutableIntStateOf(TrackingPreferences.readIntervalSeconds(preferences))
    }
    var editing by rememberSaveable { mutableStateOf(false) }

    TextButton(onClick = { editing = true }) {
        Text(context.uiText(R.string.msg_64_recording_interval_d_s, intervalSeconds))
    }

    if (editing) {
        var input by rememberSaveable { mutableStateOf(intervalSeconds.toString()) }
        val range = TrackingPreferences.intervalRange
        val validSeconds = input.trim().toIntOrNull()?.takeIf { TrackingPreferences.isValidIntervalSeconds(it) }

        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text(context.uiText(R.string.msg_50_recording_interval)) },
            text = {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text(context.uiText(R.string.msg_51_seconds_between_points)) },
                    supportingText = { Text(context.uiText(R.string.msg_63_enter_a_whole_number_from_d_to_d, range.first, range.last)) },
                    isError = input.isNotBlank() && validSeconds == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        validSeconds?.let { seconds ->
                            TrackingPreferences.saveIntervalSeconds(preferences, seconds)
                            intervalSeconds = seconds
                            editing = false
                        }
                    },
                    enabled = validSeconds != null
                ) { Text(context.uiText(R.string.msg_52_save)) }
            },
            dismissButton = {
                TextButton(onClick = { editing = false }) { Text(context.uiText(R.string.msg_53_cancel)) }
            }
        )
    }
}

@Composable
private fun MoodExport() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var ask by rememberSaveable { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) scope.launch {
            try {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val rows = AppDatabase.getInstance(context).moodEntryDao().getAll()
                    // Pseudonymous link to the participants table: encode(code_hash, 'hex').
                    val participant = com.example.temupikmin.data.StudyCode.participantKey(context).orEmpty()
                    val exportedAt = System.currentTimeMillis()
                    val device = "android_${Build.VERSION.SDK_INT}"
                    val output = context.contentResolver.openOutputStream(uri, "wt") ?: throw java.io.IOException()
                    output.bufferedWriter().use { writer ->
                        writer.appendLine("participant_key,prompt_epoch_ms,answered_epoch_ms,mood,latitude,longitude,app_version,os,exported_epoch_ms")
                        rows.forEach { row ->
                            writer.appendLine(listOf(participant, row.timestamp, row.answeredAt, row.mood, row.latitude, row.longitude,
                                    BuildConfig.VERSION_NAME, device, exportedAt)
                                .joinToString(",") { it?.toString().orEmpty() })
                        }
                    }
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                android.widget.Toast.makeText(context, context.uiText(R.string.export_failed), android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
    TextButton(onClick = { ask = true }) { Text(context.uiText(R.string.export_mood)) }
    if (ask) AlertDialog(onDismissRequest = { ask = false },
        title = { Text(context.uiText(R.string.export_mood)) },
        text = { Text(context.uiText(R.string.export_disclosure)) },
        confirmButton = { TextButton(onClick = { ask = false; save.launch("mood-diary.csv") }) {
            Text(context.uiText(R.string.export_mood))
        } },
        dismissButton = { TextButton(onClick = { ask = false }) { Text(context.uiText(R.string.msg_53_cancel)) } })
}
