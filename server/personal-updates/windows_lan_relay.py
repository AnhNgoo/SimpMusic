"""Advertise the WSL update feed on the current Windows Wi-Fi subnet."""

import argparse
import asyncio
import ipaddress
import json
import logging
import os
import subprocess
from contextlib import suppress
from dataclasses import dataclass
from logging.handlers import RotatingFileHandler
from pathlib import Path

SERVICE_TYPE = "_agplayer-update._tcp.local."
SERVICE_HOST = "agplayer-update.local."
SERVICE_NAME = "AG Player." + SERVICE_TYPE
WSL_PORT = 8443
MAX_CONNECTIONS = 8
WIFI_POLL_SECONDS = 10
IDLE_TIMEOUT_SECONDS = 45
PRIVATE_RANGES = tuple(map(ipaddress.IPv4Network, ("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16")))
LOG = logging.getLogger("ag-player-lan")

WIFI_QUERY = r"""
$ErrorActionPreference = 'Stop'
$profiles = @(Get-NetConnectionProfile)
$links = @(
    foreach ($adapter in [Net.NetworkInformation.NetworkInterface]::GetAllNetworkInterfaces()) {
        if ($adapter.OperationalStatus -ne 'Up' -or $adapter.NetworkInterfaceType -ne 'Wireless80211') { continue }
        $properties = $adapter.GetIPProperties()
        $index = $properties.GetIPv4Properties().Index
        $profile = $profiles | Where-Object InterfaceIndex -eq $index | Select-Object -First 1
        if (!$profile) { continue }
        foreach ($ip in $properties.UnicastAddresses) {
            if ($ip.Address.AddressFamily -ne 'InterNetwork' -or $ip.DuplicateAddressDetectionState -ne 'Preferred') { continue }
            @{
                profile = [string]$profile.NetworkCategory
                medium = 9
                address = $ip.Address.IPAddressToString
                prefix = $ip.PrefixLength
            }
        }
    }
)
ConvertTo-Json -InputObject $links -Compress
"""


@dataclass(frozen=True)
class WifiLink:
    address: ipaddress.IPv4Address
    network: ipaddress.IPv4Network


def choose_wifi(links, allow_public_wifi):
    profiles = ("Private", "Public") if allow_public_wifi else ("Private",)
    for link in links:
        if link.get("profile") not in profiles or link.get("medium") not in (1, 9):
            continue
        try:
            interface = ipaddress.IPv4Interface(f"{link['address']}/{link['prefix']}")
        except (ValueError, KeyError):
            continue
        network = interface.network
        if (
            any(network.subnet_of(private) for private in PRIVATE_RANGES)
            and interface.ip not in (network.network_address, network.broadcast_address)
        ):
            return WifiLink(interface.ip, network)
    return None


def current_wifi(allow_public_wifi):
    powershell = Path(os.environ["SystemRoot"]) / "System32/WindowsPowerShell/v1.0/powershell.exe"
    result = subprocess.run(
        [str(powershell), "-NoProfile", "-NonInteractive", "-Command", WIFI_QUERY],
        check=True,
        capture_output=True,
        timeout=30,
        creationflags=subprocess.CREATE_NO_WINDOW,
    )
    return choose_wifi(json.loads(result.stdout), allow_public_wifi)


async def copy_bytes(source, destination, idle_timeout=None):
    while data := await asyncio.wait_for(source.read(64 * 1024), idle_timeout):
        destination.write(data)
        await asyncio.wait_for(destination.drain(), IDLE_TIMEOUT_SECONDS)


async def relay_client(reader, writer, wifi, backend_port):
    upstream = None
    transfers = []
    try:
        peer = ipaddress.IPv4Address(writer.get_extra_info("peername")[0])
        if peer not in wifi.network or peer in (wifi.network.network_address, wifi.network.broadcast_address):
            return
        response, upstream = await asyncio.wait_for(
            asyncio.open_connection("127.0.0.1", backend_port),
            timeout=5,
        )
        transfers = [
            asyncio.create_task(copy_bytes(reader, upstream)),
            asyncio.create_task(copy_bytes(response, writer, IDLE_TIMEOUT_SECONDS)),
        ]
        await asyncio.wait(transfers, return_when=asyncio.FIRST_COMPLETED)
    except (OSError, TimeoutError):
        return
    finally:
        for transfer in transfers:
            transfer.cancel()
        if transfers:
            await asyncio.gather(*transfers, return_exceptions=True)
        writer.close()
        if upstream is not None:
            upstream.close()


class LanRelay:
    def __init__(self, wifi, port):
        self.wifi = wifi
        self.port = port
        self.server = None
        self.zeroconf = None
        self.connections = set()

    async def start(self):
        from zeroconf import IPVersion, ServiceInfo, Zeroconf

        self.server = await asyncio.start_server(self.accept, str(self.wifi.address), self.port)
        service = ServiceInfo(
            SERVICE_TYPE,
            SERVICE_NAME,
            addresses=[self.wifi.address.packed],
            port=self.port,
            server=SERVICE_HOST,
            host_ttl=30,
            other_ttl=30,
        )
        try:
            self.zeroconf = await asyncio.to_thread(
                Zeroconf, interfaces=[str(self.wifi.address)], ip_version=IPVersion.V4Only,
            )
            await asyncio.to_thread(self.zeroconf.register_service, service)
        except Exception:
            await self.close()
            raise
        LOG.info("Advertising %s on %s:%d", SERVICE_HOST, self.wifi.address, self.port)

    def accept(self, reader, writer):
        if len(self.connections) >= MAX_CONNECTIONS:
            writer.close()
            return
        connection = asyncio.create_task(relay_client(reader, writer, self.wifi, WSL_PORT))
        self.connections.add(connection)
        connection.add_done_callback(self.connections.discard)

    async def close(self):
        if self.server is not None:
            self.server.close()
            await self.server.wait_closed()
        for connection in self.connections:
            connection.cancel()
        await asyncio.gather(*self.connections, return_exceptions=True)
        if self.zeroconf is not None:
            await asyncio.to_thread(self.zeroconf.close)


async def run(port, allow_public_wifi):
    active = None
    lookup_failed = False
    try:
        while True:
            try:
                wifi = await asyncio.to_thread(current_wifi, allow_public_wifi)
                lookup_failed = False
            except (subprocess.SubprocessError, ValueError, OSError) as error:
                LOG.warning("Wi-Fi lookup failed: %s", type(error).__name__)
                if active is not None and not lookup_failed:
                    lookup_failed = True
                    await asyncio.sleep(WIFI_POLL_SECONDS)
                    continue
                wifi = None
            if active is not None and active.wifi != wifi:
                await active.close()
                active = None
            if wifi is not None and active is None:
                relay = LanRelay(wifi, port)
                try:
                    await relay.start()
                except OSError as error:
                    LOG.warning("Cannot publish update service: %s", error)
                else:
                    active = relay
            await asyncio.sleep(WIFI_POLL_SECONDS)
    finally:
        if active is not None:
            await active.close()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--port", type=int, default=8444)
    parser.add_argument("--allow-public-wifi", action="store_true")
    parser.add_argument("--log-file", type=Path)
    args = parser.parse_args()
    if os.name != "nt" or not 1024 <= args.port <= 65535:
        parser.error("Run on Windows with a port between 1024 and 65535.")
    handler = RotatingFileHandler(args.log_file, maxBytes=256 * 1024, backupCount=2) if args.log_file else logging.StreamHandler()
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s", handlers=[handler])
    with suppress(KeyboardInterrupt):
        asyncio.run(run(args.port, args.allow_public_wifi))


if __name__ == "__main__":
    main()
