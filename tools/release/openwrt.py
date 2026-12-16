"""Check the package built by openWrtPackage and copy it to the release files."""
import json
import os
import re
import shutil
import tarfile
from pathlib import Path, PurePosixPath

root = Path("app/webApp")
version = os.environ.get("APP_VERSION_NAME") or "*"
packages = list((root / "build/openwrt").glob(f"networkhelm-openwrt-{version}.tar.gz"))
if len(packages) != 1:
    raise SystemExit(f"Expected one OpenWrt package for {version}, found {len(packages)}")

package = packages[0]
acl = "usr/share/rpcd/acl.d/networkhelm.json"
reader = "usr/libexec/rpcd/networkhelm"
site = "www/networkhelm/"
with tarfile.open(package, "r:gz") as archive:
    files = set()
    for member in archive:
        path = PurePosixPath(member.name)
        if path.is_absolute() or ".." in path.parts or not (member.isfile() or member.isdir()):
            raise SystemExit(f"Invalid archive entry: {member.name}")
        if member.isdir():
            continue
        if member.name not in (acl, reader) and not member.name.startswith(site):
            raise SystemExit(f"Unexpected file: {member.name}")
        if member.name in files:
            raise SystemExit(f"Duplicate file: {member.name}")
        files.add(member.name)
    for name in (acl, reader, site + "index.html", site + "webApp.js", site + "styles.css"):
        if name not in files or not archive.getmember(name).size:
            raise SystemExit(f"Missing or empty file: {name}")
    if not any(name.endswith(".wasm") and archive.getmember(name).size for name in files):
        raise SystemExit("Missing WebAssembly client")
    bundle = root / "build/bundle-wasm"
    expected = {site + item.relative_to(bundle).as_posix() for item in bundle.rglob("*") if item.is_file()}
    if files != expected | {acl, reader}:
        raise SystemExit("Package files do not match the WebAssembly build")
    script = (root / "openwrt/networkhelm").read_bytes()
    if archive.getmember(reader).mode & 0o7777 != 0o755 or b"\r" in script or archive.extractfile(reader).read() != script:
        raise SystemExit("Invalid rpcd reader or permissions")
    index = archive.extractfile(site + "index.html").read()
    revision = re.search(rb'name="nh-build" content="([a-f0-9]{24})"', index)
    if not revision or b"webApp.js?v=" + revision[1] not in index:
        raise SystemExit("Missing or inconsistent client and translation revision")
    if b"networkhelm-mode" in index:
        raise SystemExit("Expected the embedded OpenWrt page")
    rules = json.load(archive.extractfile(acl))
    if rules != json.loads((root / "openwrt/networkhelm.json").read_text(encoding="utf-8")):
        raise SystemExit("The packaged rpcd ACL differs from the client ACL")
    group = rules.get("networkhelm", {})
    if set(rules) != {"networkhelm", "networkhelm-magitrickle"} or set(group) != {"description", "read"}:
        raise SystemExit("Unexpected rpcd groups")
    edit = rules["networkhelm-magitrickle"]
    if set(edit) != {"description", "write"} or edit["write"] != {"ubus": {"networkhelm": ["magitrickle_edit"]}}:
        raise SystemExit("Unexpected MagiTrickle permissions")
    read = group["read"]
    if set(read) != {"uci", "ubus", "file"} or set(read["uci"]) != {"openssl", "ubootenv", "ubihealthd", "snmpd"}:
        raise SystemExit("Unexpected UCI permissions")
    if read["file"] != {
        "/usr/share/luci/menu.d": ["list"],
        "/usr/share/luci/menu.d/*.json": ["read"],
        "/www/luci-static/resources/view/status/*-services.js": ["read"],
    }:
        raise SystemExit("Unexpected LuCI menu permissions")
    if read["ubus"] != {
        "uci": ["configs", "get"], "system": ["board", "info"], "session": ["access"],
        "file": ["list", "read"], "networkhelm": ["magitrickle", "mihomo"],
    }:
        raise SystemExit("Unexpected ubus permissions")

out = Path("out")
out.mkdir(exist_ok=True)
print(shutil.copyfile(package, out / package.name))
