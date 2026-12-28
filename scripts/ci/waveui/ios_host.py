"""Add per-surface WaveUI callbacks to the pinned Blood iOS host in RUNNER_TEMP."""
from pathlib import Path
import sys

path = Path(sys.argv[1])
src = path.read_text()
for anchor, replacement in [
    ('#import "BloodApp.h"', '#import "bloodwave.h"'),
    ('@property(nonatomic) uint64_t handle;',
     '@property(nonatomic) uint64_t handle;\n@property(nonatomic, copy) void (^transport)(uint32_t);\n@property(nonatomic) BOOL wavePresented;'),
    ('NSData *data = [NSData dataWithContentsOfURL:_snapshotURL];',
     'NSData *data = _snapshotURL ? [NSData dataWithContentsOfURL:_snapshotURL] : nil;'),
    ('s.retry = ui_metal_dropped_frames(s.renderer) != dropped;',
     's.retry = ui_metal_dropped_frames(s.renderer) != dropped;\n    s.wavePresented = !s.retry && !offscreen;'),
    ('_link.paused = !_retry && !(requests & WantsFrame);',
     '''if (_wavePresented) requests |= (1u << 24);
    _wavePresented = NO;
    if (_transport && (requests >> 16)) _transport(requests);
    requests &= 0xffu; // No editor in the transport strip.
    _link.paused = !_retry && !(requests & WantsFrame);'''),
    ('NSLog(@"Blood frame failed: %s", blood_last_trap_msg());',
     'NSLog(@"Blood frame failed: %s", blood_last_trap_msg()); if (_transport) _transport(0);'),
]:
    if src.count(anchor) != 1:
        raise SystemExit(f"Unexpected iOS Blood host: {anchor}")
    src = src.replace(anchor, replacement)
path.write_text(src)
