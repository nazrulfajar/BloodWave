#import "WaveControls.h"
// The pinned host provides BloodSurface, the Metal frame bridge and VoiceOver.
// Include once here to embed its surface inside the existing player controller.
#import "ios/BloodViewController.m"

@implementation WaveControls {
    BloodSurface *_surface;
    UIView *_fallback;
    int32_t _modes;
    void (^_action)(NSInteger);
}

- (instancetype)initWithFallback:(UIView *)fallback action:(void (^)(NSInteger))action {
    if ((self = [super initWithNibName:nil bundle:nil])) {
        _fallback = fallback;
        _action = [action copy];
    }
    return self;
}

- (void)viewDidLoad {
    [super viewDidLoad];
    _surface = [[BloodSurface alloc] initWithFrame:CGRectZero];
    __weak WaveControls *weakSelf = self;
    _surface.transport = ^(uint32_t flags) {
        // Finish the host event before dispatching a media action or playing update.
        dispatch_async(dispatch_get_main_queue(), ^{ [weakSelf received:flags]; });
    };
    for (UIView *view in @[_surface, _fallback]) {
        view.translatesAutoresizingMaskIntoConstraints = NO;
        [self.view addSubview:view];
        [NSLayoutConstraint activateConstraints:@[
            [view.leadingAnchor constraintEqualToAnchor:self.view.leadingAnchor],
            [view.trailingAnchor constraintEqualToAnchor:self.view.trailingAnchor],
            [view.topAnchor constraintEqualToAnchor:self.view.topAnchor],
            [view.bottomAnchor constraintEqualToAnchor:self.view.bottomAnchor]
        ]];
    }
    _surface.userInteractionEnabled = NO;
    _surface.accessibilityElementsHidden = YES;
}

- (void)received:(uint32_t)flags {
    if (!flags) {
        _ready = NO;
        _surface.hidden = YES;
        _fallback.hidden = NO;
        return;
    }
    if ((flags & (1u << 24)) && !_ready && !_surface.hidden) {
        _ready = YES;
        _surface.userInteractionEnabled = YES;
        _surface.accessibilityElementsHidden = NO;
        _fallback.hidden = YES;
        [self sendState];
    }
    NSInteger action = (flags >> 16) & 0xff;
    if (_ready && action >= 1 && action <= 5 && _action) _action(action);
}

- (void)sendState {
    if (_ready) [_surface send:265 mods:0 a:(_modes | (_playing ? 1 : 0)) b:0 text:nil];
}

// Event 265; keep the bit layout in sync with wave_sync.
- (void)setShuffle:(BOOL)shuffle repeat:(NSInteger)repeat single:(BOOL)single {
    int32_t modes = (shuffle ? 2 : 0) | ((int32_t)repeat << 2) | (single ? 16 : 0);
    if (_modes == modes) return;
    _modes = modes;
    [self sendState];
}

- (void)setPlaying:(BOOL)playing {
    if (_playing == playing) return;
    _playing = playing;
    [self sendState];
}

@end
