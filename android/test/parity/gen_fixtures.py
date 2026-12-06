"""Builds the response bodies used to compare the Java parsers with web/lib/status-fetcher.ts.

Hand-written cases cover the real shapes of each provider; seeded random
mutations of those shapes cover the odd corners (wrong types, nulls, arrays
where objects belong, missing keys). Usage: python3 gen_fixtures.py out.json
"""
import copy, json, random, sys

rng = random.Random(int(sys.argv[2]) if len(sys.argv) > 2 else 20261004)
WORDS = ["none", "minor", "major", "critical", "maintenance", "MAINTENANCE", "None", "UP", "HASISSUES",
         "UNDERMAINTENANCE", "up", "ok", "red", "green", "yellow", "blue", "AVAILABLE", "SERVICE_OUTAGE",
         "OUTAGE", "SERVICE_DISRUPTION", "SERVICE_INFORMATION", "Operational", "Degraded Performance",
         "Partial Service Disruption", "Service Disruption", "Security Event", "Maintenance", "operational",
         "degraded", "downtime", "resolved", "completed", "in_progress", "under_maintenance", "partial_outage",
         "full_outage", "major_outage", "Major Outage", "Critical Outage", "degraded_performance", "", "x",
         "İndicator", "straße"]
KEYS = ["status", "indicator", "page", "summary", "ongoing_incidents", "affected_components", "components",
        "scheduled_maintenances", "in_progress_maintenances", "severity", "impact", "name", "incidents",
        "active_incidents", "result", "status_overall", "data", "attributes", "aggregate_state",
        "most_recent_update", "status_impact", "length"]

def scalar():
    return rng.choice([rng.choice(WORDS), rng.choice(WORDS), 0, 1, 2.5, -1, True, False, None])

def rand_value(depth=0):
    r = rng.random()
    if depth > 3 or r < 0.5:
        return scalar()
    if r < 0.75:
        return [rand_value(depth + 1) for _ in range(rng.randint(0, 3))]
    return {rng.choice(KEYS): rand_value(depth + 1) for _ in range(rng.randint(0, 4))}

def mutate(v, p):
    """Randomly swaps, drops and retypes nodes of a realistic body."""
    if rng.random() < p:
        return rand_value(2)
    if isinstance(v, dict):
        out = {}
        for k, val in v.items():
            if rng.random() < p / 2:
                continue
            out[k] = mutate(val, p)
        if rng.random() < p / 2:
            out[rng.choice(KEYS)] = rand_value(1)
        return out
    if isinstance(v, list):
        out = [mutate(x, p) for x in v if rng.random() > p / 3]
        if rng.random() < p / 2:
            out.append(rand_value(1))
        return out
    return v

def w(*opts):
    return rng.choice(opts)

def tmpl(t):
    if t in ("statuspage", "atlassian_summary"):
        body = {"page": {"id": "abc", "name": "X"}, "status": {"indicator": w("none", "minor", "major", "critical", "maintenance", "MAJOR", "weird"), "description": "All Systems Operational"}}
        if t == "atlassian_summary":
            body["components"] = [{"name": "API", "status": "operational"}]
            body["incidents"] = []
        return body
    if t == "instatus":
        return {"page": {"name": "P", "url": "https://x", "status": w("UP", "HASISSUES", "UNDERMAINTENANCE", "up", "hasissues", "OTHER")}}
    if t == "google":
        return [{"id": str(i), "status_impact": w("SERVICE_OUTAGE", "OUTAGE", "SERVICE_DISRUPTION", "SERVICE_INFORMATION", "OTHER"),
                 "most_recent_update": {"status": w("AVAILABLE", "AVAILABLE", "SERVICE_DISRUPTION", "SERVICE_OUTAGE", "")}}
                for i in range(rng.randint(0, 4))]
    if t == "heroku":
        return {"status": [{"system": s, "status": w("green", "green", "yellow", "red", "blue")} for s in ("Apps", "Data", "Tools")],
                "incidents": [] if rng.random() < 0.7 else [{"id": 1}], "scheduled": []}
    if t == "statusio":
        return {"result": {"status_overall": {"updated": "2026", "status": w("Operational", "Degraded Performance", "Partial Service Disruption", "Service Disruption", "Security Event", "Maintenance", "Unknown", ""), "status_code": 100}}}
    if t == "slack":
        return {"status": w("ok", "active", "broken"), "active_incidents": [] if rng.random() < 0.6 else [{"id": 1, "title": "x"}], "date_updated": "2026"}
    if t == "incidentio":
        def comp():
            return {"id": "c", "status": w("operational", "degraded_performance", "partial_outage", "full_outage", "major_outage", "under_maintenance", "")}
        def inc():
            return {"id": "i", "name": w("API errors", "Major outage of API", "Critical outage", "Slow"), "status": w("investigating", "identified", "monitoring", "resolved", "completed"),
                    "severity": w("minor", "major", "critical", {"name": "Major"}, {"name": "minor"}, {"id": 1}, None),
                    "impact": w("partial", "major", "", None), "affected_components": [comp() for _ in range(rng.randint(0, 2))]}
        data = {"ongoing_incidents": [inc() for _ in range(rng.randint(0, 2))],
                "affected_components": [comp() for _ in range(rng.randint(0, 2))],
                "in_progress_maintenances": [] if rng.random() < 0.8 else [{"id": "m"}],
                "scheduled_maintenances": [{"id": "m", "status": w("scheduled", "in_progress", "under_maintenance", "completed")} for _ in range(rng.randint(0, 2))]}
        return {"summary": data} if rng.random() < 0.8 else data
    if t == "betterstack":
        return {"data": {"id": "1", "type": "status_page", "attributes": {"company_name": "HF", "aggregate_state": w("operational", "degraded", "downtime", "maintenance", "Operational", "other")}}}
    raise ValueError(t)

def rss_body():
    words = ["Service is operating normally", "Increased error rates", "RESOLVED: Increased latency", "Informational message",
             "Elevated API errors", "Degraded performance", "Scheduled maintenance", "Issue with sign in", "Warning", "Slow responses",
             "Outage in us-east-1", "Completed", "Network failure", "All good", "<![CDATA[Increased Error Rates]]>"]
    items = []
    for _ in range(rng.randint(0, 4)):
        title = rng.choice(words)
        if rng.random() < 0.15:
            title = title.replace(" ", "\n", 1)  # "." doesn't cross newlines in either language
        desc = rng.choice(words) if rng.random() < 0.7 else ""
        inner = f"<title>{title}</title>" if rng.random() < 0.9 else ""
        inner += f"<description>{desc}</description>" if desc else ""
        items.append(f"<item>{inner}<pubDate>Sat, 04 Oct 2026</pubDate></item>")
    if rng.random() < 0.1:
        items.append("<item attr='1'><title>Outage</title></item>")  # not matched by <item>
    return '<?xml version="1.0"?><rss><channel><title>Status</title>' + "".join(items) + "</channel></rss>"

def railway_body():
    parts = []
    for _ in range(rng.randint(0, 5)):
        parts.append(rng.choice([
            f'<div data-severity="{w("default", "operational", "OPERATIONAL", "major_outage", "critical", "degraded", "partial_outage", "maintenance", "unknown")}">',
            "<p>Fully operational</p>", "<span>Operational</span>", "<h1>Major outage</h1>", "Service disruption",
            "Partial outage", "degraded performance", "Service degradation", "scheduled maintenance", "<p>hello</p>"]))
    if rng.random() < 0.3:
        pad = "x" * rng.randint(11900, 12100)
        parts.insert(rng.randint(0, len(parts)), pad)
    return "<html><body>" + "".join(parts) + "</body></html>"

def flashduty_body():
    parts = [rng.choice(["Everything is running smoothly", "All systems are operating as expected", '"status":"full_outage"',
                         '"status":"MAJOR_OUTAGE"', '"status":"partial_outage"', '"status":"degraded"', '"status":"under_maintenance"',
                         '"status":"operational"', '"status": "operational"', "nothing"]) for _ in range(rng.randint(0, 3))]
    return "<html><script>" + ",".join(parts) + "</script></html>"

JSON_TYPES = ["statuspage", "atlassian_summary", "instatus", "google", "heroku", "statusio", "slack", "incidentio", "betterstack"]
cases = []

# Bodies that aren't valid JSON, or are JSON of the wrong kind, for every JSON endpoint.
ODD = ["", "   ", "<!DOCTYPE html><html><body>Just a moment...</body></html>", "Service Unavailable", "null", "true",
       "0", "42", '"ok"', "[]", "{}", "[1,2]", '{"status": null}', '{"status": {}}', '{"status": []}', '{"status": "ok"}',
       '{"a":1} trailing', '{"a":1}{"b":2}', "\ufeff" + '{"status":{"indicator":"minor"}}', '{"status":{"indicator":"none"}}  \n',
       '[null]', '[{"status":null}]', '{"status":[null]}', '{"status":[{"status":"red"},null]}', '{"incidents":[1]}',
       '{"data":{"attributes":{"aggregate_state":5}}}', '{"data":{"attributes":{"aggregate_state":""}}}',
       '{"data":{"attributes":{"aggregate_state":false}}}', '{"data":{"attributes":{"aggregate_state":null}}}',
       '{"summary":false}', '{"summary":null,"ongoing_incidents":[]}', '{"summary":[]}', '{"summary":"x"}',
       '{"active_incidents":"abc","status":"ok"}', '{"active_incidents":5,"status":"ok"}', '{"active_incidents":"","status":"ok"}',
       '{"result":{"status_overall":{"status":7}}}', '{"result":{"status_overall":{"status":0}}}', '{"page":{"status":3}}',
       '{"status":"ok","active_incidents":{"length":0}}', '{"status":"ok","active_incidents":{"length":true}}',
       '{"status":"ok","active_incidents":{"length":"2"}}', '{"status":"ok","active_incidents":{"length":"0x1"}}',
       '{"status":"ok","active_incidents":{"length":" 3 "}}', '{"status":"ok","active_incidents":{"length":"abc"}}',
       '{"status":"ok","active_incidents":{"length":[4]}}', '{"status":"ok","active_incidents":{"length":[]}}',
       '{"status":"ok","active_incidents":{"length":null}}', '{"status":"ok","active_incidents":{"length":{}}}',
       '{"status":"ok","active_incidents":{"length":"1e2"}}', '{"status":"ok","active_incidents":{"length":"-1"}}',
       '{"status":"ok","active_incidents":{"length":"Infinity"}}', '{"status":"ok","active_incidents":{"length":false}}']
for t in JSON_TYPES:
    for body in ODD:
        cases.append({"type": t, "body": body})
    for _ in range(40):
        cases.append({"type": t, "body": json.dumps(tmpl(t))})
    for _ in range(1500):
        cases.append({"type": t, "body": json.dumps(mutate(tmpl(t), rng.choice([0.05, 0.15, 0.35])))})
    for _ in range(150):
        cases.append({"type": t, "body": json.dumps(rand_value())})

for t, gen in (("rss", rss_body), ("railway_html", railway_body), ("flashduty_html", flashduty_body)):
    for _ in range(1500):
        cases.append({"type": t, "body": gen()})
    for body in ["", "{}", "<html></html>", "OPERATIONAL", "<item></item>"]:
        cases.append({"type": t, "body": body})

json.dump(cases, open(sys.argv[1], "w"))
print(f"{len(cases)} cases")
