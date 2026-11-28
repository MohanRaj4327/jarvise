"""Safe Windows OS adapter isolating native Win32, browser, and process side-effects."""

import ctypes
import os
from pathlib import Path
import subprocess
import webbrowser

from PIL import ImageGrab


_KEYEVENTF_KEYUP = 0x0002


class WindowsPlatformAdapter:
    """Thin OS adapter using safe Win32 APIs and shell=False process launches."""

    def launch_executable(self, exe_path: Path, args: list[str] | None = None) -> int:
        cmd = [str(exe_path), *(args or [])]
        proc = subprocess.Popen(cmd, shell=False)
        return proc.pid

    def open_path(self, target: Path) -> None:
        if os.name == "nt":
            os.startfile(str(target))
        else:
            subprocess.Popen(["xdg-open", str(target)], shell=False)

    def open_url(self, url: str) -> bool:
        return bool(webbrowser.open(url))

    def lock_workstation(self) -> bool:
        if os.name != "nt":
            return False
        return bool(ctypes.windll.user32.LockWorkStation())

    def send_virtual_key(self, vk_code: int) -> None:
        if os.name != "nt":
            return
        user32 = ctypes.windll.user32
        user32.keybd_event(vk_code, 0, 0, 0)
        user32.keybd_event(vk_code, 0, _KEYEVENTF_KEYUP, 0)

    def capture_screen(self, output_path: Path) -> tuple[int, int]:
        output_path.parent.mkdir(parents=True, exist_ok=True)
        img = ImageGrab.grab()
        img.save(output_path, format="PNG")
        return img.size
