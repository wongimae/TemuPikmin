"""Trip planner: OneMap route parsing and the carbon credit attached to each option."""
import os
import unittest
from unittest.mock import patch

import api
import carbon
import onemap
from test_api import FakeDatabase, USER_ID, VALID_CODE

START, END = "1.3000,103.8000", "1.3500,103.9000"


def transit_plan():
    t0 = 1_700_000_000_000
    return {"plan": {"itineraries": [{
        "duration": 1830,
        "legs": [
            {"mode": "WALK", "distance": 400.4, "startTime": t0, "endTime": t0 + 300_000,
             "to": {"name": "Bus stop"}},
            {"mode": "BUS", "route": "14", "distance": 6000.0, "startTime": t0 + 360_000,
             "endTime": t0 + 1_260_000, "to": {"name": "Interchange"}},
            {"mode": "SUBWAY", "route": "EW", "distance": 3000.0, "startTime": t0 + 1_320_000,
             "endTime": t0 + 1_830_000, "to": {"name": "Destination"}},
        ],
    }]}}, t0


class CreditTests(unittest.TestCase):
    def setUp(self):
        ctx = api.app.test_request_context()
        ctx.push()
        self.addCleanup(ctx.pop)
        api.g.participant = USER_ID

    def test_grams_compare_each_leg_with_a_solo_car(self):
        result = carbon.credit([("WALK", 1000, 0, 1), ("BUS", 2000, 1, 2), ("DRIVE", 5000, 2, 3)])
        expected = round(190.1 * 1 + (190.1 - 44.1) * 2 + 0)
        self.assertEqual(result["grams"], expected)
        self.assertTrue(result["reviewV2"])
        self.assertEqual([leg["metres"] for leg in result["legs"]], [1000, 2000, 5000])

    def test_metres_are_rounded(self):
        self.assertEqual(carbon.credit([("WALK", 400.6, 0, 1)])["legs"][0]["metres"], 401)

    def test_unknown_mode_or_bad_distance_gives_no_credit(self):
        for legs in ([("FERRY", 100, 0, 1)], [("WALK", None, 0, 1)], [("WALK", True, 0, 1)],
                     [("WALK", -1, 0, 1)], [("WALK", 250001, 0, 1)], [],
                     [("WALK", 200000, 0, 1), ("BUS", 60000, 1, 2)],
                     [("WALK", 1, 0, 1)] * 101):
            with self.subTest(legs=legs[:2]):
                self.assertEqual(carbon.credit(legs), {})

    def test_ticket_only_when_a_signing_key_is_set(self):
        with patch.dict(os.environ, {}, clear=False):
            os.environ.pop("CARBON_SIGNING_KEY", None)
            self.assertNotIn("ticket", carbon.credit([("WALK", 100, 0, 1)]))
        with patch.dict(os.environ, {"CARBON_SIGNING_KEY": "test-key"}):
            result = carbon.credit([("WALK", 100, 0, 1)])
            ticket_id, subject, legs = carbon.signer().loads(result["ticket"])
            self.assertEqual(subject, str(USER_ID))
            self.assertEqual(legs, result["legs"])
            self.assertNotEqual(result["ticket"], carbon.credit([("WALK", 100, 0, 1)])["ticket"])


class RouteOptionTests(unittest.TestCase):
    def setUp(self):
        self.database = FakeDatabase()
        api.app.config.update(TESTING=True)
        patcher = patch.object(api, "connect", self.database.connect)
        patcher.start()
        self.addCleanup(patcher.stop)
        self.client = api.app.test_client()
        self.auth = {"Authorization": f"Bearer {VALID_CODE}"}

    def get(self, **params):
        query = {"start": START, "end": END, "mode": "Public transport", **params}
        return self.client.get("/v1/routes/options", query_string=query, headers=self.auth)

    def test_transit_itinerary_becomes_steps_legs_and_bus_prompt(self):
        data, t0 = transit_plan()
        with patch.object(onemap, "fetch", return_value=data) as fetch:
            response = self.get()
        self.assertEqual(response.status_code, 200)
        params = fetch.call_args.args[1]
        self.assertEqual(params["routeType"], "pt")
        self.assertEqual(params["mode"], "transit")
        item, = response.get_json()["items"]
        self.assertEqual(item["minutes"], 30)
        self.assertEqual(item["steps"], ["WALK  → Bus stop", "BUS 14 → Interchange", "SUBWAY EW → Destination"])
        # Asked two minutes into the bus ride, or halfway if the ride is shorter.
        self.assertEqual(item["prompt"], t0 + 360_000 + 120_000)
        self.assertEqual([(l["mode"], l["metres"], l["start"], l["end"]) for l in item["legs"]], [
            ("WALK", 400, 0, 300_000), ("BUS", 6000, 360_000, 1_260_000), ("SUBWAY", 3000, 1_320_000, 1_830_000)])
        self.assertEqual(item["grams"], round(190.1 * 0.4 + (190.1 - 44.1) * 6 + (190.1 - 57.8) * 3))

    def test_short_bus_ride_prompts_halfway(self):
        data, t0 = transit_plan()
        bus = data["plan"]["itineraries"][0]["legs"][1]
        bus["endTime"] = bus["startTime"] + 60_000
        with patch.object(onemap, "fetch", return_value=data):
            item, = self.get().get_json()["items"]
        self.assertEqual(item["prompt"], bus["startTime"] + 30_000)

    def test_itinerary_without_a_bus_has_no_prompt(self):
        data, _ = transit_plan()
        legs = data["plan"]["itineraries"][0]["legs"]
        del legs[1]
        with patch.object(onemap, "fetch", return_value=data):
            item, = self.get(mode="Rail").get_json()["items"]
        self.assertEqual(item["prompt"], 0)

    def test_unscorable_leg_keeps_the_route_without_credit(self):
        data, _ = transit_plan()
        data["plan"]["itineraries"][0]["legs"][2]["mode"] = "FERRY"
        with patch.object(onemap, "fetch", return_value=data):
            item, = self.get().get_json()["items"]
        self.assertEqual(len(item["steps"]), 3)
        self.assertNotIn("legs", item)
        self.assertNotIn("grams", item)

    def test_cycle_route_is_one_bicycle_leg(self):
        data = {"route_summary": {"total_time": 900, "total_distance": 4000},
                "route_instructions": [["Head", "north", "Road A"], ["Turn", "left", "Road B"]]}
        with patch.object(onemap, "fetch", return_value=data) as fetch:
            item, = self.get(mode="Cycle").get_json()["items"]
        self.assertEqual(fetch.call_args.args[1]["routeType"], "cycle")
        self.assertNotIn("date", fetch.call_args.args[1])
        self.assertEqual(item["minutes"], 15)
        self.assertEqual(item["steps"], ["Road A", "Road B"])
        self.assertEqual(item["prompt"], 0)
        self.assertEqual(item["legs"], [dict(mode="BICYCLE", metres=4000, start=0, end=900_000)])
        self.assertEqual(item["grams"], round(190.1 * 4))

    def test_drive_route_earns_nothing(self):
        data = {"route_summary": {"total_time": 600, "total_distance": 5000}, "route_instructions": []}
        with patch.object(onemap, "fetch", return_value=data):
            item, = self.get(mode="Drive").get_json()["items"]
        self.assertEqual(item["grams"], 0)

    def test_no_route_found_returns_no_items(self):
        with patch.object(onemap, "fetch", return_value={}):
            self.assertEqual(self.get(mode="Walk").get_json(), {"items": []})
            self.assertEqual(self.get().get_json(), {"items": []})

    def test_rejects_unknown_mode_and_points_outside_singapore(self):
        with patch.object(onemap, "fetch") as fetch:
            for params in ({"mode": "Teleport"}, {"start": "1.3"}, {"start": "a,b"},
                           {"end": "40.7,-74.0"}, {"start": "1.3,103.8,9"}):
                with self.subTest(params=params):
                    self.assertEqual(self.get(**params).status_code, 400)
        fetch.assert_not_called()

    def test_place_search_rejects_empty_and_long_queries(self):
        for q in ("", "   ", "x" * 161):
            response = self.client.get("/v1/routes/places", query_string={"q": q}, headers=self.auth)
            self.assertEqual(response.status_code, 400)

    def test_routes_need_a_participant_code(self):
        response = self.client.get("/v1/routes/options", query_string={"start": START, "end": END, "mode": "Walk"})
        self.assertEqual(response.status_code, 401)


if __name__ == "__main__":
    unittest.main()
