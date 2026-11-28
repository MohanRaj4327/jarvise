"""Local LAN TLS certificate provisioning and SHA-256 fingerprint inspection."""

from dataclasses import dataclass
import datetime as dt
import ipaddress
from pathlib import Path
import socket

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.x509.oid import NameOID


@dataclass(frozen=True)
class TlsBundle:
    cert_path: Path
    key_path: Path
    sha256_fingerprint: str
    san_ips: tuple[str, ...]


def detect_local_ipv4_addresses() -> list[str]:
    """Return non-loopback private IPv4 addresses for local LAN binding."""
    ips: list[str] = []
    try:
        hostname = socket.gethostname()
        for info in socket.getaddrinfo(hostname, None, socket.AF_INET):
            addr = info[4][0]
            ip_obj = ipaddress.ip_address(addr)
            if ip_obj.is_private and not ip_obj.is_loopback and addr not in ips:
                ips.append(addr)
    except OSError:
        pass
    return ips


def cert_sha256_fingerprint(cert_path: Path) -> str:
    """Return lowercase 64-hex SHA-256 fingerprint of a PEM X.509 certificate."""
    cert = x509.load_pem_x509_certificate(cert_path.read_bytes())
    return cert.fingerprint(hashes.SHA256()).hex()


def ensure_lan_tls_cert(cert_dir: Path, lan_ips: list[str] | None = None) -> TlsBundle:
    """Create or reuse a local X.509 SAN certificate for encrypted Android-to-PC LAN links."""
    cert_dir.mkdir(parents=True, exist_ok=True)
    cert_path = cert_dir / "jarvis-lan.crt"
    key_path = cert_dir / "jarvis-lan.key"

    target_ips = ["127.0.0.1"]
    for raw in lan_ips or detect_local_ipv4_addresses():
        if raw not in target_ips:
            target_ips.append(raw)

    if cert_path.is_file() and key_path.is_file():
        existing = x509.load_pem_x509_certificate(cert_path.read_bytes())
        try:
            san = existing.extensions.get_extension_for_class(x509.SubjectAlternativeName).value
            existing_ips = {str(ip) for ip in san.get_values_for_type(x509.IPAddress)}
            if set(target_ips).issubset(existing_ips):
                return TlsBundle(
                    cert_path=cert_path,
                    key_path=key_path,
                    sha256_fingerprint=existing.fingerprint(hashes.SHA256()).hex(),
                    san_ips=tuple(target_ips),
                )
        except x509.ExtensionNotFound:
            pass

    key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    now = dt.datetime.now(dt.timezone.utc)
    subject = issuer = x509.Name(
        [
            x509.NameAttribute(NameOID.COMMON_NAME, "JARVIS 2.0 Local Companion"),
            x509.NameAttribute(NameOID.ORGANIZATION_NAME, "JARVIS Local LAN"),
        ]
    )

    san_entries: list[x509.GeneralName] = [x509.DNSName("localhost")]
    for ip_str in target_ips:
        san_entries.append(x509.IPAddress(ipaddress.ip_address(ip_str)))

    cert = (
        x509.CertificateBuilder()
        .subject_name(subject)
        .issuer_name(issuer)
        .public_key(key.public_key())
        .serial_number(x509.random_serial_number())
        .not_valid_before(now - dt.timedelta(minutes=5))
        .not_valid_after(now + dt.timedelta(days=365))
        .add_extension(x509.SubjectAlternativeName(san_entries), critical=False)
        .add_extension(x509.BasicConstraints(ca=False, path_length=None), critical=True)
        .sign(key, hashes.SHA256())
    )

    key_path.write_bytes(
        key.private_bytes(
            encoding=serialization.Encoding.PEM,
            format=serialization.PrivateFormat.PKCS8,
            encryption_algorithm=serialization.NoEncryption(),
        )
    )
    cert_path.write_bytes(cert.public_bytes(serialization.Encoding.PEM))

    return TlsBundle(
        cert_path=cert_path,
        key_path=key_path,
        sha256_fingerprint=cert.fingerprint(hashes.SHA256()).hex(),
        san_ips=tuple(target_ips),
    )


if __name__ == "__main__":
    import sys

    out_dir = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(".jarvis_data/tls")
    ips = sys.argv[2:] if len(sys.argv) > 2 else None
    bundle = ensure_lan_tls_cert(out_dir, ips)
    print(f"CERT={bundle.cert_path}")
    print(f"KEY={bundle.key_path}")
    print(f"FINGERPRINT={bundle.sha256_fingerprint}")
    print(f"SAN_IPS={','.join(bundle.san_ips)}")
