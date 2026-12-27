"""Launch the desktop app, capture its window client area to a PNG, and stop it.

Windows renders the client area with PrintWindow (works without an active
desktop) and falls back to CopyFromScreen when the result is blank. macOS
captures the window id from CGWindowList, and Linux uses xdotool + ImageMagick.
"""
import subprocess
import sys
import time

WAIT = 3

PS_COMMON = r'''
Add-Type -AssemblyName System.Drawing
Add-Type -TypeDefinition @"
using System;
using System.Runtime.InteropServices;
public static class BWWin {
  [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left, Top, Right, Bottom; }
  [StructLayout(LayoutKind.Sequential)] public struct POINT { public int X, Y; }
  [DllImport("user32.dll")] public static extern bool GetClientRect(IntPtr hWnd, out RECT r);
  [DllImport("user32.dll")] public static extern bool PrintWindow(IntPtr hWnd, IntPtr hdc, uint flags);
  [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
  [DllImport("user32.dll")] public static extern bool ClientToScreen(IntPtr hWnd, ref POINT p);
}
"@
[BWWin]::SetProcessDPIAware() | Out-Null
$p = Get-Process -Id __PID__
$hwnd = $p.MainWindowHandle
$r = New-Object BWWin+RECT
[BWWin]::GetClientRect($hwnd, [ref]$r) | Out-Null
$w = $r.Right - $r.Left; $h = $r.Bottom - $r.Top
if ($w -le 0 -or $h -le 0) { throw 'empty client rect' }
$bmp = New-Object System.Drawing.Bitmap $w, $h
$g = [System.Drawing.Graphics]::FromImage($bmp)
__CAPTURE__
$g.Dispose()
$bmp.Save('__OUT__', [System.Drawing.Imaging.ImageFormat]::Png)
$bmp.Dispose()
Write-Output "$w $h"
'''

CAPTURE_PRINT = '\n'.join([
    '$hdc = $g.GetHdc()',
    'try { [BWWin]::PrintWindow($hwnd, $hdc, 1) | Out-Null } finally { $g.ReleaseHdc($hdc) }',
])
CAPTURE_SCREEN = '\n'.join([
    '$pt = New-Object BWWin+POINT',
    '[BWWin]::ClientToScreen($hwnd, [ref]$pt) | Out-Null',
    '$g.CopyFromScreen($pt.X, $pt.Y, 0, 0, $bmp.Size)',
])


def capture_windows_mode(pid, out, capture):
    script = (PS_COMMON.replace("__PID__", str(pid))
                       .replace("__CAPTURE__", capture)
                       .replace("__OUT__", out))
    return subprocess.run(["powershell", "-NoProfile", "-Command", script],
                          check=True, capture_output=True, text=True).stdout.strip()


def is_blank(path):
    try:
        from PIL import Image, ImageStat
        stat = ImageStat.Stat(Image.open(path).convert("RGB"))
        return sum(stat.mean) / 3.0 < 1.5
    except Exception:
        return False


def capture_windows(pid, out):
    capture_windows_mode(pid, out, CAPTURE_PRINT)
    if is_blank(out):
        print("PrintWindow produced a blank image; falling back to screen copy", flush=True)
        capture_windows_mode(pid, out, CAPTURE_SCREEN)


def capture_macos(pid, out):
    probe = (
        "import CoreGraphics; import Foundation;"
        "let wins = CGWindowListCopyWindowInfo(.optionOnScreenOnly, kCGNullWindowID) as? [[String: Any]] ?? [];"
        f"for w in wins where (w[kCGWindowOwnerPID as String] as? Int) == {pid} && (w[kCGWindowLayer as String] as? Int) == 0 "
        "{{ print(w[kCGWindowNumber as String] as? Int ?? -1); exit(0) }}; exit(1)"
    )
    wid = subprocess.run(["swift", "-e", probe], check=True,
                         capture_output=True, text=True).stdout.strip()
    subprocess.run(["screencapture", "-l" + wid, "-o", "-x", out], check=True)


def capture_linux(pid, out):
    wid = subprocess.run(["xdotool", "search", "--onlyvisible", "--name", "^BloodWave$"],
                         check=True, capture_output=True, text=True).stdout.split()[0]
    subprocess.run(["import", "-window", wid, out], check=True)


def main():
    exe, out = sys.argv[1], sys.argv[2]
    app = subprocess.Popen([exe])
    try:
        deadline = time.time() + 30
        while time.time() < deadline:
            if app.poll() is not None:
                raise SystemExit(f"app exited early with {app.returncode}")
            if sys.platform == "win32":
                probe = subprocess.run(
                    ["powershell", "-NoProfile", "-Command",
                     f"if ((Get-Process -Id {app.pid}).MainWindowTitle -eq 'BloodWave') {{ exit 0 }} else {{ exit 1 }}"],
                    capture_output=True)
                if probe.returncode == 0:
                    break
            else:
                probe = subprocess.run(["xdotool", "search", "--onlyvisible", "--name", "^BloodWave$"],
                                       capture_output=True)
                if probe.returncode == 0:
                    break
            time.sleep(0.3)
        else:
            raise SystemExit("BloodWave window did not appear")
        time.sleep(WAIT)
        if sys.platform == "win32":
            capture_windows(app.pid, out)
        elif sys.platform == "darwin":
            capture_macos(app.pid, out)
        else:
            capture_linux(app.pid, out)
        print("captured", out, flush=True)
    finally:
        if app.poll() is None:
            app.kill()


if __name__ == "__main__":
    main()
