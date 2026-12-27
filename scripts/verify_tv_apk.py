"""Verify each packaged variant, including native code and the merged manifest."""
import argparse
import re
import subprocess
from pathlib import Path
from zipfile import ZipFile


def verify(path: Path, aapt: str) -> None:
    def dump(*args: str) -> str:
        return subprocess.check_output(
            [aapt, "dump", args[0], str(path), *args[1:]], encoding="utf-8", errors="replace"
        )

    badging = dump("badging")
    manifest = dump("xmltree", "AndroidManifest.xml")
    sdk = re.search(r"^sdkVersion:'(\d+)'", badging, re.M)
    if not sdk or int(sdk[1]) > 25:
        raise ValueError("First generation Fire TV Stick 4K needs minSdk <= 25")
    if "android.intent.category.LEANBACK_LAUNCHER" not in manifest:
        raise ValueError("Missing TV launcher")
    if "uses-feature: name='android.hardware.touchscreen'" in badging:
        raise ValueError("Touchscreen must be optional")
    with ZipFile(path) as apk:
        if "lib/armeabi-v7a/libffmpegJNI.so" not in apk.namelist():
            raise ValueError("Missing 32-bit ARM FFmpeg decoder")
        for name in apk.namelist():
            if name.startswith("lib/armeabi-v7a/") and name.endswith(".so"):
                with apk.open(name) as library:
                    header = library.read(20)
                # ELFCLASS32, little-endian, EM_ARM. A directory name alone is insufficient.
                if header[:6] != b"\x7fELF\x01\x01" or int.from_bytes(header[18:20], "little") != 40:
                    raise ValueError(f"Expected a 32-bit ARM binary in {name}")
            if not re.fullmatch(r"classes\d*\.dex", name):
                continue
            data = apk.read(name)
            for marker in (b"com/google/firebase/crashlytics/", b"com/google/firebase/analytics/",
                           b"FirebaseInitProvider", b"/api/logs/", b"github.com/aaa1115910/bv/"):
                if marker in data:
                    raise ValueError(f"Unexpected {marker!r} in {name}")
    print(f"{path.name} passed TV packaging checks (minSdk {sdk[1]})")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--aapt", default="aapt")
    parser.add_argument("apks", nargs="+", type=Path)
    args = parser.parse_args()
    for apk_path in args.apks:
        verify(apk_path, args.aapt)
