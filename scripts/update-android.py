#!/usr/bin/env python3
"""Aggiornamento manuale di RoomLego su un solo dispositivo USB."""

import argparse
import hashlib
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import time
import xml.etree.ElementTree as ET


PACKAGE = "it.roomlego"
SDK = Path(os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
           or Path.home() / "Library/Android/sdk")
ADB = shutil.which("adb") or SDK / "platform-tools/adb"
AAPT = SDK / "build-tools/35.0.0/aapt"
PORTS = {("tcp:18443", "tcp:18443"), ("tcp:8000", "tcp:18800")}


def version(value):
    match = re.fullmatch(r"([0-9]+(?:\.[0-9]+)*)(?:-rc([1-9][0-9]*))?", value)
    if not match:
        raise argparse.ArgumentTypeError("Usa una versione come 0.15, 1.0-rc1 o 1.0")
    parts = list(map(int, match[1].split(".")))
    while len(parts) > 1 and not parts[-1]:
        parts.pop()
    return tuple(parts), match[2] is None, int(match[2] or 0)


def digest(path):
    checksum = hashlib.sha256()
    with path.open("rb") as apk:
        for chunk in iter(lambda: apk.read(1024 * 1024), b""):
            checksum.update(chunk)
    return checksum.digest()


def run(deadline, *command):
    remaining = deadline - time.monotonic()
    if remaining <= 0:
        raise TimeoutError
    return subprocess.run(command, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
                          timeout=remaining)


def inspect_apk(args, deadline):
    checksum = digest(args.apk)
    result = run(deadline, AAPT, "dump", "badging", args.apk)
    lines = result.stdout.decode().splitlines()
    header = next((line for line in lines if line.startswith("package: ")), "")
    fields = dict(re.findall(r"(\w+)='([^']*)'", header))
    if (result.returncode or fields.get("name") != PACKAGE
            or fields.get("versionName") != args.to_version
            or "application-debuggable" not in lines
            or not fields.get("versionCode", "").isdigit()):
        sys.exit("APK debug incompatibile con il pacchetto o la versione richiesta.")
    return checksum, int(fields["versionCode"])


def usb_device(deadline):
    result = run(deadline, ADB, "devices", "-l")
    devices = []
    for line in result.stdout.decode().splitlines():
        parts = line.split()
        if (len(parts) >= 3 and parts[1] == "device" and not parts[0].startswith("emulator-")
                and any(field.startswith("usb:") for field in parts[2:])):
            devices.append(parts[0])
    return devices[0] if not result.returncode and len(devices) == 1 else None


def installed(adb):
    info = adb("shell", "dumpsys", "package", PACKAGE)
    name = re.search(r"^\s*versionName=(\S+)$", info, re.M)
    code = re.search(r"^\s*versionCode=(\d+)\b", info, re.M)
    if name and code:
        return name[1], int(code[1])
    return None, None


def safe_to_update(adb):
    # Solo il codice 1 di pidof senza output indica l'assenza del processo.
    status = adb("shell", f"command -v pidof >/dev/null || exit 127; "
                         f"pidof {PACKAGE}; echo $?")
    if status == "1":
        return True
    if not re.fullmatch(r"\d+(?: +\d+)*\s+0", status):
        return False
    focus = adb("shell", "dumpsys window | grep mCurrentFocus")
    if not re.fullmatch(r"mCurrentFocus=Window\{\S+ u\d+ " + re.escape(PACKAGE) + r"/[^\s}]+\}", focus):
        return False
    dump = adb("exec-out", "uiautomator", "dump", "/dev/tty")
    end = dump.find("</hierarchy>")
    if end < 0:
        return False
    try:
        root = ET.fromstring(dump[:end + len("</hierarchy>")])
    except ET.ParseError:
        return False
    labels = {node.get("text") for node in root.iter("node") if node.get("package") == PACKAGE}
    return ("Edifici" in labels and "‹ Indietro" not in labels
            and bool(labels & {"Aggiorna dal Cloud", "Aggiorna"}))


def ready(adb, args, target_code):
    if adb("shell", "getprop", "ro.product.model") != args.model:
        return False
    name, code = installed(adb)
    if name != args.from_version or code >= target_code:
        return False
    lines = adb("reverse", "--list").splitlines()
    mappings = {tuple(line.split()[-2:]) for line in lines}
    return PORTS <= mappings


def update(args, deadline):
    checksum, target_code = inspect_apk(args, deadline)
    serial = None
    warned = False

    def adb(*command):
        result = run(deadline, ADB, "-s", candidate, *command)
        return result.stdout.decode().strip() if not result.returncode else ""

    while time.monotonic() < deadline:
        candidate = usb_device(deadline)
        if candidate and serial in (None, candidate) and ready(adb, args, target_code):
            serial = candidate
            if safe_to_update(adb):
                if digest(args.apk) != checksum:
                    sys.exit("APK modificato durante l’attesa. Aggiornamento annullato.")
                if usb_device(deadline) == serial:
                    break
            elif not warned:
                print("Salva le modifiche e torna a Edifici oppure chiudi RoomLego.", flush=True)
                warned = True
        time.sleep(max(0, min(3, deadline - time.monotonic())))
    else:
        raise TimeoutError

    try:
        result = run(deadline, ADB, "-s", serial, "install", "-r", args.apk)
        if result.returncode == 0 and installed(adb) == (args.to_version, target_code):
            print(f"RoomLego {args.to_version} verificato.")
            return
    except (OSError, subprocess.TimeoutExpired, KeyboardInterrupt, UnicodeError):
        pass
    sys.exit("Installazione interrotta o esito incerto. Verifica la versione sul telefono prima di riprovare.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", type=Path, required=True)
    parser.add_argument("--model", required=True)
    parser.add_argument("--from-version", required=True)
    parser.add_argument("--to-version", required=True)
    parser.add_argument("--timeout", type=int, required=True, help="Durata massima in secondi")
    args = parser.parse_args()
    if args.timeout <= 0 or not args.model.strip():
        parser.error("Indica un modello e un timeout positivo.")
    try:
        newer = version(args.to_version) > version(args.from_version)
    except argparse.ArgumentTypeError as error:
        parser.error(str(error))
    if not newer:
        parser.error("La versione di destinazione deve essere superiore.")
    try:
        update(args, time.monotonic() + args.timeout)
    except (TimeoutError, subprocess.TimeoutExpired):
        sys.exit("Timeout durante i controlli. Nessuna installazione avviata.")
    except (OSError, UnicodeError):
        sys.exit("Impossibile leggere l’APK o eseguire gli strumenti Android.")


if __name__ == "__main__":
    main()
