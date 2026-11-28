"""Windows system telemetry action using psutil and standard library."""

import platform
import time
import psutil


def collect_system_info() -> dict[str, object]:
    """Return non-sensitive local Windows telemetry."""
    mem = psutil.virtual_memory()
    disk = psutil.disk_usage("C:\\")
    battery = psutil.sensors_battery()
    uptime_seconds = int(time.time() - psutil.boot_time())

    return {
        "os": platform.system(),
        "os_release": platform.release(),
        "os_version": platform.version(),
        "machine": platform.machine(),
        "hostname": platform.node(),
        "cpu_percent": psutil.cpu_percent(interval=0.1),
        "cpu_count": psutil.cpu_count(logical=True),
        "memory_total_gb": round(mem.total / (1024**3), 2),
        "memory_used_percent": mem.percent,
        "disk_c_total_gb": round(disk.total / (1024**3), 2),
        "disk_c_used_percent": disk.percent,
        "uptime_seconds": uptime_seconds,
        "battery": (
            {
                "percent": battery.percent,
                "power_plugged": battery.power_plugged,
            }
            if battery is not None
            else None
        ),
    }
