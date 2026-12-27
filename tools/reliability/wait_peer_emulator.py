#!/usr/bin/env python3
"""Wait for peer package, radio and Wi-Fi readiness for the real paired test."""
import argparse
import re
import subprocess
import sys
import time

TRANSIENT_INSTALL_ERRORS = (
    'broken pipe',
    'device offline',
    'device not found',
    'no devices/emulators found',
    'connection reset',
    'connection closed',
    'error: closed',
    "can't find service: package",
    'service package is not available',
    'adb command timed out',
)


def adb(serial, *args, timeout=10):
    command = ['adb', '-s', serial, *args]
    try:
        return subprocess.run(command, text=True, capture_output=True, timeout=timeout)
    except subprocess.TimeoutExpired:
        return subprocess.CompletedProcess(command, 1, '', 'ADB command timed out')


def output(result):
    return '\n'.join(part for part in (result.stdout.strip(), result.stderr.strip()) if part)


def wait_for_packages(serial, timeout=180):
    deadline = time.monotonic() + timeout
    last = 'boot status unavailable'
    while time.monotonic() < deadline:
        boot = adb(serial, 'shell', 'getprop', 'sys.boot_completed')
        last = output(boot) or 'boot incomplete'
        if boot.returncode == 0 and boot.stdout.strip() == '1':
            packages = adb(serial, 'shell', 'cmd', 'package', 'path', 'android')
            if packages.returncode == 0 and any(
                    line.startswith('package:') for line in packages.stdout.splitlines()):
                return
            last = output(packages) or 'Package Manager returned no system APK'
        time.sleep(2)
    raise RuntimeError(f'{serial}: Package Manager did not become ready ({last})')


def install(serial, apk, test_only=False):
    for attempt in range(1, 4):
        wait_for_packages(serial, timeout=180 if attempt == 1 else 45)
        flags = ['-r']
        if test_only:
            flags.append('-t')
        if attempt > 1:
            flags.append('--no-streaming')
        result = adb(serial, 'install', *flags, apk, timeout=120)
        message = output(result) or 'ADB returned no install result'
        print(f'{serial}: install {apk} ({attempt}/3): {message}', flush=True)
        if result.returncode == 0 and 'Success' in message.splitlines():
            return
        if attempt == 3 or not any(error in message.lower() for error in TRANSIENT_INSTALL_ERRORS):
            raise RuntimeError(f'{serial}: failed to install {apk}: {message}')
        time.sleep(3 * attempt)


def network_snapshot(serial):
    # On a freshly booted API 36 Google APIs image, boot_completed and a
    # connected Wi-Fi alone do not guarantee the telephony country update
    # has completed. Android may disconnect Wi-Fi to apply it much later.
    def read(*command):
        result = adb(serial, *command, timeout=8)
        return result.stdout.strip() if result.returncode == 0 else None

    raw_country = read('shell', 'getprop', 'gsm.operator.iso-country')
    country = (raw_country or '').split(',')[0].strip().upper()
    if not re.fullmatch(r'[A-Z]{2}', country):
        return None, 'cellular operator country not ready'

    # The live driver field is authoritative. An old 00 event (or an old
    # successful US request) can remain in logcat after the driver has
    # already changed. Never use the requested/framework country as proof.
    dump = read('shell', 'dumpsys', 'wifi')
    fields = re.findall(
        r'(?im)^[ \t]*m(?:Current)?DriverCountryCode[ \t]*[:=][ \t]*(\S*)[ \t]*$',
        dump or '')
    if fields:
        codes = {field.upper() for field in fields}
        applied = next(iter(codes)) if len(codes) == 1 else ''
        source = 'live driver'
    else:
        # Only a completed dump with no driver field permits the legacy
        # event fallback. A failed ADB read is not evidence of readiness.
        if dump is None or not dump:
            return None, 'Wi-Fi country update not confirmed (driver dump unavailable)'
        history = read('logcat', '-d', '-s', 'WifiCountryCode')
        events = re.findall(
            r'(?im)Receive on(?:SetCountryCodeSucceeded|DriverCountryCodeChanged)'
            r'\s+(?:to\s+)?([A-Za-z0-9]+)\b', history or '')
        applied = events[-1].upper() if events else ''
        source = 'regulatory log'
    if applied != country:
        return None, ('Wi-Fi country update not confirmed '
                      f'(operator={country}, {source}={applied or "unknown"})')

    status = read('shell', 'cmd', 'wifi', 'status')
    if not re.search(r'(?im)^\s*Wifi is connected to\b', status or ''):
        return None, 'Wi-Fi not connected'
    ip = read('shell', 'ip', '-4', 'addr', 'show', 'dev', 'wlan0')
    match = re.search(r'\binet\s+(\d+\.\d+\.\d+\.\d+)/\d+[^\n]*\bscope global\b', ip or '')
    if not match or match.group(1).startswith(('0.', '169.254.', '127.')):
        return None, 'Wi-Fi IPv4 address not ready'
    return (country, match.group(1)), 'radio and Wi-Fi ready'


def wait_for_network(serial, timeout=240, stable_seconds=20):
    """Require a continuous, bounded readiness window before locking the peer."""
    deadline = time.monotonic() + timeout
    stable_since = None
    previous = None
    last = 'no sample'
    next_wake = 0
    mismatch_since = None
    recovered = False
    last_reported = None
    while time.monotonic() < deadline:
        now = time.monotonic()
        if now >= next_wake:
            # Setup only: keep the disposable peer awake until it has a
            # working Wi-Fi connection. The paired test still locks it.
            for command in (('input', 'keyevent', '224'), ('wm', 'dismiss-keyguard')):
                adb(serial, 'shell', *command, timeout=8)
            next_wake = now + 10
        snapshot, last = network_snapshot(serial)
        now = time.monotonic()
        if now >= deadline:
            break
        if last != last_reported:
            print(f'{serial}: {last}', flush=True)
            last_reported = last
        if snapshot is None and last.startswith('Wi-Fi country update not confirmed'):
            if mismatch_since is None:
                mismatch_since = now
            # A fresh emulator can associate before the radio country becomes
            # available. Reassociate ONCE so Android can apply it naturally.
            # This is setup, not the actual paired network interruption test.
            if (not recovered and now - mismatch_since >= 30
                    and deadline - now >= stable_seconds + 25):
                recovered = True
                print(f'{serial}: restarting peer Wi-Fi once to apply operator country', flush=True)
                off = adb(serial, 'shell', 'svc', 'wifi', 'disable', timeout=8)
                time.sleep(4)
                on = adb(serial, 'shell', 'svc', 'wifi', 'enable', timeout=8)
                if off.returncode or on.returncode:
                    print(f'{serial}: Wi-Fi recovery command failed: {output(off)} {output(on)}', flush=True)
                previous = stable_since = mismatch_since = None
                continue
        else:
            mismatch_since = None
        if snapshot is None:
            previous = None
            stable_since = None
        elif snapshot != previous:
            previous, stable_since = snapshot, now
        elif now - stable_since >= stable_seconds:
            print(f'{serial}: operator country applied; Wi-Fi stable for {stable_seconds}s', flush=True)
            return
        time.sleep(min(2, max(0, deadline - time.monotonic())))
    raise RuntimeError(f'{serial}: radio/Wi-Fi did not become stable within {timeout}s ({last})')

def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('serial')
    parser.add_argument('--app-apk')
    parser.add_argument('--test-apk')
    args = parser.parse_args(argv)
    if bool(args.app_apk) != bool(args.test_apk):
        parser.error('--app-apk and --test-apk must be provided together')
    try:
        if args.app_apk:
            install(args.serial, args.app_apk)
            install(args.serial, args.test_apk, test_only=True)
        else:
            wait_for_packages(args.serial)
        for command in (('input', 'keyevent', '224'), ('wm', 'dismiss-keyguard')):
            result = adb(args.serial, 'shell', *command)
            if result.returncode != 0:
                raise RuntimeError(f'{args.serial}: {output(result)}')
        wait_for_network(args.serial)
    except RuntimeError as error:
        print(error, file=sys.stderr)
        # Capture the evidence that was missing from run #1613 without
        # dumping unrelated Wi-Fi configuration or changing any test result.
        for command in (('shell', 'getprop', 'gsm.operator.iso-country'),
                        ('shell', 'dumpsys', 'wifi'),
                        ('logcat', '-d', '-s', 'WifiCountryCode'),
                        ('shell', 'cmd', 'wifi', 'status'),
                        ('shell', 'ip', '-4', 'addr', 'show', 'dev', 'wlan0')):
            result = adb(args.serial, *command, timeout=15)
            detail = output(result)
            if command == ('shell', 'dumpsys', 'wifi'):
                detail = '\n'.join(line for line in detail.splitlines()
                                   if re.match(r'^\s*m(?:Current)?(?:Driver|Telephony|Framework|Override)CountryCode\s*[:=]', line))
            print(f'{args.serial}: {" ".join(command)}: {detail[-3000:] or "(no output)"}', file=sys.stderr)
        diagnostic = adb(args.serial, 'logcat', '-d', '-t', '120', timeout=15)
        if output(diagnostic):
            print(output(diagnostic), file=sys.stderr)
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main())
