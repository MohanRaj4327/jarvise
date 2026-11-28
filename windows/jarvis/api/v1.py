"""Version 1 API router with pairing, HMAC auth, telemetry, and command execution."""

from fastapi import APIRouter, Depends, HTTPException, Request, WebSocket, WebSocketDisconnect, status
from pydantic import BaseModel

from jarvis.actions.registry import SUPPORTED_WINDOWS_ACTIONS
from jarvis.actions.system_info import collect_system_info
from jarvis.ai.memory_store import MemoryEntry
from jarvis.core.contracts import (
    AssistantQueryRequest,
    AssistantQueryResponse,
    AuditEntry,
    ClientStepResultsRequest,
    CommandRequest,
    CommandResult,
    ConversationHistoryResponse,
    HealthResponse,
    PairedDeviceSummary,
    PairingCompleteRequest,
    PairingCompleteResponse,
    PairingInitRequest,
    PairingInitResponse,
    RoutineDefinition,
    RoutineTriggerRequest,
    RoutineTriggerResponse,
    TtsRequest,
    TtsResponse,
    VoiceStatusResponse,
)
from jarvis.security.device_store import PairedDevice


class _MemoryPutRequest(BaseModel):
    value: str


def create_v1_router() -> APIRouter:
    """Create the /api/v1 router bound to app state dependencies."""
    router = APIRouter(prefix="/api/v1", tags=["v1"])

    async def require_auth(
        request: Request,
    ) -> PairedDevice:
        authenticator = request.app.state.authenticator
        return await authenticator.verify(
            request=request,
            x_jarvis_device_id=request.headers.get("X-Jarvis-Device-Id"),
            x_jarvis_timestamp=request.headers.get("X-Jarvis-Timestamp"),
            x_jarvis_nonce=request.headers.get("X-Jarvis-Nonce"),
            x_jarvis_signature=request.headers.get("X-Jarvis-Signature"),
        )

    @router.get("/health", response_model=HealthResponse)
    def health_check(request: Request) -> HealthResponse:
        settings = request.app.state.settings
        store = request.app.state.device_store
        return HealthResponse(
            status="ok",
            service=settings.app_name,
            version=settings.app_version,
            api_version=settings.api_version,
            gemini_configured=bool(settings.gemini_api_key.strip()),
            paired_devices_count=store.active_count(),
        )

    @router.get("/capabilities")
    def list_capabilities() -> dict[str, object]:
        return {
            "api_version": "v1",
            "device": "windows",
            "actions": [
                {
                    "name": spec.name,
                    "description": spec.description,
                    "requires_confirmation": spec.requires_confirmation,
                }
                for spec in SUPPORTED_WINDOWS_ACTIONS
            ],
        }

    @router.post("/pair/init", response_model=PairingInitResponse)
    def pair_init(payload: PairingInitRequest, request: Request) -> PairingInitResponse:
        limiter = request.app.state.rate_limiter
        client_key = f"pair:{request.client.host if request.client else 'local'}"
        if not limiter.allow(client_key):
            raise HTTPException(status_code=status.HTTP_429_TOO_MANY_REQUESTS, detail="Too many pairing requests")
        pairing = request.app.state.pairing_manager
        logger = request.app.state.logger
        session = pairing.create_session(client_name=payload.client_name)
        # Display PIN locally on host console for user entry; never return PIN in HTTP payload.
        logger.info("JARVIS pairing initiated for '%s' (id=%s)", payload.client_name, session.pairing_id)
        print(f"\n[JARVIS PAIRING] Enter this 6-digit PIN on '{payload.client_name}': {session.pin}\n")
        return PairingInitResponse(
            pairing_id=session.pairing_id,
            challenge=session.challenge,
            expires_at=session.expires_at,
            pin_required=True,
        )

    @router.post("/pair/complete", response_model=PairingCompleteResponse)
    def pair_complete(payload: PairingCompleteRequest, request: Request) -> PairingCompleteResponse:
        limiter = request.app.state.rate_limiter
        client_key = f"pair_complete:{request.client.host if request.client else 'local'}"
        if not limiter.allow(client_key):
            raise HTTPException(
                status_code=status.HTTP_429_TOO_MANY_REQUESTS,
                detail="Too many pairing verification attempts",
            )
        pairing = request.app.state.pairing_manager
        try:
            device = pairing.complete_session(
                pairing_id=payload.pairing_id,
                device_id=payload.device_id,
                device_name=payload.device_name,
                pin=payload.pin,
            )
        except PermissionError as exc:
            raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail=str(exc)) from exc
        except ValueError as exc:
            raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)) from exc

        return PairingCompleteResponse(
            paired=True,
            device_id=device.device_id,
            device_name=device.device_name,
            shared_secret=device.shared_secret,
        )

    @router.get("/devices", response_model=list[PairedDeviceSummary])
    def list_devices(
        request: Request,
        _: PairedDevice = Depends(require_auth),
    ) -> list[PairedDeviceSummary]:
        store = request.app.state.device_store
        return [
            PairedDeviceSummary(
                device_id=d.device_id,
                device_name=d.device_name,
                paired_at=d.paired_at,
                last_seen_at=d.last_seen_at,
                revoked=d.revoked,
            )
            for d in store.list_all()
        ]

    @router.delete("/devices/{device_id}")
    def revoke_device(
        device_id: str,
        request: Request,
        _: PairedDevice = Depends(require_auth),
    ) -> dict[str, object]:
        store = request.app.state.device_store
        if not store.revoke(device_id):
            raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Device not found")
        return {"revoked": True, "device_id": device_id}

    @router.post("/assistant/query", response_model=AssistantQueryResponse)
    def query_assistant(
        payload: AssistantQueryRequest,
        request: Request,
        device: PairedDevice = Depends(require_auth),
    ) -> AssistantQueryResponse:
        limiter = request.app.state.rate_limiter
        if not limiter.allow(f"query:{device.device_id}"):
            raise HTTPException(status_code=status.HTTP_429_TOO_MANY_REQUESTS, detail="Rate limit exceeded")
        orchestrator = request.app.state.orchestrator
        return orchestrator.handle_query(payload, device_id=device.device_id)

    @router.get("/memory", response_model=list[MemoryEntry])
    def list_memories(
        request: Request,
        _: PairedDevice = Depends(require_auth),
    ) -> list[MemoryEntry]:
        return request.app.state.memory_store.list_all()

    @router.put("/memory/{key}", response_model=MemoryEntry)
    def set_memory(
        key: str,
        payload: _MemoryPutRequest,
        request: Request,
        _: PairedDevice = Depends(require_auth),
    ) -> MemoryEntry:
        try:
            return request.app.state.memory_store.set(key, payload.value)
        except ValueError as exc:
            raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)) from exc

    @router.delete("/memory")
    def clear_all_memories(
        request: Request,
        _: PairedDevice = Depends(require_auth),
    ) -> dict[str, object]:
        count = request.app.state.memory_store.clear_all()
        return {"cleared": True, "count": count}

    @router.delete("/memory/{key}")
    def delete_memory(
        key: str,
        request: Request,
        _: PairedDevice = Depends(require_auth),
    ) -> dict[str, object]:
        deleted = request.app.state.memory_store.delete(key)
        if not deleted:
            raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Memory key not found")
        return {"deleted": True, "key": key}

    @router.post("/assistant/step-results")
    def submit_client_step_results(
        payload: ClientStepResultsRequest,
        request: Request,
        device: PairedDevice = Depends(require_auth),
    ) -> dict[str, object]:
        orchestrator = request.app.state.orchestrator
        summary = orchestrator.record_client_step_results(
            conversation_id=payload.conversation_id,
            results=payload.results,
            device_id=device.device_id,
        )
        return {
            "recorded": True,
            "conversation_id": payload.conversation_id,
            "count": len(payload.results),
            "summary": summary,
        }

    @router.get("/automation/routines", response_model=list[RoutineDefinition])
    def list_routines(
        request: Request,
        _: PairedDevice = Depends(require_auth),
    ) -> list[RoutineDefinition]:
        engine = request.app.state.automation_engine
        return engine.list_routines()

    @router.post("/automation/trigger", response_model=RoutineTriggerResponse)
    def trigger_routine(
        payload: RoutineTriggerRequest,
        request: Request,
        device: PairedDevice = Depends(require_auth),
    ) -> RoutineTriggerResponse:
        engine = request.app.state.automation_engine
        return engine.trigger(
            routine_id=payload.routine_id,
            device_id=device.device_id,
            confirmed=payload.confirmed,
            conversation_id=payload.conversation_id,
        )

    @router.get("/conversations/{conversation_id}", response_model=ConversationHistoryResponse)
    def get_conversation(
        conversation_id: str,
        request: Request,
        _: PairedDevice = Depends(require_auth),
    ) -> ConversationHistoryResponse:
        store = request.app.state.conversation_store
        rec = store.get(conversation_id)
        if rec is None:
            raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Conversation not found")
        return ConversationHistoryResponse(
            conversation_id=rec.conversation_id,
            turns=rec.turns,
            pending_confirmations=rec.pending_confirmations,
        )

    @router.delete("/conversations/{conversation_id}")
    def delete_conversation(
        conversation_id: str,
        request: Request,
        _: PairedDevice = Depends(require_auth),
    ) -> dict[str, object]:
        store = request.app.state.conversation_store
        if not store.delete(conversation_id):
            raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Conversation not found")
        return {"deleted": True, "conversation_id": conversation_id}

    @router.get("/system/info")
    def get_system_info(_: PairedDevice = Depends(require_auth)) -> dict[str, object]:
        return {"status": "ok", "telemetry": collect_system_info()}

    @router.post("/commands/execute", response_model=CommandResult)
    def execute_command(
        payload: CommandRequest,
        request: Request,
        device: PairedDevice = Depends(require_auth),
    ) -> CommandResult:
        dispatcher = request.app.state.dispatcher
        return dispatcher.execute(payload, device_id=device.device_id)

    @router.get("/audit/logs", response_model=list[AuditEntry])
    def get_audit_logs(
        request: Request,
        _: PairedDevice = Depends(require_auth),
    ) -> list[AuditEntry]:
        dispatcher = request.app.state.dispatcher
        return dispatcher.recent_audit()

    @router.get("/voice/status", response_model=VoiceStatusResponse)
    def get_voice_status(
        request: Request,
        _: PairedDevice = Depends(require_auth),
    ) -> VoiceStatusResponse:
        synth = request.app.state.voice_synthesizer
        return synth.status()

    @router.post("/voice/tts", response_model=TtsResponse)
    def synthesize_tts(
        payload: TtsRequest,
        request: Request,
        _: PairedDevice = Depends(require_auth),
    ) -> TtsResponse:
        synth = request.app.state.voice_synthesizer
        return synth.synthesize(payload)

    @router.websocket("/ws/events")
    async def ws_events(websocket: WebSocket) -> None:
        authenticator = websocket.app.state.authenticator
        try:
            device = authenticator.verify_parts(
                method="GET",
                path=websocket.url.path,
                body=b"",
                device_id=websocket.headers.get("X-Jarvis-Device-Id"),
                timestamp=websocket.headers.get("X-Jarvis-Timestamp"),
                nonce=websocket.headers.get("X-Jarvis-Nonce"),
                signature=websocket.headers.get("X-Jarvis-Signature"),
            )
        except HTTPException:
            await websocket.close(code=status.WS_1008_POLICY_VIOLATION)
            return

        await websocket.accept()
        await websocket.send_json(
            {
                "event": "connected",
                "device_id": device.device_id,
                "telemetry": collect_system_info(),
            }
        )
        try:
            while True:
                msg = await websocket.receive_text()
                if msg.strip().lower() == "ping":
                    await websocket.send_json({"event": "pong", "device_id": device.device_id})
        except WebSocketDisconnect:
            return

    return router


router = create_v1_router()
