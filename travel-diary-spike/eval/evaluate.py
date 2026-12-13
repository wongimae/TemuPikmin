"""Compare OpenPATH's exported trips with a hand-kept ground-truth diary.

Usage:
    python evaluate.py --ground-truth field/ground_truth.csv --battery field/battery.csv \
        --phones field/phones.csv --exports eval/exports --out eval/report.json

`--exports` is the folder holding the files written by OpenPATH's
`bin/debug/export_participants_trips_csv.py`: one `<prefix>_trip_table.csv`
(every user's trips, appended one after another) and one
`<prefix>_participant_table.csv` (user uuid -> opcode).
"""
from __future__ import annotations

import argparse
import ast
import csv
import glob
import json
import os
import statistics
import sys
from dataclasses import dataclass, field
from datetime import datetime, timedelta
from zoneinfo import ZoneInfo

# Pass marks from the plan's Global Constraints. Segmentation and mode numbers
# are the builder's interpretation and still need the research team's sign-off.
RECALL_PASS = 0.80
MODE_PASS = 0.70
BATTERY_PASS_PCT = 8.0
BATTERY_FLAG_PCT = 5.0
GATED_MODES = ("walk", "cycle", "car")
REPORTED_MODES = ("walk", "cycle", "car", "bus", "train")

# Ground-truth mode -> OpenPATH sensed modes that count as correct.
MODE_MAP = {
    "walk": {"walking"},
    "cycle": {"bicycling"},
    "car": {"car"},
    "bus": {"bus"},
    "train": {"train", "subway", "light_rail", "tram"},
    "other": set(),
}

LOCAL_FORMAT = "%Y-%m-%d %H:%M"


@dataclass
class GroundTruthTrip:
    phone_id: str
    start_utc: float
    end_utc: float
    mode: str


@dataclass
class DetectedTrip:
    phone_id: str
    start_utc: float
    end_utc: float
    mode_fractions: dict[str, float] = field(default_factory=dict)
    write_ts: float = 0.0


@dataclass
class Match:
    truth: GroundTruthTrip
    detected: DetectedTrip


# --- loading ----------------------------------------------------------------

def _local_to_utc(value: str, tz: ZoneInfo) -> datetime:
    return datetime.strptime(value.strip(), LOCAL_FORMAT).replace(tzinfo=tz)


def load_ground_truth(path: str) -> list[GroundTruthTrip]:
    trips = []
    with open(path, newline="") as f:
        for line_no, row in enumerate(csv.DictReader(f), start=2):
            mode = row["mode"].strip().lower()
            if mode not in MODE_MAP:
                raise ValueError(f"{path}:{line_no}: unknown mode {mode!r}; use one of {sorted(MODE_MAP)}")
            tz = ZoneInfo(row["timezone"].strip())
            start = _local_to_utc(row["start_local"], tz)
            end = _local_to_utc(row["end_local"], tz)
            if end <= start:
                # The diary wrote the start date on a trip that ended after midnight.
                end = (end.replace(tzinfo=None) + timedelta(days=1)).replace(tzinfo=tz)
            trips.append(GroundTruthTrip(row["phone_id"].strip(), start.timestamp(), end.timestamp(), mode))
    return trips


def _rows_skipping_repeated_headers(path: str):
    with open(path, newline="") as f:
        reader = csv.reader(f)
        header = next(reader, None)
        if header is None:
            return
        for row in reader:
            if row == header:
                continue
            yield dict(zip(header, row))


def _norm_uuid(value: str) -> str:
    # Accept "abc-123", "UUID('abc-123')" and similar spellings of the same uuid.
    v = value.strip()
    if v.startswith("UUID(") and v.endswith(")"):
        v = v[5:-1].strip("'\"")
    return v.lower()


def load_detected(path: str, phone_id: str, user_id: str | None = None) -> list[DetectedTrip]:
    """Load detected trips from an OpenPATH trip table.

    With `user_id`, only that user's rows are kept (the export puts all users in one file).
    """
    trips = []
    wanted = _norm_uuid(user_id) if user_id is not None else None
    for row in _rows_skipping_repeated_headers(path):
        if wanted is not None and _norm_uuid(row.get("user_id", "")) != wanted:
            continue
        raw_modes = (row.get("sensed_mode") or "").strip()
        fractions = ast.literal_eval(raw_modes) if raw_modes else {}
        trips.append(DetectedTrip(
            phone_id=phone_id,
            start_utc=float(row["start_ts"]),
            end_utc=float(row["end_ts"]),
            mode_fractions={str(k): float(v) for k, v in (fractions or {}).items()},
            write_ts=float(row["metadata_write_ts"]),
        ))
    return trips


def load_export(exports_dir: str, phone_opcodes: dict[str, str]) -> list[DetectedTrip]:
    """Load every phone's detected trips from an OpenPATH export folder.

    `phone_opcodes` maps phone_id -> opcode, as in phones.csv.
    """
    participant_files = glob.glob(os.path.join(exports_dir, "*_participant_table.csv"))
    trip_files = glob.glob(os.path.join(exports_dir, "*_trip_table.csv"))
    if not participant_files or not trip_files:
        raise FileNotFoundError(f"{exports_dir}: expected *_participant_table.csv and *_trip_table.csv")
    opcode_to_phone = {opcode: phone for phone, opcode in phone_opcodes.items()}
    uuid_to_phone = {}
    for pf in participant_files:
        for row in _rows_skipping_repeated_headers(pf):
            phone = opcode_to_phone.get(row.get("user_token", "").strip())
            if phone:
                uuid_to_phone[_norm_uuid(row["uuid"])] = phone
    trips = []
    for tf in trip_files:
        for user_uuid, phone in uuid_to_phone.items():
            trips.extend(load_detected(tf, phone, user_id=user_uuid))
    return trips


def load_phones(path: str) -> tuple[dict[str, str], dict[str, str]]:
    """Return (phone_id -> platform, phone_id -> opcode) from phones.csv."""
    platforms, opcodes = {}, {}
    with open(path, newline="") as f:
        for row in csv.DictReader(f):
            pid = row["phone_id"].strip()
            platforms[pid] = row["platform"].strip().lower()
            opcodes[pid] = row["opcode"].strip()
    return platforms, opcodes


def load_battery(path: str) -> list[dict]:
    with open(path, newline="") as f:
        return list(csv.DictReader(f))


# --- matching ---------------------------------------------------------------

def dominant_mode(fractions: dict[str, float]) -> str:
    if not fractions:
        return "unknown"
    return max(fractions.items(), key=lambda kv: kv[1])[0]


def _overlap(a_start, a_end, b_start, b_end) -> float:
    return max(0.0, min(a_end, b_end) - max(a_start, b_start))


def _covers(d: DetectedTrip, t: GroundTruthTrip, min_overlap: float) -> bool:
    duration = t.end_utc - t.start_utc
    if duration <= 0 or d.phone_id != t.phone_id:
        return False
    return _overlap(t.start_utc, t.end_utc, d.start_utc, d.end_utc) >= min_overlap * duration


def match_trips(truth: list[GroundTruthTrip], detected: list[DetectedTrip],
                min_overlap: float = 0.5) -> list[Match]:
    """Match each ground-truth trip to at most one detected trip.

    A ground-truth trip matches when exactly one detected trip covers at least
    `min_overlap` of its duration, and that detected trip covers no other
    ground-truth trip by `min_overlap`. A split trip whose pieces are each too
    short, or a merged trip that covers two diary entries, is a miss.
    """
    matches = []
    used: set[int] = set()
    for t in truth:
        candidates = [d for d in detected if _covers(d, t, min_overlap)]
        if len(candidates) != 1:
            continue
        d = candidates[0]
        if id(d) in used:
            continue
        if any(other is not t and _covers(d, other, min_overlap) for other in truth):
            continue
        used.add(id(d))
        matches.append(Match(t, d))
    return matches


# --- summary ----------------------------------------------------------------

def _ratio(num: int, den: int) -> float | None:
    return num / den if den else None


def _metrics(truth, detected, matches, battery_pcts) -> dict:
    mode_accuracy = {}
    for mode in REPORTED_MODES:
        relevant = [m for m in matches if m.truth.mode == mode]
        correct = sum(1 for m in relevant if dominant_mode(m.detected.mode_fractions) in MODE_MAP[mode])
        mode_accuracy[mode] = _ratio(correct, len(relevant))
    lags = [(d.write_ts - d.end_utc) / 60 for d in detected]
    return {
        "truth_trips": len(truth),
        "detected_trips": len(detected),
        "matched_trips": len(matches),
        "recall": _ratio(len(matches), len(truth)) if truth else None,
        "precision": _ratio(len(matches), len(detected)),
        "mode_accuracy": mode_accuracy,
        "battery_mean_pct": statistics.fmean(battery_pcts) if battery_pcts else None,
        "battery_max_pct": max(battery_pcts) if battery_pcts else None,
        "pipeline_lag_median_min": statistics.median(lags) if lags else None,
    }


def judge(per_platform: dict[str, dict]) -> dict:
    """Apply the pass marks. Missing data (None) is a fail, never a pass."""
    def at_least(value, mark):
        return value is not None and value >= mark

    result = {"segmentation": {}, "mode": {}, "battery": {}, "battery_flag": {}}
    for platform, m in per_platform.items():
        result["segmentation"][platform] = at_least(m.get("recall"), RECALL_PASS)
        result["mode"][platform] = {mode: at_least(m["mode_accuracy"].get(mode), MODE_PASS) for mode in GATED_MODES}
        battery = m.get("battery_mean_pct")
        result["battery"][platform] = battery is not None and battery <= BATTERY_PASS_PCT
        result["battery_flag"][platform] = battery is not None and battery > BATTERY_FLAG_PCT
    return result


def summarise(truth: list[GroundTruthTrip], detected: list[DetectedTrip], matches: list[Match],
              battery_rows: list[dict], platforms: dict[str, str]) -> dict:
    """Per-platform and per-phone metrics, plus a `pass` dict with the pass marks applied."""
    def battery_for(phone_ids):
        return [float(r["app_battery_pct"]) for r in battery_rows
                if r["phone_id"].strip() in phone_ids and str(r.get("app_battery_pct", "")).strip()]

    def subset(phone_ids):
        return ([t for t in truth if t.phone_id in phone_ids],
                [d for d in detected if d.phone_id in phone_ids],
                [m for m in matches if m.truth.phone_id in phone_ids],
                battery_for(phone_ids))

    unknown = {t.phone_id for t in truth} - platforms.keys()
    if unknown:
        raise ValueError(f"ground truth names phones missing from phones.csv: {sorted(unknown)}")

    summary: dict = {}
    for platform in sorted(set(platforms.values())):
        ids = {p for p, pl in platforms.items() if pl == platform}
        summary[platform] = _metrics(*subset(ids))
    summary["phones"] = {p: {"platform": platforms[p], **_metrics(*subset({p}))} for p in sorted(platforms)}
    summary["pass"] = judge({pl: summary[pl] for pl in sorted(set(platforms.values()))})
    return summary


# --- CLI --------------------------------------------------------------------

def _fmt(value, pct=False):
    if value is None:
        return "n/a"
    return f"{value * 100:.0f}%" if pct else f"{value:.1f}"


def print_table(summary: dict, out=None) -> None:
    out = out or sys.stdout
    platforms = sorted(summary["pass"]["segmentation"])
    p = summary["pass"]
    word = {True: "PASS", False: "FAIL"}
    print(f"{'check':<28}" + "".join(f"{pl:>22}" for pl in platforms), file=out)
    rows = [("battery (mean % / day)", lambda pl: f"{_fmt(summary[pl]['battery_mean_pct'])} {word[p['battery'][pl]]}"
             + (" !>5%" if p["battery_flag"][pl] else "")),
            ("segmentation (recall)", lambda pl: f"{_fmt(summary[pl]['recall'], True)} {word[p['segmentation'][pl]]}")]
    for mode in GATED_MODES:
        rows.append((f"mode: {mode}", lambda pl, mode=mode:
                     f"{_fmt(summary[pl]['mode_accuracy'][mode], True)} {word[p['mode'][pl][mode]]}"))
    for mode in ("bus", "train"):
        rows.append((f"mode: {mode} (not gated)", lambda pl, mode=mode: _fmt(summary[pl]['mode_accuracy'][mode], True)))
    rows.append(("precision", lambda pl: _fmt(summary[pl]["precision"], True)))
    rows.append(("pipeline lag median (min)", lambda pl: _fmt(summary[pl]["pipeline_lag_median_min"])))
    for label, cell in rows:
        print(f"{label:<28}" + "".join(f"{cell(pl):>22}" for pl in platforms), file=out)


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--ground-truth", required=True)
    ap.add_argument("--battery", required=True)
    ap.add_argument("--phones", required=True)
    ap.add_argument("--exports", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--min-overlap", type=float, default=0.5)
    args = ap.parse_args(argv)

    platforms, opcodes = load_phones(args.phones)
    truth = load_ground_truth(args.ground_truth)
    detected = load_export(args.exports, opcodes)
    matches = match_trips(truth, detected, args.min_overlap)
    summary = summarise(truth, detected, matches, load_battery(args.battery), platforms)
    with open(args.out, "w") as f:
        json.dump(summary, f, indent=2)
    print_table(summary)
    return 0


if __name__ == "__main__":
    sys.exit(main())
