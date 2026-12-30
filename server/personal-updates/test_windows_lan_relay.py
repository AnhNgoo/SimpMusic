import asyncio
import ipaddress
import unittest
from unittest.mock import patch

from windows_lan_relay import WifiLink, choose_wifi, relay_client, run


def link(address, prefix=24, profile="Private", medium=9):
    return {"address": address, "prefix": prefix, "profile": profile, "medium": medium}


class WifiSelectionTest(unittest.TestCase):
    def test_follows_the_current_wifi_address(self):
        for address in ("192.168.1.73", "10.45.3.11"):
            selected = choose_wifi([link("172.19.2.8", medium=14), link(address)], False)
            self.assertEqual(selected.address, ipaddress.IPv4Address(address))
            self.assertIn(selected.address, selected.network)

    def test_public_wifi_needs_an_explicit_opt_in(self):
        links = [link("192.168.1.73", profile="Public")]
        self.assertIsNone(choose_wifi(links, False))
        self.assertIsNotNone(choose_wifi(links, True))

    def test_skips_other_profiles_and_unusable_networks(self):
        links = [
            link("10.1.2.3", profile="DomainAuthenticated"),
            link("100.64.2.3"),
            link("26.9.105.121"),
            link("169.254.1.10"),
            link("192.168.2.3", prefix=8),
            link("192.168.2.0"),
            link("192.168.2.255"),
            link("bad-address"),
        ]
        self.assertIsNone(choose_wifi(links, True))


class RelayTest(unittest.IsolatedAsyncioTestCase):
    async def test_passes_only_local_peers_to_the_fixed_backend(self):
        contacts = []

        async def backend(reader, writer):
            contacts.append(await reader.readexactly(4))
            writer.write(b"pong")
            await writer.drain()
            writer.close()
            await writer.wait_closed()

        async with await asyncio.start_server(backend, "127.0.0.1", 0) as backend_server:
            backend_port = backend_server.sockets[0].getsockname()[1]
            lab = WifiLink(ipaddress.IPv4Address("127.0.0.1"), ipaddress.IPv4Network("127.0.0.0/30"))
            async with await asyncio.start_server(
                lambda reader, writer: relay_client(reader, writer, lab, backend_port), "127.0.0.1", 0,
            ) as relay:
                port = relay.sockets[0].getsockname()[1]
                reader, writer = await asyncio.open_connection("127.0.0.1", port)
                writer.write(b"ping")
                await writer.drain()
                self.assertEqual(await asyncio.wait_for(reader.readexactly(4), 2), b"pong")
                writer.close()
                await writer.wait_closed()

                reader, writer = await asyncio.open_connection("127.0.0.1", port, local_addr=("127.0.0.9", 0))
                self.assertEqual(await asyncio.wait_for(reader.read(), 2), b"")
                writer.close()
                await writer.wait_closed()
            self.assertEqual(contacts, [b"ping"])

    async def test_rebinds_and_withdraws_discovery_as_wifi_changes(self):
        first = choose_wifi([link("192.168.1.73")], False)
        second = choose_wifi([link("10.45.3.11")], False)
        events = []

        class FakeRelay:
            def __init__(self, wifi, port):
                self.wifi = wifi

            async def start(self):
                events.append(("start", str(self.wifi.address)))

            async def close(self):
                events.append(("close", str(self.wifi.address)))

        links = [first, first, second, None, RuntimeError("stop test loop")]
        with (
            patch("windows_lan_relay.current_wifi", side_effect=links),
            patch("windows_lan_relay.LanRelay", FakeRelay),
            patch("windows_lan_relay.WIFI_POLL_SECONDS", 0),
            self.assertRaisesRegex(RuntimeError, "stop test loop"),
        ):
            await run(8444, False)
        self.assertEqual(events, [
            ("start", "192.168.1.73"),
            ("close", "192.168.1.73"),
            ("start", "10.45.3.11"),
            ("close", "10.45.3.11"),
        ])
