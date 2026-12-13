"""Checks the spike study config has what the e-mission server and phone app read."""
import json
import pathlib
import re

CONFIG = pathlib.Path(__file__).parent / "configs" / "uni-travel-spike.nrel-op.json"


def load():
    return json.loads(CONFIG.read_text())


def test_study_name_and_version():
    c = load()
    assert c["url_abbreviation"] == "uni-travel-spike"
    assert c["version"] == 1


def test_connect_url_points_at_spike_host_api():
    assert re.fullmatch(r"https://[^/]+/api/", load()["server"]["connectUrl"])


def test_autogen_opcode_with_default_subgroup():
    assert load()["opcode"] == {"autogen": True, "subgroups": ["default"]}


def test_builtin_mode_labels_and_no_onboarding_survey():
    assert load()["survey_info"] == {"surveys": {}, "trip-labels": "MULTILABEL"}


def test_server_required_intro_field_present():
    # e-mission-server logs this field when it downloads the config.
    assert load()["intro"]["translated_text"]["en"]["deployment_name"]


def test_no_ebike_programme_blocks():
    c = load()
    assert "metrics" not in c and "admin_dashboard" not in c
