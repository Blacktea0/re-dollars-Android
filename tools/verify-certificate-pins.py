"""Compatibility entry point for TLS policy checks and scheduled monitoring."""
import argparse
import concurrent.futures
import json
from pathlib import Path
import socket
import ssl
import time
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parents[1] / "app/src/main"
HOSTS = ("rd.ry.mk", "up.ry.mk", "auth.ry.mk", "lsky.ry.mk",
         "bgm.tv", "lain.bgm.tv", "bangumi.tv", "chii.in")


def check_policy():
    config = ElementTree.parse(ROOT / "res/xml/network_security_config.xml")
    base = config.find("base-config")
    if (base is None or base.get("cleartextTrafficPermitted") != "false"
            or [c.get("src") for c in config.iter("certificates")] != ["system"]
            or config.find(".//pin-set") is not None
            or config.find(".//domain-config") is not None):
        raise ValueError("Expected system CAs, no cleartext and no domain overrides")
    manifest = ElementTree.parse(ROOT / "AndroidManifest.xml").find("application")
    android = "{http://schemas.android.com/apk/res/android}"
    if (manifest.get(android + "networkSecurityConfig") != "@xml/network_security_config"
            or manifest.get(android + "usesCleartextTraffic") != "false"):
        raise ValueError("Network security policy not applied")
    for path in (ROOT / "java").rglob("*.kt"):
        if ".certificatePinner(" in path.read_text(encoding="utf-8"):
            raise ValueError(f"Unexpected app pinning in {path.name}")


def inspect_host(host):
    try:
        context = ssl.create_default_context()
        with socket.create_connection((host, 443), timeout=10) as conn:
            with context.wrap_socket(conn, server_hostname=host) as tls:
                expiry = tls.getpeercert()["notAfter"]
        days = int((ssl.cert_time_to_seconds(expiry) - time.time()) // 86400)
        return dict(host=host, days_left=days, expiry=expiry,
                    status="expiring" if days < 14 else "ok")
    except (OSError, ValueError, KeyError) as exc:
        return dict(host=host, status="error", error=str(exc))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check-expiry", action="store_true")
    parser.add_argument("--json", action="store_true")
    args = parser.parse_args()
    check_policy()
    results = []
    if args.check_expiry:
        with concurrent.futures.ThreadPoolExecutor(max_workers=4) as pool:
            results = list(pool.map(inspect_host, HOSTS))
    print(json.dumps(dict(policy="system", hosts=results), indent=2 if args.json else None))
    return int(any(row["status"] != "ok" for row in results))


if __name__ == "__main__":
    raise SystemExit(main())
