import hashlib
import os
import re
from uuid import UUID

import psycopg
from flask import Flask, abort, request

app = Flask(__name__)
app.config["MAX_CONTENT_LENGTH"] = 32 * 1024
CODE_PATTERN = re.compile(r"[0-9a-f]{64}")


def connect():
    return psycopg.connect(os.environ["DATABASE_URL"], connect_timeout=5)


def parse_check_ins(body):
    entries = body.get("check_ins") if isinstance(body, dict) else None
    if not isinstance(entries, list) or not 1 <= len(entries) <= 100:
        abort(400)

    check_ins = []
    for entry in entries:
        if not isinstance(entry, dict):
            abort(400)
        event_id = entry.get("id")
        try:
            check_in_id = UUID(event_id) if isinstance(event_id, str) else None
        except ValueError:
            abort(400)
        timestamp = entry.get("timestamp_ms")
        latitude = entry.get("latitude")
        longitude = entry.get("longitude")
        if (
            check_in_id is None
            or type(timestamp) is not int
            or not 0 < timestamp <= 2**63 - 1
            or type(latitude) not in (int, float)
            or not -90 <= latitude <= 90
            or type(longitude) not in (int, float)
            or not -180 <= longitude <= 180
        ):
            abort(400)
        check_ins.append((check_in_id, timestamp, latitude, longitude))
    return check_ins


@app.post("/v1/gps-check-ins")
def upload_check_ins():
    auth = request.authorization
    code = auth.token if auth and auth.type == "bearer" else None
    if code is None or CODE_PATTERN.fullmatch(code) is None:
        abort(401)
    check_ins = parse_check_ins(request.get_json(silent=True))
    code_hash = hashlib.sha256(code.encode()).digest()

    with connect() as conn, conn.cursor() as cursor:
        cursor.execute("SELECT user_id FROM participants WHERE code_hash = %s", (code_hash,))
        participant = cursor.fetchone()
        if participant is None:
            abort(401)
        (user_id,) = participant
        cursor.executemany(
            """
            INSERT INTO gps_check_ins (user_id, check_in_id, recorded_at_ms, latitude, longitude)
            VALUES (%s, %s, %s, %s, %s)
            ON CONFLICT (user_id, check_in_id) DO NOTHING
            """,
            [(user_id, *check_in) for check_in in check_ins],
        )
    return "", 204
