"""Unit and security tests for all Phase 7 Windows PC-control action handlers."""

from pathlib import Path

from jarvis.actions.allowlist import WindowsAllowlistPolicy
from jarvis.actions.dispatcher import ActionDispatcher
from jarvis.core.contracts import CommandRequest, ExecutionStatus, TargetDevice


class _RecordingAdapter:
    def __init__(self) -> None:
        self.launched: list[Path] = []
        self.opened_paths: list[Path] = []
        self.opened_urls: list[str] = []
        self.virtual_keys: list[int] = []
        self.locked: int = 0
        self.screenshots: list[Path] = []

    def launch_executable(self, exe_path: Path, args=None) -> int:
        self.launched.append(exe_path)
        return 4242

    def open_path(self, target: Path) -> None:
        self.opened_paths.append(target)

    def open_url(self, url: str) -> bool:
        self.opened_urls.append(url)
        return True

    def lock_workstation(self) -> bool:
        self.locked += 1
        return True

    def send_virtual_key(self, vk_code: int) -> None:
        self.virtual_keys.append(vk_code)

    def capture_screen(self, output_path: Path) -> tuple[int, int]:
        output_path.parent.mkdir(parents=True, exist_ok=True)
        output_path.write_bytes(b"\x89PNG\r\n\x1a\n")
        self.screenshots.append(output_path)
        return (1920, 1080)


def _cmd(action: str, params: dict | None = None, confirmed: bool = False) -> CommandRequest:
    return CommandRequest(
        request_id=f"req-{action}",
        target_device=TargetDevice.WINDOWS,
        action=action,
        parameters=params or {},
        confirmed=confirmed,
    )


def test_open_app_allowlist_and_notepad_launch(tmp_path: Path) -> None:
    adapter = _RecordingAdapter()
    dispatcher = ActionDispatcher(data_dir=tmp_path, adapter=adapter)

    blocked = dispatcher.execute(_cmd("open_app", {"app_name": "powershell.exe"}), "dev-1")
    assert blocked.status == ExecutionStatus.BLOCKED
    assert blocked.error_code == "APP_NOT_ALLOWLISTED"

    # Notepad exists on Windows 11
    ok = dispatcher.execute(_cmd("open_app", {"app_name": "Notepad"}), "dev-1")
    assert ok.status == ExecutionStatus.SUCCESS
    assert len(adapter.launched) == 1
    assert adapter.launched[0].name.lower() == "notepad.exe"


def test_approved_paths_and_file_operations_block_traversal(tmp_path: Path) -> None:
    adapter = _RecordingAdapter()
    approved = tmp_path / "approved_docs"
    approved.mkdir()
    outside = tmp_path / "secret.txt"
    outside.write_text("top-secret", encoding="utf-8")

    policy = WindowsAllowlistPolicy(data_dir=tmp_path, extra_approved_roots=[approved])
    dispatcher = ActionDispatcher(data_dir=tmp_path, policy=policy, adapter=adapter)

    # Path traversal outside approved root must be blocked
    escape = dispatcher.execute(
        _cmd("open_approved_path", {"path": str(approved / ".." / "secret.txt")}),
        "dev-1",
    )
    assert escape.status == ExecutionStatus.BLOCKED
    assert escape.error_code == "PATH_NOT_APPROVED"

    # Inside approved folder works
    ok_open = dispatcher.execute(_cmd("open_approved_path", {"path": str(approved)}), "dev-1")
    assert ok_open.status == ExecutionStatus.SUCCESS
    assert adapter.opened_paths == [approved.resolve()]

    # File operations require confirmation and allowlisted op/extension
    unconfirmed = dispatcher.execute(
        _cmd("file_operation", {"operation": "write_text_note", "path": str(approved / "note.txt"), "content": "hi"}),
        "dev-1",
    )
    assert unconfirmed.status == ExecutionStatus.CONFIRMATION_REQUIRED

    bad_ext = dispatcher.execute(
        _cmd(
            "file_operation",
            {"operation": "write_text_note", "path": str(approved / "run.ps1"), "content": "x"},
            confirmed=True,
        ),
        "dev-1",
    )
    assert bad_ext.status == ExecutionStatus.BLOCKED

    note_ok = dispatcher.execute(
        _cmd(
            "file_operation",
            {"operation": "write_text_note", "path": str(approved / "note.txt"), "content": "JARVIS note"},
            confirmed=True,
        ),
        "dev-1",
    )
    assert note_ok.status == ExecutionStatus.SUCCESS
    assert (approved / "note.txt").read_text(encoding="utf-8") == "JARVIS note"

    listed = dispatcher.execute(
        _cmd("file_operation", {"operation": "list_dir", "path": str(approved)}, confirmed=True),
        "dev-1",
    )
    assert listed.status == ExecutionStatus.SUCCESS
    assert "note.txt" in listed.data["entries"]


def test_volume_media_screenshot_lock_workflow_and_youtube(tmp_path: Path) -> None:
    adapter = _RecordingAdapter()
    dispatcher = ActionDispatcher(data_dir=tmp_path, adapter=adapter)

    vol = dispatcher.execute(_cmd("set_volume", {"level": 40}), "dev-1")
    assert vol.status == ExecutionStatus.SUCCESS
    assert vol.data["level"] == 40
    assert len(adapter.virtual_keys) == 70  # 50 down + 20 up

    mute = dispatcher.execute(_cmd("set_volume", {"mute": True}), "dev-1")
    assert mute.status == ExecutionStatus.SUCCESS
    assert adapter.virtual_keys[-1] == 0xAD

    media = dispatcher.execute(_cmd("media_control", {"command": "next"}), "dev-1")
    assert media.status == ExecutionStatus.SUCCESS
    assert adapter.virtual_keys[-1] == 0xB0

    shot = dispatcher.execute(_cmd("capture_screenshot"), "dev-1")
    assert shot.status == ExecutionStatus.SUCCESS
    assert Path(shot.data["path"]).is_file()

    lock = dispatcher.execute(_cmd("lock_workstation", confirmed=True), "dev-1")
    assert lock.status == ExecutionStatus.SUCCESS
    assert adapter.locked == 1

    wf = dispatcher.execute(_cmd("run_workflow", {"workflow": "system_health_check"}), "dev-1")
    assert wf.status == ExecutionStatus.SUCCESS
    assert "cpu_percent" in wf.data["telemetry"]

    yt = dispatcher.execute(_cmd("youtube_search", {"query": "Hukum by Anirudh"}), "dev-1")
    assert yt.status == ExecutionStatus.SUCCESS
    assert "search_query=Hukum+by+Anirudh" in adapter.opened_urls[0]
    assert "playing" not in yt.message.lower()
