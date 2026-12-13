"""Tests for the OpenPATH spike evaluation script."""
from datetime import datetime, timezone

import pytest

from evaluate import (
    DetectedTrip,
    GroundTruthTrip,
    dominant_mode,
    judge,
    load_detected,
    load_export,
    load_ground_truth,
    match_trips,
    summarise,
)

DAY = datetime(2027, 1, 11, tzinfo=timezone.utc).timestamp()


def at(hhmm: str, day_offset: int = 0) -> float:
    h, m = (int(x) for x in hhmm.split(":"))
    return DAY + day_offset * 86400 + h * 3600 + m * 60


def gt(start, end, mode="walk", phone="p1", end_day=None):
    end_day = (1 if end < start else 0) if end_day is None else end_day
    return GroundTruthTrip(phone, at(start), at(end, end_day), mode)


def det(start, end, fractions=None, phone="p1", write_ts=None, end_day=None):
    end_day = (1 if end < start else 0) if end_day is None else end_day
    end_ts = at(end, end_day)
    return DetectedTrip(phone, at(start), end_ts, fractions if fractions is not None else {"walking": 1.0},
                        write_ts if write_ts is not None else end_ts + 600)


# --- matching ---------------------------------------------------------------

def test_exact_overlap_matches():
    matches = match_trips([gt("08:00", "08:30")], [det("08:02", "08:31")])
    assert len(matches) == 1


def test_split_trip_counts_once():
    truth = [gt("08:00", "09:00")]
    detected = [det("08:00", "08:28"), det("08:31", "09:00")]
    assert match_trips(truth, detected) == []
    s = summarise(truth, detected, [], [], {"p1": "android"})
    assert s["android"]["recall"] == 0.0

    detected = [det("08:00", "08:20"), det("08:22", "09:00")]
    matches = match_trips(truth, detected)
    assert len(matches) == 1
    assert matches[0].detected is detected[1]


def test_merged_trip_matches_neither():
    truth = [gt("08:00", "08:20"), gt("08:25", "08:45")]
    assert match_trips(truth, [det("08:00", "08:45")]) == []


def test_detected_trip_used_at_most_once():
    # Two overlapping ground-truth entries (a diary mistake) must not both claim one detected trip.
    truth = [gt("08:00", "08:30"), gt("08:00", "08:30")]
    assert match_trips(truth, [det("08:00", "08:30")]) == []


def test_matching_is_per_phone():
    truth = [gt("08:00", "08:30", phone="p1")]
    assert match_trips(truth, [det("08:00", "08:30", phone="p2")]) == []


def test_trip_crossing_midnight_matches():
    matches = match_trips([gt("23:50", "00:20")], [det("23:51", "00:19")])
    assert len(matches) == 1


# --- loading ----------------------------------------------------------------

def test_local_times_convert_with_timezone(tmp_path):
    p = tmp_path / "gt.csv"
    p.write_text(
        "phone_id,start_local,end_local,timezone,mode,notes\n"
        "p1,2027-03-28 08:00,2027-03-28 08:30,Europe/London,walk,first BST day\n"
    )
    [trip] = load_ground_truth(str(p))
    assert trip.start_utc == datetime(2027, 3, 28, 7, 0, tzinfo=timezone.utc).timestamp()
    assert trip.end_utc == datetime(2027, 3, 28, 7, 30, tzinfo=timezone.utc).timestamp()
    assert trip.mode == "walk"


def test_ground_truth_end_before_start_rolls_to_next_day(tmp_path):
    p = tmp_path / "gt.csv"
    p.write_text(
        "phone_id,start_local,end_local,timezone,mode,notes\n"
        "p1,2027-01-11 23:50,2027-01-11 00:20,UTC,walk,end date written as start date\n"
    )
    [trip] = load_ground_truth(str(p))
    assert trip.end_utc - trip.start_utc == 30 * 60


def test_ground_truth_rejects_unknown_mode(tmp_path):
    p = tmp_path / "gt.csv"
    p.write_text(
        "phone_id,start_local,end_local,timezone,mode,notes\n"
        "p1,2027-01-11 08:00,2027-01-11 08:30,UTC,scooter,\n"
    )
    with pytest.raises(ValueError, match="scooter"):
        load_ground_truth(str(p))


TRIP_HEADER = ",_id,user_id,metadata_write_ts,start_ts,end_ts,sensed_mode\n"


def test_load_detected_parses_sensed_mode_and_skips_repeated_headers(tmp_path):
    # OpenPATH's export appends one CSV per user to the same file, header included each time.
    p = tmp_path / "x_trip_table.csv"
    p.write_text(
        TRIP_HEADER
        + "0,a,uuid-1,2000.0,1000.0,1500.0,\"{'walking': 0.25, 'car': 0.75}\"\n"
        + TRIP_HEADER
        + "0,b,uuid-2,2000.0,1000.0,1500.0,{}\n"
    )
    trips = load_detected(str(p), "p1", user_id="uuid-1")
    assert len(trips) == 1
    assert trips[0].mode_fractions == {"walking": 0.25, "car": 0.75}
    assert trips[0].write_ts == 2000.0
    assert trips[0].phone_id == "p1"
    [other] = load_detected(str(p), "p2", user_id="uuid-2")
    assert other.mode_fractions == {}


def test_load_export_maps_users_to_phones_by_opcode(tmp_path):
    (tmp_path / "spike__participant_table.csv").write_text(
        ",_id,uuid,user_token\n"
        "0,x,uuid-1,nrelop_uni-travel-spike_default_aaa\n"
        "1,y,uuid-2,nrelop_uni-travel-spike_default_bbb\n"
    )
    (tmp_path / "spike__trip_table.csv").write_text(
        TRIP_HEADER
        + "0,a,uuid-1,2000.0,1000.0,1500.0,{}\n"
        + TRIP_HEADER
        + "0,b,uuid-2,2000.0,1000.0,1500.0,{}\n"
        + "1,c,uuid-2,4000.0,3000.0,3500.0,{}\n"
    )
    phones = {
        "iphone": "nrelop_uni-travel-spike_default_aaa",
        "pixel": "nrelop_uni-travel-spike_default_bbb",
        "unused": "nrelop_uni-travel-spike_default_ccc",
    }
    trips = load_export(str(tmp_path), phones)
    assert sorted(t.phone_id for t in trips) == ["iphone", "pixel", "pixel"]


# --- modes ------------------------------------------------------------------

def test_dominant_mode_picks_largest():
    assert dominant_mode({"walking": 0.2, "car": 0.8}) == "car"


def test_dominant_mode_empty_is_unknown():
    assert dominant_mode({}) == "unknown"


def test_train_family_counts_as_train():
    truth = [gt("08:00", "08:30", mode="train")]
    detected = [det("08:00", "08:30", {"subway": 1.0})]
    s = summarise(truth, detected, match_trips(truth, detected), [], {"p1": "ios"})
    assert s["ios"]["mode_accuracy"]["train"] == 1.0


def test_empty_mode_breakdown_counts_as_wrong_not_error():
    truth = [gt("08:00", "08:30", mode="car")]
    detected = [det("08:00", "08:30", {})]
    s = summarise(truth, detected, match_trips(truth, detected), [], {"p1": "ios"})
    assert s["ios"]["mode_accuracy"]["car"] == 0.0


# --- summary ----------------------------------------------------------------

def test_no_detected_trips_reports_zero():
    truth = [gt("08:00", "08:30"), gt("12:00", "12:30"), gt("18:00", "18:30")]
    s = summarise(truth, [], [], [], {"p1": "android"})
    assert s["android"]["recall"] == 0.0
    assert s["android"]["precision"] is None
    assert s["pass"]["segmentation"]["android"] is False


def test_phone_with_no_detected_trips_still_counts_in_recall():
    truth = [gt("08:00", "08:30", phone="a"), gt("08:00", "08:30", phone="b")]
    detected = [det("08:00", "08:30", phone="a")]
    s = summarise(truth, detected, match_trips(truth, detected), [], {"a": "android", "b": "android"})
    assert s["android"]["recall"] == 0.5
    assert s["phones"]["b"]["recall"] == 0.0


def test_pipeline_lag_uses_write_ts():
    d = DetectedTrip("p1", 400.0, 1000.0, {"walking": 1.0}, 1000.0 + 3600 * 26)
    s = summarise([], [d], [], [], {"p1": "android"})
    assert s["android"]["pipeline_lag_median_min"] == 1560.0


def test_battery_mean_and_max_per_platform():
    rows = [{"phone_id": "p1", "date": "2027-01-11", "app_battery_pct": "4"},
            {"phone_id": "p1", "date": "2027-01-12", "app_battery_pct": "6"},
            {"phone_id": "p2", "date": "2027-01-11", "app_battery_pct": "9"}]
    s = summarise([], [], [], rows, {"p1": "ios", "p2": "android"})
    assert s["ios"]["battery_mean_pct"] == 5.0
    assert s["ios"]["battery_max_pct"] == 6.0
    assert s["android"]["battery_mean_pct"] == 9.0


def _metrics(recall=0.9, walk=0.9, cycle=0.9, car=0.9, battery=4.0):
    return {"android": {
        "recall": recall,
        "mode_accuracy": {"walk": walk, "cycle": cycle, "car": car, "bus": None, "train": None},
        "battery_mean_pct": battery,
    }}


def test_thresholds():
    assert judge(_metrics(recall=0.80))["segmentation"]["android"] is True
    assert judge(_metrics(recall=0.79))["segmentation"]["android"] is False
    assert judge(_metrics(walk=0.70))["mode"]["android"]["walk"] is True
    assert judge(_metrics(walk=0.69))["mode"]["android"]["walk"] is False
    assert judge(_metrics(battery=8.0))["battery"]["android"] is True
    assert judge(_metrics(battery=8.1))["battery"]["android"] is False
    assert judge(_metrics(battery=5.1))["battery_flag"]["android"] is True
    assert judge(_metrics(battery=5.0))["battery_flag"]["android"] is False


def test_missing_data_fails_rather_than_passes():
    p = judge(_metrics(car=None, battery=None))
    assert p["mode"]["android"]["car"] is False
    assert p["battery"]["android"] is False
    assert "bus" not in p["mode"]["android"]


def test_cli_writes_report_and_prints_table(tmp_path, capsys):
    from evaluate import main
    (tmp_path / "phones.csv").write_text(
        "phone_id,platform,model,os_version,opcode\n"
        "pixel,Android,Pixel 8,15,nrelop_uni-travel-spike_default_bbb\n"
        "iphone,iOS,iPhone 15,18,nrelop_uni-travel-spike_default_aaa\n"
    )
    (tmp_path / "gt.csv").write_text(
        "phone_id,start_local,end_local,timezone,mode,notes\n"
        "pixel,2027-01-11 08:00,2027-01-11 08:30,UTC,walk,\n"
        "iphone,2027-01-11 08:00,2027-01-11 08:30,UTC,car,\n"
    )
    (tmp_path / "battery.csv").write_text("phone_id,date,app_battery_pct\npixel,2027-01-11,3\n")
    exports = tmp_path / "exports"
    exports.mkdir()
    (exports / "spike__participant_table.csv").write_text(
        ",_id,uuid,user_token\n0,x,uuid-2,nrelop_uni-travel-spike_default_bbb\n")
    (exports / "spike__trip_table.csv").write_text(
        TRIP_HEADER + f"0,a,uuid-2,{at('09:00')},{at('08:01')},{at('08:29')},\"{{'walking': 1.0}}\"\n")
    out = tmp_path / "report.json"
    assert main(["--ground-truth", str(tmp_path / "gt.csv"), "--battery", str(tmp_path / "battery.csv"),
                 "--phones", str(tmp_path / "phones.csv"), "--exports", str(exports), "--out", str(out)]) == 0
    import json
    report = json.loads(out.read_text())
    assert report["android"]["recall"] == 1.0
    assert report["pass"]["mode"]["android"]["walk"] is True
    assert report["ios"]["recall"] == 0.0
    assert "segmentation (recall)" in capsys.readouterr().out
