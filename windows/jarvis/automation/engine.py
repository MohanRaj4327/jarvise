"""Cross-device automation engine coordinating Windows and Android steps."""

from dataclasses import dataclass
import uuid

from jarvis.actions.dispatcher import ActionDispatcher
from jarvis.core.contracts import (
    CommandRequest,
    CommandResult,
    ExecutionStatus,
    RoutineDefinition,
    RoutineTriggerResponse,
    TargetDevice,
)


@dataclass(frozen=True)
class _RoutineStepSpec:
    target_device: TargetDevice
    action: str
    parameters: dict[str, object]
    requires_confirmation: bool = False


@dataclass(frozen=True)
class _RoutineSpec:
    definition: RoutineDefinition
    steps: tuple[_RoutineStepSpec, ...]


_ROUTINES: dict[str, _RoutineSpec] = {
    "deep_study_sync": _RoutineSpec(
        definition=RoutineDefinition(
            routine_id="deep_study_sync",
            name="Deep Study Sync",
            description="Enable Android Study Mode, lower Windows volume to 20%, and open study workspace.",
            requires_confirmation=False,
            windows_actions=["set_volume", "run_workflow"],
            android_actions=["set_study_mode"],
        ),
        steps=(
            _RoutineStepSpec(TargetDevice.WINDOWS, "set_volume", {"level": 20}),
            _RoutineStepSpec(TargetDevice.WINDOWS, "run_workflow", {"workflow": "focus_workspace"}),
            _RoutineStepSpec(TargetDevice.ANDROID, "set_study_mode", {"enabled": "on"}),
        ),
    ),
    "morning_briefing_sync": _RoutineSpec(
        definition=RoutineDefinition(
            routine_id="morning_briefing_sync",
            name="Morning Briefing Sync",
            description="Collect Windows health briefing and fetch phone battery telemetry.",
            requires_confirmation=False,
            windows_actions=["run_workflow"],
            android_actions=["get_battery_info"],
        ),
        steps=(
            _RoutineStepSpec(TargetDevice.WINDOWS, "run_workflow", {"workflow": "morning_briefing"}),
            _RoutineStepSpec(TargetDevice.ANDROID, "get_battery_info", {}),
        ),
    ),
    "lockdown_sync": _RoutineSpec(
        definition=RoutineDefinition(
            routine_id="lockdown_sync",
            name="Workstation Lockdown Sync",
            description="Lock Windows PC, turn off phone flashlight, and enable Study Mode.",
            requires_confirmation=True,
            windows_actions=["lock_workstation"],
            android_actions=["toggle_flashlight", "set_study_mode"],
        ),
        steps=(
            _RoutineStepSpec(TargetDevice.WINDOWS, "lock_workstation", {}, requires_confirmation=True),
            _RoutineStepSpec(TargetDevice.ANDROID, "toggle_flashlight", {"state": "off"}),
            _RoutineStepSpec(TargetDevice.ANDROID, "set_study_mode", {"enabled": "on"}),
        ),
    ),
}


class AutomationEngine:
    """Executes cross-device automation routines with confirmation gates."""

    def __init__(self, dispatcher: ActionDispatcher) -> None:
        self._dispatcher = dispatcher

    def list_routines(self) -> list[RoutineDefinition]:
        return [spec.definition for spec in _ROUTINES.values()]

    def trigger(
        self,
        routine_id: str,
        device_id: str,
        confirmed: bool = False,
        conversation_id: str | None = None,
    ) -> RoutineTriggerResponse:
        spec = _ROUTINES.get(routine_id)
        if spec is None:
            return RoutineTriggerResponse(
                routine_id=routine_id,
                status=ExecutionStatus.BLOCKED,
                message=f"Routine '{routine_id}' is not in the allowlisted automation catalog.",
            )

        if spec.definition.requires_confirmation and not confirmed:
            return RoutineTriggerResponse(
                routine_id=routine_id,
                status=ExecutionStatus.CONFIRMATION_REQUIRED,
                message=f"Confirmation required before triggering '{spec.definition.name}'.",
            )

        win_results: list[CommandResult] = []
        android_steps: list[CommandRequest] = []

        for step in spec.steps:
            req_id = f"auto-{uuid.uuid4().hex[:8]}"
            if step.target_device == TargetDevice.WINDOWS:
                res = self._dispatcher.execute(
                    CommandRequest(
                        request_id=req_id,
                        target_device=TargetDevice.WINDOWS,
                        action=step.action,
                        parameters=dict(step.parameters),
                        confirmed=confirmed or not step.requires_confirmation,
                        conversation_id=conversation_id,
                    ),
                    device_id=device_id,
                )
                win_results.append(res)
            else:
                android_steps.append(
                    CommandRequest(
                        request_id=req_id,
                        target_device=TargetDevice.ANDROID,
                        action=step.action,
                        parameters=dict(step.parameters),
                        confirmed=confirmed or not step.requires_confirmation,
                        conversation_id=conversation_id,
                    )
                )

        all_win_ok = all(r.status == ExecutionStatus.SUCCESS for r in win_results)
        overall = ExecutionStatus.SUCCESS if all_win_ok else ExecutionStatus.FAILED
        summary = " ".join(r.message for r in win_results)
        if android_steps:
            summary = f"{summary} Prepared {len(android_steps)} Android step(s).".strip()
        return RoutineTriggerResponse(
            routine_id=routine_id,
            status=overall,
            message=summary,
            windows_results=win_results,
            pending_client_steps=android_steps,
        )
