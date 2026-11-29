#!/usr/bin/env python3
"""Wait for the peer's Package Manager and install both release APKs."""
import argparse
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
    except RuntimeError as error:
        print(error, file=sys.stderr)
        diagnostic = adb(args.serial, 'logcat', '-d', '-t', '120', timeout=15)
        if output(diagnostic):
            print(output(diagnostic), file=sys.stderr)
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main())
