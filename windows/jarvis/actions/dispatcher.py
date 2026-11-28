"""Allowlisted Windows action dispatcher with confirmation gates."""

from collections import deque
from pathlib import Path
import time

from jarvis.actions.allowlist import WindowsAllowlistPolicy
from jarvis.actions.handlers import (
    handle_capture_screenshot,
    handle_file_operation,
    handle_lock_workstation,
    handle_media_control,
    handle_open_app,
    handle_open_approved_path,
    handle_run_workflow,
    handle_set_volume,
    handle_youtube_search,
)
from jarvis.actions.platform_adapter import WindowsPlatformAdapter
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

    def __init__(
        self,
        data_dir: Path | None = None,
        policy: WindowsAllowlistPolicy | None = None,
        adapter: WindowsPlatformAdapter | None = None,
    ) -> None:
        self._data_dir = data_dir or Path(".jarvis_data")
        self._policy = policy or WindowsAllowlistPolicy(self._data_dir)
        self._adapter = adapter or WindowsPlatformAdapter()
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

        result = self._dispatch(request)
        self._record(device_id, request.action, result)
        return result

    def _dispatch(self, request: CommandRequest) -> CommandResult:
        action = request.action
        if action == "get_system_info":
            return CommandResult(
                request_id=request.request_id,
                status=ExecutionStatus.SUCCESS,
                target_device=TargetDevice.WINDOWS,
                action=action,
                message="Retrieved Windows system telemetry.",
                data=collect_system_info(),
            )
        if action == "open_app":
            return handle_open_app(request, self._policy, self._adapter)
        if action == "open_approved_path":
            return handle_open_approved_path(request, self._policy, self._adapter)
        if action == "set_volume":
            return handle_set_volume(request, self._adapter)
        if action == "capture_screenshot":
            return handle_capture_screenshot(request, self._data_dir, self._adapter)
        if action == "lock_workstation":
            return handle_lock_workstation(request, self._adapter)
        if action == "media_control":
            return handle_media_control(request, self._adapter)
        if action == "file_operation":
            return handle_file_operation(request, self._policy)
        if action == "run_workflow":
            return handle_run_workflow(request, self._policy, self._adapter)
        if action == "youtube_search":
            return handle_youtube_search(request, self._adapter)

        return CommandResult(
            request_id=request.request_id,
            status=ExecutionStatus.UNSUPPORTED,
            target_device=TargetDevice.WINDOWS,
            action=action,
            message=f"No handler registered for '{action}'.",
            error_code="NOT_YET_IMPLEMENTED",
        )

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
