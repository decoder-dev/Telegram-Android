#!/usr/bin/env python3
"""Independent, fail-closed offline Android QA evidence validation."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import struct
import zlib

THEMES = ("Classic White", "Banana Cream", "Banana Graphite", "Classic Black")
VARIANTS = {f"{lang}:{i}" for lang in ("en", "ru") for i in range(4)}
REQUIRED_NEW_TESTS = {
    "extrasCellsRespectLargeSystemFontWithoutClipping",
    "staleAccountCannotExportSessionOrDeliverTranslation",
    "officialDatabase186MigratesTo188WithoutLosingMessagesOrAccounts",
    "officialMessageStylePickerPersistsAndIsAccessibleInEveryPalette",
    "officialProtectedSecurityCodeScreenRetainsFlagSecureUntilExit",
    "officialAgentSettingsAndRecentModelsStayScopedWithoutProviderRequests",
    "documentAccessibilityTypeUsesOriginalExtensionOrMimeFallback",
    "documentMetadataStaysOneLineAndWithinTransferReserve",
    "joinedDocumentMediaShapeHasGlassRimOnlyWhenEnabled",
    "productionDocumentReplyAndBusinessTargetsRenderInEveryPalette",
}
SIGNATURE_TEST_IDS = {
    ("org.telegram.banana.BananaGlassBackdropTest", "documentAccessibilityTypeUsesOriginalExtensionOrMimeFallback"),
    ("org.telegram.banana.BananaGlassBackdropTest", "documentMetadataStaysOneLineAndWithinTransferReserve"),
    ("org.telegram.banana.BananaGlassBackdropTest", "joinedDocumentMediaShapeHasGlassRimOnlyWhenEnabled"),
    ("org.telegram.banana.DialogSignatureFixtureTest", "productionDocumentReplyAndBusinessTargetsRenderInEveryPalette"),
}
REMAINDER_TEST_COUNT = 109
DISTINCT_TEST_COUNT = 111
SUFFIXES = ("", "-before", "-bottom", "-history", "-story-prompt",
            "-duress-passcode-state", "-message-menu-editor", "-values-top", "-values-bottom",
            "-glass-highlights-dialog", "-equalizer-band-dialog", "-voice-preset-dialog",
            "-glass-preview", "-glass-preview-split", "-filters", "-filter-editor", "-filter-preview",
            "-filter-selection-scope", "-filter-selection-draft", "-filter-import-preview",
            "-filter-export", "-filter-source-error")
REQUIRED = ({lang+"-"+theme+suffix+".png" for lang in ("en","ru") for theme in THEMES
             for suffix in SUFFIXES + tuple(f"-section-{i}-{pos}" for i in range(9) for pos in ("top","bottom"))}
            | {"local-photo-0.png","local-photo-1.png","attachment-caption-above.png","attachment-crop-editor.png",
               "automatic-proxy-hidden-list.png","en-bookmarks.png","ru-bookmarks.png"}
            | {f"live-palette-{theme}.png" for theme in THEMES}
            | {f"official135-{lang}-{theme}-style-{style}.png" for lang in ("en","ru") for theme in THEMES for style in ("plain","bubbles")}
            | {f"signature-{theme}.png" for theme in THEMES})
VARIANT_TESTS = {"settingsRenderAndToggleIndependentlyForEachAccount",
                 "officialMessageStylePickerPersistsAndIsAccessibleInEveryPalette"}
VARIANT_TEST_IDS = {
    ("org.telegram.banana.BananaSmokeTest", "settingsRenderAndToggleIndependentlyForEachAccount"),
    ("org.telegram.banana.Official135FeatureTest", "officialMessageStylePickerPersistsAndIsAccessibleInEveryPalette"),
}


def successful_tests(log):
    """AndroidJUnitRunner raw success status records, not starts or phase messages."""
    chunks = re.split(r"^INSTRUMENTATION_STATUS_CODE: (-?\d+)\s*$", log, flags=re.M)
    tests = []
    for body, code in zip(chunks[::2], chunks[1::2]):
        if code != "0":
            continue
        classes = re.findall(r"^INSTRUMENTATION_STATUS: class=([^\r\n]+)$", body, flags=re.M)
        names = re.findall(r"^INSTRUMENTATION_STATUS: test=([^\r\n]+)$", body, flags=re.M)
        runners = re.findall(r"^INSTRUMENTATION_STATUS: id=([^\r\n]+)$", body, flags=re.M)
        if len(classes) != 1 or len(names) != 1 or runners != ["AndroidJUnitRunner"]:
            # A success without an exact identity is not executable test evidence.
            return []
        tests.append((classes[0].strip(), names[0].strip()))
    return tests



def instrumentation_completed(log):
    """One actual Android instrumentation terminal success result per shard."""
    return re.findall(r"^INSTRUMENTATION_CODE: (-?\d+)\s*$", log, flags=re.M) == ["-1"]


VOICE_TEST_ID = ("org.telegram.banana.OfflineVoiceTest", "decodesOpusAndRecognizesOfflineWithoutAnAccount")


def voice_passed(log):
    return (instrumentation_completed(log) and successful_tests(log) == [VOICE_TEST_ID]
            and re.findall(r"OK \((\d+) tests?\)", log) == ["1"]
            and not any(marker in log for marker in ("FAILURES!!!", "Process crashed", "Instrumentation timed out",
                "INSTRUMENTATION_FAILED", "INSTRUMENTATION_ABORTED", "INSTRUMENTATION_STATUS_CODE: -2",
                "INSTRUMENTATION_STATUS_CODE: -3", "INSTRUMENTATION_STATUS_CODE: -4", "AssumptionViolatedException")))


def sha256(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f,"sha256").hexdigest()


def png_ok(path):
    # Validate actual PNG chunk boundaries and CRCs, not only file extension.
    try:
        with path.open("rb") as f:
            if f.read(8) != b"\x89PNG\r\n\x1a\n":
                return False
            first = True
            data = False
            while header := f.read(8):
                if len(header) != 8:
                    return False
                size, kind = struct.unpack(">I4s",header)
                if size > 64*1024*1024:
                    return False
                chunk = f.read(size)
                crc = f.read(4)
                if len(chunk)!=size or len(crc)!=4 or zlib.crc32(kind+chunk)!=struct.unpack(">I",crc)[0]:
                    return False
                if first:
                    if kind!=b"IHDR" or size!=13 or not all(struct.unpack(">II",chunk[:8])):
                        return False
                    first = False
                if kind==b"IDAT":
                    data=True
                if kind==b"IEND":
                    return size==0 and data and not f.read(1)
    except (OSError, ValueError, struct.error):
        pass
    return False


def verify(root, commit, api, *, require_clean=True):
    issues=[]
    def read(name):
        try: return (root/name).read_text()
        except OSError:
            issues.append(f"missing {name}")
            return ""
    def doc(name):
        try: return json.loads(read(name))
        except ValueError:
            issues.append(f"invalid JSON {name}")
            return {}
    provenance=doc("provenance.json")
    device=doc("device-info.json")
    if not isinstance(provenance,dict) or provenance.get("commit")!=commit:
        issues.append("source commit mismatch")
    else:
        for field in ("app_sha256","test_sha256"):
            if not re.fullmatch(r"[a-f0-9]{64}",str(provenance.get(field,""))):
                issues.append("missing actual APK digest: "+field)
        if provenance.get("app_sha256")==provenance.get("test_sha256"):
            issues.append("app and instrumentation APK digests must differ")
    if not isinstance(device,dict) or device.get("api")!=api or device.get("page_size")!=4096:
        issues.append("actual emulator API/page size mismatch")
    log=read("instrumentation.log")
    if require_clean and ("[retry:" in log or (root/"instrumentation-attempt1.log").exists()):
        issues.append("smoke suite required a retry; release requires clean rerun or independent diagnosis")
    if any(marker in log for marker in ("FAILURES!!!", "Process crashed", "Instrumentation timed out",
                                        "INSTRUMENTATION_FAILED", "INSTRUMENTATION_ABORTED",
                                        "INSTRUMENTATION_STATUS_CODE: -2", "INSTRUMENTATION_STATUS_CODE: -3",
                                        "INSTRUMENTATION_STATUS_CODE: -4", "AssumptionViolatedException")):
        issues.append("instrumentation reported failure")
    # Every API runs the same eight isolated settings/style shards plus the
    # remainder. Count actual successful class+method identities, never merely
    # aggregate OK totals or phase markers.
    chunks=re.split(r"^--- (settings [a-z]+:\d+|remaining tests) ---\s*$",log,flags=re.M)
    observed=[]
    all_distinct=set()
    for name,part in zip(chunks[1::2],chunks[2::2]):
        totals=re.findall(r"OK \((\d+) tests?\)",part)
        required=REMAINDER_TEST_COUNT if name=="remaining tests" else 2
        passed=successful_tests(part)
        unique=set(passed)
        if (not instrumentation_completed(part) or len(totals)!=1 or int(totals[0])!=required or
                len(passed)!=required or len(unique)!=required):
            issues.append(f"incomplete or duplicate instrumentation result: {name}")
        if name.startswith("settings "):
            if unique!=VARIANT_TEST_IDS:
                issues.append(f"missing actual variant settings/style tests: {name}")
        elif unique & VARIANT_TEST_IDS:
            issues.append("variant tests repeated in remaining tests")
        all_distinct.update(unique)
        observed.append(name)
    expected={"settings "+variant for variant in VARIANTS}|{"remaining tests"}
    if len(observed)!=len(expected) or set(observed)!=expected:
        issues.append("missing or duplicate theme/locale or remaining test result")
    if len(all_distinct)!=DISTINCT_TEST_COUNT:
        issues.append(f"expected exactly {DISTINCT_TEST_COUNT} distinct successful native test identities")
    if SIGNATURE_TEST_IDS - all_distinct:
        issues.append("missing exact dialog signature native identities: "+
                      ", ".join(cls+"#"+name for cls,name in sorted(SIGNATURE_TEST_IDS-all_distinct)))
    actual_test_names = {name for _, name in all_distinct}
    if REQUIRED_NEW_TESTS - actual_test_names:
        issues.append("new required runtime regressions not observed: "+
                      ", ".join(sorted(REQUIRED_NEW_TESTS-actual_test_names)))
    voice=read("offline-voice.log")
    if not voice_passed(voice):
        issues.append("offline voice decoding/recognition absent or failed")
    images=list((root/"screens").rglob("*.png"))
    names={p.name for p in images}
    if len(names)!=len(images):
        issues.append("duplicate screenshot filenames")
    missing=REQUIRED-names
    if missing: issues.append("missing screenshots: "+", ".join(sorted(missing)))
    invalid=[str(p.relative_to(root)) for p in images if not png_ok(p)]
    if invalid: issues.append("invalid PNG: "+", ".join(invalid))
    return issues, len(images)


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("directory",type=Path)
    p.add_argument("--commit",required=True)
    p.add_argument("--api",required=True,type=int,choices=(33,34,35,36))
    a=p.parse_args()
    if not re.fullmatch(r"[a-f0-9]{40}",a.commit): p.error("full source SHA required")
    issues, count=verify(a.directory,a.commit,a.api)
    print(json.dumps({"commit":a.commit,"api":a.api,"required_screens":len(REQUIRED),"actual_screens":count,"issues":issues},indent=2))
    return int(bool(issues))


if __name__=="__main__":
    raise SystemExit(main())
