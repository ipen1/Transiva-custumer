#!/usr/bin/env python3
"""Ensure reflective drawable names and approved generated-name families survive R8."""
from pathlib import Path
import re
ROOT=Path(__file__).resolve().parents[2]
res=ROOT/"app/src/main/res"
names={p.stem for folder in res.glob("drawable*") if folder.is_dir() for p in folder.iterdir() if p.is_file()}
sources="\n".join(p.read_text(errors="replace") for p in (ROOT/"app/src/main/java").rglob("*.java"))
literals=set(re.findall(r'"([a-z][a-z0-9_]*)"',sources))
prefixes=("tier_","ts_","map_","home_ic_service_","ic_service_","wd_bank_")
needed={n for n in names if n in literals or n.startswith(prefixes) or n in ("splash_screen","transiva_logo")}
keep=(res/"raw/transiva_resource_keep.xml").read_text()
kept=set(re.findall(r'@drawable/([a-z0-9_]+)',keep))
if needed-kept: raise SystemExit("Missing dynamic drawables: "+", ".join(sorted(needed-kept)))
if kept-names: raise SystemExit("Unknown drawable names in keep file: "+", ".join(sorted(kept-names)))
if "@drawable/*" in keep: raise SystemExit("Do not keep all drawables")
print(f"V9.1 resource check: {len(kept)} explicit drawable names, {len(needed)} candidates protected")
