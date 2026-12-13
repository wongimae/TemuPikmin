"""Carbon leaderboard: scoring a confirmed trip, submitting it, and reading the board."""
import os
import unittest
from unittest.mock import patch

import api
import carbon
from test_api import FakeConnection, FakeCursor, FakeDatabase, USER_ID, VALID_CODE

PLAN = [dict(mode="WALK", metres=500, start=0, end=1), dict(mode="BUS", metres=4000, start=1, end=2)]


class ScoringTests(unittest.TestCase):
    def score(self, confirmed, plan=PLAN, owner="me"):
        return carbon.scored_trip(["ticket-1", "me", plan], confirmed, owner)

    def test_confirmed_plan_matches_the_quoted_credit(self):
        _, grams, evidence = self.score([dict(mode="WALK", metres=500, source="plan"),
                                         dict(mode="BUS", metres=4000, source="plan")])
        self.assertEqual(grams, round(190.1 * 0.5 + (190.1 - 44.1) * 4))
        self.assertEqual(evidence[1], dict(planned_mode="BUS", planned_metres=4000, reported_mode="BUS",
                                           reported_metres=4000, source="plan"))

    def test_reporting_a_greener_mode_never_beats_the_plan(self):
        _, as_bus, _ = self.score([dict(mode="WALK", metres=500, source="plan"), dict(mode="BUS", metres=4000, source="plan")])
        _, as_walk, _ = self.score([dict(mode="WALK", metres=500, source="plan"), dict(mode="WALK", metres=4000, source="plan")])
        self.assertEqual(as_walk, as_bus)

    def test_reporting_a_dirtier_mode_lowers_the_score(self):
        _, grams, _ = self.score([dict(mode="RAIL", metres=500, source="plan"), dict(mode="DRIVE", metres=4000, source="plan")])
        self.assertEqual(grams, round((190.1 - 57.8) * 0.5))

    def test_all_skipped_scores_zero(self):
        _, grams, _ = self.score([dict(mode="SKIP", metres=500, source="plan"), dict(mode="SKIP", metres=4000, source="plan")])
        self.assertEqual(grams, 0)

    def test_rejects_tampered_or_malformed_confirmations(self):
        good = dict(mode="WALK", metres=500, source="plan")
        bus = dict(mode="BUS", metres=4000, source="plan")
        for confirmed in ([good], [good, bus, bus], [good, "BUS"],
                          [dict(good, metres=900), bus],          # plan distance edited
                          [good, dict(bus, source="phone")],
                          [good, dict(bus, mode="JETPACK")],
                          [good, dict(bus, metres=4000.0)],
                          [good, dict(bus, metres=-1, source="gps")],
                          [good, dict(bus, metres=250001, source="gps")]):
            with self.subTest(confirmed=confirmed):
                with self.assertRaises(ValueError):
                    self.score(confirmed)

    def test_ticket_from_another_participant_is_rejected(self):
        with self.assertRaises(ValueError):
            self.score([dict(mode="WALK", metres=500, source="plan"), dict(mode="BUS", metres=4000, source="plan")],
                       owner="someone-else")


class BoardDatabase(FakeDatabase):
    def __init__(self):
        super().__init__()
        self.member_id = 7
        self.claims = {}

    def connect(self):
        self.connection_count += 1
        return BoardConnection(self)


class BoardConnection(FakeConnection):
    def cursor(self):
        return BoardCursor(self.database)


class BoardCursor(FakeCursor):
    def execute(self, query, params=None):
        super().execute(query, params)
        q = " ".join(query.split())
        if q.startswith("INSERT INTO carbon_members"):
            self.result = (self.database.member_id,)
        elif q.startswith("INSERT INTO carbon_claims"):
            ticket, member, grams, _ = params
            self.database.claims.setdefault(ticket, (member, grams))
        elif q.startswith("SELECT member_id, scenario_grams FROM carbon_claims"):
            self.result = self.database.claims.get(params[0])


class BoardRouteTests(unittest.TestCase):
    def setUp(self):
        self.database = BoardDatabase()
        api.app.config.update(TESTING=True)
        patcher = patch.object(api, "connect", self.database.connect)
        patcher.start()
        self.addCleanup(patcher.stop)
        env = patch.dict(os.environ, {"CARBON_SIGNING_KEY": "test-key"})
        env.start()
        self.addCleanup(env.stop)
        self.client = api.app.test_client()
        self.auth = {"Authorization": f"Bearer {VALID_CODE}"}

    def ticket(self, owner=USER_ID, legs=PLAN):
        return carbon.signer().dumps(["0b7a3ce4-6a0f-4a43-9d84-8c7b5e2b0c11", str(owner), legs])

    def confirmed(self):
        return [dict(mode="WALK", metres=500, source="plan"), dict(mode="BUS", metres=4000, source="gps")]

    def test_board_lists_rank_member_and_grams(self):
        self.database.board_rows = [(3, 9000, 1), (5, 9000, 1), (1, 1200.0, 3)]
        response = self.client.get("/v1/carbon", headers=self.auth)
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.get_json()["rows"], [
            dict(member=3, grams=9000, rank=1), dict(member=5, grams=9000, rank=1), dict(member=1, grams=1200, rank=3)])
        query = [q for q, _ in self.database.executions if "carbon_verified" in q][0]
        self.assertIn("FROM carbon_verified", query)  # only reviewed trips count

    def test_empty_board(self):
        self.assertEqual(self.client.get("/v1/carbon", headers=self.auth).get_json(), {"rows": []})

    def test_board_needs_a_participant_code(self):
        self.assertEqual(self.client.get("/v1/carbon").status_code, 401)

    def test_submitting_a_trip_records_a_claim(self):
        response = self.client.post("/v1/carbon", headers=self.auth,
                                    json=dict(ticket=self.ticket(), confirmed=self.confirmed()))
        self.assertEqual(response.status_code, 200)
        expected = round(190.1 * 0.5 + (190.1 - 44.1) * 4)
        self.assertEqual(response.get_json(), dict(member=7, scenario_grams=expected, status="submitted"))

    def test_resubmitting_the_same_ticket_keeps_the_first_score(self):
        body = dict(ticket=self.ticket(), confirmed=self.confirmed())
        first = self.client.post("/v1/carbon", headers=self.auth, json=body).get_json()
        body["confirmed"][1] = dict(mode="SKIP", metres=4000, source="plan")
        second = self.client.post("/v1/carbon", headers=self.auth, json=body).get_json()
        self.assertEqual(second["scenario_grams"], first["scenario_grams"])
        self.assertEqual(len(self.database.claims), 1)

    def test_ticket_claimed_by_another_member_conflicts(self):
        self.database.claims["0b7a3ce4-6a0f-4a43-9d84-8c7b5e2b0c11"] = (99, 10)
        response = self.client.post("/v1/carbon", headers=self.auth,
                                    json=dict(ticket=self.ticket(), confirmed=self.confirmed()))
        self.assertEqual(response.status_code, 409)

    def test_rejects_forged_foreign_or_malformed_submissions(self):
        forged = carbon.URLSafeTimedSerializer("wrong-key", salt="sg-carbon-review-v2").dumps(
            ["0b7a3ce4-6a0f-4a43-9d84-8c7b5e2b0c11", str(USER_ID), PLAN])
        for body in (None, [], {"confirmed": self.confirmed()}, {"ticket": 5},
                     dict(ticket=forged, confirmed=self.confirmed()),
                     dict(ticket=self.ticket(owner="someone-else"), confirmed=self.confirmed()),
                     dict(ticket=self.ticket(), confirmed=self.confirmed()[:1])):
            with self.subTest(body=body):
                response = self.client.post("/v1/carbon", headers=self.auth, json=body)
                self.assertEqual(response.status_code, 400)
        self.assertEqual(self.database.claims, {})

    def test_expired_ticket_is_rejected(self):
        ticket = self.ticket()
        with patch("itsdangerous.timed.time.time", return_value=__import__("time").time() + 86401):
            response = self.client.post("/v1/carbon", headers=self.auth,
                                        json=dict(ticket=ticket, confirmed=self.confirmed()))
        self.assertEqual(response.status_code, 400)

    def test_submission_unavailable_without_a_signing_key(self):
        with patch.dict(os.environ, {"CARBON_SIGNING_KEY": ""}):
            response = self.client.post("/v1/carbon", headers=self.auth,
                                        json=dict(ticket="x", confirmed=[]))
        self.assertEqual(response.status_code, 503)


if __name__ == "__main__":
    unittest.main()
