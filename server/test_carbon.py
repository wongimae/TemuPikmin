import unittest
from carbon import scored_trip

class ClaimTest(unittest.TestCase):
    def setUp(self):
        self.ticket = ["trip", "participant", [{"mode": "BUS", "metres": 1000}]]
    def test_calibrated_bus(self):
        _, grams, _ = scored_trip(self.ticket, [{"mode":"BUS","metres":500,"source":"gps"}], "participant")
        self.assertEqual(grams, 73)
    def test_upward_correction_keeps_plan_ceiling(self):
        _, grams, _ = scored_trip(self.ticket, [{"mode":"WALK","metres":1500,"source":"gps"}], "participant")
        self.assertEqual(grams, 146)
    def test_owner_and_confirmation_required(self):
        with self.assertRaises(ValueError):
            scored_trip(self.ticket, [], "other")
        with self.assertRaises(ValueError):
            scored_trip(self.ticket, None, "participant")
    def test_skipped_leg(self):
        _, grams, _ = scored_trip(self.ticket, [{"mode":"SKIP","metres":1000,"source":"plan"}], "participant")
        self.assertEqual(grams, 0)
