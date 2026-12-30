#!/usr/bin/env python3
"""Copy one explicitly archived RoomLego debug capture to this Mac, offline."""

import argparse
import io
import json
import os
import re
import shlex
import shutil
import subprocess
import tarfile
import tempfile
from pathlib import Path
from uuid import UUID

ARCHIVE = Path.home() / "Library/Application Support/RoomLego/captures"
FILES = ["metadata.json"] + [f"f{i}.jpg" for i in range(16)]
LIMIT = 20 * 1024 * 1024
SENSOR_LIMIT = 4 * 1024 * 1024
LOG = "sensors.csv"


def read_capture(adb, prefix):
    def shell(command):
        return subprocess.run(
            [*adb, "exec-out", f"run-as it.roomlego sh -c {shlex.quote(command)}"],
            check=True,
            stdout=subprocess.PIPE,
            timeout=180,
        ).stdout

    if not re.fullmatch("[0-9a-f]{8}", prefix):
        raise ValueError("Indica gli 8 caratteri della copia privata.")
    matches = shell(f"cd no_backup/captures && ls -d */{prefix}*").decode().splitlines()
    if len(matches) != 1 or not re.fullmatch(r"[a-f0-9]{64}/[a-f0-9-]{36}", matches[0]):
        raise ValueError(
            "Copia assente o ambigua. Controlla il codice e la build debug."
        )
    folder = matches[0]
    capture_id = str(UUID(folder.split("/")[1]))
    data = shell(
        f"cd no_backup/captures/{folder} && "
        f"set -- {' '.join(FILES[:9])} && "
        f"if test -f f8.jpg; then set -- $@ {' '.join(FILES[9:])}; fi && "
        f"if test -f {LOG}; then set -- $@ {LOG}; fi && tar -cf - $@"
    )
    return capture_id, data


def save_capture(folder, capture_id, data):
    if str(UUID(capture_id)) != capture_id or len(data) > LIMIT + SENSOR_LIMIT + 65536:
        raise ValueError("ID o dimensioni non validi.")
    folder.mkdir(mode=0o700, parents=True, exist_ok=True)
    target = folder / capture_id
    if target.exists():
        raise FileExistsError("Copia già presente sul Mac.")
    pending = Path(tempfile.mkdtemp(dir=folder))
    try:
        # Never extract arbitrary paths, links or extra files from the stream.
        with tarfile.open(fileobj=io.BytesIO(data), mode="r:") as archive:
            members = archive.getmembers()
            names = sorted(m.name for m in members if m.name != LOG)
            if names not in (sorted(FILES[:9]), sorted(FILES)) or sum(
                m.name == LOG for m in members
            ) > 1:
                raise ValueError("La copia deve contenere il manifest e 8 o 16 scatti.")
            if any(not m.isfile() or not 0 < m.size <= LIMIT for m in members):
                raise ValueError("Contenuto non valido.")
            if sum(m.size for m in members if m.name != LOG) > LIMIT + 65536:
                raise ValueError("Scatti troppo grandi.")
            for member in members:
                if member.name == LOG and member.size > SENSOR_LIMIT:
                    raise ValueError("Log troppo grande.")
                with archive.extractfile(member) as f:
                    content = f.read()
                if len(content) != member.size or (
                    member.name.endswith(".jpg") and not content.startswith(b"\xff\xd8")
                ):
                    raise ValueError("Copia incompleta.")
                (pending / member.name).write_bytes(content)
        manifest = json.loads((pending / FILES[0]).read_bytes())
        frames = manifest["frames"]
        if (
            manifest["request_id"] != capture_id
            or len(frames) != len(names) - 1
            or (len(frames) == 16 and any(f.get("pose_source") != "video" for f in frames))
            or any(
                frame["index"] != i or frame["filename"] != FILES[i + 1]
                for i, frame in enumerate(frames)
            )
        ):
            raise ValueError("Manifest diverso dagli scatti richiesti.")
        log = pending / LOG
        if log.exists() and (
            any(f.get("pose_source") != "video" for f in frames)
            or not log.read_bytes().startswith(
                b"elapsed_ns,type,x,y,z,w,frame,variance\n"
            )
        ):
            raise ValueError("Log sensori non valido.")
        pending.rename(target)
    finally:
        if pending.exists():
            shutil.rmtree(pending)
    return target


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "prefix", help="8 caratteri mostrati in Copie private per le prove"
    )
    parser.add_argument(
        "-s", "--serial", help="dispositivo ADB, se ne sono collegati diversi"
    )
    args = parser.parse_args()
    sdk = Path(os.environ.get("ANDROID_HOME", Path.home() / "Library/Android/sdk"))
    adb = [shutil.which("adb") or str(sdk / "platform-tools/adb")]
    if args.serial:
        adb.extend(("-s", args.serial))
    os.umask(0o077)
    try:
        print(save_capture(ARCHIVE, *read_capture(adb, args.prefix.lower())))
    except (
        OSError,
        ValueError,
        tarfile.TarError,
        subprocess.SubprocessError,
        KeyError,
        TypeError,
    ) as error:
        parser.exit(
            1,
            f"Esportazione non riuscita ({type(error).__name__}). Controlla copia e collegamento ADB.\n",
        )


if __name__ == "__main__":
    main()
