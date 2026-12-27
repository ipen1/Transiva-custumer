#!/usr/bin/env python3
"""Inspect actual minified Firebase startup targets, including APK metadata."""
import argparse
from pathlib import Path
import re
import subprocess
import os
import shutil
from types import SimpleNamespace
from verify_workmanager_startup import read_dex
from verify_release_runner import require

PREFIX="com.google.firebase.components:"
MANDATORY={
    "com.google.firebase.crashlytics.CrashlyticsRegistrar",
    "com.google.firebase.messaging.FirebaseMessagingRegistrar",
    "com.google.firebase.installations.FirebaseInstallationsRegistrar",
}
REGISTRAR=re.compile(re.escape(PREFIX)+r"([a-zA-Z_$][\w$]*(?:\.[a-zA-Z_$][\w$]*)+)")
def registrar_names(manifest_dump):
    names=set(REGISTRAR.findall(manifest_dump))
    require(MANDATORY<=names,"Missing Firebase registrar manifest metadata: "+", ".join(sorted(MANDATORY-names)))
    return names

def validate(dexes,names):
    require(dexes,"No DEX entries in archive")
    classes={c for d in dexes for c in d.classes}
    methods={m for d in dexes for m in d.definitions}
    missing=[]
    for name in sorted(names):
        descriptor="L"+name.replace(".","/")+";"
        if descriptor not in classes:
            missing.append(name+" [class]")
        elif (descriptor,"<init>","()V") not in methods:
            missing.append(name+" [no-arg constructor]")
    require(not missing,"Missing Firebase reflection targets: "+", ".join(missing))
    return len(names)

def find_aapt2():
    for root in (os.environ.get("ANDROID_HOME"),os.environ.get("ANDROID_SDK_ROOT")):
        if root:
            exe=Path(root)/"build-tools/36.0.0/aapt2"
            if exe.is_file() and os.access(exe,os.X_OK):return str(exe)
    exe=shutil.which("aapt2")
    require(exe,"aapt2 not found; run ensure_android_sdk_v91.sh")
    return exe

def inspect(path):
    if path.suffix.lower()==".apk":
        dump=subprocess.check_output([find_aapt2(),"dump","xmltree",str(path),"--file","AndroidManifest.xml"],text=True)
        names=registrar_names(dump)
        scope="packaged manifest and DEX"
    else:
        names=MANDATORY
        scope="mandatory base DEX targets"
    count=validate(read_dex(path),names)
    print(f"PASS Firebase startup: {count} registrar constructors ({scope}) in {path}")

def selftest():
    fixture="\n".join('A: android:name(0x01010003)="'+PREFIX+n+'"' for n in MANDATORY)
    names=registrar_names(fixture)
    assert names==MANDATORY
    for missing in MANDATORY:
        try:registrar_names(fixture.replace(PREFIX+missing,"not-a-registrar"))
        except RuntimeError:pass
        else:raise AssertionError("Accepted missing metadata")
    classes={"L"+n.replace(".","/")+";" for n in names}
    defs={(n,"<init>","()V") for n in classes}
    assert validate([SimpleNamespace(classes=classes,definitions=defs)],names)==len(names)
    for m in defs:
        try:validate([SimpleNamespace(classes=classes,definitions=defs-{m})],names)
        except RuntimeError:pass
        else:raise AssertionError("Accepted missing constructor")
    for c in classes:
        try:validate([SimpleNamespace(classes=classes-{c},definitions=defs)],names)
        except RuntimeError:pass
        else:raise AssertionError("Accepted missing class")
    print("PASS Firebase startup: 9 missing metadata/class/constructor cases rejected")

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--self-test",action="store_true")
    p.add_argument("archives",nargs="*",type=Path)
    a=p.parse_args()
    if not a.archives and not a.self_test:p.error("Specify minified APK/AAB or --self-test")
    if a.self_test:selftest()
    for path in a.archives:inspect(path)
if __name__=="__main__":
    main()
