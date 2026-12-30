#!/usr/bin/env python3
"""Independent atomic publish marker for the sanitized live test evidence boundary."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import tempfile

LIVE="live-chat-evidence.json"
BUILD="build-provenance.json"
SHOTS=("own-chat-keyboard.png","own-chat-file-pin.png")
MARKER="publish-ready.json"


def sha(path):
    with path.open("rb") as h:return hashlib.file_digest(h,"sha256").hexdigest()


def require(ok):
    if not ok:raise ValueError("No verified sanitized publish marker")


def verify(directory,commit):
    require(re.fullmatch(r"[0-9a-f]{40}",commit) is not None)
    require(directory.is_dir() and not directory.is_symlink())
    marker=directory/MARKER
    require(marker.is_file() and not marker.is_symlink())
    data=json.loads(marker.read_text())
    require(isinstance(data,dict) and set(data)=={"commit","run_id","run_attempt","files"} and data["commit"]==commit and data["run_id"]==os.environ.get("GITHUB_RUN_ID","local") and data["run_attempt"]==os.environ.get("GITHUB_RUN_ATTEMPT","local") and isinstance(data["files"],dict))
    files=data["files"]
    require(set(files)<={LIVE,BUILD,*SHOTS} and LIVE in files)
    require({p.name for p in directory.iterdir()}==set(files)|{MARKER})
    for name,digest in files.items():
        p=directory/name
        require(p.is_file() and not p.is_symlink() and isinstance(digest,str) and sha(p)==digest)
    live=json.loads((directory/LIVE).read_text())
    require(isinstance(live,dict) and live.get("commit")==commit and live.get("result") in ("success","unavailable_or_failed"))
    if live["result"]=="success":
        require(set(files)=={LIVE,BUILD,*SHOTS})
    else:require(not set(files)&set(SHOTS))
    return live["result"]


def publish(staging,directory,commit):
    # Directory must contain only already sanitized exports. Never copy raw inputs here.
    require(not directory.exists())
    files={p.name:sha(p) for p in staging.iterdir() if p.is_file() and not p.is_symlink()}
    require(set(files)<={LIVE,BUILD,*SHOTS} and LIVE in files)
    (staging/MARKER).write_text(json.dumps({"commit":commit,"run_id":os.environ.get("GITHUB_RUN_ID","local"),"run_attempt":os.environ.get("GITHUB_RUN_ATTEMPT","local"),"files":files},indent=2)+"\n")
    verify(staging,commit)
    # Same filesystem, atomic visibility of all files plus marker.
    os.replace(staging,directory)


def fallback(directory,commit):
    require(re.fullmatch(r"[0-9a-f]{40}",commit) is not None)
    directory.parent.mkdir(parents=True,exist_ok=True)
    # Remove any prior invalid/stale publication before making the bare failure visible.
    if directory.is_symlink() or directory.is_file():directory.unlink()
    elif directory.exists():shutil.rmtree(directory)
    with tempfile.TemporaryDirectory(prefix=".test-dc-unavailable-",dir=directory.parent) as temp:
        stage=Path(temp)
        (stage/LIVE).write_text(json.dumps({"commit":commit,"result":"unavailable_or_failed",
            "observed_stages":[],"build_verified":False,"reason":"sanitizer or prerequisite unavailable"},indent=2)+"\n")
        publish(stage,directory,commit)


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("operation",choices=("verify","fallback"))
    parser.add_argument("--directory",type=Path,required=True)
    parser.add_argument("--commit",required=True)
    parser.add_argument("--expect-unavailable",action="store_true")
    parser.add_argument("--expect-success",action="store_true")
    args=parser.parse_args()
    if args.operation=="fallback":fallback(args.directory,args.commit)
    outcome=verify(args.directory,args.commit)
    if args.expect_unavailable:require(outcome=="unavailable_or_failed")
    if args.expect_success:require(outcome=="success")


if __name__=="__main__":
    try:main()
    except (ValueError,OSError,TypeError,KeyError):raise SystemExit("Sanitized live test evidence not publishable")
