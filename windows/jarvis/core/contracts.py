"""Versioned v1 Pydantic contracts aligned with shared/api-contracts/v1/contracts.json."""

from enum import Enum
from typing import Any
from pydantic import BaseModel, Field


class TargetDevice(str, Enum):
    ANDROID = "android"
    WINDOWS = "windows"


class ExecutionStatus(str, Enum):
    SUCCESS = "success"
    FAILED = "failed"
    CLARIFICATION_REQUIRED = "clarification_required"
    CONFIRMATION_REQUIRED = "confirmation_required"
    BLOCKED = "blocked"
    UNSUPPORTED = "unsupported"


class CommandRequest(BaseModel):
    request_id: str
    target_device: TargetDevice
    action: str
    parameters: dict[str, Any] = Field(default_factory=dict)
    confirmed: bool = False
    conversation_id: str | None = None


class CommandResult(BaseModel):
    request_id: str
    status: ExecutionStatus
    target_device: TargetDevice
    action: str
    message: str
    data: dict[str, Any] = Field(default_factory=dict)
    error_code: str | None = None


class HealthResponse(BaseModel):
    status: str = "ok"
    service: str
    version: str
    api_version: str
    gemini_configured: bool
    paired_devices_count: int = 0


class PairingInitRequest(BaseModel):
    client_name: str = "Android Device"


class PairingInitResponse(BaseModel):
    pairing_id: str
    challenge: str
    expires_at: int
    pin_required: bool = True


class PairingCompleteRequest(BaseModel):
    pairing_id: str
    device_id: str
    device_name: str
    pin: str
    client_public_hint: str = ""


class PairingCompleteResponse(BaseModel):
    paired: bool
    device_id: str
    device_name: str
    shared_secret: str
    api_version: str = "v1"


class PairedDeviceSummary(BaseModel):
    device_id: str
    device_name: str
    paired_at: int
    last_seen_at: int | None = None
    revoked: bool = False


class AuditEntry(BaseModel):
    timestamp: int
    device_id: str
    action: str
    status: ExecutionStatus
    summary: str
