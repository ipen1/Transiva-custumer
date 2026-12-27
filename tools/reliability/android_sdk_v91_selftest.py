#!/usr/bin/env python3
"""Exercise the SDK bootstrap without downloading Android or requiring a real SDK."""
import os
import pathlib
import subprocess
import tempfile
import unittest

SCRIPT=pathlib.Path(__file__).with_name("ensure_android_sdk_v91.sh")
TOOLS=("aapt2","d8","dexdump","zipalign","apksigner")

class BootstrapTest(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root=pathlib.Path(self.temp.name)
        self.sdk=self.root/"android sdk"
        self.sdk.mkdir()
        self.env=dict(os.environ,ANDROID_HOME=str(self.sdk),ANDROID_SDK_ROOT=str(self.sdk),
                      GITHUB_ENV=str(self.root/"env"),GITHUB_PATH=str(self.root/"path"),
                      PATH="/usr/bin:/bin")
    def run_bootstrap(self):
        return subprocess.run(["bash",str(SCRIPT)],env=self.env,text=True,capture_output=True)
    def installed(self):
        jar=self.sdk/"platforms/android-36/android.jar"
        jar.parent.mkdir(parents=True)
        jar.write_text("fixture")
        for name in TOOLS:
            p=self.sdk/"build-tools/36.0.0"/name
            p.parent.mkdir(parents=True,exist_ok=True)
            p.write_text("#!/bin/bash\n")
            p.chmod(0o755)
    def manager(self,version,success=True):
        p=self.sdk/"cmdline-tools"/version/"bin/sdkmanager"
        p.parent.mkdir(parents=True)
        content='#!/bin/bash\nset -eu\nprintf "%s\\n" "$@" > "$ANDROID_HOME/manager-args"\n'
        if success:
            content+='mkdir -p "$ANDROID_HOME/platforms/android-36" "$ANDROID_HOME/build-tools/36.0.0"\n'
            content+='echo fixture > "$ANDROID_HOME/platforms/android-36/android.jar"\n'
            content+='for t in '+' '.join(TOOLS)+'; do touch "$ANDROID_HOME/build-tools/36.0.0/$t"; chmod +x "$ANDROID_HOME/build-tools/36.0.0/$t"; done\n'
        p.write_text(content);p.chmod(0o755)
        return p
    def test_existing_sdk_does_not_require_manager(self):
        self.installed()
        r=self.run_bootstrap()
        self.assertEqual(r.returncode,0,r.stderr)
        self.assertIn("already installed",r.stdout)
        self.assertIn("ANDROID_HOME="+str(self.sdk),(self.root/"env").read_text())
    def test_manager_outside_path(self):
        manager=self.manager("latest")
        r=self.run_bootstrap()
        self.assertEqual(r.returncode,0,r.stderr)
        self.assertIn(str(manager),r.stdout)
        self.assertEqual((self.sdk/"manager-args").read_text().splitlines(),
                         ["--sdk_root="+str(self.sdk),"platforms;android-36","build-tools;36.0.0"])
        self.assertIn(str(manager.parent),(self.root/"path").read_text())
    def test_versioned_manager(self):
        self.manager("19.0")
        self.assertEqual(self.run_bootstrap().returncode,0)
    def test_missing_manager_is_actionable(self):
        r=self.run_bootstrap()
        self.assertNotEqual(r.returncode,0)
        self.assertIn("sdkmanager was not found",r.stderr)
    def test_incomplete_install_fails(self):
        self.manager("latest",success=False)
        r=self.run_bootstrap()
        self.assertNotEqual(r.returncode,0)
        self.assertIn("installation is incomplete",r.stderr)

if __name__=="__main__":
    unittest.main(verbosity=2)
