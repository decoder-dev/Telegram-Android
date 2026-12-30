#!/usr/bin/env python3
"""Exact-input, bounded Rust compiler intermediate cache; never reuses final bundle proof."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import platform
import stat
import subprocess

from android_rust_bundle import ABIS, JNI, ROOT, RUST_VERSION, NDK_VERSION, output, sdk_ndk, sha, prune_final

LIMIT = 1280 * 1024 * 1024
REGISTRY_LIMIT = 256 * 1024 * 1024


def fingerprint(abi, ndk_path):
    # The root's JNI tree includes all Rust source, recursive gitlink commits,
    # Cargo.lock, build configuration/scripts, and the audited resolver patch/header.
    # Do not key from an uncommitted or partially checked out source tree.
    subprocess.run(["git", "diff", "--quiet", "--ignore-submodules=none", "HEAD", "--", "TMessagesProj/jni",
                    "scripts/android_rust_bundle.py", "scripts/android_rust_cache.py"], cwd=ROOT, check=True)
    raw = subprocess.check_output(["git", "submodule", "status", "--recursive", "--",
                                   "TMessagesProj/jni"], cwd=ROOT, text=True)
    if not raw or any(not line.startswith(" ") for line in raw.splitlines()):
        raise ValueError("Native submodule checkout is not at its pinned source")
    subprocess.run(["git", "submodule", "foreach", "--recursive",
                    'test -z "$(git status --porcelain --untracked-files=normal --ignore-submodules=none)"'],
                   cwd=ROOT, check=True)
    ndk, nm = sdk_ndk(ndk_path)
    tools = nm.parent
    env = dict(os.environ, RUSTUP_TOOLCHAIN=RUST_VERSION)
    rustc = output("rustc", "-vV", env=env)
    if not rustc.startswith(f"rustc {RUST_VERSION} "):
        raise ValueError("Wrong Rust compiler")
    data = {
        "format": 1, "abi": abi, "jni_tree": output("git", "rev-parse", "HEAD:TMessagesProj/jni"),
        "bundle_script": sha(ROOT / "scripts/android_rust_bundle.py"),
        "cache_script": sha(Path(__file__)),
        "os": platform.system(), "arch": platform.machine(),
        "rustc": rustc, "cargo": output("cargo", "--version", env=env),
        "ndk": NDK_VERSION, "ndk_properties": sha(ndk / "source.properties"),
        "tools": {name: sha(tools / name) for name in ("clang", "ld.lld", "llvm-ar", "llvm-objcopy", "llvm-nm")},
        # The pinned build scripts set their own target Rust flags. Include the
        # optional host C/C++ and reproducibility switches rather than assuming defaults.
        "flags": {key: os.environ.get(key, "") for key in (
            "API", "RUST_UNWIND_TABLES", "CFLAGS", "CXXFLAGS", "RUSTFLAGS",
            "CARGO_ENCODED_RUSTFLAGS", "RUSTC_WRAPPER", "RUSTC_WORKSPACE_WRAPPER",
            "REPRODUCIBLE_SOURCE_ROOT", "REPRODUCIBLE_NDK_ROOT", "ImageOS")}
    }
    return hashlib.sha256(json.dumps(data, sort_keys=True).encode()).hexdigest()


def directory_size(directory):
    if not directory.is_dir() or directory.is_symlink():
        return 0
    total = 0
    for root, dirs, files in os.walk(directory, followlinks=False):
        for name in dirs + files:
            p = Path(root) / name
            info = p.lstat()
            if stat.S_ISREG(info.st_mode):
                total += info.st_size
    return total


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("mode", choices=("key", "prepare-save"))
    p.add_argument("--abi", choices=ABIS, required=True)
    p.add_argument("--ndk", type=Path)
    args = p.parse_args()
    if args.mode == "key":
        key = fingerprint(args.abi, args.ndk)
        # sdk_ndk prints its diagnostics; only publish a strict output value.
        with open(os.environ["GITHUB_OUTPUT"], "a") as handle:
            handle.write(f"key={key}\n")
    else:
        target_dir = ROOT / "build/banana-rust-target" / args.abi
        try:
            prune_final(target_dir)
            target_size = directory_size(target_dir)
        except ValueError:
            print("Rust target failed cache structure checks; skipping cache save.")
            target_size = 0
        registry_size = directory_size(Path.home() / ".cargo/registry/cache")
        print(f"Rust intermediates: {target_size} bytes; registry archives: {registry_size} bytes")
        with open(os.environ["GITHUB_OUTPUT"], "a") as handle:
            handle.write(f"target={'true' if 0 < target_size <= LIMIT else 'false'}\n")
            handle.write(f"registry={'true' if 0 < registry_size <= REGISTRY_LIMIT else 'false'}\n")


if __name__ == "__main__":
    main()
