"""Builds Kiwi's signing keystore from a secret phrase.

The same phrase always gives the same RSA key and the same certificate, so every
build is signed identically and Android accepts new versions as updates.
The phrase comes from the KIWI_SIGNING_SEED repository secret and is never stored.

Usage: KIWI_SIGNING_SEED=... python3 make_keystore.py <out.p12>
Prints the keystore password to stdout.
"""
import datetime
import hashlib
import os
import sys

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.hazmat.primitives.serialization import pkcs12
from cryptography.x509.oid import NameOID


class Stream:
    """Deterministic byte stream: SHA-256 in counter mode over the seed."""

    def __init__(self, seed: bytes, label: bytes):
        self.key = hashlib.sha256(b"kiwi-signing-v1|" + label + b"|" + seed).digest()
        self.counter = 0

    def bytes(self, n: int) -> bytes:
        out = b""
        while len(out) < n:
            out += hashlib.sha256(self.key + self.counter.to_bytes(8, "big")).digest()
            self.counter += 1
        return out[:n]

    def int(self, bits: int) -> int:
        return int.from_bytes(self.bytes((bits + 7) // 8), "big") >> ((8 - bits % 8) % 8)


SMALL_PRIMES = [p for p in range(3, 2000) if all(p % d for d in range(2, int(p ** 0.5) + 1))]


def is_probable_prime(n: int, rnd: Stream) -> bool:
    if n < 2:
        return False
    for p in SMALL_PRIMES:
        if n % p == 0:
            return n == p
    d, r = n - 1, 0
    while d % 2 == 0:
        d //= 2
        r += 1
    for _ in range(64):
        a = 2 + rnd.int(n.bit_length()) % (n - 3)
        x = pow(a, d, n)
        if x in (1, n - 1):
            continue
        for _ in range(r - 1):
            x = pow(x, 2, n)
            if x == n - 1:
                break
        else:
            return False
    return True


def gen_prime(rnd: Stream, bits: int, e: int) -> int:
    while True:
        c = rnd.int(bits) | (3 << (bits - 2)) | 1
        if (c - 1) % e != 0 and is_probable_prime(c, rnd):
            return c


def main() -> None:
    seed = os.environ.get("KIWI_SIGNING_SEED", "").encode()
    if len(seed) < 12:
        sys.exit("KIWI_SIGNING_SEED secret is missing or shorter than 12 characters")
    out = sys.argv[1]

    e = 65537
    p = gen_prime(Stream(seed, b"p"), 1536, e)
    q = gen_prime(Stream(seed, b"q"), 1536, e)
    if p < q:
        p, q = q, p
    n = p * q
    d = pow(e, -1, (p - 1) * (q - 1))
    key = rsa.RSAPrivateNumbers(
        p, q, d, d % (p - 1), d % (q - 1), pow(q, -1, p), rsa.RSAPublicNumbers(e, n)
    ).private_key()

    name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "Kiwi"),
                      x509.NameAttribute(NameOID.ORGANIZATION_NAME, "Kiwi")])
    # Fixed fields + deterministic RSA PKCS#1 v1.5 signature = identical certificate every time.
    cert = (
        x509.CertificateBuilder()
        .subject_name(name)
        .issuer_name(name)
        .public_key(key.public_key())
        .serial_number(1)
        .not_valid_before(datetime.datetime(2026, 1, 1, tzinfo=datetime.timezone.utc))
        .not_valid_after(datetime.datetime(2125, 12, 31, tzinfo=datetime.timezone.utc))
        .sign(key, hashes.SHA256())
    )

    password = hashlib.sha256(b"kiwi-store|" + seed).hexdigest()[:32]
    data = pkcs12.serialize_key_and_certificates(
        b"kiwi", key, cert, None, serialization.BestAvailableEncryption(password.encode())
    )
    with open(out, "wb") as f:
        f.write(data)
    print(password)


if __name__ == "__main__":
    main()
