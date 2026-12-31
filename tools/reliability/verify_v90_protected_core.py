#!/usr/bin/env python3
"""V9 UI-only migration contract. Update the approved hashes only in a reviewed core release."""
import hashlib
import json
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
approved = json.loads((Path(__file__).with_name("v90_protected_core.json")).read_text())
if len(approved) < 30:
    raise SystemExit("V9 protection manifest incomplete")
changed = [
    name for name, expected in approved.items()
    if not (ROOT / name).is_file()
    or hashlib.sha256((ROOT / name).read_bytes()).hexdigest() != expected
]
if changed:
    raise SystemExit("Protected core changed; review explicitly before updating baseline:\n" + "\n".join(changed))
# These non-Java contracts must remain enabled even when R8 or SDKs change.
build = (ROOT / "app/build.gradle").read_text()
properties = (ROOT / "gradle.properties").read_text()
manifest = (ROOT / "app/src/main/AndroidManifest.xml").read_text()
keep = (ROOT / "app/src/main/res/raw/transiva_resource_keep.xml").read_text()
checks = {
    "targetSdk 36": "targetSdk 36" in build,
    "direct minSdk 23": "minSdk 23" in build,
    "play minSdk 24": "minSdk 24" in build,
    "R8 release minification": "minifyEnabled true" in build,
    "release resource shrinking": "shrinkResources true" in build,
    "optimized shrinking on AGP 9": "version '9.0.1'" in (ROOT / "build.gradle").read_text() and "android.r8.optimizedResourceShrinking" not in properties,
    "dynamic Google login resource": "@string/google_web_client_id" in keep,
    "dynamic map and service images": "@drawable/*" not in keep and "@mipmap/*" in keep and all("@drawable/"+name in keep for name in ("map_pickup_pin","map_destination_pin","map_motor_top","splash_screen","tier_gold","ts_48")),
    "unused Places widget removed": "com.google.android.libraries.places.widget.AutocompleteActivity" in manifest and 'tools:node="remove"' in manifest,
    "startup profile": (ROOT / "app/src/main/baseline-prof.txt").is_file(),
}
failed = [name for name, passed in checks.items() if not passed]
if failed:
    raise SystemExit("V9 quality contracts failed: " + ", ".join(failed))
subprocess.run([sys.executable, str(Path(__file__).with_name("verify_v91_resources.py"))], check=True)
subprocess.run([sys.executable, str(Path(__file__).with_name("routing_v100_benchmark.py")), "--self-test"], check=True)
subprocess.run([sys.executable, str(Path(__file__).with_name("checkout_drone_regression.py"))], check=True)
print(f"V9 quality contracts: {len(checks)} PASS")
print(f"V9 protected core: {len(approved)} source/manifest hashes PASS")
