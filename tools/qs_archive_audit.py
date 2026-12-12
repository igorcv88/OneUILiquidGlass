"""Read PR239 diagnostics offline. No extraction, pixel data or personal log lines in output."""
from collections import Counter
from pathlib import Path
import argparse
import re
import tarfile


def report(path):
    counts = Counter()
    radii = Counter()
    protocols = set()
    with tarfile.open(path, "r|*") as archive:
        for member in archive:
            if not member.isfile():
                continue
            name = Path(member.name).name
            if name not in ("key.log", "blur-regions.txt", "identity-final.txt", "oulg_shaders-after.txt"):
                continue
            with archive.extractfile(member) as stream:
                for raw in stream:
                    line = raw.decode(errors="replace")
                    if name == "key.log":
                        for event in ("QS_RIM_OWNER", "QS_OPTICS_INVALID_RADIUS", "QS_GRID_VIEWPORT",
                                      "SF_XFADE_DRAW", "SF_XFADE_SUM"):
                            if event in line:
                                counts[event] += 1
                    elif name == "blur-regions.txt":
                        radii.update(map(int, re.findall(r"radius=(\d+)u", line)))
                    elif name == "identity-final.txt" and "debug.oulg.sf.clear" in line:
                        protocols.update(re.findall(r"\bo:\d+", line))
                    elif name == "oulg_shaders-after.txt":
                        if "===== SRC n=" in line:
                            counts["shader_records"] += 1
                        if re.search(r"[mM]ixFa", line):
                            counts["mix_name_lines"] += 1
    return {"optics": sorted(protocols), "events": dict(counts), "radius_observations": dict(radii)}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archives", nargs="+", type=Path)
    for path in parser.parse_args().archives:
        print(path.name, report(path))
