#import <UIKit/UIKit.h>

// PlayerController owns playback and supplies the fallback for unavailable Metal.
@interface WaveControls : UIViewController
@property (nonatomic) BOOL playing;
@property (nonatomic, readonly) BOOL ready;
- (instancetype)initWithFallback:(UIView *)fallback action:(void (^)(NSInteger))action;
@end
