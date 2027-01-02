#!/usr/bin/env python3
"""Keep a debug RoomLego handset connected to the Mac's loopback Edge."""

import argparse
import http.client
import ipaddress
import json
import os
import shutil
import ssl
import subprocess
import sys
import time
from pathlib import Path

SDK = Path(os.environ.get("ANDROID_HOME") or Path.home() / "Library/Android/sdk")
ADB = shutil.which("adb") or SDK / "platform-tools/adb"
PORT = "tcp:18443"
PRIVATE = tuple(map(ipaddress.IPv4Network, ("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16")))


def private_ip(value):
    ip = ipaddress.IPv4Address(value)
    if not any(ip in network for network in PRIVATE):
        raise argparse.ArgumentTypeError("Indica l’IPv4 privato del telefono sulla tua rete.")
    return str(ip)


def adb(*args):
    try:
        return subprocess.run([ADB, *args], capture_output=True, text=True,
                              timeout=10, check=True).stdout.strip()
    except (subprocess.CalledProcessError, subprocess.TimeoutExpired) as exc:
        raise ConnectionError("ADB non disponibile. Controlla rete, IP, cavo e debug USB.") from exc


def connect(ip, expected):
    if ip:
        device = ip + ":5555"
        if not any(row.split()[:2] == [device, "device"] for row in adb("devices").splitlines()):
            adb("connect", device)
    else:
        device = adb("-d", "get-serialno")
    serial = adb("-s", device, "shell", "getprop", "ro.serialno")
    if not serial or serial == "unknown" or (expected and serial != expected):
        raise ValueError("Identità del telefono inattesa. Verifica il dispositivo selezionato.")
    if not adb("-s", device, "shell", "pm", "path", "it.roomlego").startswith("package:"):
        raise ValueError("RoomLego assente sul dispositivo selezionato.")
    return device, serial


def check_health(port, context):
    client = http.client.HTTPSConnection("127.0.0.1", port, context=context, timeout=8)
    try:
        client.request("GET", "/health")
        response = client.getresponse()
        data = json.loads(response.read(4096))
        if (response.status != 200 or not isinstance(data, dict)
                or data.get("status") != "ok" or data.get("mode") != "edge"):
            raise ConnectionError("Il servizio non è un Edge pronto.")
        if response.getheader("X-RoomLego-Outbox-Error") == "authentication":
            raise ConnectionError("Edge online. Rinnova l’accesso Google sul Mac per sincronizzare le stanze.")
    finally:
        client.close()


def link(device, context):
    target = ("-s", device)
    routes = [line.split() for line in adb(*target, "reverse", "--list").splitlines()]
    destinations = {row[-1] for row in routes if len(row) >= 2 and row[-2] == PORT}
    if not destinations:
        adb(*target, "reverse", "--no-rebind", PORT, PORT)
    elif destinations != {PORT}:
        raise ValueError("Porta 18443 già inoltrata altrove. Inoltro lasciato invariato.")

    # The temporary Mac port reaches the phone, then returns through its reverse mapping.
    port = int(adb(*target, "forward", "tcp:0", PORT))
    try:
        check_health(port, context)
    finally:
        adb(*target, "forward", "--remove", f"tcp:{port}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--wifi", type=private_ip, metavar="IP", help="IP del telefono sulla rete fidata")
    mode.add_argument("--usb", action="store_true", help="un solo telefono USB autorizzato")
    parser.add_argument("--watch", action="store_true", help="ricollega lo stesso telefono fino a Ctrl+C")
    args = parser.parse_args()
    project = os.environ.get("FIREBASE_PROJECT_ID")
    if not project or not Path(ADB).is_file():
        parser.error("Servono FIREBASE_PROJECT_ID e ADB.")
    cert = Path.home() / "Library/Application Support/RoomLego/edge" / project / "edge.crt"
    context = ssl.create_default_context(cafile=str(cert))
    serial = os.environ.get("ROOMLEGO_DEVICE_SERIAL")
    previous = None
    while True:
        try:
            device, serial = connect(args.wifi, serial)
            link(device, context)
            message = "Edge raggiungibile dal telefono. In RoomLego usa https://127.0.0.1:18443"
        except ssl.SSLCertVerificationError:
            raise SystemExit("Certificato Edge non valido. Verifica il progetto e il certificato USB.")
        except (OSError, http.client.HTTPException, json.JSONDecodeError) as exc:
            message = f"Collegamento non riuscito. Controlla Edge sul Mac e il telefono. {exc}"
            if not args.watch:
                raise SystemExit(message)
        if previous != message:
            print(message, flush=True)
            previous = message
        if not args.watch:
            return
        time.sleep(10)


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        pass
    except (OSError, ValueError) as error:
        sys.exit(str(error))
