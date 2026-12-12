import hashlib
import os
import re
from uuid import UUID

import psycopg
from flask import Flask, abort, request, g
from psycopg.types.json import Jsonb

app = Flask(__name__)
from onemap import routes
app.register_blueprint(routes)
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


@app.before_request
def protect_study_routes():
    if request.blueprint != "onemap" and request.path != "/v1/carbon":
        return
    auth = request.authorization
    code = auth.token if auth and auth.type == "bearer" else None
    if not code or not CODE_PATTERN.fullmatch(code):
        abort(401)
    with connect() as conn, conn.cursor() as cursor:
        cursor.execute("SELECT user_id FROM participants WHERE code_hash=%s",
                       (hashlib.sha256(code.encode()).digest(),))
        row = cursor.fetchone()
        if not row:
            abort(401)
        g.participant = row[0]
        # One persistent row per participant, shared by all Gunicorn workers.
        cursor.execute("""
            INSERT INTO study_request_limits AS q (user_id, slot, used)
            VALUES (%s, date_trunc('minute', now()), 1)
            ON CONFLICT (user_id) DO UPDATE SET slot=EXCLUDED.slot,
                used=CASE WHEN q.slot=EXCLUDED.slot THEN q.used+1 ELSE 1 END
            WHERE q.slot<>EXCLUDED.slot OR q.used<30 RETURNING used
        """, row)
        if cursor.fetchone() is None:
            abort(429)


@app.get("/v1/carbon")
def carbon_board():
    with connect() as conn, conn.cursor() as cursor:
        cursor.execute("""
            SELECT member_id, SUM(grams), RANK() OVER (ORDER BY SUM(grams) DESC)
            FROM carbon_verified GROUP BY member_id ORDER BY SUM(grams) DESC, member_id
        """)
        return {"rows": [dict(member=m, grams=int(g), rank=r) for m, g, r in cursor]}


@app.post("/v1/carbon")
def add_carbon_trip():
    from carbon import signer, scored_trip
    from itsdangerous import BadData
    codec = signer()
    if not codec:
        abort(503)
    body = request.get_json(silent=True)
    if not isinstance(body, dict) or not isinstance(body.get("ticket"), str):
        abort(400)
    try:
        ticket_id, grams, evidence = scored_trip(codec.loads(body["ticket"], max_age=86400), body.get("confirmed"), g.participant)
    except (BadData, ValueError, TypeError):
        abort(400)
    with connect() as conn, conn.cursor() as cursor:
        cursor.execute("""
            INSERT INTO carbon_members(user_id) VALUES (%s)
            ON CONFLICT(user_id) DO UPDATE SET user_id=EXCLUDED.user_id RETURNING member_id
        """, (g.participant,))
        member, = cursor.fetchone()
        cursor.execute("""
            INSERT INTO carbon_claims(ticket_id, member_id, scenario_grams, legs) VALUES (%s,%s,%s,%s)
            ON CONFLICT(ticket_id) DO NOTHING
        """, (ticket_id, member, grams, Jsonb(evidence)))
        cursor.execute("SELECT member_id, scenario_grams FROM carbon_claims WHERE ticket_id=%s", (ticket_id,))
        claim = cursor.fetchone()
        if claim[0] != member:
            abort(409)
        return {"member": member, "scenario_grams": claim[1], "status": "submitted"}
