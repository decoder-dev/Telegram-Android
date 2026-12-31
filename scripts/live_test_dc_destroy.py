#!/usr/bin/env python3
"""Destroy only the dedicated ephemeral CI guest; never change its firewall."""
import os
from pathlib import Path
import re
import signal
import subprocess
import time

AVD = "banana-live-test-disposable"
SERIAL = "emulator-5554"
EMULATOR = re.compile(r"(?:emulator|qemu-system-[\w.-]+)$")


def require(ok):
    if not ok:
        raise ValueError("teardown identity or state unavailable")


def marker(stage):
    print("LIVE_DESTROY_STAGE="+stage, flush=True)


def process_identity(entry):
    # Start time is stable even if the numeric PID is recycled.
    raw = (entry/"stat").read_text()
    rest = raw[raw.rindex(")")+2:].split()
    if rest[0]=="Z":
        return None
    args = (entry/"cmdline").read_bytes().split(b"\0")
    return int(rest[19]), args


def dedicated(args, executable, sdk, uid):
    if uid != os.getuid() or not executable.is_relative_to(sdk/"emulator"):
        return False
    if not EMULATOR.fullmatch(executable.name):
        return False
    # Only exact AVD selection and default dedicated serial/port.
    selectors = [arg[1:] for arg in args[1:] if arg.startswith(b"@")]
    selectors += [args[i+1] for i,arg in enumerate(args[:-1]) if arg==b"-avd"]
    if selectors != [AVD.encode()]:
        return False
    ports = [args[i+1] for i,arg in enumerate(args[:-1]) if arg==b"-port"]
    return ports in ([],[b"5554"]) and not any(
        arg==b"-ports" or arg.startswith((b"-ports=",b"-port=",b"-avd="))
        for arg in args)


def inspect_entry(entry, sdk):
    try:
        identity = process_identity(entry)
        if identity is None:
            return None
        start, args = identity
        named = bool(args and EMULATOR.fullmatch(os.fsdecode(args[0]).rsplit("/",1)[-1]))
        try:
            executable = (entry/"exe").resolve(strict=True)
        except PermissionError:
            if named or entry.stat().st_uid==os.getuid():
                raise
            return None
        if not named and not EMULATOR.fullmatch(executable.name):
            return None
        require(dedicated(args,executable,sdk,entry.stat().st_uid))
        return int(entry.name),start
    except FileNotFoundError:
        return None
    except ProcessLookupError:
        return None


def guests(sdk):
    found=[]
    for entry in Path("/proc").iterdir():
        if not entry.name.isdecimal():
            continue
        try:
            candidate=inspect_entry(entry,sdk)
        except PermissionError:
            # Other users' unrelated processes need not be inspected, but an
            # emulator candidate may not be hidden by an unreadable executable.
            try:
                args=(entry/"cmdline").read_bytes().split(b"\0")
            except OSError:
                if entry.stat().st_uid==os.getuid():
                    raise
                continue
            require(not args or not EMULATOR.fullmatch(os.fsdecode(args[0]).rsplit("/",1)[-1]))
            continue
        if candidate is not None:
            found.append(candidate)
    require(len(found)<=1)
    return found


def adb_present():
    run=subprocess.run(["adb","devices"],capture_output=True,text=True,timeout=10)
    require(run.returncode==0)
    lines=run.stdout.splitlines()
    require(lines and lines[0]=="List of devices attached")
    rows=[line.split() for line in lines[1:] if line.strip()]
    require(all(len(row)==2 and row[0]==SERIAL for row in rows) and len(rows)<=1)
    # Treat offline or unauthorized as still present.
    return bool(rows)


def terminate(identity,sdk):
    pid,start=identity
    # A pidfd prevents races with PID reuse after identity verification.
    try:
        fd=os.pidfd_open(pid)
    except ProcessLookupError:
        return
    try:
        current=inspect_entry(Path("/proc")/str(pid),sdk)
        if current is None:
            return
        require(current==(pid,start))
        signal.pidfd_send_signal(fd,signal.SIGKILL)
    except ProcessLookupError:
        pass
    finally:
        os.close(fd)


def destroy():
    sdk=Path(os.environ["ANDROID_HOME"]).resolve(strict=True)
    require((sdk/"emulator").is_dir())
    marker("inspect_dedicated_guest")
    # Action normally stops its own emulator. If a verified exact guest
    # survives even with an offline transport, kill by verified pidfd only.
    found=guests(sdk)
    if found:
        marker("terminate_verified_guest")
        terminate(found[0],sdk)
    marker("confirm_absence")
    deadline=time.monotonic()+60
    while time.monotonic()<deadline:
        if not guests(sdk) and not adb_present():
            marker("guest_absent")
            return
        time.sleep(2)
    raise ValueError("disposable guest still present")


if __name__=="__main__":
    try:
        destroy()
    except (ValueError,OSError,KeyError,subprocess.SubprocessError):
        raise SystemExit("Disposable emulator teardown not verified.")
