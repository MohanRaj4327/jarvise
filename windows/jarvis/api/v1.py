"""Version 1 API router."""

from fastapi import APIRouter, Depends

from jarvis.actions.registry import SUPPORTED_WINDOWS_ACTIONS
from jarvis.core.config import Settings, get_settings
from jarvis.core.contracts import HealthResponse

router = APIRouter(prefix="/api/v1", tags=["v1"])


@router.get("/health", response_model=HealthResponse)
def health_check(settings: Settings = Depends(get_settings)) -> HealthResponse:
    """Return service health without exposing host secrets."""
    return HealthResponse(
        status="ok",
        service=settings.app_name,
        version=settings.app_version,
        api_version=settings.api_version,
        gemini_configured=bool(settings.gemini_api_key.strip()),
    )


@router.get("/capabilities")
def list_capabilities() -> dict[str, object]:
    """Return supported Windows allowlisted action specs."""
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
