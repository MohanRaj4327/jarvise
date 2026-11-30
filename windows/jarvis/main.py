"""FastAPI application entrypoint for JARVIS 2.0 Windows Companion."""

import uvicorn
from fastapi import FastAPI

from jarvis.actions.dispatcher import ActionDispatcher
from jarvis.actions.platform_adapter import WindowsPlatformAdapter
from jarvis.ai.conversation_store import ConversationStore
from jarvis.ai.memory_store import MemoryStore
from jarvis.ai.orchestrator import AssistantOrchestrator
from jarvis.ai.planner import GeminiPlanner, GenAIClientProtocol
from jarvis.api.v1 import create_v1_router
from jarvis.automation.engine import AutomationEngine
from jarvis.core.config import Settings, get_settings
from jarvis.core.logging_config import configure_logging
from jarvis.security.auth_dependency import RequestAuthenticator
from jarvis.security.device_store import DeviceStore
from jarvis.security.hmac_auth import NonceCache
from jarvis.security.pairing import PairingManager
from jarvis.security.rate_limit import SlidingWindowRateLimiter
from jarvis.security.tls import cert_sha256_fingerprint
from jarvis.voice.tts_service import VoiceSynthesizer


def create_app(
    settings: Settings | None = None,
    use_dpapi: bool = True,
    genai_client: GenAIClientProtocol | None = None,
    action_adapter: WindowsPlatformAdapter | None = None,
) -> FastAPI:
    """Build and configure the FastAPI instance with wired state dependencies."""
    cfg = settings or get_settings()
    logger = configure_logging()
    device_store = DeviceStore(data_dir=cfg.data_dir, use_dpapi=use_dpapi)
    nonce_cache = NonceCache(ttl_seconds=cfg.nonce_ttl_seconds)
    pairing_manager = PairingManager(device_store=device_store)
    authenticator = RequestAuthenticator(
        device_store=device_store,
        nonce_cache=nonce_cache,
        max_clock_skew_seconds=cfg.max_clock_skew_seconds,
    )
    dispatcher = ActionDispatcher(data_dir=cfg.data_dir, adapter=action_adapter)
    conversation_store = ConversationStore(data_dir=cfg.data_dir)
    memory_store = MemoryStore(data_dir=cfg.data_dir)
    rate_limiter = SlidingWindowRateLimiter(max_requests=60, window_seconds=60)
    fallback_list = [m.strip() for m in cfg.gemini_fallback_models.split(",") if m.strip()]
    planner = GeminiPlanner(
        api_key=cfg.gemini_api_key,
        model=cfg.gemini_model,
        fallback_models=fallback_list,
        timeout_ms=cfg.gemini_timeout_ms,
        client=genai_client,
        logger=logger,
    )
    orchestrator = AssistantOrchestrator(
        planner=planner,
        conversation_store=conversation_store,
        dispatcher=dispatcher,
        memory_store=memory_store,
    )
    automation_engine = AutomationEngine(dispatcher=dispatcher)
    voice_synthesizer = VoiceSynthesizer(
        gemini_api_key=cfg.gemini_api_key,
        gemini_tts_model=cfg.gemini_tts_model,
        gemini_tts_fallback_model=cfg.gemini_tts_fallback_model,
        gemini_tts_api_version=cfg.gemini_tts_api_version,
        timeout_ms=cfg.gemini_timeout_ms,
        default_voice=cfg.gemini_tts_voice,
        piper_executable=cfg.piper_executable,
        piper_model_path=cfg.piper_model_path,
        genai_client=genai_client,
        logger=logger,
    )

    app = FastAPI(
        title=cfg.app_name,
        version=cfg.app_version,
        docs_url="/docs",
        redoc_url=None,
    )
    app.state.settings = cfg
    app.state.logger = logger
    app.state.device_store = device_store
    app.state.nonce_cache = nonce_cache
    app.state.pairing_manager = pairing_manager
    app.state.authenticator = authenticator
    app.state.dispatcher = dispatcher
    app.state.conversation_store = conversation_store
    app.state.memory_store = memory_store
    app.state.rate_limiter = rate_limiter
    app.state.planner = planner
    app.state.orchestrator = orchestrator
    app.state.automation_engine = automation_engine
    app.state.voice_synthesizer = voice_synthesizer

    app.include_router(create_v1_router())
    return app


app = create_app()


def main() -> None:
    """Run Uvicorn bound to configured host (127.0.0.1 by default) with optional TLS."""
    settings = get_settings()
    cert = settings.tls_cert_path.strip()
    key = settings.tls_key_path.strip()
    use_tls = bool(cert and key)
    scheme = "https" if use_tls else "http"
    gemini_state = "CONFIGURED" if settings.gemini_api_key.strip() else "NOT SET (offline fallback mode)"
    print(f"[JARVIS] Starting Windows Companion at {scheme}://{settings.host}:{settings.port}")
    print(f"[JARVIS] Gemini API key: {gemini_state}")
    if use_tls:
        from pathlib import Path

        fp = cert_sha256_fingerprint(Path(cert))
        print(f"[JARVIS] TLS SHA-256 Fingerprint (pin in Android Devices tab): {fp}")
    uvicorn.run(
        "jarvis.main:app",
        host=settings.host,
        port=settings.port,
        ssl_certfile=cert if use_tls else None,
        ssl_keyfile=key if use_tls else None,
        reload=False,
    )


if __name__ == "__main__":
    main()
