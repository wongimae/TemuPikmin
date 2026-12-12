# TemuPikmin

TemuPikmin is an Android app for recording where you go and checking in on how you feel throughout the day. You can start and stop route tracking, view your recorded path on an OpenStreetMap map, and log a mood from a reminder notification.

## Screenshots

| Tracking controls | Recording interval | Mood check-in |
| :---: | :---: | :---: |
| <img src="docs/screenshots/tracking-controls.png" alt="Main screen with controls to start tracking, change the recording interval, and view the recorded path" width="220"> | <img src="docs/screenshots/recording-interval.png" alt="Recording interval dialog showing the default of 15 seconds" width="220"> | <img src="docs/screenshots/mood-check-in.png" alt="Mood check-in screen with Sad, Neutral, and Happy buttons" width="220"> |

## Run locally

1. Open **Android Studio**. On the welcome screen, click **Open**. If another project is open, choose **File → Open**. Select the top-level **TemuPikmin** folder and wait for Gradle sync to finish.
2. If Android Studio reports a missing SDK, open **Tools → SDK Manager** and install **Android SDK Platform 37**. The project compiles and targets API 37, supports API 24 and later, and uses Gradle 9.5.0 with a JDK 25 daemon toolchain.
3. In the top toolbar, select **`app`** in the run configuration dropdown and **Medium Phone API 37.0** or another configured emulator in the device dropdown. If the list is empty, go to **View → Tool Windows → Device Manager → + → Create Virtual Device**. Pick a phone profile and an API 37 system image labeled **Google Play** or **Google APIs**. A USB-connected Android phone with Google Play services also works. [Android Studio Device Manager guide](https://developer.android.com/studio/run/managing-avds)
4. Click the green **▶ Run** button. Android Studio boots the emulator, builds the app, and opens it on the virtual phone. The first boot can take a few minutes. If the phone panel is hidden, open **View → Tool Windows → Running Devices**. [Android Studio run guide](https://developer.android.com/studio/run#basic-build-and-run)
5. When TemuPikmin opens, tap **Grant location & notification access** and follow the steps below. Enable location services on the device to try route recording. Map tiles require internet access when they are uncached. Setup requires no map API key.

If the emulator reports insufficient disk space on Windows, aim for around **10 GB free** on the drive where the virtual device is stored, usually `C:`, then try **Run** again. The API 37 emulator can need about 7.4 GB of free space to create a fresh data disk.

## Use the app

1. Tap **Grant location & notification access** and grant precise location. On Android 13 and later, allow notifications to receive mood reminders.
2. When prompted, tap **Allow background location**. On Android 11 and later, choose **Allow all the time** in the app's location settings. [Android background location guide](https://developer.android.com/develop/sensors-and-location/location/permissions/background)
3. Tap **Recording interval** to choose how many seconds to wait between route points. The default is 15 seconds, and you can enter any whole number from 1 to 3,600. A longer interval can reduce battery use and produces a less detailed route. The app saves your choice and applies it to active tracking immediately. [Google Play services location request guide](https://developers.google.com/android/reference/com/google/android/gms/location/LocationRequest)
4. Tap **Start tracking my path**. A foreground service requests location updates at your chosen interval and shows an ongoing notification while tracking. Tap **Stop tracking** when you're done.
5. Tap **View my path** to see the route drawn from all saved points, with a marker at the latest recorded position. The map reloads saved points every 10 seconds while open.
6. Open a **How are you feeling?** notification and choose **Sad**, **Neutral**, or **Happy**. Check-ins are scheduled for 8 a.m., 10 a.m., noon, 2 p.m., 4 p.m., 6 p.m., and 8 p.m. in the device's local time. Android can deliver them later depending on system scheduling. [WorkManager scheduling guide](https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work#delayed)

## Cloud GPS check-ins

Cloud sharing is optional. After the API is configured and a participant enables sharing, the app queues the latest GPS point from each roughly five-minute window while path tracking is active. A window with no new GPS fix is skipped. Mood entries and the full recorded path stay in the local database.

Android uploads queued points when a network is available and retries temporary failures. Pending points can upload after tracking stops. **Pause cloud sharing** stops new cloud check-ins and leaves pending points on the device. A request already in flight can finish. Re-entering the same code can resume queued uploads. Each point has a unique ID, so retrying an upload does not create a duplicate row.

### Set up Azure

1. In an Azure Database for PostgreSQL Flexible Server database, run [`server/schema.sql`](server/schema.sql). Configure PostgreSQL TLS with certificate and hostname verification. [Azure PostgreSQL TLS guide](https://learn.microsoft.com/en-us/azure/postgresql/flexible-server/how-to-connect-tls-ssl)
2. Deploy the contents of [`server/`](server/) as the root of an Azure App Service Python app. Enable build automation so it installs `requirements.txt`, enable **HTTPS Only**, and set the startup command to `gunicorn --bind 0.0.0.0:8000 api:app`. [Azure App Service Python setup](https://learn.microsoft.com/en-us/azure/app-service/configure-language-python)
3. Set the server-side `DATABASE_URL` app setting with the PostgreSQL connection string, including `sslmode=verify-full` and `sslrootcert` pointing to a trusted CA bundle available to the app. The API's database role needs `SELECT` on `participants` and `INSERT` plus `SELECT (user_id, check_in_id)` on `gps_check_ins`. Use a provisioning role with `INSERT` on `participants` to create codes.
4. From `server/`, run `python -m pip install -r requirements.txt` and `python create_participant.py` with `DATABASE_URL` set for the provisioning role. Run the script once per participant. Give each person their own code privately. The API looks up the user's UUID from the code and stores it with each GPS point. Keep the database URL and participant codes out of Git.

### Connect the Android app

1. Add this line to your user-level Gradle properties file (`%USERPROFILE%\.gradle\gradle.properties` on Windows or `~/.gradle/gradle.properties` on macOS or Linux), replacing the placeholder app name.

   ```properties
   cloudCheckInUrl=https://your-app.azurewebsites.net/v1/gps-check-ins
   ```

2. Sync Gradle and run the app again. On the tracking screen, tap **Set up cloud GPS check-ins**, enter the participant code, and tap **Enable sharing**.
3. Start tracking and keep the device connected for about five minutes with GPS fixes available. Query `gps_check_ins` using the UUID printed when you created the code to verify that a point arrived.

## Code and data

| Source | Responsibility |
| --- | --- |
| [`MainActivity.kt`](app/src/main/java/com/example/temupikmin/MainActivity.kt) | Jetpack Compose and Material 3 screens for permission setup, tracking controls, and the notification-driven mood picker |
| [`MapScreen.kt`](app/src/main/java/com/example/temupikmin/MapScreen.kt) | Embeds the osmdroid map and draws the saved route |
| [`service/`](app/src/main/java/com/example/temupikmin/service) | Records timestamped coordinates using Google Play services' fused location provider |
| [`work/`](app/src/main/java/com/example/temupikmin/work) | Schedules check-ins with WorkManager, creates pending mood entries, and posts notifications |
| [`data/`](app/src/main/java/com/example/temupikmin/data) | Stores route points and mood entries in the on-device Room database, `temupikmin_db` |

A mood reminder saves its timestamp and the last known coordinates when available. The mood stays empty until you respond. Android backup is disabled. Backup and device-transfer rules exclude databases, preferences and app files.

## Build and test

Run these commands from the repository root on macOS or Linux. On Windows, use `gradlew.bat` in Command Prompt or `./gradlew.bat` in PowerShell in place of `bash gradlew`.

```sh
python -m unittest discover -s server
bash gradlew :app:assembleDebug
bash gradlew :app:testDebugUnitTest
bash gradlew :app:connectedDebugAndroidTest
```

The Python suite covers carbon scoring and API validation, authentication, upload and rate-limit behavior, with OneMap responses stubbed. The Android unit test covers recording-interval boundaries, and the instrumented test verifies that the launcher opens the main activity. GitHub Actions runs the Python suite and Android build/unit tests. The connected test task still requires a running emulator or attached device. The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## Known limitations

- Mood reminders start once precise location is granted, on every Android version. Participants can continue without background location; reminders still run, and path tracking started from the app keeps recording through its foreground notification. If notifications are off, the main screen says so instead of reporting reminders as scheduled.
- Android can delay reminders depending on system scheduling.


Map data © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright).

## Singapore trip planner

Serve the Flask app in `server/` over HTTPS with a valid OneMap REST access token in
`ONEMAP_TOKEN`. Refresh the server environment when the token expires. Set
`routeServiceUrl=https://your-service-host` in local Gradle properties and rebuild.
The phone sends searches and selected endpoints to the route service, which calls
OneMap. The provider token stays on the server. A PostgreSQL quota limits each authenticated participant to 30 route/board requests per minute across workers.

Open **Plan a Singapore trip**, search for a starting point and destination, choose a
mode and tap **Find routes**. Select **Start this trip** to save the itinerary locally.
For a bus leg, Android schedules an optional crowding question around the expected
boarding time. Open the notification to answer. **End trip** cancels the pending
question. Recorded GPS paths can still be started separately on the main screen.

## Study collection and carbon review

Deploy the updated Android app and API together. Run server/schema.sql on the existing PostgreSQL database first. Configure DATABASE_URL, ONEMAP_TOKEN and a persistent random CARBON_SIGNING_KEY. Create participant codes with server/create_participant.py. Route searches and leaderboard reads and writes use the participant bearer code over HTTPS, independently of GPS sharing. The app asks for the code once and keeps it on the device (excluded from backup); a code entered for cloud GPS check-ins is reused. A rejected code is cleared and the app asks again. New signed tickets expire after 24 hours and bind the route details to the participant. Legacy credits in an existing `carbon_trips` table remain archived outside the reviewed ranking; new databases do not create that legacy table.

**Research collection.** At scheduled study visits, obtain consent, open **Export mood diary**, review the disclosure with the participant and use the document picker to save the CSV to a study-controlled destination. Link the file to a study ID in the separate collection log. Record the export date and replace the previous export for that person to avoid double counting. Respect declines; remove temporary handoff copies after confirmed import under the study retention policy. Columns: participant_key (hex SHA-256 of the participant code; join with `encode(code_hash, 'hex')` in `participants`), prompt_epoch_ms, answered_epoch_ms, mood, latitude, longitude, app_version, os, exported_epoch_ms. A blank mood means unanswered; a blank participant_key means no code was entered on the device; a blank coordinate means unavailable. Coordinates refer to last known location at the prompt. answered_epoch_ms is the first answer; it is blank for prompts answered before this column was added. Record device notification settings and expected versus generated prompts. Five-minute cloud observations support coarse place/time summaries; report missingness and validate place assignment. Route geometry, short visits, precise arrival times and independent mode verification require a separately consented higher-resolution data source.

**Leaderboard.** Participants submit claims for review. Reviewers must match each claim to independent study evidence of the journey, mode and distance; reject duplicates, conflicting reports and unsupported legs. Phone entries, GPS summaries sent by the phone, and a planned route alone do not establish completion. Query carbon_claims for ticket IDs and leg summaries. A reviewer with independent evidence can run `python review_claim.py TICKET_UUID STUDY_JOURNEY_REFERENCE` from server/. Use one reference per observed journey. Only approved claims appear on the board; absent independent evidence, leave the claim pending. Give the runtime DB role SELECT on carbon_verified and no INSERT/UPDATE/DELETE there. Use a separate reviewer or migration role for approval. The API exposes no approval endpoint.

**Measurement.** Displayed grams compare operational emissions to a same-distance solo car scenario. Report the metric as a hypothetical upper-bound comparison. Establish participants' actual alternative mode separately before attributing avoided emissions. The model uses Changi Airport Group FY2023/24, p. 90 (surface-access factors; private car 190.1 g CO₂e/vehicle-km, public bus 44.1 and rail 57.8 g CO₂e/passenger-km). Walking and conventional cycling have zero operational emissions in this model. The server owns the factors and records the model version on each claim. These are scenario proxies with a defined vintage, not measured participant emissions. Singapore MOT passenger-km figures reported by CNA use CO₂ and different vehicle occupancy assumptions; review units, years and boundaries before replacing the model or pooling studies.

[Singapore Ministry of Transport comparison of electric buses, MRT and combustion cars](https://www.mot.gov.sg/news-resources/newsroom/oral-reply-by-acting-minister-for-transport-chee-hong-tat-to-parliamentary-question-on-coe-demand-and-supply/). The ministry comparison distinguishes electric buses. Applying that ratio to every public bus would require knowing fleet composition. [Model factor table, CAG annual report p. 90](https://www.changiairport.com/content/dam/changiairport/common/pdf/publications/2024/cag-ar-2324%28full%29.pdf).

**Sprig buddy.** The leaderboard shows each participant's buddy, Sprig, which grows through five stages as their reviewed scenario savings reach 1, 5, 15 and 40 kg CO₂e (thresholds in `Growth.THRESHOLD_KG`, `MascotView.kt`). Every traveller's avatar is their own Sprig at their stage. Sprig is a feedback intervention: report it in the study design, and consider a comparison group without it if travel behaviour is an outcome.
