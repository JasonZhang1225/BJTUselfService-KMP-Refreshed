"""Archive or verify an exact signed base and its R8 mapping, outside the Release asset glob."""
import argparse
import json
from pathlib import Path
import re
import shutil

from generate import inspect, require, sha


def metadata(apk, mapping, build, revision, ci):
    require(re.fullmatch(r"[0-9]+[.][0-9]+", build), "Invalid run number")
    require(re.fullmatch("[0-9a-f]{40}", revision), "Invalid commit")
    ident, package, code, signer, _ = inspect(apk, False, ci)
    expected = f"bjtu_{code}_" + build.replace(".", "_") + ("_series" if ci else "")
    require(ident == expected and mapping.stat().st_size > 0, "Wrong build or missing mapping")
    return dict(schema=1, id=ident, package=package, code=code, commit=revision, build=build,
                signer=signer, apk_sha256=sha(apk), mapping_sha256=sha(mapping))


def archive(folder, build, revision, ci, apk=None, mapping=None):
    if apk is not None:
        require(mapping is not None, "Mapping required")
        folder.mkdir(parents=True, exist_ok=False)
        shutil.copyfile(apk, folder / "base.apk")
        shutil.copyfile(mapping, folder / "mapping.txt")
    record = metadata(folder / "base.apk", folder / "mapping.txt", build, revision, ci)
    manifest = folder / "base.json"
    if apk is not None:
        manifest.write_text(json.dumps(record, indent=2) + "\n", encoding="utf8")
    require(json.loads(manifest.read_text(encoding="utf8")) == record, "Archive metadata mismatch")
    print("Verified", record["id"], record["apk_sha256"])


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--folder", type=Path, required=True)
    parser.add_argument("--build", required=True)
    parser.add_argument("--revision", required=True)
    parser.add_argument("--ci", action="store_true")
    parser.add_argument("--apk", type=Path)
    parser.add_argument("--mapping", type=Path)
    archive(**vars(parser.parse_args()))
