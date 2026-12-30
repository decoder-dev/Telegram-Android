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


# The actual official recursive checkout intentionally skips these two upstream
# ECMAScript conformance test suites (their .gitmodules update strategy is none).
# They are not Android Rust or native compiler inputs. Never exempt a basename,
# arbitrary uninitialized submodule, or any tracked source under these parents.
OPTIONAL_TEST_LINKS = frozenset({
    "TMessagesProj/jni/twidget/nova-safe/tests/test262",
    "TMessagesProj/jni/twidget/widget-sandbox/packages/ios/Sources/CQuickJS/quickjs/test262",
})


def tracked_gitlinks(repo, prefix=None):
    args = ["git", "ls-tree", "-r", "-z", "HEAD"]
    if prefix is not None:
        args += ["--", prefix]
    raw = subprocess.check_output(args, cwd=repo)
    for entry in raw.split(b"\0"):
        if not entry:
            continue
        metadata, path = entry.split(b"\t", 1)
        mode, kind, pin = metadata.split(b" ")
        if mode == b"160000":
            if kind != b"commit":
                raise ValueError("Unexpected native Git link object type")
            yield Path(os.fsdecode(path)), pin.decode("ascii")


def pinned_optional_update_none(repo, local):
    result = subprocess.run(["git", "config", "--blob", "HEAD:.gitmodules", "--get-regexp",
                             r"^submodule\..*\.path$"], cwd=repo, text=True, capture_output=True)
    if result.returncode != 0:
        return False
    matching = []
    for line in result.stdout.splitlines():
        key, sep, value = line.partition(" ")
        if sep and value == local.as_posix():
            matching.append(key.removesuffix(".path") + ".update")
    if len(matching) != 1:
        return False
    update = subprocess.run(["git", "config", "--blob", "HEAD:.gitmodules", "--get", matching[0]],
                            cwd=repo, text=True, capture_output=True)
    return update.returncode == 0 and update.stdout.strip() == "none"


def verify_native_gitlinks(root, prefix="TMessagesProj/jni", optional=OPTIONAL_TEST_LINKS):
    root = root.resolve()
    verified = 0
    absent_optional = []

    def walk(repo, prefix=None):
        nonlocal verified
        for local, pin in tracked_gitlinks(repo, prefix):
            module = repo / local
            relative = module.relative_to(root).as_posix()
            if module.resolve() != module:
                raise ValueError(f"Native gitlink must not follow a symlink: {relative}")
            # Git invoked in an empty, uninitialized submodule dir can silently
            # resolve its parent's HEAD. Require this actual repository first.
            if not (module / ".git").exists():
                if (relative in optional and pinned_optional_update_none(repo, local) and
                        (not module.exists() or (module.is_dir() and not any(module.iterdir())))):
                    absent_optional.append(relative)
                    continue
                raise ValueError(f"Required native gitlink is not initialized: {relative}")
            actual_root = Path(output("git", "rev-parse", "--show-toplevel", cwd=module)).resolve()
            if actual_root != module:
                raise ValueError(f"Native gitlink does not resolve its own repository: {relative}")
            actual = output("git", "rev-parse", "HEAD", cwd=module)
            if actual != pin:
                raise ValueError(f"Native gitlink revision mismatch: {relative}")
            # Nested gitlinks are checked independently against their parent's HEAD.
            # Excluding their status here does not ignore any tracked source changes.
            dirty = subprocess.check_output(["git", "status", "--porcelain", "--untracked-files=normal",
                                             "--ignore-submodules=all"], cwd=module, text=True)
            staged = subprocess.run(["git", "diff", "--cached", "--quiet", "--ignore-submodules=dirty", "HEAD"],
                                    cwd=module)
            if dirty or staged.returncode != 0:
                raise ValueError(f"Native gitlink source is dirty: {relative}")
            verified += 1
            walk(module)

    walk(root, prefix)
    if not verified:
        raise ValueError("No initialized native Git links found")
    print(f"Verified {verified} exact initialized native gitlinks", flush=True)
    for path in absent_optional:
        print(f"Intentionally absent upstream test-only gitlink: {path}", flush=True)
    return verified, tuple(absent_optional)


def fingerprint(abi, ndk_path):
    # The root's JNI tree includes all Rust source, recursive gitlink commits,
    # Cargo.lock, build configuration/scripts, and the audited resolver patch/header.
    # Do not key from an uncommitted or partially checked out source tree.
    subprocess.run(["git", "diff", "--quiet", "--ignore-submodules=dirty", "HEAD", "--", "TMessagesProj/jni",
                    "scripts/android_rust_bundle.py", "scripts/android_rust_cache.py"], cwd=ROOT, check=True)
    root_dirty = subprocess.check_output(["git", "status", "--porcelain", "--untracked-files=normal",
                                          "--ignore-submodules=all", "--", "TMessagesProj/jni",
                                          "scripts/android_rust_bundle.py", "scripts/android_rust_cache.py"],
                                         cwd=ROOT, text=True)
    if root_dirty:
        raise ValueError("Tracked native inputs or cache scripts are dirty")
    verify_native_gitlinks(ROOT)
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
