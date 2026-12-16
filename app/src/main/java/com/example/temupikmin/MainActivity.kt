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
import com.example.temupikmin.work.scheduleNextCheckIn
import kotlinx.coroutines.launch

import org.osmdroid.config.Configuration
//import org.osmdroid.library.BuildConfig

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
            Text("record logged! ( ˶ˆᗜˆ˵ )", style = MaterialTheme.typography.headlineSmall)
        } else {
            Text("(づ •. •)? how are you feeling?", style = MaterialTheme.typography.headlineSmall)
            Spacer(modifier = Modifier.height(24.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf("sad" to "😞 Sad", "neutral" to "😐 Neutral", "happy" to "😊 Happy")
                    .forEach { (mood, label) ->
                        Button(onClick = {
                            scope.launch {
                                val db = AppDatabase.getInstance(context.applicationContext)
                                val entry = db.moodEntryDao().getById(entryId)
                                if (entry != null) {
                                    db.moodEntryDao().update(entry.copy(mood = mood))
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
    var foregroundGranted by remember { mutableStateOf(false) }
    var backgroundGranted by remember { mutableStateOf(false) }
    var tracking by remember { mutableStateOf(false) }

    val context = androidx.compose.ui.platform.LocalContext.current

    val foregroundLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        foregroundGranted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true
    }

    val backgroundLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        backgroundGranted = granted
        if (granted) {
            scheduleNextCheckIn(context)
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text("GPS Mood Tracker (๑´>᎑<)~*", style = MaterialTheme.typography.headlineSmall)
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
                Text("Grant location & notification access")
            }
        } else if (!backgroundGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Button(onClick = {
                backgroundLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            }) {
                Text("Allow background location")
            }
        } else {
            var showMap by remember { mutableStateOf(false) }

            if (showMap) {
                MapScreen(onBack = { showMap = false})
            } else {
                Text("ᕙ(  •̀ ᗜ •́  )ᕗ All set — 2-hour mood check-ins are scheduled.")
                Spacer(modifier = Modifier.height(16.dp))

                Button(onClick = {
                    if (tracking) {
                        LocationTrackingService.stop(context)
                    } else {
                        LocationTrackingService.start(context)
                    }
                    tracking = !tracking
                }) {
                    Text(if (tracking) "Stop tracking (ᵕ—ᴗ—)" else "Start tracking my path ⸜(｡˃ ᵕ ˂ )⸝♡")
                }

                Spacer(modifier = Modifier.height(16.dp))

                RecordingIntervalSetting()

                Button(onClick = { showMap = true }) {
                    Text("View my path ヽ(°〇°)ﾉ")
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
        Text(if (enabled) "Cloud GPS check-ins on" else "Set up cloud GPS check-ins")
    }
    if (editing) {
        var input by remember { mutableStateOf("") }
        val code = input.trim()
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text("Cloud GPS check-ins") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("While path tracking is active, the app saves one recent GPS point for upload about every five minutes. Enter your participant code to enable sharing.")
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        label = { Text("Participant code") },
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
                        }) { Text("Pause cloud sharing") }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = CloudCheckInSettings.isValidCode(code),
                    onClick = {
                        CloudCheckInSettings.setCode(context, code)
                        GpsCheckInUploadWorker.scheduleRetry(context)
                        GpsCheckInUploadWorker.enqueue(context)
                        enabled = true
                        editing = false
                    }
                ) { Text("Enable sharing") }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("Close") } }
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
        Text("Recording interval ($intervalSeconds s)")
    }

    if (editing) {
        var input by rememberSaveable { mutableStateOf(intervalSeconds.toString()) }
        val range = TrackingPreferences.intervalRange
        val validSeconds = input.trim().toIntOrNull()?.takeIf { it in range }

        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text("Recording interval") },
            text = {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("Seconds between points") },
                    supportingText = { Text("Enter a whole number from ${range.first} to ${range.last}.") },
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
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editing = false }) { Text("Cancel") }
            }
        )
    }
}
