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
    pairing_id: str = Field(min_length=1, max_length=128)
    device_id: str = Field(min_length=1, max_length=128)
    device_name: str = Field(min_length=1, max_length=128)
    pin: str = Field(min_length=1, max_length=16)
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


class StepExecutionState(str, Enum):
    PLANNED = "planned"
    PENDING_CLIENT = "pending_client"
    SUCCESS = "success"
    FAILED = "failed"
    CLARIFICATION_REQUIRED = "clarification_required"
    CONFIRMATION_REQUIRED = "confirmation_required"
    BLOCKED = "blocked"
    UNSUPPORTED = "unsupported"


class BrainMode(str, Enum):
    GEMINI = "gemini"
    OFFLINE_FALLBACK = "offline_fallback"


class AssistantQueryRequest(BaseModel):
    text: str = Field(min_length=1, max_length=4000)
    conversation_id: str | None = None
    source_device: TargetDevice = TargetDevice.ANDROID
    confirmed_step_ids: list[str] = Field(default_factory=list)


class PlannedStep(BaseModel):
    step_id: str
    target_device: TargetDevice
    action: str
    parameters: dict[str, Any] = Field(default_factory=dict)
    requires_confirmation: bool = False
    reason: str = ""
    depends_on: list[str] = Field(default_factory=list)
    status: StepExecutionState = StepExecutionState.PLANNED
    result: CommandResult | None = None


class PendingConfirmationItem(BaseModel):
    step_id: str
    target_device: TargetDevice
    action: str
    title: str
    description: str


class AssistantQueryResponse(BaseModel):
    conversation_id: str
    reply: str
    intent: str
    brain_mode: BrainMode
    needs_clarification: bool = False
    clarification_question: str | None = None
    diagnostic_detail: str | None = None
    steps: list[PlannedStep] = Field(default_factory=list)
    pending_confirmations: list[PendingConfirmationItem] = Field(default_factory=list)
    pending_client_steps: list[CommandRequest] = Field(default_factory=list)


class ConversationTurn(BaseModel):
    role: str
    text: str
    timestamp: int
    intent: str | None = None


class ConversationHistoryResponse(BaseModel):
    conversation_id: str
    turns: list[ConversationTurn] = Field(default_factory=list)
    pending_confirmations: list[PendingConfirmationItem] = Field(default_factory=list)


class TtsBackendChoice(str, Enum):
    AUTO = "auto"
    GEMINI_ONLINE = "gemini_online"
    PIPER_OFFLINE = "piper_offline"


class TtsRequest(BaseModel):
    text: str = Field(min_length=1, max_length=2000)
    backend: TtsBackendChoice = TtsBackendChoice.AUTO
    voice_name: str | None = None


class TtsResponse(BaseModel):
    success: bool
    backend_used: str
    mime_type: str = "audio/wav"
    audio_base64: str | None = None
    fallback_to_client_tts: bool = False
    detail: str = ""


class VoiceStatusResponse(BaseModel):
    gemini_tts_configured: bool
    gemini_tts_model: str
    piper_configured: bool
    piper_ready: bool
    default_voice: str


class ClientStepResultsRequest(BaseModel):
    conversation_id: str
    results: list[CommandResult] = Field(default_factory=list)


class RoutineDefinition(BaseModel):
    routine_id: str
    name: str
    description: str
    requires_confirmation: bool = False
    windows_actions: list[str] = Field(default_factory=list)
    android_actions: list[str] = Field(default_factory=list)


class RoutineTriggerRequest(BaseModel):
    routine_id: str
    confirmed: bool = False
    conversation_id: str | None = None


class RoutineTriggerResponse(BaseModel):
    routine_id: str
    status: ExecutionStatus
    message: str
    windows_results: list[CommandResult] = Field(default_factory=list)
    pending_client_steps: list[CommandRequest] = Field(default_factory=list)
