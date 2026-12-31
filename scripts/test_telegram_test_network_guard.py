import importlib.util
from pathlib import Path
import unittest
from telegram_test_network_guard import validate, expected, CHAIN, validate_adb, validate_nat, validate_proxy, validate_accounts_packages, validate_host_route, validate_host_redirection

spec=importlib.util.spec_from_file_location("live_runner",Path(__file__).with_name("run-test-network-chat.py"))
runner=importlib.util.module_from_spec(spec);spec.loader.exec_module(runner)


class TestNetworkGuardTest(unittest.TestCase):
    def rules(self, v6=False):
        return "\n".join(["-N "+CHAIN]+[" ".join(r) for r in expected(v6)])
    def validate(self,chain=None,output=None,forward=None,v6=False):
        return validate(chain or self.rules(v6),output or "-P OUTPUT DROP\n-A OUTPUT -j "+CHAIN,
                        forward or "-P FORWARD DROP\n-A FORWARD -j DROP",v6)
    def test_both_ip_families_fail_closed(self):
        self.validate();self.validate(v6=True)
        for bad in (self.rules().replace("149.154.175.40/32","149.154.175.50/32"),
                    self.rules().replace("149.154.175.40/32","149.154.175.0/24"),
                    self.rules().replace("--dport 443","--dport 80"),self.rules().replace("-j DROP","-j ACCEPT")):
            with self.assertRaises(ValueError):self.validate(chain=bad)
        with self.assertRaises(ValueError):self.validate(chain=self.rules(),v6=True)
        with self.assertRaises(ValueError):self.validate(output="-P OUTPUT ACCEPT\n-A OUTPUT -j "+CHAIN)
        with self.assertRaises(ValueError):self.validate(output="-P OUTPUT DROP\n-A OUTPUT -m conntrack --ctstate ESTABLISHED -j ACCEPT\n-A OUTPUT -j "+CHAIN)
        with self.assertRaises(ValueError):self.validate(forward="-P FORWARD DROP\n-A FORWARD -j ACCEPT")
    def test_no_loopback_no_adb_redirections(self):
        for v6 in (False,True):
            self.assertFalse(any("lo" in rule for rule in expected(v6)))
            with self.assertRaises(ValueError):
                self.validate(chain=self.rules(v6).replace("-N "+CHAIN,"-N "+CHAIN+"\n-A "+CHAIN+" -o lo -j ACCEPT"),v6=v6)
        validate_adb("emulator-5554","","","no active redirections\nOK")
        for forward,reverse,redir in (("emulator-5554 tcp:99 tcp:99","","OK"),
                                     ("","emulator-5554 tcp:99 tcp:99","OK"),
                                     ("","","tcp:8888:8888\nOK"),("","","unreadable")):
            with self.assertRaises(ValueError):validate_adb("emulator-5554",forward,reverse,redir)

    def test_nat_vpn_proxy_account_and_third_party_denials(self):
        base="-P OUTPUT ACCEPT\n-N netd_empty\n-A OUTPUT -j netd_empty"
        validate_nat(base)
        for action in ("DNAT","REDIRECT","MASQUERADE","SNAT","TPROXY"):
            with self.assertRaises(ValueError):validate_nat(base+"\n-A netd_empty -j "+action)
        args=(["null",":0"],"1: lo: <LOOPBACK>\n2: wlan0: <UP>","149.154.175.40 via 10.0.2.2 dev wlan0","NetworkAgentInfo WLAN Capabilities: NOT_VPN")
        validate_proxy(*args)
        for bad in ((["proxy.example"],*args[1:]),(args[0],args[1]+"\n3: tun0: <UP>",*args[2:]),
                    (args[0],args[1],args[2].replace("wlan0","tun0"),args[3]),(*args[:3],"NetworkAgentInfo VPN")):
            with self.assertRaises(ValueError):validate_proxy(*bad)
        validate_accounts_packages("Accounts: 0","")
        validate_accounts_packages("Accounts: 0","package:org.telegram.messenger.web",("org.telegram.messenger.web",))
        for acct,pkg in (("Accounts: 1",""),("unreadable",""),("Accounts: 0","package:third.party"),("Accounts: 0\nAccount {name=hidden}","")):
            with self.assertRaises(ValueError):validate_accounts_packages(acct,pkg)

    def test_host_route_and_redirection_fail_closed(self):
        validate_host_route("149.154.175.40 via 10.1.2.1 dev eth0 src 10.1.2.3")
        validate_host_redirection("-P OUTPUT ACCEPT","-P OUTPUT ACCEPT")
        for dev in ("tun0","br-123","docker0","wg0","lo"):
            with self.assertRaises(ValueError):validate_host_route("149.154.175.40 dev "+dev)
        for action in ("DNAT","REDIRECT","TPROXY","NETMAP"):
            with self.assertRaises(ValueError):validate_host_redirection("-P OUTPUT ACCEPT\n-A OUTPUT -j "+action,"-P OUTPUT ACCEPT")

    def test_only_complete_native_ack_sequence_passes(self):
        cls,method=runner.CLASS.split("#",1)
        text="\n".join("BANANA_LIVE_STAGE="+s for s in runner.STAGES)+f"\nINSTRUMENTATION_STATUS: class={cls}\nINSTRUMENTATION_STATUS: test={method}\nINSTRUMENTATION_STATUS: id=AndroidJUnitRunner\nINSTRUMENTATION_STATUS_CODE: 0\nOK (1 test)\nINSTRUMENTATION_CODE: -1\n"
        self.assertEqual(runner.result(text)["result"],"success")
        for bad in (text.replace("BANANA_LIVE_STAGE=LOGOUT_ACK",""),text.replace("OK (1 test)","OK (0 tests)"),
                    text+"FAILURES!!!",text.replace("BANANA_LIVE_STAGE=PIN_ACK","BANANA_LIVE_STAGE=PIN_ACK\nBANANA_LIVE_STAGE=PIN_ACK"),
                    text.replace("id=AndroidJUnitRunner","id=OtherRunner"),text.replace(method,"wrongTest"),
                    text.replace("INSTRUMENTATION_CODE: -1","INSTRUMENTATION_CODE: 0"),
                    text.replace("INSTRUMENTATION_STATUS_CODE: 0","INSTRUMENTATION_STATUS_CODE: 1"),
                    text+"INSTRUMENTATION_STATUS_CODE: -3\n"):

            self.assertEqual(runner.result(bad)["result"],"unavailable_or_failed")


if __name__=="__main__":unittest.main()
