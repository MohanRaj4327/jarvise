"""Cross-device AI orchestrator enforcing confirmation gates and truthful execution reporting."""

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
    """Coordinates NLU planning, conversation memory, confirmation gates, and execution."""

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

        # Handle natural-language confirmation/cancellation or explicit confirmed_step_ids
        # when pending confirmations exist from the previous turn.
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
                    brain_mode=BrainMode.OFFLINE_FALLBACK,
                    steps=[],
                )

            if lower_text in _CONFIRM_WORDS:
                confirmed_ids.update(c.step_id for c in record.pending_confirmations)

            resumed_steps = [s.model_copy(deep=True) for s in record.pending_steps]
            return self._execute_and_finalize(
                conv_id=conv_id,
                user_text=query.text,
                intent="confirmed_execution",
                brain_mode=BrainMode.OFFLINE_FALLBACK,
                base_reply="",
                steps=resumed_steps,
                confirmed_ids=confirmed_ids,
                device_id=device_id,
            )

        # Handle explicit long-term memory commands ("remember that ..." / "what do you remember")
        if self._memory is not None:
            remember_match = re.match(
                r"^(?:jarvis[,:\s]+)?remember\s+(?:that\s+)?(.+)$",
                query.text.strip(),
                flags=re.IGNORECASE,
            )
            if remember_match:
                fact = remember_match.group(1).strip().rstrip(".")
                key = f"note_{abs(hash(fact)) % 100000}"
                if " is " in fact:
                    lhs, rhs = fact.split(" is ", 1)
                    key = re.sub(r"[^a-z0-9_]+", "_", lhs.strip().lower()).strip("_") or key
                    val = rhs.strip()
                else:
                    val = fact
                saved = self._memory.set(key, val)
                reply = f"Saved to long-term memory ({saved.key}: {saved.value})."
                self._store.append_turns(conv_id, query.text, reply, intent="save_memory")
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
                self._store.append_turns(conv_id, query.text, reply, intent="read_memory")
                return AssistantQueryResponse(
                    conversation_id=conv_id,
                    reply=reply,
                    intent="read_memory",
                    brain_mode=BrainMode.OFFLINE_FALLBACK,
                )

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
        )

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
    ) -> AssistantQueryResponse:
        pending_confirmations: list[PendingConfirmationItem] = []
        pending_client_steps: list[CommandRequest] = []
        unexecuted_remaining: list[PlannedStep] = []
        halted_for_confirmation = False

        for step in steps:
            if halted_for_confirmation:
                unexecuted_remaining.append(step)
                continue

            if step.status == StepExecutionState.SUCCESS:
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
                halted_for_confirmation = True
                continue

            if step.target_device == TargetDevice.WINDOWS:
                cmd = CommandRequest(
                    request_id=step.step_id,
                    target_device=TargetDevice.WINDOWS,
                    action=step.action,
                    parameters=step.parameters,
                    confirmed=is_confirmed or not step.requires_confirmation,
                    conversation_id=conv_id,
                )
                result = self._dispatcher.execute(cmd, device_id=device_id)
                step.result = result
                step.status = self._map_result_status(result.status)
            else:
                step.status = StepExecutionState.PENDING_CLIENT
                pending_client_steps.append(
                    CommandRequest(
                        request_id=step.step_id,
                        target_device=TargetDevice.ANDROID,
                        action=step.action,
                        parameters=step.parameters,
                        confirmed=is_confirmed or not step.requires_confirmation,
                        conversation_id=conv_id,
                    )
                )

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
            steps=steps,
            pending_confirmations=pending_confirmations,
            pending_client_steps=pending_client_steps,
        )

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
                    f"Windows action '{step.action}' is planned but not yet executed: {step.result.message}"
                )
            elif step.status == StepExecutionState.FAILED and step.result is not None:
                segments.append(f"Windows action '{step.action}' failed: {step.result.message}")
            elif step.status == StepExecutionState.BLOCKED and step.result is not None:
                segments.append(f"Windows action '{step.action}' was blocked: {step.result.message}")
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
