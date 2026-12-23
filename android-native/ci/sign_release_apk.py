#!/usr/bin/env python3
"""Check, sign and verify the public Aksara APK.

check: prove an unsigned release build has the production identity. Needs no secret.
sign:  sign it with the owner's PKCS12 key, then verify the finished file.
verify: confirm a finished APK carries the release certificate and identity. Needs no secret.
qa:    sign it with a key made for this one build and thrown away, for private testing.

Signing reads its material from the environment, and only the apksigner process that signs
receives the passwords. Any missing, partial or wrong configuration stops the release;
there is no fallback to another key or build.
"""
import argparse
import base64
import binascii
import json
import os
from pathlib import Path
import re
import secrets
import shutil
import signal
import subprocess
import sys
import tempfile
import zipfile

IDENTITY = json.loads(Path(__file__).parents[2].joinpath("contracts/aksara-release.json").read_text())
APPLICATION_ID = IDENTITY["applicationId"]
LABEL = IDENTITY["product"]
MIN_SDK = "31"
SECRETS = ("CORTEX_KEYSTORE_B64", "CORTEX_KEYSTORE_PASSWORD", "CORTEX_KEY_ALIAS", "CORTEX_KEY_PASSWORD")
CERTIFICATE = "CORTEX_CERT_SHA256"


class ReleaseError(Exception):
    pass


def tool(name):
    sdk = os.environ.get("ANDROID_HOME")
    path = Path(sdk or "", "build-tools", "35.0.0", name)
    if not sdk or not path.is_file():
        raise ReleaseError(f"Android build-tools 35.0.0 is required: {name} not found")
    return str(path)


def run(arguments, extra=None):
    """Run without signing material in the environment unless it is passed explicitly."""
    clean = {key: value for key, value in os.environ.items() if key not in SECRETS}
    return subprocess.run(arguments, env={**clean, **(extra or {})}, text=True, capture_output=True)


def signing_configuration(environment=os.environ):
    missing = [name for name in (*SECRETS, CERTIFICATE) if not environment.get(name, "").strip()]
    if missing:
        raise ReleaseError("Release signing is not configured. Missing: " + ", ".join(missing)
                           + ". See docs/RELEASE_SIGNING.md")
    fingerprint = certificate(environment)
    try:
        keystore = base64.b64decode(re.sub(r"\s", "", environment["CORTEX_KEYSTORE_B64"]), validate=True)
    except (binascii.Error, ValueError):
        raise ReleaseError("CORTEX_KEYSTORE_B64 is not valid Base64") from None
    return keystore, fingerprint


def throwaway_key(directory, subject):
    """A signing configuration nobody keeps: the password never leaves this process."""
    password, store = secrets.token_hex(16), Path(directory, secrets.token_hex(8) + ".p12")
    environment = {**os.environ, "THROWAWAY": password}
    subprocess.run(["keytool", "-genkeypair", "-storetype", "PKCS12", "-keystore", store, "-alias", "throwaway",
                    "-keyalg", "RSA", "-keysize", "2048", "-sigalg", "SHA256withRSA", "-validity", "3650",
                    "-dname", subject, "-storepass:env", "THROWAWAY"], env=environment, check=True, capture_output=True)
    listing = subprocess.run(["keytool", "-list", "-v", "-keystore", store, "-storepass:env", "THROWAWAY"],
                             env=environment, check=True, capture_output=True, text=True).stdout
    material = base64.encodebytes(store.read_bytes()).decode()
    store.unlink()
    return dict(zip((*SECRETS, CERTIFICATE), (material, password, "throwaway", password,
                                              re.search(r"SHA256: ([A-F0-9:]{95})", listing)[1])))


def sign_for_qa(source, output, version_code):
    if any(os.environ.get(name) for name in SECRETS):
        raise ReleaseError("A private test build must not be given the release key")
    with tempfile.TemporaryDirectory(prefix="aksara-release-") as temporary:
        os.environ.update(throwaway_key(temporary, "CN=Aksara QA, OU=Not for release"))
        try:
            sign(source, output, version_code)
        finally:
            for name in (*SECRETS, CERTIFICATE):
                del os.environ[name]


def verify_identity(apk, version_code):
    result = run([tool("aapt"), "dump", "badging", str(apk)])
    package = re.search(r"^package: name='([^']+)' versionCode='([0-9]+)'", result.stdout, re.M)
    label = re.search(r"^application-label:'([^']*)'", result.stdout, re.M)
    if result.returncode or not package or not label:
        raise ReleaseError("The APK manifest cannot be read")
    if package[1] != APPLICATION_ID:
        raise ReleaseError(f"Application ID is {package[1]}, expected {APPLICATION_ID}")
    if int(package[2]) != version_code:
        raise ReleaseError(f"versionCode is {package[2]}, expected {version_code}")
    if label[1] != LABEL:
        raise ReleaseError(f"Application label is {label[1]}, expected {LABEL}")
    if re.search(r"^(application-debuggable|testOnly)", result.stdout, re.M):
        raise ReleaseError("A debuggable or test-only APK cannot be released")


def contents(apk):
    with zipfile.ZipFile(apk) as archive:
        return {item.filename: (item.CRC, item.file_size) for item in archive.infolist()
                if not re.fullmatch(r"META-INF/([^/]+\.(SF|RSA|DSA|EC)|MANIFEST\.MF)", item.filename)}


def verify_signature(apk, fingerprint):
    result = run([tool("apksigner"), "verify", "--verbose", "--print-certs", "--min-sdk-version", MIN_SDK, str(apk)])
    if result.returncode:
        raise ReleaseError("The signed APK does not verify")
    certificates = re.findall(r"certificate SHA-256 digest: ([a-f0-9]{64})", result.stdout)
    if set(certificates) != {fingerprint}:
        raise ReleaseError(f"Signing certificate does not match {CERTIFICATE}")
    if "Number of signers: 1" not in result.stdout:
        raise ReleaseError("The APK must have exactly one signer")
    if "CN=Android Debug" in result.stdout:
        raise ReleaseError("The Android debug certificate cannot sign a release")
    if not re.search(r"^Verified using v[23] scheme .*: true$", result.stdout, re.M):
        raise ReleaseError("APK Signature Scheme v2 or v3 is required")


def certificate(environment=os.environ):
    fingerprint = re.sub(r"[:\s]", "", environment.get(CERTIFICATE, "")).lower()
    if not re.fullmatch(r"[a-f0-9]{64}", fingerprint):
        raise ReleaseError(f"{CERTIFICATE} is not a SHA-256 certificate fingerprint")
    return fingerprint


def sign(source, output, version_code):
    keystore, fingerprint = signing_configuration()
    verify_identity(source, version_code)
    if run([tool("zipalign"), "-c", "-P", "16", "4", str(source)]).returncode:
        raise ReleaseError("The unsigned APK is not aligned")
    output.unlink(missing_ok=True)
    # Private (0700) directory, removed on success, failure and cancellation.
    with tempfile.TemporaryDirectory(prefix="aksara-release-") as temporary:
        key = Path(temporary, "release.p12")
        with open(os.open(key, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), "wb") as stream:
            stream.write(keystore)
        signed = Path(temporary, "signed.apk")
        passwords = {name: os.environ[name] for name in ("CORTEX_KEYSTORE_PASSWORD", "CORTEX_KEY_PASSWORD")}
        result = run([tool("apksigner"), "sign", "--ks", str(key), "--ks-type", "PKCS12",
                      "--ks-key-alias", os.environ["CORTEX_KEY_ALIAS"],
                      "--ks-pass", "env:CORTEX_KEYSTORE_PASSWORD", "--key-pass", "env:CORTEX_KEY_PASSWORD",
                      "--v4-signing-enabled", "false", "--out", str(signed), str(source)], passwords)
        key.unlink()
        if result.returncode:
            raise ReleaseError("apksigner rejected the PKCS12 keystore, alias or password")
        verify_signature(signed, fingerprint)
        verify_identity(signed, version_code)
        if contents(signed) != contents(source):
            raise ReleaseError("Signing changed the APK contents")
        output.parent.mkdir(parents=True, exist_ok=True)
        partial = output.with_name(output.name + ".partial")
        try:
            shutil.copyfile(signed, partial)
            verify_signature(partial, fingerprint)
            partial.replace(output)
        finally:
            partial.unlink(missing_ok=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    modes = parser.add_subparsers(dest="mode", required=True)
    modes.add_parser("configuration", help="only confirm that signing is fully configured")
    check = modes.add_parser("check")
    check.add_argument("apk", type=Path)
    verify = modes.add_parser("verify")
    verify.add_argument("apk", type=Path)
    signing = modes.add_parser("sign")
    signing.add_argument("apk", type=Path)
    signing.add_argument("output", type=Path)
    qa = modes.add_parser("qa")
    qa.add_argument("apk", type=Path)
    qa.add_argument("output", type=Path)
    for mode in (check, verify, signing, qa):
        mode.add_argument("--version-code", type=int, required=True)
    args = parser.parse_args()
    signal.signal(signal.SIGTERM, lambda *_: sys.exit(143))
    try:
        if args.mode == "configuration":
            signing_configuration()
        elif args.mode == "check":
            verify_identity(args.apk, args.version_code)
        elif args.mode == "verify":
            verify_signature(args.apk, certificate())
            verify_identity(args.apk, args.version_code)
        elif args.mode == "qa":
            sign_for_qa(args.apk, args.output, args.version_code)
        else:
            sign(args.apk, args.output, args.version_code)
    except ReleaseError as error:
        sys.exit(f"::error::{error}")
    print(f"Release {args.mode}: OK")


if __name__ == "__main__":
    main()
