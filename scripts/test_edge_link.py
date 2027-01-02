import argparse
import ssl
import unittest
from unittest.mock import call, patch

import edge_link as edge


class EdgeLinkTest(unittest.TestCase):
    def test_only_private_destinations(self):
        for ip in ("10.0.0.4", "172.16.0.5", "172.31.0.6", "192.168.3.2"):
            self.assertEqual(edge.private_ip(ip), ip)
        for ip in ("172.32.0.1", "127.0.0.1", "169.254.1.1", "8.8.8.8", "--help", "::1"):
            with self.assertRaises((ValueError, argparse.ArgumentTypeError)):
                edge.private_ip(ip)

    @patch.object(edge.http.client, "HTTPSConnection")
    def test_online_edge_with_expired_login(self, connection):
        client = connection.return_value
        response = client.getresponse.return_value
        response.status = 200
        response.read.return_value = b'{"mode":"edge","status":"ok"}'
        response.getheader.return_value = "authentication"
        with self.assertRaisesRegex(ConnectionError, "accesso Google"):
            edge.check_health(18443, None)
        client.close.assert_called_once()

    @patch.object(edge, "adb")
    def test_reconnect_explicit_ip(self, adb):
        adb.side_effect = ["List of devices attached", "connected", "my-phone", "package:/base.apk"]
        self.assertEqual(edge.connect("10.0.0.42", "my-phone"), ("10.0.0.42:5555", "my-phone"))
        adb.assert_any_call("connect", "10.0.0.42:5555")

    @patch.object(edge, "adb")
    def test_refuse_another_handset(self, adb):
        adb.side_effect = ["10.0.0.42:5555 device", "different"]
        with self.assertRaises(ValueError):
            edge.connect("10.0.0.42", "my-phone")
        self.assertEqual(adb.call_count, 2)

    @patch.object(edge, "adb")
    def test_usb_without_app(self, adb):
        adb.side_effect = ["usb1", "my-phone", ""]
        with self.assertRaises(ValueError):
            edge.connect(None, None)
        self.assertEqual(adb.call_args_list[0], call("-d", "get-serialno"))

    @patch.object(edge, "adb", return_value="host-1 tcp:18443 tcp:18800")
    def test_foreign_mapping(self, adb):
        with self.assertRaises(ValueError):
            edge.link("phone", None)
        adb.assert_called_once_with("-s", "phone", "reverse", "--list")

    @patch.object(edge, "check_health")
    @patch.object(edge, "adb")
    def test_keep_existing_reverse_and_cleanup_on_tls_error(self, adb, health):
        adb.side_effect = ["host-2 tcp:18443 tcp:18443", "45678", ""]
        health.side_effect = ssl.SSLCertVerificationError()
        with self.assertRaises(ssl.SSLCertVerificationError):
            edge.link("phone", None)
        self.assertEqual(adb.call_args_list[-1], call("-s", "phone", "forward", "--remove", "tcp:45678"))

    @patch.object(edge, "check_health")
    @patch.object(edge, "adb")
    def test_new_reverse(self, adb, health):
        adb.side_effect = ["host-3 tcp:8000 tcp:18800", "", "45777", ""]
        edge.link("phone", None)
        adb.assert_any_call("-s", "phone", "reverse", "--no-rebind", "tcp:18443", "tcp:18443")
        health.assert_called_once_with(45777, None)
        self.assertEqual(adb.call_args_list[-1], call("-s", "phone", "forward", "--remove", "tcp:45777"))


if __name__ == "__main__":
    unittest.main()
