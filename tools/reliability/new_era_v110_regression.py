#!/usr/bin/env python3
"""Pure-JVM color contrast and optimized original splash asset checks."""
import os
import subprocess
import tempfile
from pathlib import Path
root = Path(__file__).resolve().parents[2]
theme = root / 'app/src/main/java/com/transiva/app/CustomerThemeColors.java'
splash = root / 'app/src/main/res/drawable-nodpi/new_era_splash.webp'
raw = splash.read_bytes()
assert raw[:4] == b'RIFF' and raw[8:12] == b'WEBP'
assert len(raw) < 200_000, 'New Era splash exceeds 200 KB budget'
with tempfile.TemporaryDirectory() as td:
    p = Path(td)
    java = p / 'NewEraProbe.java'
    java.write_text("""package com.transiva.app;
public class NewEraProbe {
  public static void main(String[] args) {
    int[][] pairs = {{CustomerThemeColors.TEXT,CustomerThemeColors.PAGE},
      {CustomerThemeColors.MUTED,CustomerThemeColors.CARD},
      {CustomerThemeColors.INK,CustomerThemeColors.PEARL},
      {CustomerThemeColors.PEARL,CustomerThemeColors.PRIMARY_BLUE}};
    for(int[] pair:pairs) {
      double value=CustomerThemeColors.contrast(pair[0],pair[1]);
      if(value<4.5)throw new AssertionError("Contrast "+value+" below 4.5");
      System.out.println("PASS theme contrast "+value);
    }
  }
}
""")
    subprocess.run([os.environ.get('JAVAC_BIN','javac'),'-d',td,str(theme),str(java)],check=True)
    subprocess.run([os.environ.get('JAVA_BIN','java'),'-cp',td,'com.transiva.app.NewEraProbe'],check=True)
print('PASS original New Era WebP asset',len(raw),'bytes')
