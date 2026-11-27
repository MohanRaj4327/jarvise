"""FastAPI application entrypoint for JARVIS 2.0 Windows Companion."""

import uvicorn
from fastapi import FastAPI

from jarvis.api.v1 import router as v1_router
from jarvis.core.config import get_settings


def create_app() -> FastAPI:
    """Build and configure the FastAPI instance."""
    settings = get_settings()
    app = FastAPI(
        title=settings.app_name,
        version=settings.app_version,
        docs_url="/docs",
        redoc_url=None,
    )
    app.include_router(v1_router)
    return app


app = create_app()


def main() -> None:
    """Run Uvicorn bound to configured host (127.0.0.1 by default)."""
    settings = get_settings()
    uvicorn.run(
        "jarvis.main:app",
        host=settings.host,
        port=settings.port,
        reload=False,
    )


if __name__ == "__main__":
    main()
