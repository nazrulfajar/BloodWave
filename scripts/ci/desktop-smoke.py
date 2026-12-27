"""Require a visible desktop window, not just a live process."""
import subprocess
import sys

with subprocess.Popen([sys.argv[1]]) as app:
    try:
        if sys.platform == "linux":
            probe = ["xdotool", "search", "--sync", "--onlyvisible", "--name", "^BloodWave$"]
        elif sys.platform == "win32":
            probe = ["powershell", "-NoProfile", "-Command", f"""
                $app = Get-Process -Id {app.pid} -ErrorAction Stop
                for ($i = 0; $i -lt 100; $i++) {{
                    $app.Refresh()
                    if ($app.HasExited) {{ break }}
                    if ($app.MainWindowTitle -eq 'BloodWave') {{ exit 0 }}
                    Start-Sleep -Milliseconds 200
                }}
                throw 'Player window did not open'
            """]
        else:
            probe = ["swift", "-e", f"""
                import CoreGraphics
                import Foundation
                for _ in 0..<100 {{
                    let windows = CGWindowListCopyWindowInfo(.optionOnScreenOnly, kCGNullWindowID)
                        as? [[String: Any]] ?? []
                    for window in windows where window[kCGWindowOwnerPID as String] as? Int == {app.pid}
                            && window[kCGWindowLayer as String] as? Int == 0 {{
                        exit(0)
                    }}
                    Thread.sleep(forTimeInterval: 0.2)
                }}
                exit(1)
            """]
        subprocess.run(probe, timeout=100 if sys.platform == "darwin" else 30, check=True)
        if app.poll() is not None:
            raise SystemExit(f"Player exited unexpectedly with status {app.returncode}")
        print("Player window opened:", sys.argv[1], flush=True)
    finally:
        if app.poll() is None:
            app.kill()
