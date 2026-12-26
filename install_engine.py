"""Adapt an isolated HamelinPorts Bluetooth checkout for BestieSound."""
import argparse
import hashlib
from pathlib import Path

REVISION = "8f9152c1710c9f9d257b5c98d2308c735647fe5a"
JAVA = "android/app/src/com/android/bluetooth/"
SERVICE = JAVA + "a2dp/A2dpService.java"
COORD = JAVA + "dualaudio/DualAudioCoordinator.java"
NATIVE = "system/btif/src/btif_av_dual.cc"
HASHES = {
    SERVICE: "1b801931ad5dca09c4e85083d8eecd5747d74ef3c6c5efb4bbc33a075342991c",
    COORD: "0997455002adb5a6d4ba8ad4fda3235193d0ba5b025e5995984c316326605148",
    NATIVE: "2920f992202eb8b51aa952ddec14ccb011be2d13d611615d52050f76366be0b5",
}


def install(root):
    coordinator = Path(__file__).with_name("DualAudioCoordinator.java").read_bytes().replace(b"\r\n", b"\n")
    changes = {
        SERVICE: [(b"public void cleanup() {",
                   b"public void cleanup() {\n        DualAudioCoordinator.getInstance().detach();")],
        NATIVE: [(b"void OnPrimaryStarted(const RawAddress& primary) {",
                  b"static bool BestieCanResume(const RawAddress& peer);\n\n"
                  b"void OnPrimaryStarted(const RawAddress& primary) {"),
                 (b"    btif_av_source_request_start_stream(peer);",
                  b"    if (BestieCanResume(peer)) {\n"
                  b"      btif_av_source_request_start_stream(peer);\n    }"),
                 (b"bt_status_t ForceStartSecondaryPeer(const RawAddress& peer) {",
                  b"static bool BestieCanResume(const RawAddress& peer) {\n"
                  b"  return CheckCodecCompat(peer) == CodecCompat::MATCH;\n}\n\n"
                  b"bt_status_t ForceStartSecondaryPeer(const RawAddress& peer) {"),
                 (b"CheckCodecCompat(peer) == CodecCompat::MISMATCH",
                  b"CheckCodecCompat(peer) != CodecCompat::MATCH"),
                 (b'osi_property_get_bool("persist.bluetooth.a2dp.dup_active", false)',
                  b'osi_property_get_bool("persist.bluetooth.a2dp.dup_active", true)')],
    }
    pending = {}
    for name, digest in HASHES.items():
        path = root / name
        original = path.read_bytes().replace(b"\r\n", b"\n")
        if name == COORD and original == coordinator:
            continue
        edits = changes.get(name, [])
        base = original
        for before, after in reversed(edits):
            base = base.replace(after, before)
        if hashlib.sha256(base).hexdigest() != digest:
            raise SystemExit(f"Unexpected {name}. Use a clean checkout of {REVISION}")
        result = coordinator if name == COORD else base
        for before, after in edits:
            if result.count(before) != 1:
                raise SystemExit(f"Missing unique patch site in {name}")
            result = result.replace(before, after)
        if original != result:
            pending[path] = result
    for path, data in pending.items():
        path.write_bytes(data)
    print(f"Updated {len(pending)} Bluetooth source files. A firmware build is required.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("checkout", type=Path)
    install(parser.parse_args().checkout)
