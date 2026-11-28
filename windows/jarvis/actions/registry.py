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


SUPPORTED_ANDROID_ACTIONS: tuple[ActionSpec, ...] = (
    ActionSpec("open_app", "Open an installed Android application"),
    ActionSpec("call_contact", "Place a phone call to a named contact", requires_confirmation=True),
    ActionSpec("toggle_flashlight", "Turn the phone flashlight on or off"),
    ActionSpec("capture_screenshot", "Capture phone screen with MediaProjection consent"),
    ActionSpec("get_battery_info", "Read phone battery level and charging status"),
    ActionSpec("get_device_info", "Read Android device model, OS, and storage status"),
    ActionSpec("media_control", "Control phone media playback"),
    ActionSpec("get_app_usage", "Read recent Android app usage statistics"),
    ActionSpec("set_study_mode", "Enable or disable Study Mode restrictions"),
    ActionSpec("schedule_routine", "Schedule or toggle an automation routine"),
    ActionSpec("set_dnd", "Enable or disable phone Do Not Disturb mode"),
    ActionSpec("set_timer", "Start a countdown timer on Android"),
    ActionSpec("open_calendar", "Open calendar app or create/view events"),
    ActionSpec("get_schedule", "Read upcoming events from Android calendar"),
)
