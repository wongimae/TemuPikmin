"""Estimated operational emissions. Factors: Changi Airport Group FY23/24, p.90."""
from flask import g
import os
from uuid import uuid4

from itsdangerous import URLSafeTimedSerializer

# g CO2e per passenger-km, assuming a solo car trip of the same length.
CAR = 190.1
FACTORS = {"WALK": 0, "BICYCLE": 0, "BUS": 44.1, "RAIL": 57.8,
           "SUBWAY": 57.8, "TRAM": 57.8, "DRIVE": CAR}


def signer():
    key = os.environ.get("CARBON_SIGNING_KEY")
    return URLSafeTimedSerializer(key, salt="sg-carbon-review-v2") if key else None


def credit(legs):
    parts = []
    for mode, metres, start, end in legs:
        if mode not in FACTORS or type(metres) not in (int, float) or not 0 <= metres <= 250000:
            return {}
        parts.append(dict(mode=mode, metres=round(metres), start=start, end=end))
    if not parts or len(parts) > 100 or sum(p["metres"] for p in parts) > 250000:
        return {}
    grams = round(sum((CAR - FACTORS[p["mode"]]) * p["metres"] / 1000 for p in parts))
    codec = signer()
    result = dict(legs=parts, grams=grams, reviewV2=True)
    if codec:
        result["ticket"] = codec.dumps([str(uuid4()), str(g.participant), parts])
    return result


def scored_trip(payload, confirmed, owner):
    ticket, subject, plan = payload
    if subject != str(owner) or not isinstance(confirmed, list) or len(confirmed) != len(plan):
        raise ValueError("invalid claim")
    total = 0
    evidence = []
    for leg, row in zip(plan, confirmed):
        if not isinstance(row, dict):
            raise ValueError("invalid leg")
        mode, metres, source = row.get("mode"), row.get("metres"), row.get("source")
        if mode not in (*FACTORS, "SKIP") or type(metres) is not int or not 0 <= metres <= 250000:
            raise ValueError("invalid leg fields")
        if source not in ("gps", "plan") or (source == "plan" and metres != leg["metres"]):
            raise ValueError("invalid distance")
        counted = min(leg["metres"], metres)
        if mode != "SKIP":
            total += (CAR - max(FACTORS[leg["mode"]], FACTORS[mode])) * counted / 1000
        evidence.append(dict(planned_mode=leg["mode"], planned_metres=leg["metres"],
                             reported_mode=mode, reported_metres=metres, source=source))
    return ticket, round(total), evidence
