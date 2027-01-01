"""Customer service agent API entry point."""

from __future__ import annotations

import os
from pathlib import Path

from app_runtime.app_logging import configure_app_logging, access_log_enabled
configure_app_logging(Path(__file__).resolve().parent)

import uvicorn

from api.routes import app


if __name__ == "__main__":
    uvicorn.run(app, host="0.0.0.0", port=int(os.getenv("PORT", "8000")), access_log=access_log_enabled(), log_config=None)
