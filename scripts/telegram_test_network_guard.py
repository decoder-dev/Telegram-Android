"""Fail-closed firewall contract for disposable official Telegram test DC QA."""
import ipaddress
import shlex
import subprocess

DC4 = ("149.154.175.40", "149.154.167.40", "149.154.175.117")
CHAIN = "BANANA_TEST_ONLY"
PACKAGE = "org.telegram.messenger.web"


def cmd(serial, *args):
    p = subprocess.run(["adb", "-s", serial, *args], capture_output=True, text=True, timeout=120)
    if p.returncode:
        raise ValueError("Required emulator guard command failed")
    return p.stdout.strip()


def adb_shell(serial, *args):
    return cmd(serial, "shell", *args)


def expected(ipv6=False):
    rules = [["-A", CHAIN, "-o", "lo", "-j", "ACCEPT"]]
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


def verify(serial):
    for ipv6, tool in ((False,"iptables"), (True,"ip6tables")):
        validate(adb_shell(serial,tool,"-w","-S",CHAIN),
                 adb_shell(serial,tool,"-w","-S","OUTPUT"),
                 adb_shell(serial,tool,"-w","-S","FORWARD"),ipv6)


def lock(serial, source):
    require(serial.startswith("emulator-") and serial.removeprefix("emulator-").isdigit(),"only emulator serial")
    require(adb_shell(serial,"getprop","ro.kernel.qemu")=="1","not disposable emulator")
    require(adb_shell(serial,"getprop","ro.hardware") in ("ranchu","goldfish"),"unexpected hardware")
    # Cross-check exact source's official test block and absence from production block.
    data=source.read_text()
    part=data.split("void ConnectionsManager::initDatacenters",1)[-1]
    before, sep, after=part.partition("if (!testBackend)")
    require(sep and "} else {" in after, "cannot identify pinned native test addresses")
    prod,test=after.split("} else {",1)
    test=test.split("\n}\n",1)[0]
    for ip in DC4:
        require(ipaddress.ip_address(ip).version==4 and f'"{ip}", 443' in test and f'"{ip}"' not in prod,
                "pinned test/production address overlap or missing")
    require(not any(line.startswith("package:org.telegram.") for line in adb_shell(serial,"pm","list","packages").splitlines()),"Telegram package already installed; refuse non-fresh emulator")
    cmd(serial,"root");cmd(serial,"wait-for-device")
    require(adb_shell(serial,"id","-u")=="0","adbd root required")
    # Never unlock: on partial error leave the device denied until it is destroyed.
    for tool in ("iptables","ip6tables"):
        adb_shell(serial,tool,"-w","-P","OUTPUT","DROP")
        adb_shell(serial,tool,"-w","-P","FORWARD","DROP")
        adb_shell(serial,tool,"-w","-I","OUTPUT","1","-j","DROP")
        adb_shell(serial,tool,"-w","-I","FORWARD","1","-j","DROP")
    for ipv6,tool in ((False,"iptables"),(True,"ip6tables")):
        adb_shell(serial,tool,"-w","-N",CHAIN)
        for rule in expected(ipv6): adb_shell(serial,tool,"-w",*rule)
        # Earlier temporary DROP remains below this jump; no established-socket bypass.
        adb_shell(serial,tool,"-w","-I","OUTPUT","1","-j",CHAIN)
    verify(serial)
