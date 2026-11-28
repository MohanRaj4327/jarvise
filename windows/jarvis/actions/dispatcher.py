"""Allowlisted Windows action dispatcher with confirmation gates."""

from collections import deque
import time

from jarvis.actions.registry import SUPPORTED_WINDOWS_ACTIONS
from jarvis.actions.system_info import collect_system_info
from jarvis.core.contracts import (
    AuditEntry,
    CommandRequest,
    CommandResult,
    ExecutionStatus,
    TargetDevice,
)


class ActionDispatcher:
    """Executes validated, allowlisted Windows actions and logs redacted audit entries."""

    def __init__(self) -> None:
        self._specs = {spec.name: spec for spec in SUPPORTED_WINDOWS_ACTIONS}
        self._audit: deque[AuditEntry] = deque(maxlen=200)

    def recent_audit(self) -> list[AuditEntry]:
        return list(self._audit)

    def execute(self, request: CommandRequest, device_id: str) -> CommandResult:
        if request.target_device != TargetDevice.WINDOWS:
            result = CommandResult(
                request_id=request.request_id,
                status=ExecutionStatus.UNSUPPORTED,
                target_device=request.target_device,
                action=request.action,
                message="Windows companion only executes commands targeted at windows.",
                error_code="WRONG_TARGET_DEVICE",
            )
            self._record(device_id, request.action, result)
            return result

        spec = self._specs.get(request.action)
        if spec is None:
            result = CommandResult(
                request_id=request.request_id,
                status=ExecutionStatus.BLOCKED,
                target_device=TargetDevice.WINDOWS,
                action=request.action,
                message=f"Action '{request.action}' is not in the Windows allowlist.",
                error_code="ACTION_NOT_ALLOWLISTED",
            )
            self._record(device_id, request.action, result)
            return result

        if spec.requires_confirmation and not request.confirmed:
            result = CommandResult(
                request_id=request.request_id,
                status=ExecutionStatus.CONFIRMATION_REQUIRED,
                target_device=TargetDevice.WINDOWS,
                action=request.action,
                message=f"Explicit user confirmation is required before executing '{request.action}'.",
                error_code="CONFIRMATION_REQUIRED",
            )
            self._record(device_id, request.action, result)
            return result

        if request.action == "get_system_info":
            info = collect_system_info()
            result = CommandResult(
                request_id=request.request_id,
                status=ExecutionStatus.SUCCESS,
                target_device=TargetDevice.WINDOWS,
                action=request.action,
                message="Retrieved Windows system telemetry.",
                data=info,
            )
        else:
            result = CommandResult(
                request_id=request.request_id,
                status=ExecutionStatus.UNSUPPORTED,
                target_device=TargetDevice.WINDOWS,
                action=request.action,
                message=f"Handler for '{request.action}' will be activated in Phase 7.",
                error_code="NOT_YET_IMPLEMENTED",
            )

        self._record(device_id, request.action, result)
        return result

    def _record(self, device_id: str, action: str, result: CommandResult) -> None:
        self._audit.append(
            AuditEntry(
                timestamp=int(time.time()),
                device_id=device_id,
                action=action,
                status=result.status,
                summary=result.message,
            )
        )
