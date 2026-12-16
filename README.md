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

A mood reminder saves its timestamp and the last known coordinates when available. The mood stays empty until you respond. The app enables Android backup, so the database may be included in a system backup depending on device settings.

## Build and test

Run these commands from the repository root on macOS or Linux. On Windows, use `gradlew.bat` in Command Prompt or `./gradlew.bat` in PowerShell in place of `bash gradlew`.

```sh
bash gradlew :app:assembleDebug
bash gradlew :app:testDebugUnitTest
bash gradlew :app:connectedDebugAndroidTest
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. The connected test task requires a running emulator or attached device. The existing tests are smoke checks for basic JUnit execution and the application ID. To check the app's behavior, record several location points, open the map, and submit a mood from a scheduled notification.

## Known limitations

- On Android 9 and earlier, setup skips the background permission step that starts check-in scheduling. The UI can therefore report that reminders are scheduled even when no work was queued.

Map data © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright).
