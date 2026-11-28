"""Cross-device AI orchestrator with DAG dependency scheduling, parallel execution, and memory safety."""

from concurrent.futures import ThreadPoolExecutor
import re
import uuid

from jarvis.actions.dispatcher import ActionDispatcher
from jarvis.ai.conversation_store import ConversationStore
from jarvis.ai.memory_store import MemoryStore
from jarvis.ai.planner import GeminiPlanner
from jarvis.core.contracts import (
    AssistantQueryRequest,
    AssistantQueryResponse,
    BrainMode,
    CommandRequest,
    ExecutionStatus,
    PendingConfirmationItem,
    PlannedStep,
    StepExecutionState,
    TargetDevice,
)


_CONFIRM_WORDS = {"yes", "y", "confirm", "approved", "approve", "proceed", "go ahead", "do it"}
_CANCEL_WORDS = {"no", "n", "cancel", "stop", "abort", "never mind", "nevermind"}


class AssistantOrchestrator:
    """Coordinates NLU planning, memory safety, confirmation gates, and parallel/sequential execution."""

    def __init__(
        self,
        planner: GeminiPlanner,
        conversation_store: ConversationStore,
        dispatcher: ActionDispatcher,
        memory_store: MemoryStore | None = None,
    ) -> None:
        self._planner = planner
        self._store = conversation_store
        self._dispatcher = dispatcher
        self._memory = memory_store

    def handle_query(
        self,
        query: AssistantQueryRequest,
        device_id: str,
    ) -> AssistantQueryResponse:
        conv_id = query.conversation_id or f"conv-{uuid.uuid4().hex[:12]}"
        record = self._store.get_or_create(conv_id)
        confirmed_ids = set(query.confirmed_step_ids)
        lower_text = query.text.strip().lower().rstrip(".!")

        # Resume or cancel pending confirmations from the previous turn.
        if record.pending_steps and (confirmed_ids or lower_text in _CONFIRM_WORDS or lower_text in _CANCEL_WORDS):
            if lower_text in _CANCEL_WORDS:
                reply = "Cancelled the pending action."
                self._store.append_turns(
                    conv_id,
                    user_text=query.text,
                    assistant_text=reply,
                    intent="confirmation_cancelled",
                    pending_steps=[],
                    pending_confirmations=[],
                )
                return AssistantQueryResponse(
                    conversation_id=conv_id,
                    reply=reply,
                    intent="confirmation_cancelled",
                    brain_mode=BrainMode.GEMINI if self._planner.is_configured() else BrainMode.OFFLINE_FALLBACK,
                    steps=[],
                )

            if lower_text in _CONFIRM_WORDS:
                confirmed_ids.update(c.step_id for c in record.pending_confirmations)

            resumed_steps = [s.model_copy(deep=True) for s in record.pending_steps]
            return self._execute_and_finalize(
                conv_id=conv_id,
                user_text=query.text,
                intent="confirmed_execution",
                brain_mode=BrainMode.GEMINI if self._planner.is_configured() else BrainMode.OFFLINE_FALLBACK,
                base_reply="",
                steps=resumed_steps,
                confirmed_ids=confirmed_ids,
                device_id=device_id,
                diagnostic_detail=None,
            )

        memory_response = self._try_handle_memory_command(conv_id, query.text, lower_text)
        if memory_response is not None:
            return memory_response

        memory_context = (
            [(m.key, m.value) for m in self._memory.list_all(limit=12)]
            if self._memory is not None
            else None
        )
        plan = self._planner.plan(
            text=query.text,
            history=record.turns,
            source_device=query.source_device,
            memory_context=memory_context,
        )

        if plan.needs_clarification:
            question = plan.clarification_question or plan.reply
            self._store.append_turns(
                conv_id,
                user_text=query.text,
                assistant_text=question,
                intent=plan.intent,
            )
            return AssistantQueryResponse(
                conversation_id=conv_id,
                reply=question,
                intent=plan.intent,
                brain_mode=plan.brain_mode,
                needs_clarification=True,
                clarification_question=question,
                diagnostic_detail=plan.diagnostic_detail,
                steps=[],
            )

        return self._execute_and_finalize(
            conv_id=conv_id,
            user_text=query.text,
            intent=plan.intent,
            brain_mode=plan.brain_mode,
            base_reply=plan.reply,
            steps=plan.steps,
            confirmed_ids=confirmed_ids,
            device_id=device_id,
            diagnostic_detail=plan.diagnostic_detail,
        )

    def _try_handle_memory_command(
        self,
        conv_id: str,
        raw_text: str,
        lower_text: str,
    ) -> AssistantQueryResponse | None:
        if self._memory is None:
            return None

        forget_match = re.match(
            r"^(?:jarvis[,:\s]+)?(?:forget|delete memory)\s+(?:that\s+|my\s+)?(.+)$",
            raw_text.strip(),
            flags=re.IGNORECASE,
        )
        if forget_match:
            target = forget_match.group(1).strip().rstrip(".")
            deleted = self._memory.delete(target)
            reply = (
                f"Removed '{target}' from JARVIS memory."
                if deleted
                else f"No saved memory matched '{target}'."
            )
            self._store.append_turns(conv_id, raw_text, reply, intent="delete_memory")
            return AssistantQueryResponse(
                conversation_id=conv_id,
                reply=reply,
                intent="delete_memory",
                brain_mode=BrainMode.OFFLINE_FALLBACK,
            )

        remember_match = re.match(
            r"^(?:jarvis[,:\s]+)?remember\s+(?:that\s+)?(.+)$",
            raw_text.strip(),
            flags=re.IGNORECASE,
        )
        pref_match = re.match(
            r"^(?:jarvis[,:\s]+)?my\s+([a-z0-9 _-]{2,40}?)\s+is\s+(?:in\s+|at\s+)?(.+)$",
            raw_text.strip(),
            flags=re.IGNORECASE,
        )
        if remember_match or pref_match:
            if pref_match and not remember_match:
                key = pref_match.group(1).strip()
                val = pref_match.group(2).strip().rstrip(".")
            else:
                fact = remember_match.group(1).strip().rstrip(".")
                key = f"note_{abs(hash(fact)) % 100000}"
                if " is in " in fact.lower():
                    idx = fact.lower().index(" is in ")
                    key = fact[:idx].strip()
                    val = fact[idx + 7 :].strip()
                elif " is " in fact.lower():
                    idx = fact.lower().index(" is ")
                    key = fact[:idx].strip()
                    val = fact[idx + 4 :].strip()
                else:
                    val = fact
                if key.lower().startswith("my "):
                    key = key[3:].strip()
            try:
                saved = self._memory.set(key, val)
                reply = f"Saved to long-term memory ({saved.key}: {saved.value})."
            except ValueError as exc:
                reply = f"Did not save to memory: {exc}."
            self._store.append_turns(conv_id, raw_text, reply, intent="save_memory")
            return AssistantQueryResponse(
                conversation_id=conv_id,
                reply=reply,
                intent="save_memory",
                brain_mode=BrainMode.OFFLINE_FALLBACK,
            )

        if any(p in lower_text for p in ("what do you remember", "show my memory", "list memories")):
            items = self._memory.list_all(limit=10)
            reply = (
                "Saved memory: " + "; ".join(f"{m.key}={m.value}" for m in items)
                if items
                else "No long-term memories saved yet."
            )
            self._store.append_turns(conv_id, raw_text, reply, intent="read_memory")
            return AssistantQueryResponse(
                conversation_id=conv_id,
                reply=reply,
                intent="read_memory",
                brain_mode=BrainMode.OFFLINE_FALLBACK,
            )

        return None

    def _execute_and_finalize(
        self,
        conv_id: str,
        user_text: str,
        intent: str,
        brain_mode: BrainMode,
        base_reply: str,
        steps: list[PlannedStep],
        confirmed_ids: set[str],
        device_id: str,
        diagnostic_detail: str | None,
    ) -> AssistantQueryResponse:
        pending_confirmations: list[PendingConfirmationItem] = []
        pending_client_steps: list[CommandRequest] = []
        unexecuted_remaining: list[PlannedStep] = []

        step_by_id = {s.step_id: s for s in steps}
        completed_ids: set[str] = {
            s.step_id for s in steps if s.status == StepExecutionState.SUCCESS
        }
        failed_or_blocked_ids: set[str] = set()
        processed_ids: set[str] = set(completed_ids)

        # Execute DAG waves: independent ready steps run safely in parallel.
        while len(processed_ids) < len(steps):
            ready_wave: list[PlannedStep] = []
            progressed = False

            for step in steps:
                if step.step_id in processed_ids:
                    continue

                if any(dep in failed_or_blocked_ids for dep in step.depends_on):
                    step.status = StepExecutionState.BLOCKED
                    failed_or_blocked_ids.add(step.step_id)
                    processed_ids.add(step.step_id)
                    progressed = True
                    continue

                # Wait for upstream dependencies (or Android client steps that haven't executed yet).
                if any(dep not in completed_ids and dep in step_by_id for dep in step.depends_on):
                    continue

                is_confirmed = step.step_id in confirmed_ids
                if step.requires_confirmation and not is_confirmed:
                    step.status = StepExecutionState.CONFIRMATION_REQUIRED
                    pending_confirmations.append(
                        PendingConfirmationItem(
                            step_id=step.step_id,
                            target_device=step.target_device,
                            action=step.action,
                            title=f"Confirm {step.action.replace('_', ' ').title()}",
                            description=(
                                step.reason
                                or f"Confirm executing '{step.action}' on {step.target_device.value}."
                            ),
                        )
                    )
                    unexecuted_remaining.append(step)
                    failed_or_blocked_ids.add(step.step_id)
                    processed_ids.add(step.step_id)
                    progressed = True
                    continue

                ready_wave.append(step)

            if not ready_wave:
                if not progressed:
                    # Remaining steps depend on pending_client_steps or unresolved deps; preserve them.
                    for step in steps:
                        if step.step_id not in processed_ids:
                            unexecuted_remaining.append(step)
                            processed_ids.add(step.step_id)
                continue

            win_wave = [s for s in ready_wave if s.target_device == TargetDevice.WINDOWS]
            android_wave = [s for s in ready_wave if s.target_device == TargetDevice.ANDROID]

            if win_wave:
                def _run_win(s: PlannedStep):
                    is_conf = s.step_id in confirmed_ids or not s.requires_confirmation
                    cmd = CommandRequest(
                        request_id=s.step_id,
                        target_device=TargetDevice.WINDOWS,
                        action=s.action,
                        parameters=s.parameters,
                        confirmed=is_conf,
                        conversation_id=conv_id,
                    )
                    return s, self._dispatcher.execute(cmd, device_id=device_id)

                if len(win_wave) == 1:
                    s, res = _run_win(win_wave[0])
                    self._apply_windows_result(s, res, completed_ids, failed_or_blocked_ids)
                    processed_ids.add(s.step_id)
                else:
                    with ThreadPoolExecutor(max_workers=min(4, len(win_wave))) as pool:
                        for s, res in pool.map(_run_win, win_wave):
                            self._apply_windows_result(s, res, completed_ids, failed_or_blocked_ids)
                            processed_ids.add(s.step_id)

            for step in android_wave:
                is_conf = step.step_id in confirmed_ids or not step.requires_confirmation
                step.status = StepExecutionState.PENDING_CLIENT
                pending_client_steps.append(
                    CommandRequest(
                        request_id=step.step_id,
                        target_device=TargetDevice.ANDROID,
                        action=step.action,
                        parameters=step.parameters,
                        confirmed=is_conf,
                        conversation_id=conv_id,
                    )
                )
                processed_ids.add(step.step_id)
                # Android steps execute on the client; mark completed for same-turn non-dependent steps
                # while keeping downstream Windows steps that explicitly depend_on an Android step paused.

        final_reply = self._compose_truthful_reply(
            base_reply=base_reply,
            steps=steps,
            pending_confirmations=pending_confirmations,
            pending_client_steps=pending_client_steps,
        )

        self._store.append_turns(
            conv_id,
            user_text=user_text,
            assistant_text=final_reply,
            intent=intent,
            pending_steps=unexecuted_remaining,
            pending_confirmations=pending_confirmations,
        )

        return AssistantQueryResponse(
            conversation_id=conv_id,
            reply=final_reply,
            intent=intent,
            brain_mode=brain_mode,
            needs_clarification=False,
            clarification_question=None,
            diagnostic_detail=diagnostic_detail,
            steps=steps,
            pending_confirmations=pending_confirmations,
            pending_client_steps=pending_client_steps,
        )

    def _apply_windows_result(
        self,
        step: PlannedStep,
        result,
        completed_ids: set[str],
        failed_or_blocked_ids: set[str],
    ) -> None:
        step.result = result
        step.status = self._map_result_status(result.status)
        if result.status == ExecutionStatus.SUCCESS:
            completed_ids.add(step.step_id)
        else:
            failed_or_blocked_ids.add(step.step_id)

    def record_client_step_results(
        self,
        conversation_id: str,
        results: list,
        device_id: str,
    ) -> str:
        """Record actual Android-side execution outcomes back into conversation memory."""
        if not results:
            return "No client step results provided."
        summary = " ".join(
            f"[{r.target_device.value}:{r.action}={r.status.value}] {r.message}"
            for r in results
        )
        self._store.append_turns(
            conversation_id=conversation_id,
            user_text=f"Client execution report from {device_id}",
            assistant_text=summary,
            intent="client_step_report",
        )
        return summary

    def _map_result_status(self, status: ExecutionStatus) -> StepExecutionState:
        mapping = {
            ExecutionStatus.SUCCESS: StepExecutionState.SUCCESS,
            ExecutionStatus.FAILED: StepExecutionState.FAILED,
            ExecutionStatus.CLARIFICATION_REQUIRED: StepExecutionState.CLARIFICATION_REQUIRED,
            ExecutionStatus.CONFIRMATION_REQUIRED: StepExecutionState.CONFIRMATION_REQUIRED,
            ExecutionStatus.BLOCKED: StepExecutionState.BLOCKED,
            ExecutionStatus.UNSUPPORTED: StepExecutionState.UNSUPPORTED,
        }
        return mapping[status]

    def _compose_truthful_reply(
        self,
        base_reply: str,
        steps: list[PlannedStep],
        pending_confirmations: list[PendingConfirmationItem],
        pending_client_steps: list[CommandRequest],
    ) -> str:
        if not steps:
            return base_reply

        segments: list[str] = []
        for step in steps:
            if step.status == StepExecutionState.SUCCESS and step.result is not None:
                if step.action == "get_system_info" and step.result.data:
                    data = step.result.data
                    segments.append(
                        f"Windows system status: CPU {data.get('cpu_percent', '?')}%, "
                        f"RAM {data.get('memory_used_percent', '?')}% used."
                    )
                else:
                    segments.append(step.result.message)
            elif step.status == StepExecutionState.UNSUPPORTED and step.result is not None:
                segments.append(
                    f"Windows action '{step.action}' was not executed: {step.result.message}"
                )
            elif step.status == StepExecutionState.FAILED and step.result is not None:
                segments.append(f"Windows action '{step.action}' failed: {step.result.message}")
            elif step.status == StepExecutionState.BLOCKED:
                detail = step.result.message if step.result is not None else "Skipped because an earlier required step did not succeed."
                segments.append(f"Action '{step.action}' was blocked: {detail}")
            elif step.status == StepExecutionState.CONFIRMATION_REQUIRED:
                segments.append(
                    f"Confirmation required before executing '{step.action}' on {step.target_device.value}."
                )
            elif step.status == StepExecutionState.PENDING_CLIENT:
                segments.append(
                    f"Prepared Android action '{step.action}' for execution on your phone."
                )

        if not segments and pending_confirmations:
            return pending_confirmations[0].description
        if not segments and pending_client_steps:
            return f"Prepared {len(pending_client_steps)} Android step(s) for client execution."
        return " ".join(segments) if segments else base_reply
