"""Expose per-view playback events from the pinned BloodView worker on the UI thread."""
from pathlib import Path
import sys

path = Path(sys.argv[1])
src = path.read_text()
for anchor, replacement in [
    ("    /** Read on the UI thread before handling an Activity shortcut. */",
     """    public interface Listener {
        void onAction(int code);
        void onReady();
    }
    private Listener listener;
    public void setListener(Listener value) { listener = value; }

    private int transport(Handler owner, int flags) {
        int action = (flags >>> 16) & 0xff;
        boolean drawn = (flags & (1 << 24)) != 0;
        if (drawn || action != 0) main.post(() -> {
            if (worker != owner || listener == null) return;
            if (drawn) listener.onReady();
            if (action >= 1 && action <= 5) listener.onAction(action);
        });
        return flags & 0xff; // No editor in the transport strip.
    }

    /** Read on the UI thread before handling an Activity shortcut. */"""),
    ("int flags = event(token, kind, mods, a, b, ns, bytes, null, reduced);",
     "int flags = transport(owner, event(token, kind, mods, a, b, ns, bytes, null, reduced));"),
    ("return event(token, TICK, 0, 0, 0, ns, null, live, reduced);",
     "return transport(worker, event(token, TICK, 0, 0, 0, ns, null, live, reduced));"),
]:
    if src.count(anchor) != 1:
        raise SystemExit(f"Unexpected Android Blood host: {anchor}")
    src = src.replace(anchor, replacement)
path.write_text(src)
