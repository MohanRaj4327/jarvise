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
