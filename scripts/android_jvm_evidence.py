#!/usr/bin/env python3
"""Verify actual Gradle JUnit XML; export minimal safe XML and exact-source manifest."""
import argparse
import hashlib
import json
import re
import xml.etree.ElementTree as ET
from pathlib import Path

REQUIRED = {(cls, name) for cls, methods in json.loads(Path(__file__).with_name("android_jvm_required.json").read_text()).items() for name in methods}
HEX40 = re.compile(r"[a-f0-9]{40}")


def digest(path):
    with Path(path).open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()


def inspect(directory):
    seen=set()
    issues=[]
    reports=[]
    files=sorted(directory.glob("TEST-*.xml"))
    if not files: issues.append("no actual Gradle JUnit XML reports")
    for path in files:
        try:
            suite=ET.parse(path).getroot()
            if suite.tag!="testsuite":raise ValueError("invalid testsuite")
            cases=suite.findall("testcase")
            if int(suite.attrib["tests"])!=len(cases):raise ValueError("test count does not match cases")
            if any(int(suite.attrib.get(k,"0")) for k in ("failures","errors","skipped")):
                issues.append(f"{path.name}: test failures/errors/skips reported")
            safe=ET.Element("testsuite",{"name":suite.attrib.get("name",""),"tests":str(len(cases)),
                                        "failures":"0","errors":"0","skipped":"0"})
            for case in cases:
                key=(case.attrib.get("classname",""),case.attrib.get("name",""))
                if not all(key):raise ValueError("unnamed case")
                if key in seen:issues.append("duplicate JVM testcase "+repr(key))
                seen.add(key)
                if any(case.find(k) is not None for k in ("failure","error","skipped")):
                    issues.append("failed/skipped JVM testcase "+repr(key))
                # Exclude properties, stdout/err and any exception text; test names are fixed source
                # identifiers, never account data/credentials. Preserve actual class+method identity.
                ET.SubElement(safe,"testcase",{"classname":key[0],"name":key[1],"time":case.attrib.get("time","0")})
            reports.append((path.name,digest(path),safe))
        except (OSError,ValueError,KeyError,ET.ParseError) as exc:
            issues.append(f"{path.name}: {type(exc).__name__}")
    omitted=REQUIRED-seen
    if omitted:issues.append("required JVM cases not executed: "+", ".join(cls+"#"+name for cls,name in sorted(omitted)))
    return issues,seen,reports


def export(directory, output, commit):
    issues,seen,reports=inspect(directory)
    if issues:return issues,len(seen)
    if output.exists() and any(output.iterdir()):return ["output directory is not empty"],len(seen)
    output.mkdir(parents=True,exist_ok=True)
    entries={}
    for name,raw_sha,safe in reports:
        target=output/name
        ET.ElementTree(safe).write(target,encoding="utf-8",xml_declaration=True)
        entries[name]={"original_sha256":raw_sha,"sanitized_sha256":digest(target)}
    (output/"manifest.json").write_text(json.dumps({"commit":commit,"required":len(REQUIRED),"passed":len(seen),"reports":entries},indent=2)+"\n")
    return [],len(seen)


def verify_export(directory,commit):
    issues,seen,_=inspect(directory)
    try:
        m=json.loads((directory/"manifest.json").read_text())
        if m.get("commit")!=commit:issues.append("JVM source commit mismatch")
        if m.get("required")!=len(REQUIRED) or m.get("passed")!=len(seen):issues.append("JVM count manifest mismatch")
        entries=m["reports"]
        actual={p.name for p in directory.glob("TEST-*.xml")}
        if set(entries)!=actual:issues.append("JVM report inventory mismatch")
        for name in sorted(set(entries)&actual):
            entry=entries[name]
            if not re.fullmatch("[a-f0-9]{64}",str(entry.get("original_sha256",""))) or entry.get("sanitized_sha256")!=digest(directory/name):
                issues.append("JVM report digest mismatch: "+name)
    except (OSError,ValueError,KeyError,TypeError,AttributeError):
        issues.append("invalid JVM evidence manifest")
    return issues,len(seen)


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("directory",type=Path)
    p.add_argument("--output",type=Path,help="write sanitized evidence from raw Gradle reports; omit for independent verification")
    p.add_argument("--commit",required=True)
    a=p.parse_args()
    if not HEX40.fullmatch(a.commit):p.error("full source SHA required")
    issues,count=export(a.directory,a.output,a.commit) if a.output else verify_export(a.directory,a.commit)
    print(json.dumps({"commit":a.commit,"required":len(REQUIRED),"actual_passed":count,"issues":issues},indent=2))
    return int(bool(issues))


if __name__=="__main__":
    raise SystemExit(main())
