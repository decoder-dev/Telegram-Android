#!/usr/bin/env python3
"""Explicitly isolated, opt-in live test DC runner. Never enable on user devices."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess

from telegram_test_network_guard import lock, verify, cmd, adb_shell, require, no_preexisting_identity, checkpoint
from android_qa_evidence import successful_tests, instrumentation_completed
from live_test_dc_evidence import apk_metadata, AttestationError

ROOT=Path(__file__).resolve().parents[1]
PACKAGE="org.telegram.messenger.web"
TEST_PACKAGE=PACKAGE+".test"
CLASS="org.telegram.banana.BananaLiveChatTest#newlyCreatedTestAccountOwnChatComposerReplyPinAndFile"
STAGES=("NEW_TEST_ACCOUNT","COMPOSER_SEND_ACK","REPLY_ACK","FILE_UPLOAD_ACK","FILE_REPLY_ACK","PIN_ACK","FILE_DOWNLOAD_BYTES","LOGOUT_ACK")
SHOTS=("own-chat-keyboard.png","own-chat-file-pin.png")


def digest(path):
    with path.open("rb") as handle:return hashlib.file_digest(handle,"sha256").hexdigest()


def result(raw):
    stages=re.findall(r"BANANA_LIVE_STAGE=([A-Z_]+)",raw)
    identity=tuple(CLASS.split("#",1))
    passed=(stages==list(STAGES) and re.findall(r"(?m)^(OK \(1 test\))[ \t\r]*$",raw)==["OK (1 test)"]
            and successful_tests(raw)==[identity] and instrumentation_completed(raw)
            and not re.search(r"FAILURES!!!|Process crashed|Instrumentation timed out|INSTRUMENTATION_FAILED|INSTRUMENTATION_ABORTED|INSTRUMENTATION_STATUS_CODE: -[1234]|AssumptionViolatedException",raw))
    return {"result":"success" if passed else "unavailable_or_failed",
            "observed_stages":[stage for stage in stages if stage in STAGES],
            "expected_stages":list(STAGES)}


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--serial",required=True)
    p.add_argument("--app",required=True,type=Path)
    p.add_argument("--test",required=True,type=Path)
    p.add_argument("--aapt",required=True,type=Path)
    p.add_argument("--output",required=True,type=Path)
    p.add_argument("--explicit-test-network-only",action="store_true")
    a=p.parse_args()
    require(a.explicit_test_network_only,"Explicit opt-in required")
    # Repeat full APK verification immediately before the network lock/install.
    # The verifier emits only fixed stage codes on malformed or wrong APKs.
    checkpoint("apk_reattest")
    try:
        apk_metadata(a.app,a.aapt,PACKAGE,True)
        apk_metadata(a.test,a.aapt,TEST_PACKAGE,False)
    except AttestationError as exc:
        raise SystemExit("Live runner APK attestation failed: "+str(exc)) from None
    require(not a.output.exists(),"Evidence output must not exist")
    a.output.mkdir(parents=True)
    manifest={"commit":subprocess.check_output(["git","rev-parse","HEAD"],cwd=ROOT,text=True).strip(),
              "app_sha256":digest(a.app),"test_sha256":digest(a.test),
              "result":"unavailable_or_failed","observed_stages":[]}
    locked=False
    try:
        lock(a.serial,ROOT/"TMessagesProj/jni/tgnet/ConnectionsManager.cpp")
        locked=True
        checkpoint("locked_device_metadata")
        device={"api":adb_shell(a.serial,"getprop","ro.build.version.sdk"),"abi":adb_shell(a.serial,"getprop","ro.product.cpu.abi"),"page_size":adb_shell(a.serial,"getconf","PAGE_SIZE")}
        require(device=={"api":"33","abi":"x86_64","page_size":"4096"},"Wrong dedicated test emulator API/ABI/page size")
        manifest["device"]={"api":33,"abi":"x86_64","page_size":4096}
        require(TEST_PACKAGE not in adb_shell(a.serial,"pm","list","packages"),"test APK already installed")
        # All guest egress now restricted to the three official test DC TCP endpoints.
        for apk, allowed in ((a.app,(PACKAGE,)),(a.test,(PACKAGE,TEST_PACKAGE))):
            checkpoint("install_app" if apk==a.app else "install_test")
            verify(a.serial)
            require("Success" in cmd(a.serial,"install","-t",str(apk.resolve())),"fresh APK installation failed")
            verify(a.serial)
            no_preexisting_identity(a.serial,allowed)
        verify(a.serial)
        no_preexisting_identity(a.serial,(PACKAGE,TEST_PACKAGE))
        # Never capture raw device logs, identities, codes, secrets, screenshots of auth flow.
        checkpoint("instrumentation_start")
        run=subprocess.run(["adb","-s",a.serial,"shell","am","instrument","-w","-r","-e","class",CLASS,
            "-e","banana_live_test_chat","YES",TEST_PACKAGE+"/androidx.test.runner.AndroidJUnitRunner"],
            capture_output=True,text=True,timeout=1800)
        checkpoint("instrumentation_complete")
        manifest.update(result(run.stdout))
        verify(a.serial)
        if run.returncode or manifest["result"]!="success":
            manifest["result"]="unavailable_or_failed"
            raise ValueError("Live test unavailable or failed; no successful acceptance claimed")
        checkpoint("synthetic_screenshots")
        for name in SHOTS:
            # Only two fixed screenshots taken AFTER ownership was established, in self chat.
            path=a.output/name
            cmd(a.serial,"pull","/sdcard/Android/data/"+PACKAGE+"/files/banana-test-chat/"+name,str(path))
            require(path.read_bytes().startswith(b"\x89PNG\r\n\x1a\n"),"Missing live synthetic screenshot")
        manifest["screenshots"]={name:digest(a.output/name) for name in SHOTS}
    except (ValueError, OSError, subprocess.SubprocessError):
        manifest["result"]="unavailable_or_failed"
        raise
    finally:
        if locked:
            # Keep network locked forever; destroy this disposable guest after this run.
            try:
                checkpoint("locked_cleanup")
                verify(a.serial)
                adb_shell(a.serial,"am","force-stop",PACKAGE)
                # Fresh installed QA package only; no selective deletion on personal devices.
                require("Success" in adb_shell(a.serial,"pm","clear",PACKAGE),"Disposable QA package cleanup failed")
                verify(a.serial)
            except (ValueError,OSError,subprocess.SubprocessError):
                manifest["result"]="unavailable_or_failed"
        if manifest["result"]!="success":
            manifest.pop("screenshots",None)
            for name in SHOTS:(a.output/name).unlink(missing_ok=True)
        (a.output/"live-chat-evidence.json").write_text(json.dumps(manifest,indent=2)+"\n")
    require(manifest["result"]=="success","Live QA cleanup or acceptance failed")


if __name__=="__main__":
    try:main()
    except (ValueError,OSError,subprocess.SubprocessError):raise SystemExit("Live test DC QA unavailable/failed; inspect sanitized evidence, never retry on production")
