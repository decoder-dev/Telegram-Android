#!/usr/bin/env python3
"""Destroy only the dedicated ephemeral CI guest; never change its firewall."""
import os
import json
import pwd
import shutil
import stat
import sys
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


def live_start(entry):
    # Start time is stable even if the numeric PID is recycled.
    try:
        raw = (entry/"stat").read_text()
    except (FileNotFoundError,ProcessLookupError):
        return None
    rest = raw[raw.rindex(")")+2:].split()
    return None if rest[0]=="Z" else int(rest[19])


def process_identity(entry):
    start=live_start(entry)
    if start is None:
        return None
    args=(entry/"cmdline").read_bytes().split(b"\0")
    return start,args


def identity_failure(args, executable, sdk, uid):
    if uid!=os.getuid():
        return "foreign_uid"
    if not executable.is_relative_to(sdk/"emulator"):
        return "foreign_sdk"
    if not EMULATOR.fullmatch(executable.name):
        return "unexpected_executable"
    selectors=[arg[1:] for arg in args[1:] if arg.startswith(b"@")]
    selectors += [args[i+1] for i,arg in enumerate(args[:-1]) if arg==b"-avd"]
    if selectors!=[AVD.encode()]:
        return "unexpected_avd"
    ports=[args[i+1] for i,arg in enumerate(args[:-1]) if arg==b"-port"]
    if args.count(b"-port")!=1 or ports!=[b"5554"] or any(
        arg==b"-ports" or arg.startswith((b"-ports=",b"-port=",b"-avd=")) for arg in args):
        return "unexpected_port"
    return None


def dedicated(args, executable, sdk, uid):
    return identity_failure(args,executable,sdk,uid) is None


def destroy_require(ok,category):
    if not ok:
        print("LIVE_DESTROY_FAILURE="+category,flush=True)
        raise ValueError("teardown identity or state unavailable")


def verify_same_process(entry,start,uid):
    current=live_start(entry)
    if current is None:
        raise ProcessLookupError()
    destroy_require(current==start and entry.stat().st_uid==uid,"proc_identity_changed")


def restricted_readlink(entry,start,uid):
    # Only same-user, numeric procfs PID executable symlink, with a bounded
    # noninteractive read-only privilege fallback. No raw path/log is emitted.
    destroy_require(uid==os.getuid() and entry.parent==Path("/proc")
                    and re.fullmatch(r"[1-9][0-9]*",entry.name) is not None,
                    "proc_readlink_scope")
    verify_same_process(entry,start,uid)
    marker("same_uid_exe_readonly_probe")
    try:
        result=subprocess.run(["sudo","-n","--","/usr/bin/readlink","-z","--",str(entry/"exe")],
                              capture_output=True,timeout=3)
    except subprocess.TimeoutExpired:
        destroy_require(False,"same_uid_exe_readlink_timeout")
    except OSError:
        destroy_require(False,"same_uid_exe_readlink_unavailable")
    verify_same_process(entry,start,uid)
    data=result.stdout
    destroy_require(result.returncode==0 and isinstance(data,bytes) and 1<len(data)<=4097
                    and data.endswith(b"\0") and data.count(b"\0")==1,
                    "same_uid_exe_readlink_failed")
    linked=Path(os.fsdecode(data[:-1]))
    destroy_require(linked.is_absolute(),"same_uid_exe_readlink_format")
    marker("same_uid_exe_readonly_verified")
    return linked


def inspect_entry(entry, sdk):
    try:
        try:
            identity=process_identity(entry)
        except PermissionError:
            print("LIVE_DESTROY_FAILURE=proc_stat_or_cmdline_permission",flush=True)
            raise
        if identity is None:
            return None
        start,args=identity
        if not any(args):
            return None
        named=bool(EMULATOR.fullmatch(os.fsdecode(args[0]).rsplit("/",1)[-1]))
        try:
            # Procfs readlink gives the actual executable pathname even if its
            # target no longer exists (" (deleted)"). Only classify unrelated
            # processes by both argv[0] and executable basename; candidates
            # still require canonical, live SDK executable proof below.
            privileged=False
            try:
                linked=(entry/"exe").readlink()
            except PermissionError:
                uid=entry.stat().st_uid
                if uid!=os.getuid():
                    raise
                linked=restricted_readlink(entry,start,uid)
                privileged=True
            linked_name=linked.name.removesuffix(" (deleted)")
            if not named and not EMULATOR.fullmatch(linked_name):
                return None
            if privileged:
                # Kernel-reported candidate path still must exist and resolve
                # canonically to the pinned SDK, not a deleted executable.
                destroy_require(not linked.name.endswith(" (deleted)"),"candidate_executable_deleted")
                executable=linked.resolve(strict=True)
                verify_same_process(entry,start,uid)
                destroy_require(restricted_readlink(entry,start,uid)==linked,"proc_executable_changed")
            else:
                executable=(entry/"exe").resolve(strict=True)
        except PermissionError:
            if named or entry.stat().st_uid==os.getuid():
                print("LIVE_DESTROY_FAILURE=candidate_or_same_uid_exe_permission",flush=True)
                raise
            # If readlink identified a candidate, never skip it on permission.
            if "linked_name" in locals() and EMULATOR.fullmatch(linked_name):
                print("LIVE_DESTROY_FAILURE=candidate_exe_permission",flush=True)
                raise
            return None
        failure=identity_failure(args,executable,sdk,entry.stat().st_uid)
        destroy_require(failure is None,failure)
        return int(entry.name),start
    except (FileNotFoundError,ProcessLookupError):
        destroy_require(live_start(entry) is None,"live_process_identity_unresolved")
        return None


def guests(sdk):
    found=[]
    for entry in Path("/proc").iterdir():
        if not entry.name.isdecimal():
            continue
        try:
            candidate=inspect_entry(entry,sdk)
        except PermissionError:
            try:
                args=(entry/"cmdline").read_bytes().split(b"\0")
            except OSError:
                destroy_require(entry.stat().st_uid!=os.getuid(),"same_uid_process_unreadable")
                continue
            destroy_require(not args or not EMULATOR.fullmatch(os.fsdecode(args[0]).rsplit("/",1)[-1]),
                            "candidate_cmdline_permission")
            # Same-UID or known candidate errors must not disappear via fallback.
            destroy_require(entry.stat().st_uid!=os.getuid(),"same_uid_process_permission")
            # Foreign candidate with unusual argv could be identified in exe;
            # the exception path cannot establish otherwise, so fail closed.
            destroy_require(False,"foreign_process_candidate_permission")
        if candidate is not None:
            found.append(candidate)
    destroy_require(len(found)<=1,"multiple_emulator_candidates")
    marker("guest_process_scan_complete")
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
        destroy_require(current==(pid,start),"pid_identity_changed")
        adb_present()  # Refuse unrelated or malformed inventory immediately before signal.
        verify_scope_proof()  # Never signal on an absent or stale run ownership proof.
        signal.pidfd_send_signal(fd,signal.SIGKILL)
    except ProcessLookupError:
        pass
    finally:
        os.close(fd)


OWNERSHIP="banana-live-test-avd-ownership.json"


def checked_directory(path, create=False):
    require(path.is_absolute())
    if create:
        path.mkdir(mode=0o700,exist_ok=True)
    # No symlinks, aliases, foreign-owned directories or traversal.
    require(path.resolve(strict=True)==path and path.is_dir() and not path.is_symlink()
            and path.stat().st_uid==os.getuid())
    return path


def cleanup_scope(create=False):
    home=Path(os.environ["HOME"])
    require(home==Path(pwd.getpwuid(os.getuid()).pw_dir))
    checked_directory(home)
    avd=checked_directory(checked_directory(home/".android",create)/"avd",create)
    temp=checked_directory(Path(os.environ["RUNNER_TEMP"]))
    configured=os.environ.get("ANDROID_AVD_HOME")
    require(configured is None or Path(configured)==avd)
    identity={"avd_home":str(avd),"avd_name":AVD,"uid":os.getuid(),
              "run_id":os.environ["GITHUB_RUN_ID"],"run_attempt":os.environ["GITHUB_RUN_ATTEMPT"],
              "commit":os.environ["GITHUB_SHA"]}
    return avd,temp/OWNERSHIP,identity


def preflight():
    marker("avd_preflight_scope")
    avd,proof,identity=cleanup_scope(create=True)
    marker("avd_preflight_fresh")
    for item in (avd/(AVD+".avd"),avd/(AVD+".ini")):
        require(not os.path.lexists(item))
    marker("avd_preflight_guest_absent")
    require(not adb_present())
    require(not guests(sdk_home(require_emulator=False)))
    # Never overwrite ownership evidence from another job/attempt.
    fd=os.open(proof,os.O_WRONLY|os.O_CREAT|os.O_EXCL|os.O_NOFOLLOW,0o600)
    with os.fdopen(fd,"w") as handle:
        json.dump(identity,handle)
    marker("avd_preflight_verified")


def verify_scope_proof():
    marker("avd_verify_ownership")
    avd,proof,identity=cleanup_scope()
    fd=os.open(proof,os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK)
    with os.fdopen(fd,"r") as handle:
        st=os.fstat(handle.fileno())
        require(stat.S_ISREG(st.st_mode) and st.st_uid==os.getuid() and stat.S_IMODE(st.st_mode)==0o600 and st.st_size<=4096)
        require(json.load(handle)==identity)
    return avd,proof


def cleanup_avd():
    marker("avd_cleanup_scope")
    avd,proof=verify_scope_proof()
    directory=avd/(AVD+".avd")
    ini=avd/(AVD+".ini")
    marker("avd_cleanup_identity")
    # Verify both targets before deleting either, and never touch sibling AVDs.
    if os.path.lexists(directory):
        checked_directory(directory)
    if os.path.lexists(ini):
        require(not ini.is_symlink() and ini.resolve(strict=True)==ini and ini.is_file()
                and ini.stat().st_uid==os.getuid() and ini.stat().st_size<=4096)
        # avdmanager records an absolute data path; reject stale/foreign targets.
        lines=ini.read_text().splitlines()
        paths=[line.removeprefix("path=") for line in lines if line.startswith("path=")]
        require(paths==[str(directory)])
        relative=[line.removeprefix("path.rel=") for line in lines if line.startswith("path.rel=")]
        require(relative in ([],["avd/"+AVD+".avd"]))
    marker("avd_cleanup_remove")
    if os.path.lexists(directory):
        require(shutil.rmtree.avoids_symlink_attacks)
        shutil.rmtree(directory)
    if os.path.lexists(ini):
        ini.unlink()
    require(not os.path.lexists(directory) and not os.path.lexists(ini))
    proof.unlink()
    marker("avd_cleanup_verified")

def sdk_home(require_emulator=True):
    sdk=Path(os.environ["ANDROID_HOME"]).resolve(strict=True)
    require(sdk.is_dir() and (not require_emulator or (sdk/"emulator").is_dir()))
    return sdk


def destroy():
    # always() may run after failed preflight. Missing/wrong ownership means
    # no process probes, signals or AVD cleanup even when names happen to match.
    verify_scope_proof()
    sdk=sdk_home()
    marker("validate_adb_inventory")
    adb_present()  # Offline dedicated device is fine; unrelated transport is not.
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
            cleanup_avd()
            return
        time.sleep(2)
    destroy_require(False,"guest_absence_timeout")


if __name__=="__main__":
    try:
        if sys.argv[1:]==["preflight"]:
            preflight()
        elif not sys.argv[1:]:
            destroy()
        else:
            raise ValueError("invalid lifecycle command")
    except (ValueError,OSError,KeyError,subprocess.SubprocessError):
        raise SystemExit("Disposable emulator teardown not verified.")
