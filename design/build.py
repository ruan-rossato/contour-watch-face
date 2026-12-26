"""Puts exported map data into the design template: build.py lines.json out.html"""
import base64, pathlib, sys

here = pathlib.Path(__file__).parent
res = here.parent / "watchface/src/main/res"

def data_uri(path, kind):
    return f"data:{kind};base64," + base64.b64encode((res / path).read_bytes()).decode()

fonts = "".join(
    f"@font-face{{font-family:JostF;font-weight:{weight};src:url({data_uri(f'font/jost_{name}.ttf', 'font/ttf')})}}"
    for weight, name in ((200, "extralight"), (300, "light"), (400, "regular")))
page = (here / "template.html").read_text("utf8")
page = page.replace("/*FONTS*/", fonts)
page = page.replace("/*SHADE*/", data_uri("drawable-nodpi/clock_shade.png", "image/png"))
page = page.replace("/*DATA*/", pathlib.Path(sys.argv[1]).read_text("utf8"))
pathlib.Path(sys.argv[2]).write_text(page, "utf8")
