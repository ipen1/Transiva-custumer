"""Package server entry points and deployment assets from the tested revision."""
from pathlib import Path
import sys
from zipfile import ZIP_DEFLATED, ZipFile

ROOT_ASSETS = {
    "admin_food_group_console.html", "admin_food_group_console.js", "admin_transshop_panel.html",
    "customer_account_deletion.html", "customer_privacy.html", "delete-account.html", "diag_static.txt",
    "merchant_privacy.html", "migrate_video_call.sql", "privacy-policy.html", "privacy.html",
    "trans_assistant_cs_knowledge.json", "trans_assistant_knowledge.json",
}
PRIVATE_FILES = {"config.php", "transiva-env.php"}
ASSETS = {
    "admin-ai-office": {".html", ".css", ".js", ".glb", ".txt"},
    "maintenance": {".php", ".sql"},
    "migrations": {".php", ".sql", ".json"},
    "resource_updates": {".json", ".zip"},
    "sticker_assets": {".webp", ".json"},
}


def allowed(path):
    if path.name == ".htaccess":
        return len(path.parts) == 1 or path.parts[0] in ASSETS
    if any(part.startswith(".") for part in path.parts):
        return False
    if len(path.parts) == 1:
        return path.name in ROOT_ASSETS or (path.suffix == ".php" and path.name not in PRIVATE_FILES)
    if path.parts[:2] == ("maintenance", "tests"):
        return False
    return path.suffix in ASSETS.get(path.parts[0], set())


def package(source, output):
    required = {"native_auth.php", "maintenance/check_coordinated_release.php",
                "migrations/upgrade_three_stops.sql", "migrations/upgrade_trans_simpel_presence.sql",
                "migrations/upgrade_trans_simpel_push_receipts.sql"}
    files = []
    for path in sorted(source.rglob("*")):
        rel = path.relative_to(source)
        if path.is_symlink() or not path.is_file() or not allowed(rel):
            continue
        files.append((path, rel.as_posix()))
    missing = required - {name for _, name in files}
    if missing:
        raise SystemExit("Required server files are missing: " + ", ".join(sorted(missing)))
    with ZipFile(output, "w", compression=ZIP_DEFLATED) as archive:
        for path, name in files:
            archive.write(path, name)


if __name__ == "__main__":
    package(Path(sys.argv[1]), Path(sys.argv[2]))
