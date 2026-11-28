"""Action handlers for allowlisted Windows 11 PC-control features."""

from pathlib import Path
import shutil
import time
from urllib.parse import quote_plus

from jarvis.actions.allowlist import WindowsAllowlistPolicy
from jarvis.actions.platform_adapter import WindowsPlatformAdapter
from jarvis.actions.system_info import collect_system_info
from jarvis.core.contracts import CommandRequest, CommandResult, ExecutionStatus, TargetDevice


_VK_VOLUME_MUTE = 0xAD
_VK_VOLUME_DOWN = 0xAE
_VK_VOLUME_UP = 0xAF
_VK_MEDIA_NEXT_TRACK = 0xB0
_VK_MEDIA_PREV_TRACK = 0xB1
_VK_MEDIA_STOP = 0xB2
_VK_MEDIA_PLAY_PAUSE = 0xB3


def _res(
    req: CommandRequest,
    status: ExecutionStatus,
    message: str,
    data: dict | None = None,
    error_code: str | None = None,
) -> CommandResult:
    return CommandResult(
        request_id=req.request_id,
        status=status,
        target_device=TargetDevice.WINDOWS,
        action=req.action,
        message=message,
        data=data or {},
        error_code=error_code,
    )


def handle_open_app(
    req: CommandRequest, policy: WindowsAllowlistPolicy, adapter: WindowsPlatformAdapter
) -> CommandResult:
    app_name = str(req.parameters.get("app_name", "")).strip()
    if not app_name:
        return _res(req, ExecutionStatus.CLARIFICATION_REQUIRED, "Specify an application name.", error_code="MISSING_APP_NAME")
    if not policy.is_app_known(app_name):
        return _res(
            req,
            ExecutionStatus.BLOCKED,
            f"Application '{app_name}' is not in the Windows application allowlist.",
            error_code="APP_NOT_ALLOWLISTED",
        )
    resolved = policy.resolve_app(app_name)
    if resolved is None:
        return _res(
            req,
            ExecutionStatus.FAILED,
            f"Allowlisted application '{app_name}' is not installed on this PC.",
            error_code="APP_NOT_INSTALLED",
        )
    canonical, exe_path = resolved
    pid = adapter.launch_executable(exe_path)
    return _res(
        req,
        ExecutionStatus.SUCCESS,
        f"Opened {canonical} on Windows.",
        data={"app_name": canonical, "executable": str(exe_path), "pid": pid},
    )


def handle_open_approved_path(
    req: CommandRequest, policy: WindowsAllowlistPolicy, adapter: WindowsPlatformAdapter
) -> CommandResult:
    raw_path = str(req.parameters.get("path", "")).strip()
    if not raw_path:
        return _res(req, ExecutionStatus.CLARIFICATION_REQUIRED, "Specify an approved folder or file path.", error_code="MISSING_PATH")
    resolved = policy.resolve_approved_path(raw_path)
    if resolved is None:
        return _res(
            req,
            ExecutionStatus.BLOCKED,
            f"Path '{raw_path}' is outside approved Windows user folders.",
            error_code="PATH_NOT_APPROVED",
        )
    if not resolved.exists():
        return _res(req, ExecutionStatus.FAILED, f"Approved path '{resolved}' does not exist.", error_code="PATH_NOT_FOUND")
    adapter.open_path(resolved)
    return _res(req, ExecutionStatus.SUCCESS, f"Opened '{resolved.name}' on Windows.", data={"path": str(resolved)})


def handle_set_volume(req: CommandRequest, adapter: WindowsPlatformAdapter) -> CommandResult:
    mute_val = req.parameters.get("mute")
    if mute_val is not None:
        adapter.send_virtual_key(_VK_VOLUME_MUTE)
        muted = str(mute_val).lower() in ("true", "1", "yes", "on")
        return _res(
            req,
            ExecutionStatus.SUCCESS,
            f"Toggled Windows audio mute ({'mute' if muted else 'unmute'}).",
            data={"mute": muted},
        )
    level_raw = req.parameters.get("level")
    if level_raw is None:
        return _res(req, ExecutionStatus.CLARIFICATION_REQUIRED, "Provide volume 'level' (0-100) or 'mute'.", error_code="MISSING_VOLUME_PARAM")
    try:
        level = max(0, min(100, int(level_raw)))
    except ValueError:
        return _res(req, ExecutionStatus.FAILED, f"Invalid volume level '{level_raw}'.", error_code="INVALID_VOLUME")

    # Normalize from zero then step up in 2% Windows virtual key increments.
    for _ in range(50):
        adapter.send_virtual_key(_VK_VOLUME_DOWN)
    steps = round(level / 2)
    for _ in range(steps):
        adapter.send_virtual_key(_VK_VOLUME_UP)
    return _res(req, ExecutionStatus.SUCCESS, f"Set Windows master volume to ~{steps * 2}%.", data={"level": steps * 2})


def handle_capture_screenshot(
    req: CommandRequest, data_dir: Path, adapter: WindowsPlatformAdapter
) -> CommandResult:
    out_path = data_dir / "screenshots" / f"jarvis-pc-{int(time.time())}.png"
    try:
        width, height = adapter.capture_screen(out_path)
    except Exception as exc:
        return _res(req, ExecutionStatus.FAILED, f"Windows screenshot failed: {exc}", error_code="SCREENSHOT_FAILED")
    return _res(
        req,
        ExecutionStatus.SUCCESS,
        f"Captured Windows screenshot ({width}x{height}) to {out_path.name}.",
        data={"path": str(out_path), "width": width, "height": height},
    )


def handle_lock_workstation(req: CommandRequest, adapter: WindowsPlatformAdapter) -> CommandResult:
    if not adapter.lock_workstation():
        return _res(req, ExecutionStatus.FAILED, "Windows LockWorkStation API failed.", error_code="LOCK_FAILED")
    return _res(req, ExecutionStatus.SUCCESS, "Locked the Windows workstation.")


def handle_media_control(req: CommandRequest, adapter: WindowsPlatformAdapter) -> CommandResult:
    cmd = str(req.parameters.get("command", "play_pause")).strip().lower()
    vk_map = {
        "play_pause": _VK_MEDIA_PLAY_PAUSE,
        "play": _VK_MEDIA_PLAY_PAUSE,
        "pause": _VK_MEDIA_PLAY_PAUSE,
        "next": _VK_MEDIA_NEXT_TRACK,
        "previous": _VK_MEDIA_PREV_TRACK,
        "prev": _VK_MEDIA_PREV_TRACK,
        "stop": _VK_MEDIA_STOP,
    }
    vk = vk_map.get(cmd)
    if vk is None:
        return _res(req, ExecutionStatus.FAILED, f"Unsupported media command '{cmd}'.", error_code="INVALID_MEDIA_COMMAND")
    adapter.send_virtual_key(vk)
    return _res(req, ExecutionStatus.SUCCESS, f"Sent Windows media command '{cmd}'.", data={"command": cmd})


def handle_file_operation(req: CommandRequest, policy: WindowsAllowlistPolicy) -> CommandResult:
    op = str(req.parameters.get("operation", "")).strip().lower()
    raw_path = str(req.parameters.get("path", "")).strip()
    if op not in {"list_dir", "create_folder", "write_text_note", "copy_file"}:
        return _res(req, ExecutionStatus.BLOCKED, f"File operation '{op}' is not allowlisted.", error_code="FILE_OP_NOT_ALLOWLISTED")

    target = policy.resolve_approved_path(raw_path)
    if target is None:
        return _res(req, ExecutionStatus.BLOCKED, f"Target path '{raw_path}' is outside approved folders.", error_code="PATH_NOT_APPROVED")

    if op == "list_dir":
        if not target.is_dir():
            return _res(req, ExecutionStatus.FAILED, f"Directory '{target}' does not exist.", error_code="NOT_A_DIRECTORY")
        entries = sorted(p.name for p in target.iterdir())[:50]
        return _res(req, ExecutionStatus.SUCCESS, f"Listed {len(entries)} item(s) in '{target.name}'.", data={"entries": entries})

    if op == "create_folder":
        target.mkdir(parents=True, exist_ok=True)
        return _res(req, ExecutionStatus.SUCCESS, f"Created folder '{target.name}'.", data={"path": str(target)})

    if op == "write_text_note":
        content = str(req.parameters.get("content", ""))
        if len(content) > 100_000:
            return _res(req, ExecutionStatus.BLOCKED, "Note content exceeds 100,000 character limit.", error_code="NOTE_TOO_LARGE")
        if target.suffix.lower() not in {".txt", ".md"}:
            return _res(req, ExecutionStatus.BLOCKED, "Notes may only be written to .txt or .md files.", error_code="EXTENSION_NOT_ALLOWLISTED")
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding="utf-8")
        return _res(req, ExecutionStatus.SUCCESS, f"Wrote note to '{target.name}'.", data={"path": str(target)})

    dest_raw = str(req.parameters.get("destination", "")).strip()
    dest = policy.resolve_approved_path(dest_raw)
    if dest is None:
        return _res(req, ExecutionStatus.BLOCKED, f"Destination '{dest_raw}' is outside approved folders.", error_code="PATH_NOT_APPROVED")
    if not target.is_file():
        return _res(req, ExecutionStatus.FAILED, f"Source file '{target}' not found.", error_code="SOURCE_NOT_FOUND")
    dest.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(target, dest)
    return _res(req, ExecutionStatus.SUCCESS, f"Copied '{target.name}' to '{dest.name}'.", data={"destination": str(dest)})


def handle_run_workflow(
    req: CommandRequest, policy: WindowsAllowlistPolicy, adapter: WindowsPlatformAdapter
) -> CommandResult:
    name = str(req.parameters.get("workflow", req.parameters.get("name", ""))).strip().lower()
    if name == "system_health_check":
        info = collect_system_info()
        return _res(
            req,
            ExecutionStatus.SUCCESS,
            f"System health check complete: CPU {info['cpu_percent']}%, RAM {info['memory_used_percent']}%.",
            data={"workflow": name, "telemetry": info},
        )
    if name == "focus_workspace":
        docs = policy.resolve_approved_path("documents")
        if docs and docs.exists():
            adapter.open_path(docs)
        return _res(req, ExecutionStatus.SUCCESS, "Executed 'focus_workspace' workflow.", data={"workflow": name})
    if name == "morning_briefing":
        info = collect_system_info()
        battery = info.get("battery")
        bat_str = f"battery {battery['percent']}%, " if isinstance(battery, dict) else ""
        return _res(
            req,
            ExecutionStatus.SUCCESS,
            f"Morning briefing telemetry: {bat_str}disk C used {info['disk_c_used_percent']}%.",
            data={"workflow": name, "telemetry": info},
        )
    return _res(req, ExecutionStatus.BLOCKED, f"Workflow '{name}' is not in the approved workflow catalog.", error_code="WORKFLOW_NOT_ALLOWLISTED")


def handle_youtube_search(req: CommandRequest, adapter: WindowsPlatformAdapter) -> CommandResult:
    query = str(req.parameters.get("query", "")).strip()
    if not query:
        return _res(req, ExecutionStatus.CLARIFICATION_REQUIRED, "Provide a search query for YouTube.", error_code="MISSING_QUERY")
    url = f"https://www.youtube.com/results?search_query={quote_plus(query)}"
    opened = adapter.open_url(url)
    if not opened:
        return _res(req, ExecutionStatus.FAILED, "Could not launch default browser for YouTube search.", error_code="BROWSER_OPEN_FAILED")
    # Truthful status: opened search results, never claim playback started.
    return _res(
        req,
        ExecutionStatus.SUCCESS,
        f"Opened YouTube search results for '{query}' in your default browser.",
        data={"url": url, "query": query},
    )
