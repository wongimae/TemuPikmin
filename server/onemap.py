import json
import os
from carbon import credit
from urllib.error import HTTPError, URLError
from urllib.parse import urlencode
from urllib.request import Request, urlopen

from flask import Blueprint, abort, request

routes = Blueprint("onemap", __name__)
MODES = {"Bus": "bus", "Rail": "rail", "Public transport": "transit",
         "Walk": "walk", "Cycle": "cycle", "Drive": "drive"}


def fetch(path, params):
    token = os.environ.get("ONEMAP_TOKEN")
    if not token:
        abort(503)
    url = "https://www.onemap.gov.sg/api/" + path + "?" + urlencode(params)
    try:
        with urlopen(Request(url, headers={"Authorization": token}), timeout=12) as response:
            return json.load(response)
    except HTTPError as error:
        abort(429 if error.code == 429 else 502)
    except (URLError, TimeoutError, ValueError):
        abort(502)


@routes.get("/v1/routes/places")
def places():
    query = request.args.get("q", "").strip()
    if not 1 <= len(query) <= 160:
        abort(400)
    data = fetch("common/elastic/search", dict(searchVal=query, returnGeom="Y", getAddrDetails="Y"))
    return {"items": [{"label": p["ADDRESS"], "point": f"{p['LATITUDE']},{p['LONGITUDE']}"}
                      for p in data.get("results", [])[:8]]}


@routes.get("/v1/routes/options")
def options():
    from datetime import datetime
    from zoneinfo import ZoneInfo
    mode = MODES.get(request.args.get("mode"))
    if not mode:
        abort(400)
    params = {}
    for field in ("start", "end"):
        value = request.args.get(field, "")
        try:
            lat, lon = map(float, value.split(","))
            if not (1.1 <= lat <= 1.5 and 103.5 <= lon <= 104.5):
                abort(400)
        except ValueError:
            abort(400)
        params[field] = value
    transit = mode in ("bus", "rail", "transit")
    params["routeType"] = "pt" if transit else mode
    if transit:
        now = datetime.now(ZoneInfo("Asia/Singapore"))
        params.update(date=now.strftime("%m-%d-%Y"), time=now.strftime("%H:%M:%S"),
                      mode=mode, numItineraries=3, maxWalkDistance=1000)
    data = fetch("public/routingsvc/route", params)
    items = []
    if transit:
        for trip in (data.get("plan") or {}).get("itineraries", []):
            steps = []
            prompt = 0
            for leg in trip["legs"]:
                kind = leg["mode"]
                steps.append(f"{kind} {leg.get('route', '')} → {leg['to']['name']}")
                if kind == "BUS" and not prompt:
                    prompt = min(leg["startTime"] + 120000,
                                 (leg["startTime"] + leg["endTime"]) // 2)
            items.append(dict(minutes=round(trip["duration"] / 60), steps=steps, prompt=prompt,
                              **credit((leg["mode"], leg.get("distance"), leg["startTime"] - trip["legs"][0]["startTime"], leg["endTime"] - trip["legs"][0]["startTime"]) for leg in trip["legs"])))
    elif "route_summary" in data:
        items.append(dict(minutes=round(data["route_summary"]["total_time"] / 60),
                          steps=[s[-1] for s in data.get("route_instructions", [])], prompt=0,
                          **credit([({"cycle": "BICYCLE", "walk": "WALK", "drive": "DRIVE"}[mode],
                                    data["route_summary"].get("total_distance"), 0, data["route_summary"]["total_time"] * 1000)])))
    return {"items": items}
