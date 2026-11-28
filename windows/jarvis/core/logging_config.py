"""Redacted logging configuration for JARVIS Windows Companion."""

import logging
import re

_REDACT_PATTERNS = (
    re.compile(r"(X-Jarvis-Signature\s*[:=]\s*)([^\s,;]+)", re.IGNORECASE),
    re.compile(r"(GEMINI_API_KEY\s*[:=]\s*)([^\s,;]+)", re.IGNORECASE),
    re.compile(r"(shared_secret\s*[:=]\s*['\"]?)([^'\"\s,;]+)", re.IGNORECASE),
    re.compile(r"(password\s*[:=]\s*['\"]?)([^'\"\s,;]+)", re.IGNORECASE),
    re.compile(r"(api[_-]?key\s*[:=]\s*['\"]?)([^'\"\s,;]+)", re.IGNORECASE),
    re.compile(r"(pin\s*[:=]\s*['\"]?)(\d{4,8})", re.IGNORECASE),
    re.compile(r"(AIza[0-9A-Za-z_-]{20,})"),
)


def redact_secrets(message: str) -> str:
    """Mask sensitive values before writing to logs."""
    result = message
    for pattern in _REDACT_PATTERNS:
        if pattern.groups >= 2:
            result = pattern.sub(r"\1***REDACTED***", result)
        else:
            result = pattern.sub("***REDACTED***", result)
    return result


class RedactingFilter(logging.Filter):
    """Logging filter that strips sensitive fields from log records."""

    def filter(self, record: logging.LogRecord) -> bool:
        if isinstance(record.msg, str):
            record.msg = redact_secrets(record.msg)
        if record.args:
            record.args = tuple(
                redact_secrets(arg) if isinstance(arg, str) else arg for arg in record.args
            )
        return True


def configure_logging(level: int = logging.INFO) -> logging.Logger:
    """Configure root jarvis logger with secret redaction."""
    logger = logging.getLogger("jarvis")
    if not logger.handlers:
        handler = logging.StreamHandler()
        handler.setFormatter(
            logging.Formatter("%(asctime)s [%(levelname)s] %(name)s: %(message)s")
        )
        handler.addFilter(RedactingFilter())
        logger.addHandler(handler)
    logger.setLevel(level)
    return logger
