#!/usr/bin/env python3
"""Pure-stdlib Python 3 builder for Screenplay LG webOS TV (.ipk).

Creates an ares-package-compatible Debian/ar archive containing:
  - debian-binary
  - control.tar.gz (control metadata)
  - data.tar.gz    (usr/palm/applications/<id>/, usr/palm/services/<id>.service/,
                    usr/palm/packages/<id>/packageinfo.json)

Usage:
  python3 webos/build_ipk.py [--out Screenplay-webOS-TV.ipk]
"""
import argparse
import io
import json
import os
import tarfile
import time

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
APP_DIR = os.path.join(SCRIPT_DIR, "app")
SERVICE_DIR = os.path.join(SCRIPT_DIR, "service")
DEFAULT_OUT = os.path.join(os.path.dirname(SCRIPT_DIR), "Screenplay-webOS-TV.ipk")


def collect_dir_entries(src_dir, archive_prefix):
    """Return sorted list of (archive_path, bytes_or_None_for_dir)."""
    entries = []
    seen_dirs = set()

    def ensure_dir(path):
        parts = path.split("/")
        cur = ""
        for part in parts:
            cur = part if not cur else f"{cur}/{part}"
            if cur not in seen_dirs:
                seen_dirs.add(cur)
                entries.append((cur, None))

    ensure_dir(archive_prefix)

    for root, dirs, files in os.walk(src_dir):
        dirs.sort()
        files.sort()
        rel_root = os.path.relpath(root, src_dir)
        for d in dirs:
            rel_dir = d if rel_root == "." else f"{rel_root}/{d}"
            ensure_dir(f"{archive_prefix}/{rel_dir.replace(os.sep, '/')}")
        for fname in files:
            if fname.startswith(".") or fname == "Thumbs.db":
                continue
            full = os.path.join(root, fname)
            rel_file = fname if rel_root == "." else f"{rel_root}/{fname}"
            arc_path = f"{archive_prefix}/{rel_file.replace(os.sep, '/')}"
            with open(full, "rb") as fh:
                entries.append((arc_path, fh.read()))
    return entries


def build_tar_gz(entries):
    """Build a root-owned PAX .tar.gz matching ares-package."""
    buf = io.BytesIO()
    now = int(time.time())
    with tarfile.open(fileobj=buf, mode="w:gz", format=tarfile.PAX_FORMAT) as tar:
        for name, data in entries:
            info = tarfile.TarInfo(name)
            info.mtime = now
            info.uid = 0
            info.gid = 0
            info.uname = "root"
            info.gname = "root"
            if data is None:
                info.type = tarfile.DIRTYPE
                info.mode = 0o755
                tar.addfile(info)
            else:
                info.size = len(data)
                info.mode = 0o644
                tar.addfile(info, io.BytesIO(data))
    return buf.getvalue()


def build_ar(members):
    """Build a GNU ar archive from [(name, bytes)]."""
    out = io.BytesIO()
    out.write(b"!<arch>\n")
    now = int(time.time())
    for name, data in members:
        header = (
            f"{name:<16}{now:<12}{0:<6}{0:<6}{'100644':<8}{len(data):<10}`\n"
        ).encode("ascii")
        if len(header) != 60:
            raise ValueError(f"Invalid ar header length for {name}: {len(header)}")
        out.write(header)
        out.write(data)
        if len(data) % 2 == 1:
            out.write(b"\n")
    return out.getvalue()


def read_ar(blob):
    """Parse GNU ar archive back into [(name, bytes)]."""
    if blob[:8] != b"!<arch>\n":
        raise ValueError("Not a valid ar archive (missing magic header)")
    members = []
    pos = 8
    while pos + 60 <= len(blob):
        raw_name = blob[pos : pos + 16].decode("ascii").strip().rstrip("/")
        raw_size = int(blob[pos + 48 : pos + 58].decode("ascii").strip())
        data_start = pos + 60
        data_end = data_start + raw_size
        if data_end > len(blob):
            raise ValueError(f"Truncated ar member: {raw_name}")
        members.append((raw_name, blob[data_start:data_end]))
        pos = data_end + (raw_size % 2)
    return members


def verify_ipk(ipk_path, app_id, service_id):
    """Re-open the generated .ipk and validate ar members + JSON manifests."""
    with open(ipk_path, "rb") as fh:
        blob = fh.read()
    members = read_ar(blob)
    names = [m[0] for m in members]
    expected = ["debian-binary", "control.tar.gz", "data.tar.gz"]
    if names != expected:
        raise RuntimeError(f"Unexpected ar members: {names} != {expected}")

    data_map = dict(members)
    if data_map["debian-binary"] != b"2.0\n":
        raise RuntimeError(f"Unexpected debian-binary: {data_map['debian-binary']!r}")

    with tarfile.open(fileobj=io.BytesIO(data_map["control.tar.gz"]), mode="r:gz") as ctar:
        cnames = ctar.getnames()
        if "control" not in cnames:
            raise RuntimeError(f"Missing control file in control.tar.gz: {cnames}")

    required_json = [
        f"usr/palm/applications/{app_id}/appinfo.json",
        f"usr/palm/services/{service_id}/package.json",
        f"usr/palm/services/{service_id}/services.json",
        f"usr/palm/packages/{app_id}/packageinfo.json",
    ]
    with tarfile.open(fileobj=io.BytesIO(data_map["data.tar.gz"]), mode="r:gz") as dtar:
        dnames = set(dtar.getnames())
        for jpath in required_json:
            if jpath not in dnames:
                raise RuntimeError(f"Missing required manifest in data.tar.gz: {jpath}")
            raw = dtar.extractfile(jpath).read().decode("utf-8")
            json.loads(raw)

        # Ensure essential runtime files exist
        for req in (
            f"usr/palm/applications/{app_id}/index.html",
            f"usr/palm/applications/{app_id}/icon.png",
            f"usr/palm/applications/{app_id}/largeIcon.png",
            f"usr/palm/applications/{app_id}/splash.png",
            f"usr/palm/services/{service_id}/service.js",
        ):
            if req not in dnames:
                raise RuntimeError(f"Missing required file in data.tar.gz: {req}")

    return len(blob), len(dnames)


def build_ipk(out_path):
    appinfo_path = os.path.join(APP_DIR, "appinfo.json")
    with open(appinfo_path, "r", encoding="utf-8") as fh:
        appinfo = json.load(fh)

    app_id = appinfo["id"]
    version = appinfo["version"]
    service_id = f"{app_id}.service"

    app_base = f"usr/palm/applications/{app_id}"
    svc_base = f"usr/palm/services/{service_id}"
    pkg_base = f"usr/palm/packages/{app_id}"

    entries = [
        ("usr", None),
        ("usr/palm", None),
        ("usr/palm/applications", None),
    ]
    entries.extend(collect_dir_entries(APP_DIR, app_base))
    entries.append(("usr/palm/services", None))
    entries.extend(collect_dir_entries(SERVICE_DIR, svc_base))
    entries.append(("usr/palm/packages", None))
    entries.append((pkg_base, None))

    packageinfo_bytes = json.dumps(
        {
            "id": app_id,
            "version": version,
            "app": app_id,
            "services": [service_id],
        },
        indent=2,
    ).encode("utf-8")
    entries.append((f"{pkg_base}/packageinfo.json", packageinfo_bytes))

    # Deduplicate directory entries while preserving order
    deduped = []
    seen = set()
    for name, payload in entries:
        if name in seen:
            continue
        seen.add(name)
        deduped.append((name, payload))

    installed_size = sum(len(payload) for _, payload in deduped if payload is not None)
    control_text = (
        f"Package: {app_id}\n"
        f"Version: {version}\n"
        f"Section: misc\n"
        f"Priority: optional\n"
        f"Architecture: all\n"
        f"Installed-Size: {installed_size}\n"
        f"Maintainer: Screenplay <https://github.com/Hackedghost64/movie-app>\n"
        f"Description: Screenplay Cinema TV Edition for LG webOS (with local JS service & media proxy)\n"
        f"webOS-Package-Format-Version: 2\n"
        f"webOS-Packager-Version: 1.0.0\n"
    )

    archive_bytes = build_ar(
        [
            ("debian-binary", b"2.0\n"),
            ("control.tar.gz", build_tar_gz([("control", control_text.encode("utf-8"))])),
            ("data.tar.gz", build_tar_gz(deduped)),
        ]
    )

    parent = os.path.dirname(os.path.abspath(out_path))
    if parent:
        os.makedirs(parent, exist_ok=True)
    with open(out_path, "wb") as fh:
        fh.write(archive_bytes)

    size_bytes, entry_count = verify_ipk(out_path, app_id, service_id)
    print(f"Built & verified {out_path}")
    print(f"  App ID:     {app_id} (v{version})")
    print(f"  Service ID: {service_id}")
    print(f"  Entries:    {entry_count} | Installed-Size: {installed_size} B | IPK Size: {size_bytes} B")


def main():
    parser = argparse.ArgumentParser(description="Build LG webOS .ipk package for Screenplay TV")
    parser.add_argument("--out", default=DEFAULT_OUT, help="Output .ipk file path")
    args = parser.parse_args()
    build_ipk(args.out)


if __name__ == "__main__":
    main()
