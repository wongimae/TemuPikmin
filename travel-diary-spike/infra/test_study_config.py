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


def test_builtin_mode_labels_and_bundled_onboarding_survey():
    info = load()["survey_info"]
    assert info["trip-labels"] == "MULTILABEL"
    # The app's onboarding always opens UserProfileSurvey and errors with
    # "No form path found for survey UserProfileSurvey" without one. This form ships inside the app.
    assert info["surveys"]["UserProfileSurvey"]["formPath"] == "json/demo-survey-short-v1.json"


def test_server_required_intro_field_present():
    # e-mission-server logs this field when it downloads the config.
    assert load()["intro"]["translated_text"]["en"]["deployment_name"]


def test_no_ebike_programme_blocks():
    c = load()
    assert "metrics" not in c and "admin_dashboard" not in c
