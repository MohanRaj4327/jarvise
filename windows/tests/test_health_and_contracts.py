"""Phase 1 tests for Windows Companion health, contracts, and HMAC primitives."""

from fastapi.testclient import TestClient

from jarvis.main import create_app
from jarvis.security.hmac_auth import NonceCache, sign_request


def test_health_endpoint() -> None:
    client = TestClient(create_app())
    response = client.get("/api/v1/health")
    assert response.status_code == 200
    payload = response.json()
    assert payload["status"] == "ok"
    assert payload["api_version"] == "v1"
    assert "gemini_configured" in payload


def test_capabilities_endpoint() -> None:
    client = TestClient(create_app())
    response = client.get("/api/v1/capabilities")
    assert response.status_code == 200
    data = response.json()
    action_names = {item["name"] for item in data["actions"]}
    assert {"open_app", "lock_workstation", "get_system_info"}.issubset(action_names)


def test_hmac_signing_and_nonce_replay() -> None:
    secret = b"test-shared-secret"
    sig1 = sign_request(secret, "POST", "/api/v1/commands/execute", "1700000000", "abc", b"{}")
    sig2 = sign_request(secret, "POST", "/api/v1/commands/execute", "1700000000", "abc", b"{}")
    assert sig1 == sig2
    assert len(sig1) == 64

    cache = NonceCache(ttl_seconds=60)
    assert cache.check_and_record("dev1:abc", now=100.0) is True
    assert cache.check_and_record("dev1:abc", now=120.0) is False
    assert cache.check_and_record("dev1:abc", now=161.0) is True
