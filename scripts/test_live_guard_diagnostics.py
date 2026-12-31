import contextlib
import io
import subprocess
import unittest
from unittest.mock import patch
import telegram_test_network_guard as guard


class GuardDiagnosticsTest(unittest.TestCase):
    def test_fixed_command_categories_never_emit_private_input(self):
        secret="private-credential-or-address"
        examples=(("Network is unreachable","route_unreachable"),("Operation not permitted","permission_denied"),
                  ("device offline","transport_offline"),("unknown option","unsupported_command"),
                  ("unexpected","nonzero_exit"))
        for message,category in examples:
            with patch.object(guard.subprocess,"run",return_value=subprocess.CompletedProcess([],1,secret,message+secret)),contextlib.redirect_stdout(io.StringIO()) as out:
                with self.assertRaises(guard.GuardCommandError):
                    guard.guest_read("emulator-5554","guest_read_route_1","ip","route","get","private")
                self.assertEqual(out.getvalue(),"LIVE_GUARD_STAGE=guest_read_route_1\nLIVE_GUARD_COMMAND_FAILURE="+category+"\n")
                self.assertNotIn(secret,out.getvalue())

    def test_guest_path_rejection_reason_is_fixed(self):
        base=(["null"],"1: lo: <LOOPBACK>\n2: wlan0: <UP>","149.154.175.40 via 10.0.2.2 dev wlan0","NetworkAgentInfo WLAN Capabilities: NOT_VPN")
        guard.validate_proxy(*base)
        cases=((["private-proxy"],*base[1:],"guest_proxy_configured"),
               (base[0],"private-lines",*base[2:],"guest_link_format"),
               (*base[:2],"private-route dev tun0",base[3],"guest_route_interface"),
               (*base[:3],"NetworkAgentInfo VPN private","guest_vpn_detected"))
        for *args,category in cases:
            with contextlib.redirect_stdout(io.StringIO()) as out:
                with self.assertRaises(ValueError):
                    guard.validate_proxy(*args)
                self.assertEqual(out.getvalue(),"LIVE_GUARD_FAILURE="+category+"\n")

    def test_read_failure_stops_before_further_checks(self):
        with patch.object(guard,"adb_shell",side_effect=["null"]*6+[guard.GuardCommandError("route_unreachable")]) as shell,contextlib.redirect_stdout(io.StringIO()) as out:
            with self.assertRaises(ValueError):guard.guest_paths_safe("emulator-5554")
            self.assertEqual(shell.call_count,7)
            self.assertTrue(out.getvalue().endswith("LIVE_GUARD_STAGE=guest_read_route_1\nLIVE_GUARD_COMMAND_FAILURE=route_unreachable\n"))
            self.assertNotIn("guest_firewall_redirections",out.getvalue())
