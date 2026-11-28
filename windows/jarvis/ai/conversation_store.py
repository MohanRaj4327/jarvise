"""Persistent multi-turn conversation store with bounded history and pending step state."""

from dataclasses import asdict, dataclass, field
import json
import os
from pathlib import Path
from threading import Lock
import time

from jarvis.core.contracts import ConversationTurn, PendingConfirmationItem, PlannedStep
from jarvis.core.logging_config import redact_secrets


@dataclass
class ConversationRecord:
    """In-memory and on-disk representation of a single conversation thread."""

    conversation_id: str
    updated_at: int
    turns: list[ConversationTurn] = field(default_factory=list)
    pending_steps: list[PlannedStep] = field(default_factory=list)
    pending_confirmations: list[PendingConfirmationItem] = field(default_factory=list)


class ConversationStore:
    """Thread-safe JSON-backed store for multi-turn conversation context."""

    def __init__(
        self,
        data_dir: Path,
        max_turns_per_conversation: int = 20,
        max_conversations: int = 50,
    ) -> None:
        self._data_dir = data_dir
        self._store_path = data_dir / "conversations.json"
        self._max_turns = max_turns_per_conversation
        self._max_conversations = max_conversations
        self._lock = Lock()
        self._records: dict[str, ConversationRecord] = {}
        self._load()

    def _load(self) -> None:
        if not self._store_path.exists():
            return
        raw = json.loads(self._store_path.read_text(encoding="utf-8"))
        for item in raw:
            turns = [ConversationTurn(**t) for t in item.get("turns", [])]
            steps = [PlannedStep(**s) for s in item.get("pending_steps", [])]
            confirmations = [
                PendingConfirmationItem(**c) for c in item.get("pending_confirmations", [])
            ]
            rec = ConversationRecord(
                conversation_id=item["conversation_id"],
                updated_at=item.get("updated_at", 0),
                turns=turns,
                pending_steps=steps,
                pending_confirmations=confirmations,
            )
            self._records[rec.conversation_id] = rec

    def _save(self) -> None:
        self._data_dir.mkdir(parents=True, exist_ok=True)
        # Keep most recently updated conversations bounded.
        sorted_records = sorted(
            self._records.values(),
            key=lambda r: r.updated_at,
            reverse=True,
        )[: self._max_conversations]
        self._records = {r.conversation_id: r for r in sorted_records}

        payload = []
        for rec in sorted_records:
            payload.append(
                {
                    "conversation_id": rec.conversation_id,
                    "updated_at": rec.updated_at,
                    "turns": [t.model_dump() for t in rec.turns[-self._max_turns :]],
                    "pending_steps": [s.model_dump() for s in rec.pending_steps],
                    "pending_confirmations": [c.model_dump() for c in rec.pending_confirmations],
                }
            )
        tmp_path = self._store_path.with_suffix(".json.tmp")
        tmp_path.write_text(json.dumps(payload, indent=2), encoding="utf-8")
        os.replace(tmp_path, self._store_path)

    def get(self, conversation_id: str) -> ConversationRecord | None:
        with self._lock:
            return self._records.get(conversation_id)

    def get_or_create(self, conversation_id: str) -> ConversationRecord:
        with self._lock:
            rec = self._records.get(conversation_id)
            if rec is None:
                rec = ConversationRecord(
                    conversation_id=conversation_id,
                    updated_at=int(time.time()),
                )
                self._records[conversation_id] = rec
            return rec

    def append_turns(
        self,
        conversation_id: str,
        user_text: str,
        assistant_text: str,
        intent: str | None = None,
        pending_steps: list[PlannedStep] | None = None,
        pending_confirmations: list[PendingConfirmationItem] | None = None,
    ) -> ConversationRecord:
        now = int(time.time())
        with self._lock:
            rec = self._records.get(conversation_id)
            if rec is None:
                rec = ConversationRecord(conversation_id=conversation_id, updated_at=now)
                self._records[conversation_id] = rec
            rec.updated_at = now
            rec.turns.append(
                ConversationTurn(
                    role="user",
                    text=redact_secrets(user_text),
                    timestamp=now,
                    intent=intent,
                )
            )
            rec.turns.append(
                ConversationTurn(
                    role="assistant",
                    text=redact_secrets(assistant_text),
                    timestamp=now,
                    intent=intent,
                )
            )
            rec.turns = rec.turns[-self._max_turns :]
            rec.pending_steps = list(pending_steps or [])
            rec.pending_confirmations = list(pending_confirmations or [])
            self._save()
            return rec

    def delete(self, conversation_id: str) -> bool:
        with self._lock:
            if conversation_id not in self._records:
                return False
            del self._records[conversation_id]
            self._save()
            return True
