#!/usr/bin/env python3
"""Provision the exact Android NDK before Gradle on disposable CI runners."""
import os
from pathlib import Path
import subprocess
import time

from android_rust_bundle import NDK_VERSION, sdk_ndk

MAX_ATTEMPTS = 3
RETRY_DELAYS = (20, 60)


def provision(sdk_root, run=subprocess.run, sleep=time.sleep, validate=sdk_ndk):
    pinned = sdk_root / "ndk" / NDK_VERSION

    def verified():
        try:
            validate(pinned)
            return True
        except (OSError, ValueError):
            return False

    if verified():
        return
    for attempt in range(MAX_ATTEMPTS):
        # Explicit sdkmanager installation keeps the exact same package/license/TLS
        # validation as the SDK tooling; never let an implicit Gradle download retry.
        try:
            result = run(["sdkmanager", f"--sdk_root={sdk_root}", "--install", f"ndk;{NDK_VERSION}"],
                         check=False, timeout=900)
            if result.returncode == 0 and verified():
                return
        except (OSError, subprocess.TimeoutExpired):
            pass
        if attempt + 1 < MAX_ATTEMPTS:
            print(f"Pinned NDK install not verified (attempt {attempt + 1}/{MAX_ATTEMPTS}); retrying SDK manager.",
                  flush=True)
            sleep(RETRY_DELAYS[attempt])
    raise ValueError(f"Pinned NDK {NDK_VERSION} failed installation or validation")


def main():
    root = os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME")
    if not root:
        raise SystemExit("CI Android SDK root missing")
    try:
        provision(Path(root).resolve())
    except ValueError as exc:
        raise SystemExit(str(exc))


if __name__ == "__main__":
    main()
