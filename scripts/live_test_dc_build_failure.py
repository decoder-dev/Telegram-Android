#!/usr/bin/env python3
"""Classify a disposable live build failure without publishing any private log data."""

import os
from pathlib import Path
import re
import stat
import sys

TAIL_LIMIT = 2 * 1024 * 1024
RETRY = re.compile(r"(?m)^build-android: transient dependency failure detected .*?retrying in \d+s\s*$")
TASK = re.compile(r"(?m)(?:^> Task\s+|Execution failed for task ['\"])(:[A-Za-z0-9_.:+\[\]-]{1,180})(?:\s+FAILED\b|['\"])")

# Never return matched text, task names, file paths, line numbers or exception messages.
# Ordered rules classify the final build failure (not prior dependency retries).
FAILURE_RULES = (
    ("task_policy", r"TEST_DC_X86_64_REQUIRES_EXACT_DEBUG_TASKS"),
    ("credentials_missing", r"Set TELEGRAM_API_ID and TELEGRAM_API_HASH|Invalid or missing TELEGRAM_API_(ID|HASH)"),
    ("dependency_resolution", r"Could not resolve|Could not (?:GET|HEAD)\s+['\"]?https?://|Could not download|Received status code (?:429|502|503)|Read timed out|Connection reset"),
    ("sdk_ndk", r"SDK location not found|Failed to find target with hash string|NDK .*?(?:not installed|not found|missing|did not have a source\.properties)|(?:CMake|cmake) .*?not found|NDK version.*?not match"),
    ("no_space_or_permission", r"No space left on device|Permission denied|Disk quota exceeded"),
    ("daemon_or_memory", r"Gradle build daemon disappeared unexpectedly|Java heap space|OutOfMemoryError|GC overhead limit exceeded|Killed process"),
    ("task_not_found", r"Task [^\n]{1,180} not found|Cannot locate tasks that match|Cannot find tasks"),
    ("gradle_abi_dsl", r"(?:Could not|Cannot|No signature|Unknown property|not supported|not allowed|cannot).{0,180}(?:abiFilters|android\.injected\.build\.abi)|(?:abiFilters|android\.injected\.build\.abi).{0,180}(?:not allowed|not supported|not compatible|cannot|must not)"),
    ("gradle_packaging_dsl", r"(?:Could not|Cannot|No signature|Unknown property).{0,180}(?:jniLibs|packaging|excludes)"),
    ("gradle_variant_dsl", r"(?:Could not|Cannot|No signature|Unknown property).{0,180}(?:beforeVariants|androidComponents|variant\.enable)"),
    ("gradle_configuration", r"A problem occurred (?:evaluating|configuring) project|Could not (?:compile build file|get unknown property|find method|create task)|Cannot change .*? after it has been finalized|No signature of method"),
    ("native_link", r"(?:ld\.lld|linker): error:|undefined reference|undefined symbol"),
    ("native_compile", r"(?:clang\+\+|clang): error:|ninja: build stopped|fatal error: .*?file not found"),
    ("resource_processing", r"Android resource linking failed|AAPT: error:|AAPT2 .*?error"),
    ("java_compile", r"error: cannot find symbol|error: incompatible types|Compilation failed; see the compiler error output"),
    ("dex_or_r8", r"com\.android\.tools\.r8\.|DexArchiveMergerException|Cannot fit requested classes in a single dex file"),
    ("native_merge", r"\d+ files found with path 'lib/|More than one file was found with OS independent path 'lib/|merge.*NativeLibs.*FAILED"),
    ("signing", r"Keystore file.*?not found|Failed to read key|validateSigning.*FAILED"),
)

TASK_RULES = (
    ("credential_check", r"verifyBananaReleaseCredentials"),
    ("build_logic", r":buildSrc:.*"),
    ("native_configure", r"configureCMake|configureNdkBuild"),
    ("native_compile", r"buildCMake|externalNativeBuild|buildNdkBuild"),
    ("native_merge", r"merge.*(?:NativeLibs|JniLibFolders)|strip.*DebugSymbols"),
    ("java_compile", r"compile.*JavaWithJavac"),
    ("kotlin_compile", r"compile.*Kotlin"),
    ("build_config", r"generate.*BuildConfig"),
    ("resource_processing", r"(?:merge|process|link|compile).*Resources"),
    ("dex_or_r8", r"(?:merge.*Dex|dexBuilder|minify.*R8|desugar)"),
    ("manifest_processing", r"process.*Manifest"),
    ("signing", r"validateSigning"),
    ("package", r"package.*"),
    ("assemble", r"assemble.*"),
)


def classify(log):
    # build-android.py prints a fixed delimiter when retrying. Ignore earlier attempts.
    retries = list(RETRY.finditer(log))
    final = log[retries[-1].end():] if retries else log
    # Task markers can precede the failure summary. Only map a known marker to a fixed family.
    tasks = list(TASK.finditer(final))
    task = "unknown"
    if tasks:
        last = tasks[-1].group(1)
        for name, pattern in TASK_RULES:
            if re.search(pattern, last):
                task = name
                break
    # Ignore noisy configuration/dependency messages printed in earlier successful tasks.
    summaries = list(re.finditer(r"(?m)^FAILURE: Build failed", final))
    failure = final[summaries[-1].start():] if summaries else final
    # Gradle often reports compiler details immediately before its summary.
    diagnostic = final[:summaries[-1].start()][-48 * 1024:] + "\n" + failure if summaries else failure
    for name, pattern in FAILURE_RULES:
        haystack = diagnostic if name in {"native_link", "native_compile", "resource_processing", "java_compile", "dex_or_r8", "native_merge", "daemon_or_memory", "no_space_or_permission"} else failure
        if re.search(pattern, haystack, flags=re.IGNORECASE):
            return name, task
    return (task if task != "unknown" else "unknown"), task


def read_private_tail(path):
    # A private regular file only; no symlink, direct path data, or unbounded log reads.
    fd = os.open(path, os.O_RDONLY | getattr(os, "O_NOFOLLOW", 0) | getattr(os, "O_NONBLOCK", 0))
    try:
        info = os.fstat(fd)
        if not stat.S_ISREG(info.st_mode) or info.st_mode & 0o077:
            raise ValueError("private regular log required")
        with os.fdopen(fd, "rb", closefd=False) as f:
            f.seek(max(0, info.st_size - TAIL_LIMIT))
            return f.read(TAIL_LIMIT).decode("utf-8", errors="replace")
    finally:
        os.close(fd)


def main(argv=None):
    argv = sys.argv[1:] if argv is None else argv
    category, task = "log_unavailable", "unknown"
    try:
        if len(argv) == 1:
            category, task = classify(read_private_tail(Path(argv[0])))
    except (OSError, ValueError):
        pass
    except Exception:
        # No exception text or traceback can reach the workflow console.
        category, task = "classifier_error", "unknown"
    print("LIVE_BUILD_FAILURE category=" + category + " task=" + task)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
