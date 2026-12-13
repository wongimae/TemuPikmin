# Field protocol: OpenPATH spike

Only team members' own phones take part. No members of the public. You need at least one iPhone
and one Android phone, each on its current OS version.

## Before you start

Copy the templates into `field/`:

```bash
cp field/templates/* field/
```

The filled-in files hold opcodes, which work as login tokens, and trip times. The repository is
public, so `.gitignore` keeps them out of git. Keep them on your machine and delete them with the VM
at the end of the spike. `REPORT.md` records only the aggregated results.

## Phones

List every phone in `phones.csv`, one row each:

| Column | Example | Notes |
| --- | --- | --- |
| `phone_id` | `pixel-sw` | Short, unique, no spaces. Used in every other file. |
| `platform` | `android` or `ios` | |
| `model` | `Pixel 8` | |
| `os_version` | `15` | |
| `opcode` | `nrelop_uni-travel-spike_default_...` | Generated in step 3. |

## 1. Build Android

From the patched e-mission-phone fork (see `../phone-patch/README.md`):

```bash
EXPO_PUBLIC_CONFIG_BASE_URL=https://<SPIKE_HOST>/configs/ npm run build-dev-android
```

Sideload the APK from `platforms/android/app/build/outputs/apk/debug/` (for example with
`adb install`).

## 2. Build iOS

This needs a Mac with Xcode. Without one, the spike can't test iOS: stop and decide with the team
whether to borrow a Mac or run Android-only, and record that decision in `../REPORT.md`.

```bash
EXPO_PUBLIC_CONFIG_BASE_URL=https://<SPIKE_HOST>/configs/ npm run build-dev-ios
open platforms/ios/*.xcworkspace
```

In Xcode, pick your personal team under Signing & Capabilities and run on each iPhone. A free
personal-team profile lasts 7 days, which covers the trial. If it expires mid-trial, re-run from Xcode.

## 3. Join the study on each phone

1. Generate one opcode per phone:

   ```bash
   python3 -c "import secrets;print('nrelop_uni-travel-spike_default_'+secrets.token_hex(16))"
   ```

2. Paste it on the app's join screen, or show it as a QR code and scan it.
3. Grant location **Always** (iOS: "Change to Always Allow" when asked), Motion & Fitness /
   Physical activity, and notifications.
4. Android only: Settings → Apps → the spike app → Battery → **Unrestricted**.
5. Add the phone's row to `phones.csv`.

## 4. Check data arrives

Take each phone on a 10-minute walk, wait for the next hourly intake run, then run the export in
`../infra/README.md` for today and tomorrow. Expected: the trip table has at least one trip for each
phone's user.

## During the trial (5–7 days)

### Ground truth: `ground_truth.csv`

Log every trip **the same day**, one row per trip:

| Column | Format | Example |
| --- | --- | --- |
| `phone_id` | as in `phones.csv` | `pixel-sw` |
| `start_local` | `YYYY-MM-DD HH:MM`, phone's local time | `2027-01-11 08:05` |
| `end_local` | same | `2027-01-11 08:32` |
| `timezone` | IANA name | `Europe/London` |
| `mode` | one of `walk`, `cycle`, `car`, `bus`, `train`, `other` | `cycle` |
| `notes` | free text | `stopped at shop 5 min` |

- A trip is door to door between places where you stay put. A 5-minute shop stop on the way is part
  of the trip; going home and out again is two trips.
- For a multi-leg trip (walk → train → walk), log the main mode and note the legs in `notes`.
- A trip past midnight can use the next day's date for `end_local`. If you write the start date by
  mistake, the evaluation assumes it ended the next day.

Aim for at least 25 trips per platform, including at least 5 each of walk, cycle and car, some bus or
train, and at least one multi-leg trip.

### Battery: `battery.csv`

Once a day, before charging, record the app's share of the day's battery from the OS battery screen:

- iOS: Settings → Battery → Last 24 Hours → the app's percentage.
- Android: Settings → Battery → Battery usage → the app's percentage since last full charge.

| `phone_id` | `date` | `app_battery_pct` |
| --- | --- | --- |
| `pixel-sw` | `2027-01-11` | `4` |

### Observations: `observations.md`

Note permission re-prompts, the app being killed, notifications, and anything a participant would
find annoying.

### Completeness check

```bash
python3 -c "import pandas as p;d=p.read_csv('field/ground_truth.csv');print(d.groupby(['phone_id','mode']).size())"
```
