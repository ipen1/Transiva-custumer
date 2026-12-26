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

    # Prefer the newest actual regulatory event on this emulator boot, rather
    # than just a requested country. Fall back to the current driver field
    # when the log entry has rolled out of logcat.
    history = read('logcat', '-d', '-s', 'WifiCountryCode')
    events = re.findall(r'(?m)Receive on(?:SetCountryCodeSucceeded|DriverCountryCodeChanged)\s+([A-Za-z0-9]{2})\b', history or '')
    if events:
        applied = events[-1].upper()
    else:
        dump = read('shell', 'dumpsys', 'wifi')
        match = re.search(r'(?m)^\s*m(?:Current)?DriverCountryCode\s*[:=]\s*([A-Za-z0-9]{2})\s*$', dump or '')
        applied = match.group(1).upper() if match else ''
    if applied != country:
        return None, 'Wi-Fi country update not confirmed'

    status = read('shell', 'cmd', 'wifi', 'status')
    if not re.search(r'(?im)^\s*Wifi is connected to\b', status or ''):
        return None, 'Wi-Fi not connected'
    ip = read('shell', 'ip', '-4', 'addr', 'show', 'dev', 'wlan0')
    match = re.search(r'\binet\s+(\d+\.\d+\.\d+\.\d+)/\d+[^\n]*\bscope global\b', ip or '')
    if not match or match.group(1).startswith(('0.', '169.254.', '127.')):
        return None, 'Wi-Fi IPv4 address not ready'
    return (country, match.group(1)), 'radio and Wi-Fi ready'


def wait_for_network(serial, timeout=150, stable_seconds=20):
    """Require a continuous, bounded readiness window before locking the peer."""
    deadline = time.monotonic() + timeout
    stable_since = None
    previous = None
    last = 'no sample'
    next_wake = 0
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
        diagnostic = adb(args.serial, 'logcat', '-d', '-t', '120', timeout=15)
        if output(diagnostic):
            print(output(diagnostic), file=sys.stderr)
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main())
