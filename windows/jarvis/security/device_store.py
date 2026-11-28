"""Persistent store for paired Android devices using Windows DPAPI encryption when available."""

import base64
import ctypes
import json
import os
import time
from ctypes import wintypes
from dataclasses import asdict, dataclass
from pathlib import Path
from threading import Lock


@dataclass
class PairedDevice:
    device_id: str
    device_name: str
    shared_secret: str
    paired_at: int
    last_seen_at: int | None = None
    revoked: bool = False


class _DataBlob(ctypes.Structure):
    _fields_ = [("cbData", wintypes.DWORD), ("pbData", ctypes.POINTER(ctypes.c_byte))]


def _dpapi_protect(raw: bytes) -> bytes:
    if os.name != "nt":
        return raw
    crypt32 = ctypes.windll.crypt32
    kernel32 = ctypes.windll.kernel32
    in_buf = (ctypes.c_byte * len(raw)).from_buffer_copy(raw)
    blob_in = _DataBlob(len(raw), in_buf)
    blob_out = _DataBlob()
    if not crypt32.CryptProtectData(
        ctypes.byref(blob_in), None, None, None, None, 0, ctypes.byref(blob_out)
    ):
        raise OSError("CryptProtectData failed")
    try:
        return ctypes.string_at(blob_out.pbData, blob_out.cbData)
    finally:
        kernel32.LocalFree(blob_out.pbData)


def _dpapi_unprotect(protected: bytes) -> bytes:
    if os.name != "nt":
        return protected
    crypt32 = ctypes.windll.crypt32
    kernel32 = ctypes.windll.kernel32
    in_buf = (ctypes.c_byte * len(protected)).from_buffer_copy(protected)
    blob_in = _DataBlob(len(protected), in_buf)
    blob_out = _DataBlob()
    if not crypt32.CryptUnprotectData(
        ctypes.byref(blob_in), None, None, None, None, 0, ctypes.byref(blob_out)
    ):
        raise OSError("CryptUnprotectData failed")
    try:
        return ctypes.string_at(blob_out.pbData, blob_out.cbData)
    finally:
        kernel32.LocalFree(blob_out.pbData)


class DeviceStore:
    """Thread-safe paired device registry persisted under data_dir."""

    def __init__(self, data_dir: Path, use_dpapi: bool = True) -> None:
        self._data_dir = data_dir
        self._store_path = data_dir / "paired_devices.json"
        self._use_dpapi = use_dpapi and os.name == "nt"
        self._lock = Lock()
        self._devices: dict[str, PairedDevice] = {}
        self._load()

    def _encode_secret(self, secret: str) -> str:
        raw = secret.encode("utf-8")
        if self._use_dpapi:
            return "dpapi:" + base64.b64encode(_dpapi_protect(raw)).decode("ascii")
        return "b64:" + base64.b64encode(raw).decode("ascii")

    def _decode_secret(self, stored: str) -> str:
        if stored.startswith("dpapi:"):
            raw = base64.b64decode(stored.removeprefix("dpapi:"))
            return _dpapi_unprotect(raw).decode("utf-8")
        if stored.startswith("b64:"):
            return base64.b64decode(stored.removeprefix("b64:")).decode("utf-8")
        return stored

    def _load(self) -> None:
        if not self._store_path.exists():
            return
        raw_items = json.loads(self._store_path.read_text(encoding="utf-8"))
        for item in raw_items:
            item["shared_secret"] = self._decode_secret(item["shared_secret"])
            device = PairedDevice(**item)
            self._devices[device.device_id] = device

    def _save(self) -> None:
        self._data_dir.mkdir(parents=True, exist_ok=True)
        serialized = []
        for device in self._devices.values():
            entry = asdict(device)
            entry["shared_secret"] = self._encode_secret(device.shared_secret)
            serialized.append(entry)
        self._store_path.parent.mkdir(parents=True, exist_ok=True)
        tmp_path = self._store_path.with_suffix(".json.tmp")
        tmp_path.write_text(json.dumps(serialized, indent=2), encoding="utf-8")
        os.replace(tmp_path, self._store_path)

    def upsert(self, device: PairedDevice) -> PairedDevice:
        with self._lock:
            self._devices[device.device_id] = device
            self._save()
            return device

    def get(self, device_id: str) -> PairedDevice | None:
        with self._lock:
            return self._devices.get(device_id)

    def touch_last_seen(self, device_id: str) -> None:
        with self._lock:
            dev = self._devices.get(device_id)
            if dev is not None:
                dev.last_seen_at = int(time.time())
                self._save()

    def list_all(self) -> list[PairedDevice]:
        with self._lock:
            return list(self._devices.values())

    def revoke(self, device_id: str) -> bool:
        with self._lock:
            dev = self._devices.get(device_id)
            if dev is None:
                return False
            dev.revoked = True
            self._save()
            return True

    def active_count(self) -> int:
        with self._lock:
            return sum(1 for d in self._devices.values() if not d.revoked)
