# Travel diary spike: OpenPATH on Azure

This folder holds plan 1 of 4 for the travel diary app: a throwaway trial of stock
[OpenPATH](https://github.com/e-mission) on university Azure, run on 2–4 team phones for 5–7 days.
It measures battery use, trip segmentation and mode inference against the PRD's pass marks, and ends
in a go/no-go report. It sits beside the TemuPikmin Android prototype and doesn't change it.

The spike is throwaway. Only `eval/` and the final `REPORT.md` are meant to outlive it.

## Layout

| Path | What it is | Plan task |
| --- | --- | --- |
| `infra/` | Docker Compose stack (e-mission server, MongoDB, hourly intake, Caddy), bring-up steps | 1 |
| `infra/configs/uni-travel-spike.nrel-op.json` | Spike study config, served by Caddy | 2 |
| `phone-patch/` | Tested patch for an e-mission-phone fork: configurable config URL, spike app id | 3 |
| `field/PROTOCOL.md`, `field/templates/` | Install, join and logging protocol, CSV templates | 4, 6 |
| `eval/evaluate.py` | Compares OpenPATH's export with the hand-kept diary and applies the pass marks | 5, 7 |

## Run the tests

```bash
cd travel-diary-spike
python3 -m pytest eval infra
```

Needs Python 3.11 or later and pytest. The evaluation script itself uses only the standard library.

## Steps that need you

These steps need an Azure login, real phones, a Mac or a judgement call, so they weren't done here:

1. **Confirm the pass marks with the research team.** `eval/evaluate.py` uses ≥80% of diary trips
   matched per platform for segmentation, and ≥70% accuracy each for walk, cycle and car. Both are the
   builder's reading of "most" and "mostly". Battery passes at ≤8% a day and is flagged above 5%.
2. **Create the VM and bring the stack up** in the university's Azure subscription, in the region its
   policy names: `infra/README.md` sections 1–4.
3. **Fork e-mission-phone, apply the patch and build** for Android and iOS: `phone-patch/README.md`,
   then `field/PROTOCOL.md` steps 1–2. iOS needs a Mac with Xcode.
4. **Install, join and run the 5–7 day trial** on team phones: `field/PROTOCOL.md`.
5. **Export, evaluate and write `REPORT.md`** (plan Task 7):

   ```bash
   python3 eval/evaluate.py --ground-truth field/ground_truth.csv --battery field/battery.csv \
     --phones field/phones.csv --exports eval/exports --out eval/report.json
   ```

6. **Tear down** the VM and its disks, and record the date in `REPORT.md`.

## Decisions made while building this

Each one differs from, or adds to, the written plan.

- **Export format.** The plan expected one export CSV per phone. OpenPATH's
  `export_participants_trips_csv.py` writes one `_trip_table.csv` for all users, repeating the header
  for each user, plus a `_participant_table.csv` that maps user ids to opcodes. `evaluate.py` reads
  that real format and maps users to phones through the opcodes in `phones.csv`. If the export
  changes, `load_export` is the only place to fix.
- **Field data stays out of git.** The plan said to commit `phones.csv`. This repository is public and
  opcodes work as login tokens, so the filled-in CSVs, the exports and `report.json` are ignored, and
  only header-only templates are committed.
- **Missing data fails.** A platform with no matched trips of a mode, or no battery readings, gets
  FAIL for that check rather than a pass or a crash.
- **Diary trips past midnight.** If `end_local` is earlier than `start_local`, the trip is taken to end
  the next day.
- **Phone tests.** The plan's tests replaced `process.env`. Expo's Jest setup keeps a reference to the
  original object, so the tests set and delete the variable instead. Jest runs with `__DEV__` true,
  so the release path is tested with `fetchConfig(label, true)` and a second test covers the dev
  build's fallback from `localhost` to the spike host.
- **Server hardening.** The compose file sets `WEBSERVER_AGGREGATE_CALL_AUTH=user_only` (in the
  study config too), so cross-user API calls need a participant token. The server's own default is
  anonymous access.
- **Server image.** Pinned to `v5.0.1`, the latest release tag on ghcr.io on 2026-12-13. Change it in
  `infra/.env` if a newer one is out.
- **Onboarding survey.** The app's onboarding always opens a `UserProfileSurvey` and errors without
  one, so the study config points it at the short demo survey built into the app
  (`json/demo-survey-short-v1.json`). Team members can answer it with anything. Plan 3 replaces it.
- **Phone patch, not a fork.** Creating a GitHub fork of e-mission-phone is your call, so the change
  is a `git am` patch, tested against upstream with the full Jest suite.
