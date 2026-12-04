#!/usr/bin/env python3
"""Vérifie un APK de Plan 3D avant de le donner : bonne clé de signature (sinon la tablette refuse la mise à jour),
numéro de version, et présence de classes attendues.

    python tools/verify_apk.py Plan3D-19.apk [NomDeClasse ...]
"""
import hashlib
import re
import struct
import sys
import zipfile

# Empreinte (SHA-256 de la clé publique) de la clé des versions publiées
EXPECTED_KEY = "8af5471a97d90195"


def signing_key_prefix(data: bytes) -> str | None:
    eocd = data.rfind(b"PK\x05\x06")
    cd_off = struct.unpack("<I", data[eocd + 16:eocd + 20])[0]
    if data[cd_off - 16:cd_off] != b"APK Sig Block 42":
        return None
    size = struct.unpack("<Q", data[cd_off - 24:cd_off - 16])[0]
    blk = data[cd_off - size - 8:cd_off - 24]

    def lp(b, o):
        n = struct.unpack("<I", b[o:o + 4])[0]
        return b[o + 4:o + 4 + n], o + 4 + n

    pos = 8
    while pos < len(blk):
        ln = struct.unpack("<Q", blk[pos:pos + 8])[0]
        pid = struct.unpack("<I", blk[pos + 8:pos + 12])[0]
        val = blk[pos + 12:pos + 8 + ln]
        if pid in (0x7109871A, 0xF05368C0):  # schéma v2 / v3
            signers, _ = lp(val, 0)
            signer, _ = lp(signers, 0)
            _, o = lp(signer, 0)
            if pid == 0xF05368C0:
                o += 8  # minSdk / maxSdk
            _, o = lp(signer, o)
            pk, _ = lp(signer, o)
            return hashlib.sha256(pk).hexdigest()[:16]
        pos += 8 + ln
    return None


def main() -> int:
    if len(sys.argv) < 2:
        print(__doc__)
        return 2
    path = sys.argv[1]
    data = open(path, "rb").read()
    ok = True
    key = signing_key_prefix(data)
    if key == EXPECTED_KEY:
        print(f"✔ clé de signature {key} (la bonne)")
    else:
        print(f"✘ clé de signature {key} ≠ {EXPECTED_KEY} : la tablette refusera la mise à jour")
        ok = False
    z = zipfile.ZipFile(path)
    manifest = z.read("AndroidManifest.xml").decode("utf-16le", "ignore")
    versions = re.findall(r"\d+\.\d+\.\d+", manifest)
    print("  version :", versions[0] if versions else "?")
    dex = b"".join(z.read(n) for n in z.namelist() if n.endswith(".dex"))
    for name in sys.argv[2:]:
        found = name.encode() in dex
        print(("✔ " if found else "✘ ") + name)
        ok = ok and found
    print(f"  taille : {len(data) / 1e6:.1f} Mo")
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
