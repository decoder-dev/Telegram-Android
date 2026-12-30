import importlib.util
from pathlib import Path
import unittest
from telegram_test_network_guard import validate, expected, CHAIN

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
    def test_only_complete_native_ack_sequence_passes(self):
        text="\n".join("BANANA_LIVE_STAGE="+s for s in runner.STAGES)+"\nOK (1 test)\n"
        self.assertEqual(runner.result(text)["result"],"success")
        for bad in (text.replace("BANANA_LIVE_STAGE=LOGOUT_ACK",""),text.replace("OK (1 test)","OK (0 tests)"),
                    text+"FAILURES!!!",text.replace("BANANA_LIVE_STAGE=PIN_ACK","BANANA_LIVE_STAGE=PIN_ACK\nBANANA_LIVE_STAGE=PIN_ACK")):
            self.assertEqual(runner.result(bad)["result"],"unavailable_or_failed")


if __name__=="__main__":unittest.main()
