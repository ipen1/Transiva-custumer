#!/usr/bin/env python3
"""Run from any cwd. Dry run by default; --apply quarantines only matching root source copies."""
from pathlib import Path
import argparse, hashlib, shutil
root=Path(__file__).resolve().parents[1]
expected={'TransSendCourierDirectoryActivity.java': '489b34bc230862841834eeed06353fae58bf2fde090aece79817b9f294544c9a', 'TransSendContactPointActivity.java': '70265e1230d8bed8114b3431860f013f6c0651f0826cf620d2a15dbf9b2738eb', 'TransivaFirebaseService.java': '6e52c22401b5ea10963dc37fda7565ab008f06c6c987281a04c9e955e1f8fd44', 'TransPickupActivityScreenCore.java': 'b022fec19896795b760295ff89d999ef666dc86474b70b965688219435048100', 'CustomerChatRoomActivityScreenCore.java': 'e8c1578a29bb89e653d9ea1a122676868fa84db35c30b29471950a5bf2f10910', 'TransSendContactPanel.java': '32c26d79f6952e379f219ba5b96735c6ff69fd7882b148f33079dd9554f8b3f7', 'TransSendContactClient.java': 'ad8261f73ec4c290226d218bc241c8692945addec5daeacf3f17d5872845c6dc'}
p=argparse.ArgumentParser();p.add_argument('--apply',action='store_true');args=p.parse_args()
backup=root.parent/(root.name+'-root-java-backup')
for name,digest in expected.items():
    src=root/name; canonical=root/'app/src/main/java/com/transiva/app'/name
    if not src.is_file():continue
    if not canonical.is_file() or hashlib.sha256(src.read_bytes()).hexdigest()!=digest:
        print('SKIP changed or missing canonical:',name);continue
    print('QUARANTINE' if args.apply else 'WOULD QUARANTINE',name)
    if args.apply:
        backup.mkdir(exist_ok=True)
        dest=backup/name
        if dest.exists():print('SKIP backup already exists:',name);continue
        shutil.move(src,dest)
