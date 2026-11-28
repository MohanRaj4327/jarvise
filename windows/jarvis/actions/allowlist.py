"""Strict allowlist policy for Windows applications and approved filesystem roots."""

from dataclasses import dataclass
import json
import os
from pathlib import Path
import shutil


@dataclass(frozen=True)
class AllowedApp:
    canonical_name: str
    executable_names: tuple[str, ...]
    candidate_paths: tuple[Path, ...]


def _default_allowed_apps() -> dict[str, AllowedApp]:
    local_app = Path(os.environ.get("LOCALAPPDATA", ""))
    program_files = Path(os.environ.get("ProgramFiles", r"C:\Program Files"))
    program_files_x86 = Path(os.environ.get("ProgramFiles(x86)", r"C:\Program Files (x86)"))
    system32 = Path(os.environ.get("SystemRoot", r"C:\Windows")) / "System32"

    specs = (
        AllowedApp(
            "Google Chrome",
            ("chrome.exe",),
            (
                program_files / "Google/Chrome/Application/chrome.exe",
                program_files_x86 / "Google/Chrome/Application/chrome.exe",
                local_app / "Google/Chrome/Application/chrome.exe",
            ),
        ),
        AllowedApp(
            "Microsoft Edge",
            ("msedge.exe",),
            (
                program_files_x86 / "Microsoft/Edge/Application/msedge.exe",
                program_files / "Microsoft/Edge/Application/msedge.exe",
            ),
        ),
        AllowedApp(
            "Notepad",
            ("notepad.exe",),
            (system32 / "notepad.exe",),
        ),
        AllowedApp(
            "Calculator",
            ("calc.exe",),
            (system32 / "calc.exe",),
        ),
        AllowedApp(
            "File Explorer",
            ("explorer.exe",),
            (Path(os.environ.get("SystemRoot", r"C:\Windows")) / "explorer.exe",),
        ),
        AllowedApp(
            "Windows Terminal",
            ("wt.exe",),
            (local_app / "Microsoft/WindowsApps/wt.exe",),
        ),
        AllowedApp(
            "Visual Studio Code",
            ("Code.exe", "code.cmd"),
            (
                local_app / "Programs/Microsoft VS Code/Code.exe",
                program_files / "Microsoft VS Code/Code.exe",
            ),
        ),
        AllowedApp(
            "Spotify",
            ("Spotify.exe",),
            (local_app / "Microsoft/WindowsApps/Spotify.exe", local_app / "Spotify/Spotify.exe"),
        ),
        AllowedApp(
            "Task Manager",
            ("Taskmgr.exe",),
            (system32 / "Taskmgr.exe",),
        ),
    )

    aliases: dict[str, AllowedApp] = {}
    for app in specs:
        aliases[app.canonical_name.lower()] = app
    aliases["chrome"] = aliases["google chrome"]
    aliases["edge"] = aliases["microsoft edge"]
    aliases["calc"] = aliases["calculator"]
    aliases["explorer"] = aliases["file explorer"]
    aliases["terminal"] = aliases["windows terminal"]
    aliases["vscode"] = aliases["visual studio code"]
    aliases["vs code"] = aliases["visual studio code"]
    return aliases


def _default_approved_folders(data_dir: Path) -> list[Path]:
    home = Path.home()
    roots = [
        home / "Desktop",
        home / "Documents",
        home / "Downloads",
        home / "Pictures",
        home / "Music",
        home / "Videos",
        data_dir / "workspace",
    ]
    return [r.resolve() for r in roots]


class WindowsAllowlistPolicy:
    """Validates Windows applications and file paths against strict allowlists."""

    def __init__(self, data_dir: Path, extra_approved_roots: list[Path] | None = None) -> None:
        self._data_dir = data_dir
        self._apps = _default_allowed_apps()
        self._approved_roots = _default_approved_folders(data_dir)
        if extra_approved_roots:
            self._approved_roots.extend(p.resolve() for p in extra_approved_roots)
        self._load_custom_policy()

    def _load_custom_policy(self) -> None:
        policy_file = self._data_dir / "allowlist.json"
        if not policy_file.is_file():
            return
        raw = json.loads(policy_file.read_text(encoding="utf-8"))
        for folder in raw.get("approved_folders", []):
            self._approved_roots.append(Path(folder).expanduser().resolve())
        for name, exe in raw.get("apps", {}).items():
            exe_path = Path(exe).expanduser()
            app = AllowedApp(name, (exe_path.name,), (exe_path,))
            self._apps[name.lower()] = app

    def resolve_app(self, app_name: str) -> tuple[str, Path] | None:
        key = app_name.strip().lower()
        spec = self._apps.get(key)
        if spec is None:
            return None
        for candidate in spec.candidate_paths:
            if candidate.is_file():
                return spec.canonical_name, candidate
        for exe in spec.executable_names:
            # Exclude CWD from PATH lookup to prevent Windows current-directory binary planting.
            cwd = Path.cwd().resolve()
            safe_path_env = os.pathsep.join(
                entry
                for entry in os.environ.get("PATH", "").split(os.pathsep)
                if entry and entry != "." and Path(entry).resolve() != cwd
            )
            found = shutil.which(exe, path=safe_path_env)
            if found and Path(found).resolve().parent != cwd:
                return spec.canonical_name, Path(found)
        return None

    def is_app_known(self, app_name: str) -> bool:
        return app_name.strip().lower() in self._apps

    def resolve_approved_path(self, raw_path: str) -> Path | None:
        text = raw_path.strip()
        if not text:
            return None
        shortcuts = {
            "desktop": Path.home() / "Desktop",
            "documents": Path.home() / "Documents",
            "downloads": Path.home() / "Downloads",
            "pictures": Path.home() / "Pictures",
            "music": Path.home() / "Music",
            "videos": Path.home() / "Videos",
            "jarvis_data": self._data_dir / "workspace",
        }
        normalized = text.replace("\\", "/")
        head, _, tail = normalized.partition("/")
        if head.lower() in shortcuts:
            base = shortcuts[head.lower()]
            candidate = base / tail if tail else base
        else:
            candidate = Path(text).expanduser()
        resolved = candidate.resolve()
        if any(resolved == root or resolved.is_relative_to(root) for root in self._approved_roots):
            return resolved
        return None
