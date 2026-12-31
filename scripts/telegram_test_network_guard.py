"""Fail-closed firewall contract for disposable official Telegram test DC QA."""
import ipaddress
import os
import re
import shlex
import subprocess
import time

DC4 = ("149.154.175.40", "149.154.167.40", "149.154.175.117")
CHAIN = "BANANA_TEST_ONLY"
PACKAGE = "org.telegram.messenger.web"


def cmd(serial, *args, timeout=120):
    p = subprocess.run(["adb", "-s", serial, *args], capture_output=True, text=True, timeout=timeout)
    if p.returncode:
        raise ValueError("Required emulator guard command failed")
    return p.stdout.strip()


def adb_shell(serial, *args, timeout=120):
    return cmd(serial, "shell", *args, timeout=timeout)


def expected(ipv6=False):
    rules = []
    # No IPv6 egress needed: even official test IPv6 is not allowed.
    if not ipv6:
        rules += [["-A", CHAIN, "-d", ip+"/32", "-p", "tcp", "-m", "tcp", "--dport", "443", "-j", "ACCEPT"] for ip in DC4]
    rules.append(["-A", CHAIN, "-j", "DROP"])
    return rules


def validate(chain_rules, output_rules, forward_rules, ipv6=False):
    def parse(s): return [shlex.split(line) for line in s.splitlines() if line.strip()]
    # iptables -S normalizes -d IP to /32; accept only exact singleton destinations.
    chain = parse(chain_rules)
    require(chain == [["-N",CHAIN]] + expected(ipv6), "wrong test-only allowlist")
    for chain_name, rules, target in (("OUTPUT",output_rules,CHAIN),("FORWARD",forward_rules,"DROP")):
        parsed = parse(rules)
        require(len(parsed)>=2 and parsed[0]==["-P",chain_name,"DROP"]
                and parsed[1]==["-A",chain_name,"-j",target],
                f"{chain_name} not default-deny or first rule not enforced")


def require(ok, message):
    if not ok: raise ValueError(message)


def validate_adb(serial, forward, reverse, redir):
    for line in forward.splitlines():
        fields=line.split()
        require(len(fields)==3 and fields[0]!=serial,"ADB forward exists or malformed listing")
    require(not reverse.strip(),"ADB reverse exists")
    require(redir.strip() in ("OK","no active redirections\nOK","No active redirections\nOK"),
            "Emulator console has a redirection or cannot verify")


def validate_nat(text):
    # Android netd installs empty chains and chain jumps. No transformation action
    # anywhere in the table (even currently unreachable) is permitted.
    lines=[shlex.split(x) for x in text.splitlines() if x.strip()]
    require(lines and any(x[:2]==["-P","OUTPUT"] for x in lines),"NAT table unreadable")
    chains={x[1] for x in lines if len(x)==2 and x[0]=="-N"}
    for line in lines:
        require(line[0] in ("-P","-N","-A"),"Unexpected NAT rule")
        if line[0]=="-A":
            targets=[line[k+1] for k,x in enumerate(line[:-1]) if x in ("-j","--jump","-g","--goto")]
            require(len(targets)==1 and targets[0] in chains|{"RETURN"},"NAT transformation or redirect exists")


def validate_proxy(values, links, route, connectivity):
    # Android's empty settings are either "null", an empty string or explicit off.
    allowed={"","null",":0","0","-1"}
    require(all(v.strip().lower() in allowed for v in values),"System HTTP proxy/PAC configured")
    require(bool(connectivity.strip()) and "NetworkAgentInfo" in connectivity,"Cannot read active guest networks")
    require(not any(re.search(r"(?i)\b(?:VPN|TRANSPORT_VPN)\b",line) for line in connectivity.splitlines() if "NetworkAgentInfo" in line), "Active VPN network")
    require(bool(links.strip()),"Cannot read guest interfaces")
    names=[]
    for line in links.splitlines():
        match=re.match(r"^\d+: ([^:@ ]+)",line)
        require(match is not None,"Unrecognized link listing")
        names.append(match.group(1))
    require(not any(re.match(r"(?i)^(tun|tap|wg|ppp|veth|br|ifb|vpn)",n) for n in names),
            "VPN/tunnel/host bridge present")
    require(re.search(r"\bdev (?:wlan0|eth0)\b",route) is not None and "linkdown" not in route,
            "Unexpected emulator route to test DC")


PROXY_SETTINGS=("http_proxy","global_http_proxy_host","global_http_proxy_port",
                "global_http_proxy_exclusion_list","global_proxy_pac_url","global_http_proxy_pac")


def validate_accounts_packages(accounts, packages, allowed=()):
    counts=re.findall(r"(?m)^\s*Accounts:\s*(\d+)\s*$",accounts)
    require(counts and all(n=="0" for n in counts) and not re.search(r"Account\s*\{",accounts),
            "Cannot establish no Android system accounts")
    lines=packages.splitlines()
    require(all(line.startswith("package:") and line.removeprefix("package:") in allowed for line in lines if line.strip()),
            "Unexpected third-party package")


def no_preexisting_identity(serial, allowed=()):
    validate_accounts_packages(adb_shell(serial,"dumpsys","account"),
                               adb_shell(serial,"pm","list","packages","-3"),allowed)


def guest_paths_safe(serial):
    checkpoint("guest_proxy_routes")
    values=[adb_shell(serial,"settings","get","global",key) for key in PROXY_SETTINGS]
    routes=[adb_shell(serial,"ip","route","get",ip) for ip in DC4]
    links=adb_shell(serial,"ip","-o","link","show")
    connectivity=adb_shell(serial,"dumpsys","connectivity")
    for route in routes:validate_proxy(values,links,route,connectivity)
    checkpoint("guest_firewall_redirections")
    for tool in ("iptables","ip6tables"):
        validate_nat(adb_shell(serial,tool,"-w","-t","nat","-S"))
        # TPROXY can rewrite an apparently valid endpoint without a NAT-table redirect.
        mangle=adb_shell(serial,tool,"-w","-t","mangle","-S")
        require(mangle.startswith("-P ") and not re.search(r"(?i)\b(TPROXY|DNAT|SNAT|REDIRECT|NETMAP|MASQUERADE)\b",mangle),
                "Guest mangle table redirect or unreadable")


def host_command(*args):
    p=subprocess.run(args,capture_output=True,text=True,timeout=30)
    require(p.returncode==0,"Host routing/firewall state unavailable")
    return p.stdout.strip()


def validate_host_route(route):
    match=re.search(r"\bdev ([^ ]+)",route)
    require(match is not None and not re.match(r"(?i)^(lo|tun|tap|wg|ppp|veth|br|ifb|vpn|docker|virbr|ipsec|xfrm)",match.group(1)),
            "Host route uses a tunnel/bridge or is unreadable")


def validate_host_redirection(nat,mangle):
    # Ordinary source NAT is not a destination redirect. Host Docker/virt
    # redirections, transparent proxies and destination NAT are prohibited.
    require(nat.startswith("-P ") and mangle.startswith("-P "),"Host tables unreadable")
    require(not re.search(r"(?i)\b(DNAT|REDIRECT|TPROXY|NETMAP)\b",nat+"\n"+mangle),
            "Host destination NAT/redirect detected")


def host_paths_safe(serial):
    checkpoint("host_adb_redirections")
    validate_adb(serial,cmd(serial,"forward","--list"),cmd(serial,"reverse","--list"),cmd(serial,"emu","redir","list"))
    checkpoint("host_proxy_routes")
    require(not any(os.environ.get(k) for k in ("http_proxy","https_proxy","all_proxy","HTTP_PROXY","HTTPS_PROXY","ALL_PROXY")),
            "Host proxy environment configured")
    for ip in DC4:validate_host_route(host_command("ip","route","get",ip))
    checkpoint("host_firewall_redirections")
    for tool in ("iptables","ip6tables"):
        validate_host_redirection(host_command("sudo","-n",tool,"-w","-t","nat","-S"),
                                  host_command("sudo","-n",tool,"-w","-t","mangle","-S"))
    # A stock emulator uses its own standard virtual NAT. Refuse arbitrary QEMU
    # network overrides or host HTTP proxy. Read process command line privately.
    checkpoint("host_emulator_process")
    found=[]
    for entry in __import__("pathlib").Path("/proc").iterdir():
        if not entry.name.isdecimal():continue
        try:args=(entry/"cmdline").read_bytes().split(b"\0")
        except (OSError,PermissionError):continue
        if not args or not re.search(rb"(?:^|/)(?:qemu-system-[^/]+|emulator)$",args[0]):continue
        found.append(args)
    require(len(found)==1,"Cannot prove exactly one ordinary emulator process")
    for arg in found[0]:
        require(not re.match(rb"^-(?:http-proxy|netdev|nic|net|qemu|redir|port-forward)(?:=|$)",arg),
                "Explicit emulator proxy/network/bridge override present")


def checkpoint(stage):
    # Only literal call-site stage names, never command outputs or exception text.
    print("LIVE_GUARD_STAGE="+stage, flush=True)


def verify(serial):
    checkpoint("verify_host")
    host_paths_safe(serial)
    checkpoint("verify_guest_paths")
    guest_paths_safe(serial)
    checkpoint("verify_firewall")
    for ipv6, tool in ((False,"iptables"), (True,"ip6tables")):
        validate(adb_shell(serial,tool,"-w","-S",CHAIN),
                 adb_shell(serial,tool,"-w","-S","OUTPUT"),
                 adb_shell(serial,tool,"-w","-S","FORWARD"),ipv6)


def root_ready(serial):
    checkpoint("adb_root_request")
    cmd(serial,"root",timeout=15)
    checkpoint("adb_root_ready")
    deadline=time.monotonic()+60
    while time.monotonic()<deadline:
        try:
            # wait-for-device alone does not prove the restarted adbd accepts shell.
            cmd(serial,"wait-for-device",timeout=5)
            if (adb_shell(serial,"id","-u",timeout=5)=="0"
                    and adb_shell(serial,"getprop","ro.kernel.qemu",timeout=5)=="1"
                    and adb_shell(serial,"getprop","ro.hardware",timeout=5) in ("ranchu","goldfish")):
                return
        except (ValueError,OSError,subprocess.SubprocessError):
            pass
        time.sleep(1)
    raise ValueError("Root emulator transport did not become ready")


def lock(serial, source):
    checkpoint("fresh_emulator")
    require(serial.startswith("emulator-") and serial.removeprefix("emulator-").isdigit(),"only emulator serial")
    require(adb_shell(serial,"getprop","ro.kernel.qemu")=="1","not disposable emulator")
    require(adb_shell(serial,"getprop","ro.hardware") in ("ranchu","goldfish"),"unexpected hardware")
    # Cross-check exact source's official test block and absence from production block.
    checkpoint("pinned_test_addresses")
    data=source.read_text()
    part=data.split("void ConnectionsManager::initDatacenters",1)[-1]
    before, sep, after=part.partition("if (!testBackend)")
    require(sep and "} else {" in after, "cannot identify pinned native test addresses")
    prod,test=after.split("} else {",1)
    test=test.split("\n}\n",1)[0]
    for ip in DC4:
        require(ipaddress.ip_address(ip).version==4 and f'"{ip}", 443' in test and f'"{ip}"' not in prod,
                "pinned test/production address overlap or missing")
    checkpoint("fresh_packages")
    require(not any(line.startswith("package:org.telegram.") for line in adb_shell(serial,"pm","list","packages").splitlines()),"Telegram package already installed; refuse non-fresh emulator")
    root_ready(serial)
    checkpoint("host_paths")
    host_paths_safe(serial)
    checkpoint("guest_paths")
    guest_paths_safe(serial)
    checkpoint("fresh_identity")
    no_preexisting_identity(serial)
    # Never unlock: on partial error leave the device denied until it is destroyed.
    checkpoint("default_deny")
    for tool in ("iptables","ip6tables"):
        adb_shell(serial,tool,"-w","-P","OUTPUT","DROP")
        adb_shell(serial,tool,"-w","-P","FORWARD","DROP")
        adb_shell(serial,tool,"-w","-I","OUTPUT","1","-j","DROP")
        adb_shell(serial,tool,"-w","-I","FORWARD","1","-j","DROP")
    checkpoint("test_only_allowlist")
    for ipv6,tool in ((False,"iptables"),(True,"ip6tables")):
        adb_shell(serial,tool,"-w","-N",CHAIN)
        for rule in expected(ipv6): adb_shell(serial,tool,"-w",*rule)
        # Earlier temporary DROP remains below this jump; no established-socket bypass.
        adb_shell(serial,tool,"-w","-I","OUTPUT","1","-j",CHAIN)
    verify(serial)
    checkpoint("locked_verified")
