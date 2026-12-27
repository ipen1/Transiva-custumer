#!/usr/bin/env python3
"""Non-blocking comparison with V9.0 API36 build #1636; existing performance gates stay authoritative."""
import argparse
import json
from pathlib import Path

BASELINE={"cold_launch_p50_ms":800,"cold_launch_p95_ms":1034,"process_pss_kb":39012}
def compare(current):
    metrics={}
    for key,old in BASELINE.items():
        value=current.get(key)
        if isinstance(value,(float,int)) and value>=0:
            prior={"cold_launch_p50_ms":1180,"cold_launch_p95_ms":1465,"process_pss_kb":46407}[key]
            metrics[key]={"v90":old,"v915":prior,"current":value,"change_percent":round((value-old)*100/old,2),
                          "change_vs_v915_percent":round((value-prior)*100/prior,2)}
    return {"baseline":"V9.0 GitHub build #1636 API36","current_result":current.get("result"),"metrics":metrics,
            "note":"CI emulator variance; not a production measurement or proof of improvement."}
if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("current",type=Path)
    p.add_argument("output",type=Path)
    a=p.parse_args()
    a.output.write_text(json.dumps(compare(json.loads(a.current.read_text())),indent=2)+"\n")
