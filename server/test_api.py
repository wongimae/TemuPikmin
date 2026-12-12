import hashlib
import unittest
from unittest.mock import patch
from uuid import UUID

import api
import onemap


VALID_CODE = "a" * 64
USER_ID = UUID("6bdf2197-30d7-43f1-9b1b-7dfbdc7d54b7")


class FakeCursor:
    def __init__(self, database):
        self.database = database
        self.result = None
        self.rows = []

    def __enter__(self):
        return self

    def __exit__(self, exc_type, exc_value, traceback):
        return False

    def execute(self, query, params=None):
        normalized = " ".join(query.split())
        self.database.executions.append((normalized, params))
        self.result = None
        if normalized.startswith("SELECT user_id FROM participants"):
            self.result = (self.database.user_id,)
        elif normalized.startswith("INSERT INTO study_request_limits"):
            if self.database.limit_allowed:
                self.result = (1,)
        elif normalized.startswith("SELECT member_id, SUM(grams)"):
            self.rows = self.database.board_rows

    def executemany(self, query, params):
        self.database.batches.append((" ".join(query.split()), list(params)))

    def fetchone(self):
        result = self.result
        self.result = None
        return result

    def __iter__(self):
        return iter(self.rows)


class FakeConnection:
    def __init__(self, database):
        self.database = database

    def __enter__(self):
        return self

    def __exit__(self, exc_type, exc_value, traceback):
        return False

    def cursor(self):
        return FakeCursor(self.database)


class FakeDatabase:
    def __init__(self):
        self.user_id = USER_ID
        self.limit_allowed = True
        self.board_rows = []
        self.executions = []
        self.batches = []
        self.connection_count = 0

    def connect(self):
        self.connection_count += 1
        return FakeConnection(self)


class ApiTests(unittest.TestCase):
    def setUp(self):
        self.database = FakeDatabase()
        api.app.config.update(TESTING=True)
        self.connect_patch = patch.object(api, "connect", self.database.connect)
        self.connect_patch.start()
        self.addCleanup(self.connect_patch.stop)
        self.client = api.app.test_client()
        self.auth = {"Authorization": f"Bearer {VALID_CODE}"}

    def test_gps_upload_requires_a_valid_bearer_code(self):
        body = {"check_ins": []}
        self.assertEqual(self.client.post("/v1/gps-check-ins", json=body).status_code, 401)
        self.assertEqual(
            self.client.post("/v1/gps-check-ins", json=body,
                             headers={"Authorization": "Bearer invalid"}).status_code,
            401,
        )
        self.assertEqual(self.database.connection_count, 0)

    def test_gps_upload_rejects_invalid_payload_before_database_access(self):
        body = {"check_ins": [{"id": "not-a-uuid", "timestamp_ms": True,
                               "latitude": 1.3, "longitude": 103.8}]}
        response = self.client.post("/v1/gps-check-ins", json=body, headers=self.auth)
        self.assertEqual(response.status_code, 400)
        self.assertEqual(self.database.connection_count, 0)

    def test_gps_upload_is_idempotent_by_user_and_check_in_id(self):
        check_in_id = "95f8889a-4937-4c55-b18c-e70bd506d9ca"
        body = {"check_ins": [{"id": check_in_id, "timestamp_ms": 123456,
                               "latitude": 1.3, "longitude": 103.8}]}

        response = self.client.post("/v1/gps-check-ins", json=body, headers=self.auth)

        self.assertEqual(response.status_code, 204)
        self.assertEqual(len(self.database.batches), 1)
        query, rows = self.database.batches[0]
        self.assertIn("ON CONFLICT (user_id, check_in_id) DO NOTHING", query)
        self.assertEqual(rows, [(USER_ID, UUID(check_in_id), 123456, 1.3, 103.8)])
        self.assertEqual(
            self.database.executions[0][1],
            (hashlib.sha256(VALID_CODE.encode()).digest(),),
        )

    def test_study_routes_enforce_the_shared_request_limit(self):
        self.database.limit_allowed = False

        response = self.client.get("/v1/carbon", headers=self.auth)

        self.assertEqual(response.status_code, 429)
        self.assertEqual(self.database.connection_count, 1)

    def test_places_route_uses_authenticated_one_map_response(self):
        result = {"results": [{"ADDRESS": "Singapore", "LATITUDE": "1.3",
                               "LONGITUDE": "103.8"}]}
        with patch.object(onemap, "fetch", return_value=result) as fetch:
            response = self.client.get(
                "/v1/routes/places", query_string={"q": "Singapore"}, headers=self.auth
            )

        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.get_json(), {
            "items": [{"label": "Singapore", "point": "1.3,103.8"}]
        })
        fetch.assert_called_once()
        self.assertEqual(fetch.call_args.args[0], "common/elastic/search")


if __name__ == "__main__":
    unittest.main()
