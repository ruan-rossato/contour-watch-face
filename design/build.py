"""Puts exported map data into the design template: build.py lines.json out.html"""
import json, pathlib, sys

def deltas(points):
    """x0,y0 then steps from the previous point: much smaller than absolute coordinates."""
    return points[:2] + [b - a for a, b in zip(points, points[2:])]

places = json.loads(pathlib.Path(sys.argv[1]).read_text("utf8"))
for place in places:
    place["lines"] = [deltas(line) for line in place["lines"]]
    place["water"] = [[deltas(ring) for ring in shape] for shape in place["water"]]
page = pathlib.Path(__file__).with_name("template.html").read_text("utf8")
data = json.dumps(places, separators=(",", ":"), ensure_ascii=False)
pathlib.Path(sys.argv[2]).write_text(page.replace("/*DATA*/", data), "utf8")
