#!/usr/bin/env python3
"""
Creates app/release.keystore (PKCS12) with a self-signed key for signing the APK.

Only needed if you want a NEW keystore instead of the committed one.
Needs:  pip install cryptography
Usage:  python scripts/make_keystore.py <password> [alias]

Afterwards put the same password and alias into the signingConfigs block of
app/build.gradle.kts. Phones that have the old APK installed must uninstall it
once, because an APK signed with a different key cannot update it.
"""
import datetime
import os
import sys

from cryptography import x509
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.hazmat.primitives.serialization import pkcs12
from cryptography.hazmat.primitives import serialization
from cryptography.x509.oid import NameOID


def main():
    if len(sys.argv) < 2:
        raise SystemExit("usage: python scripts/make_keystore.py <password> [alias]")
    password = sys.argv[1].encode()
    alias = (sys.argv[2] if len(sys.argv) > 2 else "ganeshcamera").encode()

    key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    name = x509.Name([
        x509.NameAttribute(NameOID.COMMON_NAME, "GaneshCameraApp"),
        x509.NameAttribute(NameOID.ORGANIZATION_NAME, "Personal"),
    ])
    now = datetime.datetime.now(datetime.timezone.utc)
    cert = (
        x509.CertificateBuilder()
        .subject_name(name)
        .issuer_name(name)
        .public_key(key.public_key())
        .serial_number(x509.random_serial_number())
        .not_valid_before(now - datetime.timedelta(days=1))
        .not_valid_after(now + datetime.timedelta(days=365 * 30))
        .sign(key, hashes.SHA256())
    )
    enc = (
        serialization.PrivateFormat.PKCS12.encryption_builder()
        .kdf_rounds(50000)
        .key_cert_algorithm(pkcs12.PBES.PBESv2SHA256AndAES256CBC)
        .hmac_hash(hashes.SHA256())
        .build(password)
    )
    data = pkcs12.serialize_key_and_certificates(alias, key, cert, None, enc)
    out = os.path.join(os.path.dirname(__file__), "..", "app", "release.keystore")
    with open(out, "wb") as f:
        f.write(data)
    print("wrote", os.path.normpath(out), "alias:", alias.decode())


if __name__ == "__main__":
    main()
