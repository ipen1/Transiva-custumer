#!/usr/bin/env python3
"""Require WorkManager/Room reflection targets in actual minified APK/AAB DEX.

AGP 9 can keep a class name while removing the no-arg constructor.
A mapping file or successful Java compilation cannot establish this contract.
"""
import argparse
import re
import zipfile
from types import SimpleNamespace
from verify_release_runner import Dex, require

DB="Landroidx/work/impl/WorkDatabase;"
IMPL="Landroidx/work/impl/WorkDatabase_Impl;"
INITIALIZER="Landroidx/work/WorkManagerInitializer;"
WORKER_ARGS="(Landroid/content/Context;Landroidx/work/WorkerParameters;)V"
REQUIRED={
    (DB,"<init>","()V"),
    (IMPL,"<init>","()V"),
    (INITIALIZER,"<init>","()V"),
    ("Landroidx/work/OverwritingInputMerger;","<init>","()V"),
    ("Landroidx/work/ArrayCreatingInputMerger;","<init>","()V"),
    *{("Lcom/transiva/app/"+name+";","<init>",WORKER_ARGS)
      for name in ("FcmRegistrationWorker","CallDeliveryReceiptWorker","E2eeWorker")},
}
DEX_ENTRY=re.compile(r"(?:base/dex/)?classes(?:[0-9]+)?\.dex")

def read_dex(path):
    with zipfile.ZipFile(path) as z:
        return [Dex(z.read(n)) for n in z.namelist() if DEX_ENTRY.fullmatch(n)]

def validate(dexes):
    require(dexes,"No app DEX entries in archive")
    classes={c for d in dexes for c in d.classes}
    definitions={m for d in dexes for m in d.definitions}
    missing_classes=sorted({m[0] for m in REQUIRED}-classes)
    require(not missing_classes,"Missing WorkManager reflection classes: "+", ".join(missing_classes))
    missing=sorted(REQUIRED-definitions)
    require(not missing,"Missing WorkManager reflection constructors: "+", ".join(map(str,missing)))
    return len(REQUIRED)

def selftest():
    fixture=SimpleNamespace(classes={m[0] for m in REQUIRED},definitions=set(REQUIRED))
    assert validate([fixture])==len(REQUIRED)
    for member in REQUIRED:
        bad=SimpleNamespace(classes=fixture.classes,definitions=fixture.definitions-{member})
        try:validate([bad])
        except RuntimeError as error:
            assert "constructors" in str(error)
        else:raise AssertionError("Accepted missing constructor: "+str(member))
    try:validate([])
    except RuntimeError:pass
    else:raise AssertionError("Accepted missing DEX")
    print(f"PASS startup gate fixture: {len(REQUIRED)} constructor removal cases rejected")

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("archives",nargs="*")
    p.add_argument("--self-test",action="store_true")
    a=p.parse_args()
    if not a.archives and not a.self_test:p.error("Provide minified APK/AAB or --self-test")
    if a.self_test:selftest()
    for archive in a.archives:
        count=validate(read_dex(archive))
        print(f"PASS WorkManager startup DEX: {count} reflection constructors in {archive}")

if __name__=="__main__":
    main()
