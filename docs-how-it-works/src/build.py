"""Builds the SVG diagrams of the OCR flow, then renders each one to PNG (2x) with rsvg-convert.

Needs Python 3 and rsvg-convert (librsvg). Run from anywhere:

    python3 docs-how-it-works/src/build.py [name ...]   (all the diagrams when no name is given, e.g. d3 for one)
"""

import importlib
import subprocess
import sys
from pathlib import Path

# The output folders are next to src/
ROOT = Path(__file__).resolve().parent.parent
MODULES = ["d1_ways_in", "d2_checks", "d2b_automatic", "d3_provider", "d4_chunks", "d5_limits"]


def main(names):
    # No __pycache__ folder next to the sources
    sys.dont_write_bytecode = True
    sys.path.insert(0, str(Path(__file__).parent))
    for module in MODULES:
        if names and not any(n in module for n in names):
            continue
        svg = importlib.import_module(module).build()
        svg_file = ROOT / "svg" / f"{svg.name}.svg"
        svg_file.write_text(svg.render(), encoding="utf-8")
        png_file = ROOT / "png" / f"{svg.name}.png"
        subprocess.run(["rsvg-convert", "-z", "2", "-o", str(png_file), str(svg_file)], check=True)
        print(f"{svg_file.name} -> {png_file.name}")


if __name__ == "__main__":
    main(sys.argv[1:])
