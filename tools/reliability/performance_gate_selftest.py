#!/usr/bin/env python3
"""Controlled ADB tests for performance collection and workflow setup; no device metrics."""
import contextlib
import importlib.util
import io
import json
import pathlib
import subprocess
import tempfile
import types
import unittest
import wait_peer_emulator as peer
from unittest.mock import patch

spec = importlib.util.spec_from_file_location('performance_gate', pathlib.Path(__file__).with_name('collect_release_performance.py'))
gate = importlib.util.module_from_spec(spec)
spec.loader.exec_module(gate)


class FakeDevice:
    def __init__(self):
        self.path = 'package:/data/app/fixture/base.apk\n'
        self.launcher = 'com.transiva.customer/com.transiva.app.SplashActivity\n'
        self.times = [100, 200, 300, 400, 500]
        self.status = 'ok'
        self.no_time = False
        self.memory = 'TOTAL PSS: 32000\n'
        self.battery = 'level: 90\nCharge counter: 2500000\n'
        self.exits = 'reason=4 (CRASH)\nreason=6 (ANR)\nreason=4 (CRASH)\n'
        self.calls = []
        self.now = 0
        self.failure = None

    def sleep(self, seconds):
        self.now += seconds

    def run(self, command, **kwargs):
        self.calls.append(command)
        if self.failure == 'timeout':
            raise subprocess.TimeoutExpired(command, 45)
        if self.failure == 'offline':
            return types.SimpleNamespace(returncode=1, stdout='', stderr='device offline')
        cmd = command[3:]
        output = ''
        if cmd[:3] == ['shell', 'pm', 'path']:
            output = self.path
        elif 'resolve-activity' in cmd:
            output = self.launcher
        elif cmd[:3] == ['shell', 'am', 'start']:
            number = sum(c[3:6] == ['shell', 'am', 'start'] for c in self.calls) - 1
            output = 'Status: ' + self.status + '\n'
            if not self.no_time:
                output += 'TotalTime: ' + str(self.times[number]) + '\n'
        elif cmd[:3] == ['shell', 'dumpsys', 'battery']:
            output = self.battery
        elif 'meminfo' in cmd:
            output = self.memory
        elif 'exit-info' in cmd:
            output = self.exits
        return types.SimpleNamespace(returncode=0, stdout=output, stderr='')


class PerformanceGateTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix='performance-gate-test-')
        self.addCleanup(self.temp.cleanup)
        self.device = FakeDevice()
        self.args = types.SimpleNamespace(serial='fixture-device', runs=5, observe_seconds=60,
                                         output=str(pathlib.Path(self.temp.name)/'metrics.json'),
                                         max_startup_ms=12000, max_pss_kb=393216)

    def collect(self):
        report = gate.collect(self.args, runner=self.device.run, sleep=self.device.sleep, clock=lambda:self.device.now)
        self.assertEqual(report, json.loads(pathlib.Path(self.args.output).read_text()))
        return report

    def failed(self, stage):
        result = self.collect()
        self.assertEqual('failed', result['result'])
        self.assertEqual(stage, result['failed_stage'])
        self.assertIn('error', result)
        return result

    def test_successful_collection_and_explicit_launcher_intent(self):
        result = self.collect()
        self.assertEqual('passed', result['result'])
        self.assertEqual(300, result['cold_launch_p50_ms'])
        self.assertEqual(500, result['cold_launch_p95_ms'])
        resolve = next(c for c in self.device.calls if 'resolve-activity' in c)
        self.assertEqual(['-a', gate.MAIN, '-c', gate.LAUNCHER, '-p', gate.PACKAGE], resolve[-6:])
        self.assertEqual(5, sum(c[3:6] == ['shell', 'am', 'force-stop'] for c in self.device.calls))

    def test_package_missing_is_actionable_and_reported(self):
        self.device.path = ''
        report = self.failed('package_installation')
        self.assertIn('Reinstall', report['error'])
        self.assertEqual([], report['cold_launch_total_ms'])

    def test_no_launcher_writes_diagnostics(self):
        self.device.launcher = 'No activity found\n'
        result = self.failed('resolve_launcher')
        self.assertEqual(self.device.launcher, result['launcher_resolution'])

    def test_empty_launcher_does_not_throw_index_error(self):
        self.device.launcher = ''
        self.assertEqual('GateError', self.failed('resolve_launcher')['error_type'])

    def test_launcher_can_have_diagnostic_lines(self):
        self.device.launcher = 'Notice\n' + self.device.launcher + 'End of command\n'
        self.assertEqual('passed', self.collect()['result'])

    def test_launcher_short_class(self):
        self.device.launcher = gate.PACKAGE + '/.SplashActivity\n'
        self.assertEqual('passed', self.collect()['result'])

    def test_reject_wrong_package_component(self):
        self.device.launcher = 'com.other/.SplashActivity\n'
        self.failed('resolve_launcher')

    def test_reject_ambiguous_launcher(self):
        self.device.launcher += gate.PACKAGE + '/.OtherActivity\n'
        self.failed('resolve_launcher')

    def test_reject_shell_text_in_component(self):
        self.device.launcher = gate.PACKAGE + '/.SplashActivity;invalid\n'
        self.failed('resolve_launcher')

    def test_adb_failure_persists_stderr(self):
        self.device.failure = 'offline'
        result = self.failed('package_installation')
        self.assertEqual('device offline', result['last_adb_error']['stderr'])

    def test_adb_timeout_has_failure_report(self):
        self.device.failure = 'timeout'
        result = self.failed('package_installation')
        self.assertEqual('TimeoutExpired', result['error_type'])
        self.assertNotIn('fixture-device', result['error'])

    def test_am_start_failure_even_with_total_time(self):
        self.device.status = 'error'
        self.failed('cold_launch')

    def test_total_time_must_exist(self):
        self.device.no_time = True
        self.failed('cold_launch')

    def test_missing_process_memory_fails(self):
        self.device.memory = 'No process found\n'
        result = self.failed('process_memory')
        self.assertNotIn('process_pss_kb', result)
        self.assertIn('No process', result['memory_output'])

    def test_legacy_total_memory_format(self):
        self.device.memory = '   TOTAL 34000 100 200\n'
        self.assertEqual(34000, self.collect()['process_pss_kb'])

    def test_startup_budget_is_not_bypassed(self):
        self.device.times[-1] = 12001
        self.assertEqual(['startup'], self.failed('performance_budgets')['budget_failures'])

    def test_memory_budget_is_not_bypassed(self):
        self.device.memory = 'TOTAL PSS: 393217\n'
        self.assertEqual(['memory'], self.failed('performance_budgets')['budget_failures'])

    def test_budget_boundaries_still_pass(self):
        self.device.times[-1] = 12000
        self.device.memory = 'TOTAL PSS: 393216\n'
        self.assertEqual('passed', self.collect()['result'])

    def test_observation_uses_full_interval(self):
        self.assertEqual(60, self.collect()['observation_seconds'])

    def test_battery_and_historical_exit_scope_preserved(self):
        result = self.collect()
        self.assertEqual({'CRASH': 2, 'ANR': 1}, result['retained_process_exit_reasons'])
        self.assertIn('device-wide', result['battery_scope'])
        self.assertIn('not a crash-free', result['exit_scope'])

    def test_optional_battery_fields_not_fabricated(self):
        self.device.battery = ''
        result = self.collect()
        self.assertEqual({}, result['device_battery_before'])
        self.assertEqual({}, result['device_battery_after'])

    def test_cli_failure_returns_nonzero(self):
        self.device.path = ''
        with patch.object(gate.subprocess, 'run', self.device.run), contextlib.redirect_stdout(io.StringIO()):
            code = gate.main(['--serial', self.args.serial, '--output', self.args.output])
        self.assertEqual(1, code)

    def test_cli_success_returns_zero(self):
        with patch.object(gate.subprocess, 'run', self.device.run), patch.object(gate.time, 'sleep', self.device.sleep), patch.object(gate.time, 'monotonic', lambda:self.device.now), contextlib.redirect_stdout(io.StringIO()):
            code = gate.main(['--serial', self.args.serial, '--output', self.args.output])
        self.assertEqual(0, code)

    def test_workflow_reinstalls_primary_and_accepts_test_apks(self):
        workflow = pathlib.Path(__file__).resolve().parents[2]/'.github/workflows/play-release-smoke.yml'
        text = workflow.read_text().split('script: |', 1)[1]
        connected = text.index('gradle :app:connectedPlayReleaseAndroidTest')
        app_install = text.index('adb -s emulator-5554 install -r app/')
        test_install = text.index('adb -s emulator-5554 install -r -t app/')
        performance = text.index('python3 tools/reliability/collect_release_performance.py')
        paired = text.index('python3 tools/reliability/paired_release_gate.py')
        self.assertTrue(connected < app_install < test_install < performance < paired)
        peer_setup = text.index('python3 tools/reliability/wait_peer_emulator.py emulator-5556')
        peer_command = text[peer_setup:].splitlines()[0]
        self.assertTrue(performance < peer_setup < paired)
        self.assertIn('--app-apk app/build/outputs/apk/play/release/app-play-release.apk', peer_command)
        self.assertIn('--test-apk app/build/outputs/apk/androidTest/play/release/app-play-release-androidTest.apk', peer_command)


class PeerEmulatorTest(unittest.TestCase):
    def result(self, stdout='', stderr='', code=0):
        return subprocess.CompletedProcess([], code, stdout, stderr)

    def test_boot_flag_alone_does_not_allow_install(self):
        boot = self.result(stdout='1\n')
        broken_service = self.result(stderr='Broken pipe', code=1)
        ready = self.result(stdout='package:/system/framework/framework-res.apk')
        with patch.object(peer, 'adb', side_effect=[boot, broken_service, boot, ready]) as adb, \
                patch.object(peer.time, 'sleep') as sleep:
            peer.wait_for_packages('emulator-5556')
        self.assertEqual(4, adb.call_count)
        sleep.assert_called_once_with(2)

    def test_broken_pipe_retries_only_after_package_manager_recovers(self):
        broken = self.result(stderr='Failure calling service package: Broken pipe (32)', code=1)
        ok = self.result(stdout='Success\n')
        with patch.object(peer, 'wait_for_packages') as ready, \
                patch.object(peer, 'adb', side_effect=[broken, ok]) as adb, \
                patch.object(peer.time, 'sleep'), contextlib.redirect_stdout(io.StringIO()):
            peer.install('emulator-5556', 'test.apk', test_only=True)
        self.assertEqual(2, ready.call_count)
        self.assertEqual(('emulator-5556', 'install', '-r', '-t', 'test.apk'), adb.call_args_list[0].args)
        self.assertEqual(('emulator-5556', 'install', '-r', '-t', '--no-streaming', 'test.apk'), adb.call_args_list[1].args)

    def test_package_error_is_not_retried(self):
        bad = self.result(stderr='Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE]', code=1)
        with patch.object(peer, 'wait_for_packages'), patch.object(peer, 'adb', return_value=bad) as adb, \
                contextlib.redirect_stdout(io.StringIO()):
            with self.assertRaisesRegex(RuntimeError, 'INSTALL_FAILED_UPDATE_INCOMPATIBLE'):
                peer.install('emulator-5556', 'app.apk')
        self.assertEqual(1, adb.call_count)

    def test_repeated_broken_pipe_still_fails_the_gate(self):
        broken = self.result(stderr='Broken pipe (32)', code=1)
        with patch.object(peer, 'wait_for_packages'), patch.object(peer, 'adb', return_value=broken) as adb, \
                patch.object(peer.time, 'sleep'), contextlib.redirect_stdout(io.StringIO()):
            with self.assertRaisesRegex(RuntimeError, 'Broken pipe'):
                peer.install('emulator-5556', 'test.apk', test_only=True)
        self.assertEqual(3, adb.call_count)

    def network_probe(self, country='us', history='Receive onSetCountryCodeSucceeded US',
                      wifi='Wifi is connected to "AndroidWifi"', ip='inet 10.0.2.16/24 scope global wlan0',
                      dump='Wifi service dump (legacy format)'):
        responses = {
            ('shell','getprop','gsm.operator.iso-country'): country,
            ('logcat','-d','-s','WifiCountryCode'): history,
            ('shell','dumpsys','wifi'): dump,
            ('shell','cmd','wifi','status'): wifi,
            ('shell','ip','-4','addr','show','dev','wlan0'): ip,
        }
        def mocked(serial,*args,**kwargs):
            self.assertEqual('emulator-5556',serial)
            return self.result(stdout=responses[args])
        with patch.object(peer,'adb',side_effect=mocked):
            return peer.network_snapshot('emulator-5556')

    def test_operator_country_must_exist_before_wifi_is_ready(self):
        snapshot,reason=self.network_probe(country='')
        self.assertIsNone(snapshot);self.assertIn('operator country',reason)

    def test_fresh_wifi_before_country_update_is_not_ready(self):
        snapshot,reason=self.network_probe(history='Receive onDriverCountryCodeChanged 00')
        self.assertIsNone(snapshot);self.assertIn('country update',reason)

    def test_matching_regulatory_event_then_real_wifi_address_is_ready(self):
        snapshot,_=self.network_probe(history=(
            '12-26 00:21:48.341 I WifiCountryCode: Receive onDriverCountryCodeChanged 00\n'
            '12-26 00:21:48.737 I WifiCountryCode: Receive onSetCountryCodeSucceeded US'))
        self.assertEqual(('US','10.0.2.16'),snapshot)
        snapshot,_=self.network_probe(history='',dump='  mDriverCountryCode: US')
        self.assertEqual(('US','10.0.2.16'),snapshot)

    def test_later_regulatory_change_invalidates_older_success(self):
        snapshot,_=self.network_probe(history='Receive onSetCountryCodeSucceeded US\nReceive onDriverCountryCodeChanged 00')
        self.assertIsNone(snapshot)

    def test_current_driver_wins_over_stale_regulatory_log(self):
        snapshot,_=self.network_probe(history='Receive onDriverCountryCodeChanged 00',
                                      dump='  mDriverCountryCode: US')
        self.assertEqual(('US','10.0.2.16'),snapshot)

    def test_live_null_or_wrong_driver_does_not_accept_old_success(self):
        for field in ('null','00','GB'):
            snapshot,reason=self.network_probe(dump='mDriverCountryCode: '+field)
            self.assertIsNone(snapshot)
            self.assertIn('country update',reason)

    def test_missing_driver_dump_is_not_proof(self):
        snapshot,reason=self.network_probe(dump='')
        self.assertIsNone(snapshot)
        self.assertIn('dump unavailable',reason)

    def test_legacy_null_event_invalidates_old_success(self):
        snapshot,_=self.network_probe(history='Receive onSetCountryCodeSucceeded US\nReceive onDriverCountryCodeChanged null')
        self.assertIsNone(snapshot)

    def test_wrong_country_causes_one_reassociation_then_stable_window(self):
        clock=[0]
        def sleep(seconds):clock[0]+=seconds
        def probe(serial):
            if clock[0]<36:return None,'Wi-Fi country update not confirmed (operator=US, live driver=00)'
            return ('US','10.0.2.16'),'ready'
        with patch.object(peer,'network_snapshot',side_effect=probe), \
                patch.object(peer,'adb',return_value=self.result()) as adb, \
                patch.object(peer.time,'monotonic',side_effect=lambda:clock[0]), \
                patch.object(peer.time,'sleep',side_effect=sleep),contextlib.redirect_stdout(io.StringIO()):
            peer.wait_for_network('emulator-5556',timeout=100)
        wifi_commands=[call.args for call in adb.call_args_list if 'svc' in call.args]
        self.assertEqual([('emulator-5556','shell','svc','wifi','disable'),
                          ('emulator-5556','shell','svc','wifi','enable')],wifi_commands)
        self.assertGreaterEqual(clock[0],56)

    def test_reassociation_does_not_pass_permanent_wrong_country(self):
        clock=[0]
        with patch.object(peer,'network_snapshot',return_value=(None,'Wi-Fi country update not confirmed')), \
                patch.object(peer,'adb',return_value=self.result()) as adb, \
                patch.object(peer.time,'monotonic',side_effect=lambda:clock[0]), \
                patch.object(peer.time,'sleep',side_effect=lambda seconds:clock.__setitem__(0,clock[0]+seconds)), \
                contextlib.redirect_stdout(io.StringIO()):
            with self.assertRaisesRegex(RuntimeError,'did not become stable'):
                peer.wait_for_network('emulator-5556',timeout=100)
        self.assertEqual(2,len([call for call in adb.call_args_list if 'svc' in call.args]))

    def test_wait_for_wifi_reassociation_and_ipv4_after_country_update(self):
        for args in ({'wifi':'Wifi is not connected'}, {'ip':''}, {'ip':'inet 169.254.1.2/16 scope global wlan0'}):
            snapshot,reason=self.network_probe(**args)
            self.assertIsNone(snapshot)
            self.assertIn('Wi-Fi',reason)

    def test_stability_window_resets_on_regulatory_disconnect_and_ip_change(self):
        clock=[0]
        def sleep(seconds):clock[0]+=seconds
        wifi=('US','10.0.2.16')
        new=('US','10.0.2.17')
        def probe(serial):
            if clock[0]<4:return None,'country update pending'
            if clock[0]<12:return wifi,'ready'
            if clock[0]<16:return None,'disconnected'
            if clock[0]<20:return wifi,'ready'
            return new,'ready'
        with patch.object(peer,'network_snapshot',side_effect=probe),patch.object(peer,'adb',return_value=self.result()), \
                patch.object(peer.time,'monotonic',side_effect=lambda:clock[0]),patch.object(peer.time,'sleep',side_effect=sleep), \
                contextlib.redirect_stdout(io.StringIO()):
            peer.wait_for_network('emulator-5556',timeout=60,stable_seconds=20)
        self.assertEqual(40,clock[0])

    def test_network_readiness_timeout_fails_instead_of_skipping_gate(self):
        clock=[0]
        with patch.object(peer,'network_snapshot',return_value=(None,'country update pending')), \
                patch.object(peer,'adb',return_value=self.result()), \
                patch.object(peer.time,'monotonic',side_effect=lambda:clock[0]), \
                patch.object(peer.time,'sleep',side_effect=lambda seconds:clock.__setitem__(0,clock[0]+seconds)):
            with self.assertRaisesRegex(RuntimeError,'did not become stable within 10s'):
                peer.wait_for_network('emulator-5556',timeout=10,stable_seconds=6)
        self.assertEqual(10,clock[0])

    def test_peer_setup_cli_checks_network_after_install_and_wake(self):
        with patch.object(peer,'install') as install,patch.object(peer,'adb',return_value=self.result()), \
                patch.object(peer,'wait_for_network') as network:
            self.assertEqual(0,peer.main(['emulator-5556','--app-apk','app.apk','--test-apk','test.apk']))
        self.assertEqual(2,install.call_count);network.assert_called_once_with('emulator-5556')



if __name__ == '__main__':
    unittest.main(verbosity=2)
