"""Allowlisted action registry for Windows Companion."""

from dataclasses import dataclass


@dataclass(frozen=True)
class ActionSpec:
    name: str
    description: str
    requires_confirmation: bool = False


SUPPORTED_WINDOWS_ACTIONS: tuple[ActionSpec, ...] = (
    ActionSpec("open_app", "Launch an allowlisted Windows application"),
    ActionSpec("open_approved_path", "Open an approved folder or file"),
    ActionSpec("set_volume", "Adjust or mute Windows master audio volume"),
    ActionSpec("capture_screenshot", "Capture primary display screenshot"),
    ActionSpec("lock_workstation", "Lock the Windows session", requires_confirmation=True),
    ActionSpec("get_system_info", "Read CPU, memory, disk, and OS telemetry"),
    ActionSpec("media_control", "Send media transport key commands"),
    ActionSpec("file_operation", "Perform allowlisted safe file operations", requires_confirmation=True),
    ActionSpec("run_workflow", "Run an approved automation workflow"),
    ActionSpec("youtube_search", "Open YouTube search results in default browser"),
)
