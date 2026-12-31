#!/usr/bin/env python3
"""Prepare and independently verify minimally exported, exact-source live test DC evidence."""
import argparse
from contextlib import contextmanager
import hashlib
import json
import re
import subprocess
import struct
import shutil
import tempfile
from live_test_dc_publish import publish
import zipfile
import zlib
from pathlib import Path
from android_qa_evidence import png_ok

ROOT=Path(__file__).resolve().parents[1]
PACKAGE="org.telegram.messenger.web"
STAGES=("NEW_TEST_ACCOUNT","COMPOSER_SEND_ACK","REPLY_ACK","FILE_UPLOAD_ACK","FILE_REPLY_ACK","PIN_ACK","FILE_DOWNLOAD_BYTES","LOGOUT_ACK")
SHOTS=("own-chat-keyboard.png","own-chat-file-pin.png")
BUILD="build-provenance.json"
LIVE="live-chat-evidence.json"


def require(condition,message):
    if not condition:raise ValueError(message)


def digest(path):
    with path.open("rb") as f:return hashlib.file_digest(f,"sha256").hexdigest()


def is_sha(value,length):
    return isinstance(value,str) and re.fullmatch(rf"[0-9a-f]{{{length}}}",value) is not None


def png_screen_ok(path):
    if not png_ok(path):return False
    with path.open('rb') as f:
        header=f.read(24)
    if len(header)!=24:return False
    width,height=struct.unpack('>II',header[16:24])
    return min(width,height)>=240 and max(width,height)>=400


class AttestationError(ValueError):
    pass


class ZipAttestationError(ValueError):
    """A fixed internal reason; never report a ZIP entry or raw exception."""
    pass


@contextmanager
def attestation_stage(code):
    try:
        yield
    except ZipAttestationError as exc:
        # Whitelist fixed diagnostic codes rather than emitting archive paths or data.
        reason=str(exc)
        require(reason in {"duplicate", "crc_or_read", "native_set", "telegram_lib_missing", "zip_open"},
                "Unexpected ZIP attestation reason")
        raise AttestationError(code+":"+reason) from exc
    except (ValueError,OSError,subprocess.SubprocessError,zipfile.BadZipFile) as exc:
        # Only fixed source-controlled stage codes may escape; no tool output or paths.
        raise AttestationError(code) from exc


def aapt_dump(aapt,mode,path,*args):
    return subprocess.check_output([str(aapt),"dump",mode,str(path),*args],
                                   text=True,stderr=subprocess.DEVNULL,timeout=120)


def verify_test_manifest(aapt,path):
    # badging is a summary, and its instrumentation fields vary by aapt version.
    # Read the actual binary AndroidManifest instead, requiring one exact runner/target
    # on the SAME instrumentation element (not unrelated attributes elsewhere).
    tree=aapt_dump(aapt,"xmltree",path,"AndroidManifest.xml")
    nodes=list(re.finditer(r"(?m)^([ ]*)E: instrumentation(?:[ \t].*)?$",tree))
    require(len(nodes)==1,"Expected exactly one instrumentation element")
    node=nodes[0]
    indent=len(node.group(1))
    tail=tree[node.end():]
    lines=[]
    for line in tail.splitlines():
        if not line.strip():continue
        if len(line)-len(line.lstrip(" "))<=indent:break
        if line.lstrip(" ").startswith("E:"):break
        lines.append(line)
    for attr,expected in (("name","androidx.test.runner.AndroidJUnitRunner"),("targetPackage",PACKAGE)):
        values=[re.fullmatch(rf' +A: android:{attr}(?:\(0x[0-9a-fA-F]+\))?="([^"]+)"(?: \(Raw: "[^"]*"\))? *',line) for line in lines]
        require([m.group(1) for m in values if m]==[expected],"Wrong instrumentation runner/target package")


def apk_metadata(path,aapt,package,app):
    with attestation_stage("app_manifest" if app else "test_manifest"):
        meta=aapt_dump(aapt,"badging",path)
        require(re.findall(r"(?m)^package: name='([^']+)'",meta)==[package],"Unexpected package")
        if app:require(re.search(r"(?m)^application-debuggable[ \t]*$",meta) is not None,"Not a debug APK")
        else:verify_test_manifest(aapt,path)
    with attestation_stage("app_zip_abi" if app else "test_zip_abi"):
        return verify_apk_zip(path,app)


def verify_apk_zip(path,app):
    try:
        with zipfile.ZipFile(path) as z:
            names=z.namelist()
            if len(names)!=len(set(names)):
                raise ZipAttestationError("duplicate")
            try:
                bad_entry=z.testzip()
            except (zipfile.BadZipFile,OSError,RuntimeError,NotImplementedError,EOFError,zlib.error,struct.error) as exc:
                raise ZipAttestationError("crc_or_read") from exc
            if bad_entry is not None:
                raise ZipAttestationError("crc_or_read")
            native={n.split("/")[1] for n in names if re.fullmatch(r"lib/[^/]+/[^/]+\.so",n)}
            if app:
                if native!={"x86_64"}:
                    raise ZipAttestationError("native_set")
                if not any(re.fullmatch(r"lib/x86_64/libtmessages[^/]*\.so",n) for n in names):
                    raise ZipAttestationError("telegram_lib_missing")
            elif not native<= {"x86_64"}:
                raise ZipAttestationError("native_set")
    except (zipfile.BadZipFile,OSError) as exc:
        raise ZipAttestationError("zip_open") from exc
    return digest(path)


def prepare(a):
    with attestation_stage("checkout"):
        require(subprocess.check_output(["git","rev-parse","HEAD"],cwd=ROOT,text=True).strip()==a.commit,"Wrong checkout")
    with attestation_stage("apk_inventory"):
        paths=sorted((ROOT/"TMessagesProj_AppStandalone/build").rglob("*.apk"))
        apps=[p for p in paths if "androidtest" not in str(p).lower()]
        tests=[p for p in paths if "androidtest" in str(p).lower()]
        require(len(apps)==len(tests)==1,"Expected exactly one app and one test APK")
    app_hash=apk_metadata(apps[0],a.aapt,PACKAGE,True)
    test_hash=apk_metadata(tests[0],a.aapt,PACKAGE+".test",False)
    with attestation_stage("rust_bundle"):
        bundle=ROOT/"build/banana-rust-artifacts"/f"banana-rust-bundle-x86_64-{a.commit}"/"manifest.json"
        native=ROOT/"TMessagesProj/jni/prebuild/lib/x86_64/libtgrust.a"
        attestation=json.loads(bundle.read_text())
        native_hash=digest(native)
        require(isinstance(attestation,dict) and attestation.get("source_commit")==a.commit and attestation.get("abi")=="x86_64" and
                attestation.get("engine_abi")==6 and attestation.get("archive_sha256")==native_hash,
                "Wrong restored exact-source Rust ABI bundle")
    with attestation_stage("proof_write"):
        a.input.mkdir(parents=True,exist_ok=False)
        (a.input/"app.apk").symlink_to(apps[0].resolve())
        (a.input/"test.apk").symlink_to(tests[0].resolve())
        a.output.mkdir(parents=True,exist_ok=True)
        (a.output/BUILD).write_text(json.dumps({"commit":a.commit,"package":PACKAGE,"debug":True,
            "abi":"x86_64","app_sha256":app_hash,"test_sha256":test_hash,"rust_archive_sha256":native_hash,
            "rust_manifest_sha256":digest(bundle)},indent=2)+"\n")


def finalize(build_dir,run_dir,output,commit,guest_destroyed,job_passed):
    require(not output.exists() and not output.is_symlink(),"Publish path must not exist")
    output.parent.mkdir(parents=True,exist_ok=True)
    build={}
    live={}
    try:
        build=json.loads((build_dir/BUILD).read_text())
        live=json.loads((run_dir/LIVE).read_text())
    except (ValueError,OSError):pass
    if not isinstance(build,dict):build={}
    if not isinstance(live,dict):live={}
    valid_build=(build.get("commit")==commit and build.get("package")==PACKAGE and build.get("debug") is True and
                 build.get("abi")=="x86_64" and all(is_sha(build.get(k),64) for k in
                 ("app_sha256","test_sha256","rust_archive_sha256","rust_manifest_sha256")))
    stages=live.get("observed_stages")
    valid_prefix=isinstance(stages,list) and stages==list(STAGES[:len(stages)])
    stages=stages if valid_prefix else []
    valid_live=(valid_build and live.get("commit")==commit and live.get("result")=="success"
                and valid_prefix and stages==list(STAGES) and live.get("expected_stages")==list(STAGES)
                and live.get("device")=={"api":33,"abi":"x86_64","page_size":4096}
                and live.get("app_sha256")==build.get("app_sha256") and live.get("test_sha256")==build.get("test_sha256"))
    shots=live.get("screenshots",{})
    valid_shots=(isinstance(shots,dict) and set(shots)==set(SHOTS) and
                 all(is_sha(shots.get(n),64) and (run_dir/n).is_file() and not (run_dir/n).is_symlink() and png_screen_ok(run_dir/n) and
                     shots[n]==digest(run_dir/n) for n in SHOTS))
    passed=bool(valid_live and valid_shots and guest_destroyed and job_passed)
    # Export a fixed field whitelist; never propagate unknown fields or raw logs.
    clean={"commit":commit,"result":"success" if passed else "unavailable_or_failed",
           "expected_stages":list(STAGES),"observed_stages":stages if valid_build else [],
           "guest_destroyed":bool(guest_destroyed),"build_verified":bool(valid_build)}
    with tempfile.TemporaryDirectory(prefix=".test-dc-sanitized-",dir=output.parent) as temp:
        clean_dir=Path(temp)
        if valid_build:
            for k in ("app_sha256","test_sha256","rust_archive_sha256","rust_manifest_sha256"):
                clean[k]=build[k]
            (clean_dir/BUILD).write_text(json.dumps({k:build[k] for k in
               ("commit","package","debug","abi","app_sha256","test_sha256","rust_archive_sha256","rust_manifest_sha256")},indent=2)+"\n")
        if live.get("device")=={"api":33,"abi":"x86_64","page_size":4096}:clean["device"]=live["device"]
        if passed:
            # Raw screenshots cannot reach the upload path. Copy only after
            # all validations; check the private copy before atomic publication.
            for n in SHOTS:
                shutil.copyfile(run_dir/n,clean_dir/n)
                require(png_screen_ok(clean_dir/n) and digest(clean_dir/n)==shots[n],"Screenshot changed during sanitization")
            clean["screenshots"]={n:shots[n] for n in SHOTS}
        (clean_dir/LIVE).write_text(json.dumps(clean,indent=2)+"\n")
        publish(clean_dir,output,commit)
    return passed


def main():
    p=argparse.ArgumentParser(description=__doc__)
    sub=p.add_subparsers(dest="mode",required=True)
    pre=sub.add_parser("prepare")
    pre.add_argument("--aapt",required=True,type=Path);pre.add_argument("--input",required=True,type=Path)
    fin=sub.add_parser("finalize")
    fin.add_argument("--build-dir",required=True,type=Path);fin.add_argument("--run-dir",required=True,type=Path)
    fin.add_argument("--guest-destroyed",choices=("success","failure","skipped","cancelled"),required=True)
    fin.add_argument("--run-outcome",choices=("success","failure","skipped","cancelled"),required=True)
    for q in (pre,fin):
        q.add_argument("--commit",required=True);q.add_argument("--output",required=True,type=Path)
    a=p.parse_args()
    require(is_sha(a.commit,40),"full commit SHA required")
    if a.mode=="prepare":prepare(a)
    else:require(finalize(a.build_dir,a.run_dir,a.output,a.commit,a.guest_destroyed=="success",a.run_outcome=="success"),
                 "Live QA unavailable or failed; sanitized evidence recorded")


if __name__=="__main__":
    try:main()
    except AttestationError as exc:
        raise SystemExit("Exact-source live QA attestation failed: "+str(exc)) from None
    except (ValueError,OSError,subprocess.SubprocessError,zipfile.BadZipFile):
        raise SystemExit("Exact-source live QA evidence unavailable or failed")
