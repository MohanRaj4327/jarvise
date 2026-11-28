"""Tests for local LAN TLS certificate provisioning and fingerprint verification."""

from pathlib import Path
from cryptography import x509

from jarvis.security.tls import cert_sha256_fingerprint, ensure_lan_tls_cert


def test_lan_tls_cert_includes_san_ips_and_reuses_valid_cert(tmp_path: Path) -> None:
    tls_dir = tmp_path / "tls"
    bundle1 = ensure_lan_tls_cert(tls_dir, ["10.245.49.198"])
    assert bundle1.cert_path.is_file()
    assert bundle1.key_path.is_file()
    assert len(bundle1.sha256_fingerprint) == 64
    assert bundle1.sha256_fingerprint == cert_sha256_fingerprint(bundle1.cert_path)

    cert = x509.load_pem_x509_certificate(bundle1.cert_path.read_bytes())
    san = cert.extensions.get_extension_for_class(x509.SubjectAlternativeName).value
    ips = {str(ip) for ip in san.get_values_for_type(x509.IPAddress)}
    assert "127.0.0.1" in ips
    assert "10.245.49.198" in ips

    # Calling again with same IP reuses existing cert & fingerprint
    bundle2 = ensure_lan_tls_cert(tls_dir, ["10.245.49.198"])
    assert bundle2.sha256_fingerprint == bundle1.sha256_fingerprint
