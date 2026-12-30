#!/usr/bin/env python3
"""Build/restore exact-source ABI 6 MTProto Rust bundles. Never accepts the stock ABI 5 archive."""
import argparse
import hashlib
import json
import os
import re
from pathlib import Path
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parent.parent
JNI = ROOT / "TMessagesProj/jni"
ENGINE = JNI / "mtproto-engine"
PATCH = JNI / "prebuild/patches/mtproto-engine/0001-proxy-host-resolver-abi6.patch"
HEADER = JNI / "prebuild/include/mtproto_engine/mtproto_engine.h"
ENGINE_HEADER = ENGINE / "crates/mtproto-ffi/include/mtproto_engine.h"
ABIS = ("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
ENGINE_PIN = "078496fc16bb32c0a3270b6f9832ff7442c8a572"
RUST_VERSION = "1.99.1"
NDK_VERSION = "27.2.12479018"
ENGINE_ABI = 6


def output(*args, cwd=ROOT, env=None):
    return subprocess.check_output(args, cwd=cwd, env=env, text=True).strip()


def run(*args, cwd=ROOT, env=None):
    subprocess.run(args, cwd=cwd, env=env, check=True)


def sha(path):
    with path.open("rb") as handle:
        return hashlib.file_digest(handle, "sha256").hexdigest()


def expected(abi):
    return {
        "format": 1, "source_commit": output("git", "rev-parse", "HEAD"), "engine_commit": ENGINE_PIN,
        "patch_sha256": sha(PATCH), "abi": abi, "engine_abi": ENGINE_ABI,
        "rust_version": RUST_VERSION, "ndk_version": NDK_VERSION,
        "header_sha256": sha(HEADER),
    }


def artifact_name(abi):
    return f"banana-rust-bundle-{abi}-{output('git', 'rev-parse', 'HEAD')}"


def sdk_ndk(explicit=None):
    # The SDK side-by-side pin wins over an inherited runner default (often another
    # preinstalled NDK). A custom local NDK path must be selected explicitly.
    sdk_env = os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME")
    sdk = Path(sdk_env) if sdk_env else Path.home() / "Android/Sdk"
    pinned = sdk / "ndk" / NDK_VERSION
    if explicit is not None:
        ndk = Path(explicit)
    elif sdk_env or pinned.exists():
        ndk = pinned
    else:
        # Supports local setups without SDK environment variables; still verify the exact pin.
        ndk = Path(os.environ.get("ANDROID_NDK_HOME") or pinned)
    ndk = ndk.expanduser().resolve()
    properties_path = ndk / "source.properties"
    try:
        properties = properties_path.read_text()
    except OSError as error:
        raise ValueError(f"Pinned Android NDK {NDK_VERSION} not found at {ndk}; install it via sdkmanager or pass --ndk") from error
    revisions = []
    for line in properties.splitlines():
        key, separator, value = line.partition("=")
        if separator and key.strip() == "Pkg.Revision":
            revisions.append(value.strip())
    if revisions != [NDK_VERSION]:
        observed = ", ".join(revisions) if revisions else "<missing>"
        raise ValueError(f"Android NDK must be {NDK_VERSION}; selected {ndk}, Pkg.Revision={observed}")
    nms = sorted(ndk.glob("toolchains/llvm/prebuilt/*/bin/llvm-nm"))
    if len(nms) != 1 or not os.access(nms[0], os.X_OK):
        raise ValueError(f"Cannot locate executable NDK llvm-nm under {ndk}")
    print(f"Selected pinned Android NDK {NDK_VERSION}: {ndk}", flush=True)
    return ndk, nms[0]


def validate_files(folder, abi, *, require_cache=False):
    if folder.is_symlink() or not folder.is_dir():
        raise ValueError(f"Missing bundle for {abi}")
    fields = {"manifest.json", "libtgrust.a", "mtproto_engine.h", "source.txt"}
    for name in fields:
        p = folder / name
        if p.is_symlink() or not p.is_file():
            raise ValueError(f"Missing regular {name} for {abi}")
    manifest = json.loads((folder / "manifest.json").read_text())
    for key, value in expected(abi).items():
        if manifest.get(key) != value:
            raise ValueError(f"Wrong {key} for {abi}")
    cache = manifest.get("compiler_cache")
    if (not isinstance(cache, dict) or set(cache) != {"mode", "key", "fresh_final_archive"}
                or cache["fresh_final_archive"] is not True
                or cache["mode"] not in ("hit", "miss", "disabled")
                or (cache["mode"] == "disabled" and cache["key"] != "")
                or (cache["mode"] != "disabled" and not re.fullmatch(r"[0-9a-f]{64}", str(cache["key"])))):
        raise ValueError("Invalid Rust compiler cache provenance")
    if require_cache and cache["mode"] == "disabled":
        raise ValueError("GitHub CI requires exact compiler cache key provenance")
    if manifest.get("archive_sha256") != sha(folder / "libtgrust.a"):
        raise ValueError(f"Archive digest mismatch for {abi}")
    if manifest.get("header_sha256") != sha(folder / "mtproto_engine.h"):
        raise ValueError(f"ABI header mismatch for {abi}")
    source = (folder / "source.txt").read_text().strip()
    if not source.startswith(f"{abi} rustc={RUST_VERSION} ") or f"mtproto-engine={ENGINE_PIN[:12]}-dirty" not in source:
        raise ValueError(f"Wrong pinned compiler/source record for {abi}")
    if manifest.get("source_record_sha256") != sha(folder / "source.txt") or manifest.get("resolver_symbol") is not True:
        raise ValueError(f"Compiler/source record or resolver symbol missing for {abi}")
    return source


def prune_final(directory):
    """Never retain a packaged or prelinked final Rust archive across builds."""
    if directory.is_symlink():
        raise ValueError("Rust compiler target directory must not be a symlink")
    if not directory.exists():
        return
    if not directory.is_dir():
        raise ValueError("Rust compiler target path is not a directory")
    def walk_error(error):
        raise error

    removals = []
    for root, dirs, files in os.walk(directory, followlinks=False, onerror=walk_error):
        for name in dirs + files:
            path = Path(root) / name
            if path.is_symlink():
                raise ValueError("Symlink in Rust compiler cache")
            if name == "tgrust.o" or (name.startswith("libtgrust") and name.endswith(".a")):
                if not path.is_file():
                    raise ValueError("Unexpected non-file final Rust output")
                removals.append(path)
    for path in removals:
        path.unlink()
    # Explicit postcondition: before Cargo, there must be no final archive/prelink
    # even if a restored cache unexpectedly contained one.
    for root, dirs, files in os.walk(directory, followlinks=False, onerror=walk_error):
        if any(name == "tgrust.o" or (name.startswith("libtgrust") and name.endswith(".a"))
               for name in dirs + files):
            raise ValueError("Pre-existing final Rust archive was not removed")


def prepare_compiler_target(directory, cache_hit):
    # The isolated build target is the only directory a structurally corrupt
    # restored compiler cache may invalidate. Never follow an alternate parent.
    if directory.parent.resolve() != directory.parent:
        raise ValueError("Rust compiler target parent is not canonical")
    try:
        prune_final(directory)
    except ValueError:
        if not cache_hit:
            raise
        print("Structurally invalid restored Rust compiler target; using a cold target.", flush=True)
        if directory.is_symlink() or directory.is_file():
            directory.unlink()
        elif directory.is_dir():
            shutil.rmtree(directory)
        prune_final(directory)
        return False
    return cache_hit


def build(abi, output_dir, host_tests, ndk_path=None):
    expected_value = expected(abi)
    pin = output("git", "ls-tree", "HEAD", "TMessagesProj/jni/mtproto-engine").split()[2]
    if pin != ENGINE_PIN or output("git", "rev-parse", "HEAD", cwd=ENGINE) != ENGINE_PIN:
        raise ValueError("MTProto engine gitlink must match the audited upstream pin")
    if output("git", "status", "--porcelain", cwd=ENGINE):
        raise ValueError("MTProto engine source must start from a clean pin")
    ndk, nm = sdk_ndk(ndk_path)
    env = dict(os.environ, RUSTUP_TOOLCHAIN=RUST_VERSION, CARGO_BUILD_JOBS="2", JOBS="2",
               ABIS=abi, ANDROID_NDK_HOME=str(ndk), ANDROID_NDK_ROOT=str(ndk), NDK_HOME=str(ndk), NDK_VERSION=NDK_VERSION)
    if not output("rustc", "--version", env=env).startswith(f"rustc {RUST_VERSION} "):
        raise ValueError("Wrong Rust compiler")
    cache_key = os.environ.get("BANANA_RUST_CACHE_KEY", "")
    require_cache = os.environ.get("GITHUB_ACTIONS", "").lower() == "true"
    if ((require_cache or cache_key) and not re.fullmatch(r"[0-9a-f]{64}", cache_key)):
        raise ValueError("Missing or malformed exact Rust compiler cache key")
    cache_hit = bool(cache_key and os.environ.get("BANANA_RUST_CACHE_HIT") == "true")
    target_dir = ROOT / "build/banana-rust-target" / abi
    cache_hit = prepare_compiler_target(target_dir, cache_hit)
    output_dir.mkdir(parents=True, exist_ok=True)
    destination = output_dir / artifact_name(abi)
    if destination.exists():
        raise ValueError("Bundle destination already exists; remove obsolete output explicitly")
    run("git", "apply", "--check", str(PATCH), cwd=ENGINE)
    run("git", "apply", str(PATCH), cwd=ENGINE)
    try:
        if sha(ENGINE_HEADER) != expected_value["header_sha256"]:
            raise ValueError("Patched ABI header differs from tracked C++ header")
        if host_tests:
            for args in (
                ("-p", "mtproto-engine", "--lib", "banana_proxy_resolution"),
                ("-p", "mtproto-engine", "--test", "coverage_gaps", "banana_proxy_resolver"),
                ("-p", "mtproto-ffi", "--lib", "banana_proxy_resolver"),
                ("-p", "mtproto-ffi", "--test", "ffi", "c_abi_end_to_end"),
            ):
                run("cargo", "test", "--locked", *args, cwd=ENGINE, env=env)
        with tempfile.TemporaryDirectory(prefix="rust-bundle-", dir=output_dir) as temporary:
            tmp = Path(temporary)
            native_env = dict(env, LIB_DIR=str(tmp / "lib"), INCLUDE_DIR=str(tmp / "include"),
                              CARGO_TARGET_DIR=str(target_dir))
            try:
                run("bash", str(JNI / "prebuild/build_rust_bundle.sh"), cwd=JNI, env=native_env)
            except subprocess.CalledProcessError:
                if cache_hit:
                    print("Cached intermediate build failed; compiler error is not proven cache corruption. Failing closed.", flush=True)
                raise
            archive = tmp / "lib" / abi / "libtgrust.a"
            patched_header = tmp / "include/mtproto_engine/mtproto_engine.h"
            if sha(patched_header) != expected_value["header_sha256"]:
                raise ValueError("Build emitted wrong ABI header")
            symbols = output(str(nm), "--defined-only", str(archive))
            if not any(line.split()[-1:] == ["mt_engine_create_with_proxy_resolver"] for line in symbols.splitlines()):
                raise ValueError("ABI 6 resolver symbol absent from linked Rust archive")
            record = (tmp / "include/RUST_BUNDLE_COMMITS").read_text().strip()
            destination.mkdir()
            shutil.copy2(archive, destination / "libtgrust.a")
            shutil.copy2(patched_header, destination / "mtproto_engine.h")
            (destination / "source.txt").write_text(record + "\n")
            manifest = dict(expected_value, archive_sha256=sha(destination / "libtgrust.a"),
                            source_record_sha256=sha(destination / "source.txt"), resolver_symbol=True)
            manifest["compiler_cache"] = {
                "mode": ("hit" if cache_hit else "miss") if cache_key else "disabled",
                "key": cache_key, "fresh_final_archive": True,
            }
            (destination / "manifest.json").write_text(json.dumps(manifest, indent=2, sort_keys=True) + "\n")
            validate_files(destination, abi, require_cache=require_cache)
            print(f"Verified ABI {ENGINE_ABI} bundle for {abi}: {manifest['archive_sha256']}")
    finally:
        run("git", "apply", "--reverse", str(PATCH), cwd=ENGINE)


def restore(abis, input_dir):
    # Validate every input before touching even one tracked archive.
    records = {}
    for abi in abis:
        records[abi] = validate_files(input_dir / artifact_name(abi), abi,
                                      require_cache=os.environ.get("GITHUB_ACTIONS", "").lower() == "true")
    for abi in abis:
        archive = JNI / "prebuild/lib" / abi / "libtgrust.a"
        temporary = archive.with_suffix(".a.banana-tmp")
        shutil.copy2(input_dir / artifact_name(abi) / "libtgrust.a", temporary)
        os.replace(temporary, archive)
    record_file = JNI / "prebuild/include/RUST_BUNDLE_COMMITS"
    for line in record_file.read_text().splitlines():
        if line.split():
            records.setdefault(line.split()[0], line)
    record_file.write_text("\n".join(records[abi] for abi in sorted(records)) + "\n")
    print("Verified and installed exact-source BananaGram Rust resolver bundles:", ", ".join(abis))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)
    producer = sub.add_parser("build")
    producer.add_argument("--abi", choices=ABIS, required=True)
    producer.add_argument("--output", type=Path, required=True)
    producer.add_argument("--host-tests", action="store_true")
    producer.add_argument("--ndk", type=Path, help="Explicit path to the pinned Android NDK")
    consumer = sub.add_parser("restore")
    consumer.add_argument("--abi", choices=ABIS, action="append", required=True)
    consumer.add_argument("--input", type=Path, required=True)
    args = parser.parse_args()
    if args.command == "build":
        build(args.abi, args.output.resolve(), args.host_tests, args.ndk)
    else:
        restore(tuple(dict.fromkeys(args.abi)), args.input.resolve())


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, subprocess.CalledProcessError, KeyError) as error:
        raise SystemExit(f"Rust bundle validation failed: {error}")
