#import <UIKit/UIKit.h>
#import <AVFoundation/AVFoundation.h>
#import <UniformTypeIdentifiers/UniformTypeIdentifiers.h>
#import <QuartzCore/QuartzCore.h>
#import <stdlib.h>
#import "Catalog.h"
#import "WaveControls.h"

static UIColor *BWHex(NSString *hex) {
    unsigned long v = strtol(hex.UTF8String, NULL, 16);
    return [UIColor colorWithRed:((v >> 16) & 0xFF) / 255.0
                           green:((v >> 8) & 0xFF) / 255.0
                            blue:(v & 0xFF) / 255.0 alpha:1];
}

static const NSUInteger BWArtworkMaxBytes = 1536 * 1024;
static const CGFloat BWArtworkPixels = 320.0;

static NSCache<NSString *, UIImage *> *BWArtworkCache(void) {
    static NSCache<NSString *, UIImage *> *cache;
    static dispatch_once_t once;
    dispatch_once(&once, ^{
        cache = [NSCache new];
        cache.countLimit = 48;
        cache.totalCostLimit = 18 * 1024 * 1024;
    });
    return cache;
}

typedef void (^BWArtworkApplyBlock)(UIImage *image);

static NSMutableDictionary<NSString *, NSMutableArray<BWArtworkApplyBlock> *> *BWArtworkWaiters(void) {
    static NSMutableDictionary *waiters;
    static dispatch_once_t once;
    dispatch_once(&once, ^{ waiters = [NSMutableDictionary new]; });
    return waiters;
}

static NSURL *BWArtworkDirectory(void) {
    static NSURL *dir;
    static dispatch_once_t once;
    dispatch_once(&once, ^{
        NSURL *caches = [[NSFileManager defaultManager] URLsForDirectory:NSCachesDirectory inDomains:NSUserDomainMask].firstObject;
        dir = [caches URLByAppendingPathComponent:@"artwork" isDirectory:YES];
    });
    return dir;
}

static NSString *BWArtworkVideoId(id value) {
    if (![value isKindOfClass:NSString.class]) return nil;
    NSString *text = (NSString *)value;
    if (!text.length || text.length > 64) return nil;
    for (NSUInteger i = 0; i < text.length; i++) {
        unichar c = [text characterAtIndex:i];
        BOOL ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || c == '_' || c == '-';
        if (!ok) return nil;
    }
    return text;
}

static UIImage *BWArtworkSquare(UIImage *image) {
    if (!image) return nil;
    CGImageRef source = image.CGImage;
    if (!source) return nil;
    size_t width = CGImageGetWidth(source), height = CGImageGetHeight(source);
    if (!width || !height) return nil;
    size_t side = MIN(width, height);
    CGRect crop = CGRectMake((CGFloat)((width - side) / 2), (CGFloat)((height - side) / 2), (CGFloat)side, (CGFloat)side);
    CGImageRef square = CGImageCreateWithImageInRect(source, crop);
    if (!square) return nil;
    UIImage *upright = [UIImage imageWithCGImage:square scale:image.scale orientation:image.imageOrientation];
    CGImageRelease(square);
    UIGraphicsImageRendererFormat *format = [UIGraphicsImageRendererFormat defaultFormat];
    format.scale = 1.0;
    format.opaque = NO;
    UIGraphicsImageRenderer *renderer = [[UIGraphicsImageRenderer alloc] initWithSize:CGSizeMake(BWArtworkPixels, BWArtworkPixels) format:format];
    return [renderer imageWithActions:^(UIGraphicsImageRendererContext *context) {
        [upright drawInRect:CGRectMake(0, 0, BWArtworkPixels, BWArtworkPixels)];
    }];
}

static void BWArtworkApply(UIView *cover, UILabel *label, UIImage *image) {
    UIImageView *view = (UIImageView *)[cover viewWithTag:98];
    if (image && view) {
        view.image = image;
        view.hidden = NO;
        label.hidden = YES;
    } else if (view) {
        view.image = nil;
        view.hidden = YES;
        label.hidden = NO;
    }
}

static void BWArtworkTrim(void) {
    NSFileManager *fm = NSFileManager.defaultManager;
    NSArray<NSURL *> *files = [fm contentsOfDirectoryAtURL:BWArtworkDirectory()
        includingPropertiesForKeys:@[NSURLContentModificationDateKey] options:0 error:NULL];
    if (files.count <= 160) return;
    NSArray<NSURL *> *sorted = [files sortedArrayUsingComparator:^NSComparisonResult(NSURL *a, NSURL *b) {
        NSDate *da = [[a resourceValuesForKeys:@[NSURLContentModificationDateKey] error:NULL] objectForKey:NSURLContentModificationDateKey];
        NSDate *db = [[b resourceValuesForKeys:@[NSURLContentModificationDateKey] error:NULL] objectForKey:NSURLContentModificationDateKey];
        return [da compare:db ?: NSDate.distantPast];
    }];
    for (NSUInteger i = 0; i + 120 < sorted.count; i++) [fm removeItemAtURL:sorted[i] error:NULL];
}

static void BWArtworkFinish(NSString *key, UIImage *image) {
    dispatch_async(dispatch_get_main_queue(), ^{
        NSMutableArray<BWArtworkApplyBlock> *waiters = BWArtworkWaiters()[key];
        [BWArtworkWaiters() removeObjectForKey:key];
        for (BWArtworkApplyBlock apply in waiters ?: @[]) {
            apply(image);
        }
    });
}

static void BWArtworkFetch(NSString *key, NSArray<NSString *> *urls, NSUInteger index);

static void BWArtworkLoad(NSString *key) {
    NSURL *file = [BWArtworkDirectory() URLByAppendingPathComponent:[key stringByAppendingString:@".img"]];
    NSData *disk = [NSData dataWithContentsOfURL:file options:NSDataReadingMappedIfSafe error:NULL];
    UIImage *cached = nil;
    if (disk.length > 0 && disk.length <= BWArtworkMaxBytes) cached = BWArtworkSquare([UIImage imageWithData:disk]);
    if (cached) {
        [BWArtworkCache() setObject:cached forKey:key cost:(NSUInteger)(BWArtworkPixels * BWArtworkPixels * 4)];
        BWArtworkFinish(key, cached);
        return;
    }
    if (disk) [NSFileManager.defaultManager removeItemAtURL:file error:NULL];
    NSArray<NSString *> *urls = @[
        [NSString stringWithFormat:@"https://i.ytimg.com/vi/%@/maxresdefault.jpg", key],
        [NSString stringWithFormat:@"https://i.ytimg.com/vi/%@/mqdefault.jpg", key]
    ];
    BWArtworkFetch(key, urls, 0);
}

static void BWArtworkBind(UIView *cover, UILabel *label, id videoValue) {
    if (!cover) return;
    NSString *key = BWArtworkVideoId(videoValue);
    cover.layer.name = key;
    if (!key) {
        BWArtworkApply(cover, label, nil);
        return;
    }
    UIImage *cached = [BWArtworkCache() objectForKey:key];
    if (cached) {
        BWArtworkApply(cover, label, cached);
        return;
    }
    BWArtworkApply(cover, label, nil);
    BWArtworkApplyBlock apply = [^(UIImage *image) {
        if (image && [cover.layer.name isEqualToString:key]) BWArtworkApply(cover, label, image);
    } copy];
    NSMutableArray<BWArtworkApplyBlock> *waiters = BWArtworkWaiters()[key];
    if (waiters) {
        [waiters addObject:apply];
        return;
    }
    [BWArtworkWaiters() setObject:[NSMutableArray arrayWithObject:apply] forKeyedSubscript:key];
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_USER_INITIATED, 0), ^{ BWArtworkLoad(key); });
}

static void BWArtworkFetch(NSString *key, NSArray<NSString *> *urls, NSUInteger index) {
    if (index >= urls.count) {
        BWArtworkFinish(key, nil);
        return;
    }
    NSMutableURLRequest *request = [NSMutableURLRequest requestWithURL:[NSURL URLWithString:urls[index]]
                                                           cachePolicy:NSURLRequestReloadIgnoringLocalCacheData
                                                       timeoutInterval:8.0];
    [request setValue:@"Mozilla/5.0 BloodWave" forHTTPHeaderField:@"User-Agent"];
    NSURLSessionDataTask *task = [NSURLSession.sharedSession dataTaskWithRequest:request
        completionHandler:^(NSData *data, NSURLResponse *response, NSError *error) {
            NSInteger status = [response isKindOfClass:NSHTTPURLResponse.class] ? [(NSHTTPURLResponse *)response statusCode] : 0;
            NSString *mime = response.MIMEType ?: @"";
            BOOL ok = !error && status == 200 && data.length > 0 && data.length <= BWArtworkMaxBytes && [mime hasPrefix:@"image/"];
            UIImage *square = ok ? BWArtworkSquare([UIImage imageWithData:data]) : nil;
            if (!square) {
                BWArtworkFetch(key, urls, index + 1);
                return;
            }
            [BWArtworkCache() setObject:square forKey:key cost:(NSUInteger)(BWArtworkPixels * BWArtworkPixels * 4)];
            NSFileManager *fm = NSFileManager.defaultManager;
            [fm createDirectoryAtURL:BWArtworkDirectory() withIntermediateDirectories:YES attributes:nil error:NULL];
            NSURL *file = [BWArtworkDirectory() URLByAppendingPathComponent:[key stringByAppendingString:@".img"]];
            [data writeToURL:file options:NSDataWritingAtomic error:NULL];
            BWArtworkTrim();
            BWArtworkFinish(key, square);
        }];
    [task resume];
}

static const NSInteger BWSectionHome = 0;
static const NSInteger BWSectionSearch = 1;
static const NSInteger BWSectionLibrary = 2;
static const NSInteger BWSectionDetail = 3;
static const NSInteger BWSectionDevice = 4;
static const NSInteger BWSectionSettings = 5;
static const NSInteger BWSectionRecap = 6;
static const NSInteger BWSectionPlayer = 7;
static const NSInteger BWSectionQueue = 8;
static const NSInteger BWSectionLyrics = 9;

static const uint64_t BWListQueue = 1;
static const uint64_t BWListSearch = 2;
static const uint64_t BWListHistory = 3;
static const uint64_t BWListDetail = 4;

@interface BWRowTarget : NSObject
@property (nonatomic) uint64_t listId;
@property (nonatomic) uint64_t revision;
@property (nonatomic) uint64_t entryId;
@property (nonatomic) uint64_t index;
@property (nonatomic, copy) NSString *mediaKey;
@end
@implementation BWRowTarget
@end

@interface BWTargetButton : UIButton
@property (nonatomic, strong) BWRowTarget *rowTarget;
@end
@implementation BWTargetButton
@end

@interface PlayerController : UIViewController
    <UITableViewDataSource, UITableViewDelegate, UISearchBarDelegate, UIDocumentPickerDelegate>
@end

@implementation PlayerController {
    WaveControls *_waveControls;
    UITableView *_list;
    UILabel *_status, *_titleLabel;
    UIButton *_toggle;
    UISlider *_position;
    NSMutableArray<NSDictionary *> *_songs;
    NSInteger _index;
    BOOL _active;
    uint64_t _nextEntryId, _queueRevision, _searchRevision, _shuffleSeed;
    BOOL _shuffled;
    NSArray<NSNumber *> *_shuffleOriginalIds;
    NSString *_repeatMode;
    NSMutableArray<NSDictionary *> *_searchResults, *_searchRawResults;
    NSMutableArray<NSString *> *_searchHistory, *_searchSuggestions;
    NSArray<NSString *> *_searchFilters;
    NSMutableArray<UIButton *> *_filterButtons;
    NSString *_searchFilter;
    BOOL _searchShowingSuggestions;
    UISearchBar *_searchBar;
    UIButton *_clearHistoryButton;
    NSMutableDictionary<NSNumber *, NSString *> *_durationCache;
    NSArray<NSDictionary *> *_undoSongs;
    NSArray<NSNumber *> *_undoShuffleOriginalIds;
    NSInteger _undoIndex;
    BOOL _undoShuffled, _undoValid;
    NSUInteger _generation, _searchGeneration;
    NSURLSessionDataTask *_task, *_searchTask;
    AVPlayer *_player;
    id _clock;
    BOOL _restoringSnapshot;
    uint64_t _pendingPositionMs, _lastKnownPositionMs;
    NSTimeInterval _lastSaveTime;
    // UI sections/state (FigCraft mobile)
    UIScrollView *_homeSection, *_librarySection, *_settingsSection, *_playerSection;
    UIView *_searchSection, *_detailSection, *_deviceSection;
    UIView *_recapSection, *_queueSection, *_lyricsSection;
    NSArray<UIView *> *_sections;
    NSInteger _section, _beforePlayer, _beforeQueue, _tabIndex, _moodIndex;
    UIButton *_tabHome, *_tabSearch, *_tabLibrary, *_miniToggle, *_shuffleButton, *_repeatButton;
    UIView *_miniPlayerView;
    UILabel *_miniTitle, *_miniArtist, *_miniCoverLabel;
    NSLayoutConstraint *_miniProgressWidth;
    UILabel *_playerArtist, *_playerStatus, *_playerCoverLabel, *_elapsedLabel, *_durationLabel, *_nextLabel;
    UILabel *_queueNowTitle, *_queueNowArtist, *_queueCoverLabel, *_queueEmptyLabel;
    UILabel *_lyricsTitle, *_lyricsArtist, *_lyricsCoverLabel;
    UILabel *_detailTitle, *_detailSubtitle, *_detailEmptyLabel, *_quickSourceLabel;
    UIScrollView *_detailActionsScroll;
    UIStackView *_detailActionStack;
    NSMutableArray<NSDictionary *> *_playHistory, *_savedItems, *_detailRows, *_detailStack;
    NSDictionary *_detailRoute;
    BOOL _historyPaused;
    uint64_t _historyRevision, _detailRevision;
    NSString *_historyRecordedKey;
    NSInteger _detailOriginSection;
    CGFloat _detailOriginScrollY;
    NSUInteger _historyVisibleLimit;
    UILabel *_deviceCountLabel, *_deviceEmptyLabel;
    UILabel *_recapLabel, *_recapDetailLabel;
    UILabel *_libraryLikedDetail, *_libraryPlaylistDetail, *_libraryDeviceDetail;
    UILabel *_libraryRecentDetail, *_libraryArtistsDetail, *_libraryAlbumsDetail;
    UITableView *_queueList, *_deviceList, *_detailList;
    UIStackView *_homeCardsStack, *_quickStack;
    UIScrollView *_homeCardsScroll;
    UIView *_listenHeader, *_quickHeader, *_homeEmptyView;
    NSMutableArray<UIButton *> *_moodButtons;
    CALayer *_homeGlowLayer;
    NSString *_detailKind;
    UIView *_tabBarView;
    CAGradientLayer *_playerGradient, *_queueGradient, *_lyricsGradient;
    UIButton *_queueToggle, *_queueNext;
    UISlider *_queuePosition;
    UILabel *_queueElapsed, *_queueDuration;
    UIStackView *_queueSheetStack;
    UILabel *_nextNumberLabel, *_nextDurationLabel;
    UIView *_nextCoverView;
    UILabel *_nextCoverLabel;
    NSMutableArray<NSDictionary *> *_dislikedItems, *_downloads, *_uploadedItems, *_deviceIndex, *_followedArtists, *_playlists;
    UILabel *_librarySongsDetail, *_libraryDownloadsDetail, *_libraryFollowedDetail, *_libraryPodcastDetail;
    UISwitch *_historySwitch;
    NSString *_profileID, *_pendingDeletePlaylistID;
    BOOL _pickingPlaylistImport;
}

- (UILabel *)label:(UIFontTextStyle)style {
    UILabel *label = [UILabel new];
    label.font = [UIFont preferredFontForTextStyle:style];
    label.adjustsFontForContentSizeCategory = YES;
    label.numberOfLines = 2;
    return label;
}

- (UILabel *)makeLabel:(NSString *)text font:(UIFont *)font color:(UIColor *)color lines:(NSInteger)lines {
    UILabel *label = [UILabel new];
    label.text = text;
    label.font = font;
    label.textColor = color;
    label.numberOfLines = lines;
    label.adjustsFontForContentSizeCategory = YES;
    label.translatesAutoresizingMaskIntoConstraints = NO;
    return label;
}

- (UIButton *)button:(NSString *)name action:(SEL)action {
    UIButton *button = [UIButton buttonWithType:UIButtonTypeSystem];
    [button setTitle:name forState:UIControlStateNormal];
    [button addTarget:self action:action forControlEvents:UIControlEventTouchUpInside];
    [button.heightAnchor constraintGreaterThanOrEqualToConstant:48].active = YES;
    button.titleLabel.adjustsFontSizeToFitWidth = YES;
    button.translatesAutoresizingMaskIntoConstraints = NO;
    return button;
}

- (UIImage *)symbol:(NSString *)name pointSize:(CGFloat)point {
    return [self symbol:name pointSize:point weight:UIImageSymbolWeightSemibold];
}

- (UIImage *)symbol:(NSString *)name pointSize:(CGFloat)point weight:(UIImageSymbolWeight)weight {
    return [UIImage systemImageNamed:name
      withConfiguration:[UIImageSymbolConfiguration configurationWithPointSize:point weight:weight]];
}

- (UIButton *)iconButton:(NSString *)name action:(SEL)action accessibility:(NSString *)accessibility pointSize:(CGFloat)point {
    UIButton *button = [UIButton buttonWithType:UIButtonTypeSystem];
    [button setImage:[self symbol:name pointSize:point] forState:UIControlStateNormal];
    button.tintColor = BWHex(@"FAF8F8");
    button.accessibilityLabel = accessibility;
    [button addTarget:self action:action forControlEvents:UIControlEventTouchUpInside];
    button.translatesAutoresizingMaskIntoConstraints = NO;
    [button.widthAnchor constraintGreaterThanOrEqualToConstant:48].active = YES;
    [button.heightAnchor constraintGreaterThanOrEqualToConstant:48].active = YES;
    return button;
}

- (UIButton *)roundButton:(NSString *)name action:(SEL)action accessibility:(NSString *)accessibility {
    UIButton *button = [self iconButton:name action:action accessibility:accessibility pointSize:18];
    button.backgroundColor = BWHex(@"302D31");
    button.layer.cornerRadius = 23;
    button.layer.masksToBounds = YES;
    button.layer.borderWidth = 1;
    button.layer.borderColor = [UIColor colorWithWhite:1 alpha:0.13].CGColor;
    [button.widthAnchor constraintEqualToConstant:48].active = YES;
    [button.heightAnchor constraintEqualToConstant:48].active = YES;
    return button;
}

- (UIButton *)pillButton:(NSString *)title image:(NSString *)image action:(SEL)action
              background:(UIColor *)background foreground:(UIColor *)foreground {
    UIButtonConfiguration *cfg = [UIButtonConfiguration plainButtonConfiguration];
    cfg.attributedTitle = [[NSAttributedString alloc] initWithString:title
        attributes:@{NSFontAttributeName: [UIFont systemFontOfSize:15 weight:UIFontWeightSemibold]}];
    cfg.baseForegroundColor = foreground;
    cfg.background.backgroundColor = background;
    cfg.background.cornerRadius = 24;
    cfg.contentInsets = NSDirectionalEdgeInsetsMake(12, 20, 12, 20);
    if (image.length) {
        cfg.image = [self symbol:image pointSize:18];
        cfg.imagePlacement = NSDirectionalRectEdgeLeading;
        cfg.imagePadding = 8;
    }
    UIButton *button = [UIButton buttonWithConfiguration:cfg primaryAction:nil];
    [button addTarget:self action:action forControlEvents:UIControlEventTouchUpInside];
    button.accessibilityLabel = title;
    button.translatesAutoresizingMaskIntoConstraints = NO;
    [button.heightAnchor constraintGreaterThanOrEqualToConstant:48].active = YES;
    return button;
}

- (UIButton *)moodChip:(NSString *)title image:(NSString *)image width:(CGFloat)width action:(SEL)action {
    UIButtonConfiguration *cfg = [UIButtonConfiguration plainButtonConfiguration];
    UIFont *font = [UIFont systemFontOfSize:15 weight:UIFontWeightSemibold];
    cfg.attributedTitle = [[NSAttributedString alloc] initWithString:title
        attributes:@{NSFontAttributeName: font}];
    cfg.titleLineBreakMode = NSLineBreakByTruncatingTail;
    if (image.length) {
        cfg.image = [self symbol:image pointSize:16 weight:UIImageSymbolWeightMedium];
        cfg.imagePlacement = NSDirectionalRectEdgeLeading;
        cfg.imagePadding = 4;
        cfg.contentInsets = NSDirectionalEdgeInsetsMake(0, 12, 0, 6);
    } else {
        cfg.contentInsets = NSDirectionalEdgeInsetsMake(0, 0, 0, 0);
    }
    cfg.baseForegroundColor = BWHex(@"FAF8F8");
    cfg.imageColorTransformer = ^UIColor *(UIColor *c) {
        return BWHex(@"FF7184");
    };
    cfg.background.backgroundColor = BWHex(@"222124");
    cfg.background.cornerRadius = 11;
    cfg.background.strokeColor = [UIColor colorWithWhite:1 alpha:0.13];
    cfg.background.strokeWidth = 1;
    UIButton *button = [UIButton buttonWithConfiguration:cfg primaryAction:nil];
    [button addTarget:self action:action forControlEvents:UIControlEventTouchUpInside];
    button.accessibilityLabel = title;
    button.titleLabel.numberOfLines = 1;
    button.titleLabel.lineBreakMode = NSLineBreakByTruncatingTail;
    button.titleLabel.adjustsFontSizeToFitWidth = YES;
    button.titleLabel.minimumScaleFactor = 0.85;
    button.translatesAutoresizingMaskIntoConstraints = NO;
    [button.widthAnchor constraintEqualToConstant:width].active = YES;
    [button.heightAnchor constraintEqualToConstant:40].active = YES;
    return button;
}

- (UIButton *)tabButton:(NSString *)title image:(NSString *)image action:(SEL)action {
    UIButtonConfiguration *cfg = [UIButtonConfiguration plainButtonConfiguration];
    cfg.attributedTitle = [[NSAttributedString alloc] initWithString:title
        attributes:@{NSFontAttributeName: [UIFont systemFontOfSize:12 weight:UIFontWeightSemibold]}];
    cfg.image = [self symbol:image pointSize:18];
    cfg.imagePlacement = NSDirectionalRectEdgeTop;
    cfg.imagePadding = 2;
    cfg.contentInsets = NSDirectionalEdgeInsetsMake(8, 4, 8, 4);
    cfg.background.backgroundColor = UIColor.clearColor;
    cfg.background.cornerRadius = 28;
    UIButton *button = [UIButton buttonWithConfiguration:cfg primaryAction:nil];
    [button addTarget:self action:action forControlEvents:UIControlEventTouchUpInside];
    button.accessibilityLabel = title;
    button.translatesAutoresizingMaskIntoConstraints = NO;
    return button;
}

- (UIStackView *)verticalStack:(NSArray<UIView *> *)views spacing:(CGFloat)spacing {
    UIStackView *stack = [[UIStackView alloc] initWithArrangedSubviews:views];
    stack.axis = UILayoutConstraintAxisVertical;
    stack.spacing = spacing;
    stack.translatesAutoresizingMaskIntoConstraints = NO;
    return stack;
}

- (UIStackView *)horizontalStack:(NSArray<UIView *> *)views spacing:(CGFloat)spacing {
    UIStackView *stack = [[UIStackView alloc] initWithArrangedSubviews:views];
    stack.axis = UILayoutConstraintAxisHorizontal;
    stack.spacing = spacing;
    stack.translatesAutoresizingMaskIntoConstraints = NO;
    return stack;
}

- (UIView *)spacerView {
    UIView *view = [UIView new];
    view.translatesAutoresizingMaskIntoConstraints = NO;
    [view setContentHuggingPriority:UILayoutPriorityDefaultLow forAxis:UILayoutConstraintAxisHorizontal];
    [view setContentCompressionResistancePriority:UILayoutPriorityDefaultLow forAxis:UILayoutConstraintAxisHorizontal];
    return view;
}

- (UIView *)brandLogoView {
    UIView *logo = [UIView new];
    logo.translatesAutoresizingMaskIntoConstraints = NO;
    [logo.widthAnchor constraintEqualToConstant:34].active = YES;
    [logo.heightAnchor constraintEqualToConstant:36].active = YES;
    NSArray<NSNumber *> *heights = @[@10, @21, @33, @18, @27, @12];
    for (NSUInteger i = 0; i < heights.count; i++) {
        UIView *bar = [UIView new];
        bar.backgroundColor = BWHex(@"DC1F3A");
        bar.layer.cornerRadius = 1.75;
        bar.translatesAutoresizingMaskIntoConstraints = NO;
        [logo addSubview:bar];
        [NSLayoutConstraint activateConstraints:@[
            [bar.leadingAnchor constraintEqualToAnchor:logo.leadingAnchor constant:i * 6.0],
            [bar.centerYAnchor constraintEqualToAnchor:logo.centerYAnchor],
            [bar.widthAnchor constraintEqualToConstant:3.5],
            [bar.heightAnchor constraintEqualToConstant:heights[i].doubleValue]
        ]];
    }
    return logo;
}

- (UIButton *)linkButton:(NSString *)title action:(SEL)action {
    UIButtonConfiguration *cfg = [UIButtonConfiguration plainButtonConfiguration];
    cfg.attributedTitle = [[NSAttributedString alloc] initWithString:title
        attributes:@{NSFontAttributeName: [UIFont systemFontOfSize:15 weight:UIFontWeightMedium]}];
    cfg.baseForegroundColor = BWHex(@"FF7184");
    cfg.image = [UIImage systemImageNamed:@"chevron.right"
        withConfiguration:[UIImageSymbolConfiguration configurationWithPointSize:12 weight:UIImageSymbolWeightSemibold]];
    cfg.imagePlacement = NSDirectionalRectEdgeTrailing;
    cfg.imagePadding = 4;
    cfg.contentInsets = NSDirectionalEdgeInsetsMake(8, 4, 8, 0);
    UIButton *button = [UIButton buttonWithConfiguration:cfg primaryAction:nil];
    [button addTarget:self action:action forControlEvents:UIControlEventTouchUpInside];
    button.accessibilityLabel = title;
    button.translatesAutoresizingMaskIntoConstraints = NO;
    [button.heightAnchor constraintGreaterThanOrEqualToConstant:48].active = YES;
    return button;
}

- (NSString *)initialForTitle:(NSString *)title {
    NSString *value = title.length ? title : @"BW";
    NSRange range = [value rangeOfComposedCharacterSequenceAtIndex:0];
    return [value substringWithRange:range].uppercaseString;
}

- (NSString *)titleForSong:(NSDictionary *)song {
    if (![song isKindOfClass:NSDictionary.class]) return @"";
    id value = song[@"title"];
    if ([value isKindOfClass:NSString.class] && [value length]) return value;
    value = song[@"video_id"];
    if ([value isKindOfClass:NSString.class]) return value;
    return value ? [value description] : @"";
}

- (NSString *)artistForSong:(NSDictionary *)song {
    if (![song isKindOfClass:NSDictionary.class]) return @"";
    id value = song[@"artist"];
    return [value isKindOfClass:NSString.class] ? value : @"";
}

- (void)setPlaybackStatus:(NSString *)text {
    if (_playerStatus) _playerStatus.text = text ?: @"";
}

- (NSDictionary *)normalizedMedia:(id)value {
    if (![value isKindOfClass:NSDictionary.class]) return nil;
    id source = value[@"source"], kind = value[@"kind"], ident = value[@"id"];
    if (![source isKindOfClass:NSString.class] || ![source length]) return nil;
    if (![kind isKindOfClass:NSString.class] || ![kind length]) return nil;
    if (![ident isKindOfClass:NSString.class]) return nil;
    return @{@"source": source, @"kind": kind, @"id": ident};
}

- (NSDictionary *)normalizedTrack:(NSDictionary *)song {
    NSDictionary *source = [song isKindOfClass:NSDictionary.class] ? song : @{};
    id title = source[@"title"], artist = source[@"artist"], album = source[@"album"];
    id videoId = source[@"video_id"], duration = source[@"duration_ms"];
    double numeric = 0;
    if ([duration isKindOfClass:NSNumber.class]) numeric = [duration doubleValue];
    uint64_t ms = isfinite(numeric) && numeric > 0 ? [duration unsignedLongLongValue] : 0;
    NSMutableDictionary *out = [@{
        @"video_id": [videoId isKindOfClass:NSString.class] ? videoId : @"",
        @"title": [title isKindOfClass:NSString.class] ? title : @"",
        @"artist": [artist isKindOfClass:NSString.class] ? artist : @"",
        @"album": [album isKindOfClass:NSString.class] ? album : @"",
        @"duration_ms": @(ms)
    } mutableCopy];
    for (NSString *key in @[@"kind", @"artist_id", @"album_id", @"channel_id", @"album_artist", @"description", @"owner", @"visibility"]) {
        id value = source[key];
        if ([value isKindOfClass:NSString.class]) out[key] = value;
    }
    for (NSString *key in @[@"disc_no", @"track_no"]) {
        id value = source[key];
        if ([value isKindOfClass:NSNumber.class]) {
            double n = [value doubleValue];
            if (isfinite(n) && n > 0) out[key] = @([value unsignedLongLongValue]);
            else out[key] = @0;
        }
    }
    id explicitValue = source[@"explicit"];
    if ([explicitValue isKindOfClass:NSNumber.class]) out[@"explicit"] = @([explicitValue boolValue]);
    id year = source[@"year"];
    if ([year isKindOfClass:NSNumber.class]) out[@"year"] = @([year unsignedLongLongValue]);
    else if ([year isKindOfClass:NSString.class]) out[@"year"] = year;
    return out;
}

- (NSDictionary *)validatedTrack:(id)raw {
    if (![raw isKindOfClass:NSDictionary.class]) return nil;
    NSDictionary *dict = (NSDictionary *)raw;
    for (NSString *key in @[@"video_id", @"title", @"artist", @"album"]) {
        if (![dict[key] isKindOfClass:NSString.class]) return nil;
    }
    id duration = dict[@"duration_ms"];
    if (![duration isKindOfClass:NSNumber.class]) return nil;
    double durationValue = [duration doubleValue];
    if (!isfinite(durationValue) || durationValue < 0) return nil;
    for (NSString *key in @[@"disc_no", @"track_no"]) {
        id value = dict[key];
        if (!value) continue;
        if (![value isKindOfClass:NSNumber.class]) return nil;
        double n = [value doubleValue];
        if (!isfinite(n) || n < 0 || floor(n) != n) return nil;
    }
    for (NSString *key in @[@"kind", @"artist_id", @"album_id", @"channel_id", @"album_artist", @"description", @"owner", @"visibility"]) {
        id value = dict[key];
        if (value && ![value isKindOfClass:NSString.class]) return nil;
    }
    id explicitValue = dict[@"explicit"];
    if (explicitValue && ![explicitValue isKindOfClass:NSNumber.class]) return nil;
    id year = dict[@"year"];
    if (year && ![year isKindOfClass:NSNumber.class] && ![year isKindOfClass:NSString.class]) return nil;
    return [self normalizedTrack:dict];
}

- (NSString *)mediaIdentity:(id)media {
    NSDictionary *m = [self normalizedMedia:media];
    if (!m) return @"";
    return [NSString stringWithFormat:@"%@|%@|%@", m[@"source"], m[@"kind"], m[@"id"]];
}

- (NSString *)artistKeyForTrack:(NSDictionary *)track {
    if (![track isKindOfClass:NSDictionary.class]) return @"";
    NSString *name = [self artistForSong:track];
    for (NSString *key in @[@"artist_id", @"channel_id"]) {
        id value = track[key];
        if ([value isKindOfClass:NSString.class] && [value length]) return [NSString stringWithFormat:@"artist-id:%@", value];
    }
    if (!name.length) return @"";
    return [NSString stringWithFormat:@"artist-name:%@", name.lowercaseString];
}

- (NSString *)albumKeyForTrack:(NSDictionary *)track {
    if (![track isKindOfClass:NSDictionary.class]) return @"";
    id albumId = track[@"album_id"];
    if ([albumId isKindOfClass:NSString.class] && [albumId length]) return [NSString stringWithFormat:@"album-id:%@", albumId];
    NSString *album = track[@"album"];
    if (![album isKindOfClass:NSString.class] || !album.length) return @"";
    return [NSString stringWithFormat:@"album:%@|%@", [self artistKeyForTrack:track], album.lowercaseString];
}

- (NSDictionary *)validatedItem:(id)raw {
    if (![raw isKindOfClass:NSDictionary.class]) return nil;
    NSDictionary *dict = (NSDictionary *)raw;
    NSDictionary *media = [self normalizedMedia:dict[@"media"]];
    if (!media) return nil;
    NSDictionary *track = [self validatedTrack:dict[@"track"]];
    if (!track) return nil;
    return @{@"media": media, @"track": track};
}

- (NSDictionary *)entryFromItem:(id)item entryId:(uint64_t)entryId origin:(NSString *)origin {
    NSDictionary *dict = [item isKindOfClass:NSDictionary.class] ? item : @{};
    NSDictionary *media = nil;
    NSDictionary *rawTrack = nil;
    BOOL catalogShaped = [dict[@"media"] isKindOfClass:NSDictionary.class] &&
                         [dict[@"track"] isKindOfClass:NSDictionary.class];
    if (catalogShaped) {
        media = [self normalizedMedia:dict[@"media"]];
        rawTrack = dict[@"track"];
    } else {
        rawTrack = dict;
        id file = dict[@"file"];
        if (file) {
            NSString *path = nil;
            if ([file isKindOfClass:NSURL.class]) path = [(NSURL *)file path];
            else if ([file isKindOfClass:NSString.class]) path = file;
            if (path.length) media = @{@"source": @"local", @"kind": @"file", @"id": path};
        }
        if (!media) {
            id videoId = dict[@"video_id"];
            if ([videoId isKindOfClass:NSString.class] && [(NSString *)videoId length])
                media = @{@"source": @"youtube_music", @"kind": @"track", @"id": videoId};
        }
        if (!media) media = [self normalizedMedia:dict[@"media"]];
    }
    NSDictionary *track = [self normalizedTrack:[rawTrack isKindOfClass:NSDictionary.class] ? rawTrack : dict];
    if (!media) media = @{@"source": @"local", @"kind": @"file", @"id": @""};
    if (![track[@"title"] length] && [media[@"source"] isEqualToString:@"local"]) {
        NSString *path = media[@"id"];
        if (path.length) {
            NSMutableDictionary *titled = [track mutableCopy];
            titled[@"title"] = path.lastPathComponent;
            track = titled;
        }
    }
    NSString *originValue = [origin isKindOfClass:NSString.class] && origin.length ? origin : @"queue";
    return @{
        @"entry_id": @(entryId),
        @"media": media,
        @"origin": originValue,
        @"track": track
    };
}

- (NSDictionary *)entryAtIndex:(NSInteger)index {
    if (index < 0 || index >= (NSInteger)_songs.count) return nil;
    return _songs[index];
}

- (NSDictionary *)trackAt:(NSInteger)index {
    NSDictionary *track = [self entryAtIndex:index][@"track"];
    return [track isKindOfClass:NSDictionary.class] ? track : @{};
}

- (NSDictionary *)searchItemAtIndex:(NSInteger)index {
    if (index < 0 || index >= (NSInteger)_searchResults.count) return nil;
    return _searchResults[index];
}

- (NSInteger)indexOfEntryId:(uint64_t)entryId {
    if (!entryId) return -1;
    for (NSUInteger i = 0; i < _songs.count; i++) {
        NSNumber *value = _songs[i][@"entry_id"];
        if ([value isKindOfClass:NSNumber.class] && [value unsignedLongLongValue] == entryId)
            return (NSInteger)i;
    }
    return -1;
}

- (NSArray<NSNumber *> *)entryIds {
    NSMutableArray<NSNumber *> *ids = [NSMutableArray arrayWithCapacity:_songs.count];
    for (NSDictionary *entry in _songs) {
        NSNumber *value = entry[@"entry_id"];
        [ids addObject:[value isKindOfClass:NSNumber.class] ? value : @0];
    }
    return ids;
}

- (uint64_t)currentEntryId {
    NSDictionary *entry = [self entryAtIndex:_index];
    NSNumber *value = entry[@"entry_id"];
    return [value isKindOfClass:NSNumber.class] ? [value unsignedLongLongValue] : 0;
}

- (BOOL)validateTarget:(BWRowTarget *)target {
    if (!target) return NO;
    if (target.listId == BWListQueue) {
        if (target.revision != _queueRevision) return NO;
        NSInteger index = [self indexOfEntryId:target.entryId];
        if (index < 0) return NO;
        if (target.mediaKey.length && ![target.mediaKey isEqualToString:[self mediaIdentity:_songs[index][@"media"]]]) return NO;
        return YES;
    }
    if (target.listId == BWListSearch) {
        if (target.revision != _searchRevision) return NO;
        return target.index < _searchResults.count;
    }
    if (target.listId == BWListHistory) {
        if (target.revision != _historyRevision || target.index >= _playHistory.count) return NO;
        if (target.mediaKey.length && ![target.mediaKey isEqualToString:[self mediaIdentity:_playHistory[target.index][@"media"]]]) return NO;
        return YES;
    }
    if (target.listId == BWListDetail) {
        if (target.revision != _detailRevision || target.index >= _detailRows.count) return NO;
        NSString *key = _detailRows[target.index][@"mediaKey"];
        if (target.mediaKey.length && ![target.mediaKey isEqualToString:key]) return NO;
        return _detailRows[target.index][@"item"] != nil;
    }
    return NO;
}

- (NSString *)durationTextForTrack:(NSDictionary *)track {
    if (![track isKindOfClass:NSDictionary.class]) return @"";
    id value = track[@"duration_ms"];
    if (![value isKindOfClass:NSNumber.class]) return @"";
    uint64_t ms = [value unsignedLongLongValue];
    if (!ms) return @"";
    NSNumber *key = @(ms);
    NSString *cached = _durationCache[key];
    if (cached) return cached;
    NSString *formatted = ApiFormatDuration(ms) ?: @"";
    _durationCache[key] = formatted;
    return formatted;
}

- (NSString *)formatClock:(double)seconds {
    if (!isfinite(seconds) || seconds < 0) return @"0:00";
    NSInteger total = (NSInteger)seconds;
    return [NSString stringWithFormat:@"%ld:%02ld", (long)(total / 60), (long)(total % 60)];
}

- (UIView *)coverViewForSong:(NSDictionary *)song size:(CGFloat)size {
    UIView *cover = [UIView new];
    cover.backgroundColor = BWHex(@"222124");
    cover.layer.cornerRadius = size == 0 ? 22 : (size >= 100 ? 12 : (size >= 70 ? 16 : 12));
    cover.layer.masksToBounds = YES;
    cover.translatesAutoresizingMaskIntoConstraints = NO;
    UIImageView *art = [UIImageView new];
    art.tag = 98;
    art.hidden = YES;
    art.contentMode = UIViewContentModeScaleAspectFill;
    art.clipsToBounds = YES;
    art.translatesAutoresizingMaskIntoConstraints = NO;
    [cover addSubview:art];
    UILabel *initial = [self makeLabel:(song ? [self initialForTitle:[self titleForSong:song]] : @"B")
        font:[UIFont systemFontOfSize:(size >= 100 ? 28 : 16) weight:UIFontWeightBold]
         color:BWHex(@"FF7184") lines:1];
    initial.tag = 99;
    initial.textAlignment = NSTextAlignmentCenter;
    initial.backgroundColor = UIColor.clearColor;
    [cover addSubview:initial];
    [NSLayoutConstraint activateConstraints:@[
        [art.leadingAnchor constraintEqualToAnchor:cover.leadingAnchor],
        [art.trailingAnchor constraintEqualToAnchor:cover.trailingAnchor],
        [art.topAnchor constraintEqualToAnchor:cover.topAnchor],
        [art.bottomAnchor constraintEqualToAnchor:cover.bottomAnchor],
        [initial.centerXAnchor constraintEqualToAnchor:cover.centerXAnchor],
        [initial.centerYAnchor constraintEqualToAnchor:cover.centerYAnchor],
        [initial.leadingAnchor constraintGreaterThanOrEqualToAnchor:cover.leadingAnchor],
        [initial.trailingAnchor constraintLessThanOrEqualToAnchor:cover.trailingAnchor]
    ]];
    if (size > 0) {
        [cover.widthAnchor constraintEqualToConstant:size].active = YES;
        [cover.heightAnchor constraintEqualToConstant:size].active = YES;
    }
    if (song) BWArtworkBind(cover, initial, song[@"video_id"]);
    return cover;
}

- (UILabel *)coverInitialLabel:(UIView *)cover {
    return (UILabel *)[cover viewWithTag:99];
}

- (void)syncPlayControl:(BOOL)playing {
    _waveControls.playing = playing;
    UIImage *image = [UIImage systemImageNamed:playing ? @"pause.fill" : @"play.fill"
      withConfiguration:[UIImageSymbolConfiguration configurationWithPointSize:28
                                                  weight:UIImageSymbolWeightBold]];
    [_toggle setImage:image forState:UIControlStateNormal];
    _toggle.accessibilityLabel = playing ? @"Jeda" : @"Putar";
    UIImage *miniImage = [UIImage systemImageNamed:playing ? @"pause.fill" : @"play.fill"
      withConfiguration:[UIImageSymbolConfiguration configurationWithPointSize:22
                                                  weight:UIImageSymbolWeightBold]];
    [_miniToggle setImage:miniImage forState:UIControlStateNormal];
    _miniToggle.accessibilityLabel = playing ? @"Jeda" : @"Putar";
    UIImage *queueImage = [UIImage systemImageNamed:playing ? @"pause.fill" : @"play.fill"
      withConfiguration:[UIImageSymbolConfiguration configurationWithPointSize:24
                                                  weight:UIImageSymbolWeightBold]];
    [_queueToggle setImage:queueImage forState:UIControlStateNormal];
    _queueToggle.accessibilityLabel = playing ? @"Jeda" : @"Putar";
    if (_playerStatus) _playerStatus.text = playing ? @"Diputar" : (_player.currentItem ? @"Dijeda" : @"");
}

- (void)reloadAllTables {
    [_list reloadData];
    [_queueList reloadData];
    [_deviceList reloadData];
    [_detailList reloadData];
}

- (void)refreshTabs {
    NSArray<UIButton *> *tabs = @[_tabHome, _tabSearch, _tabLibrary];
    NSArray<NSString *> *icons = @[@"house", @"magnifyingglass", @"rectangle.stack"];
    for (NSUInteger i = 0; i < tabs.count; i++) {
        UIButton *button = tabs[i];
        if (!button) continue;
        BOOL active = i == (NSUInteger)_tabIndex;
        UIButtonConfiguration *cfg = button.configuration;
        cfg.baseForegroundColor = active ? BWHex(@"FF7184") : BWHex(@"FAF8F8");
        cfg.image = [self symbol:(active && i == 0) ? @"house.fill" : icons[i] pointSize:18 weight:UIImageSymbolWeightMedium];
        cfg.background.backgroundColor = active ? BWHex(@"48252E") : UIColor.clearColor;
        button.configuration = cfg;
        button.accessibilityTraits = active ? (UIAccessibilityTraitButton | UIAccessibilityTraitSelected)
                                            : UIAccessibilityTraitButton;
    }
}

- (void)refreshMoods {
    for (NSUInteger i = 0; i < _moodButtons.count; i++) {
        UIButton *button = _moodButtons[i];
        BOOL selected = i == (NSUInteger)_moodIndex;
        UIButtonConfiguration *cfg = button.configuration;
        cfg.baseForegroundColor = BWHex(@"FAF8F8");
        cfg.background.backgroundColor = selected ? BWHex(@"DC1F3A") : BWHex(@"222124");
        cfg.background.strokeColor = selected ? UIColor.clearColor : [UIColor colorWithWhite:1 alpha:0.13];
        cfg.background.strokeWidth = selected ? 0 : 1;
        if (i > 0) {
            cfg.imageColorTransformer = ^UIColor *(UIColor *c) {
                return selected ? BWHex(@"FAF8F8") : BWHex(@"FF7184");
            };
        }
        button.configuration = cfg;
        button.accessibilityTraits = selected ? (UIAccessibilityTraitButton | UIAccessibilityTraitSelected)
                                              : UIAccessibilityTraitButton;
    }
}

- (void)showSection:(NSInteger)section {
    if (section < 0 || section >= (NSInteger)_sections.count) return;
    _section = section;
    BOOL overlay = section == BWSectionPlayer || section == BWSectionQueue || section == BWSectionLyrics;
    for (UIView *view in _sections) view.hidden = (view != _sections[section]);
    if (_miniPlayerView) _miniPlayerView.hidden = overlay;
    if (_tabBarView) _tabBarView.hidden = overlay;
    if (overlay) [self.view bringSubviewToFront:_sections[section]];
    if (section == BWSectionHome) _tabIndex = 0;
    else if (section == BWSectionSearch) _tabIndex = 1;
    else if (section == BWSectionLibrary || section == BWSectionDetail || section == BWSectionDevice ||
             section == BWSectionSettings || section == BWSectionRecap) _tabIndex = 2;
    if (section == BWSectionQueue) [self rebuildQueueSheet];
    [self refreshTabs];
}

- (void)showHomeTab { [self showSection:BWSectionHome]; }
- (void)showSearchTab {
    [self showSection:BWSectionSearch];
    if (![_searchBar.text stringByTrimmingCharactersInSet:NSCharacterSet.whitespaceAndNewlineCharacterSet].length) {
        _searchShowingSuggestions = YES;
        [self refreshSearchSuggestions];
    }
}
- (void)showLibraryTab { [self showSection:BWSectionLibrary]; }
- (void)backToLibrary { [self showSection:BWSectionLibrary]; }

- (void)openPlayer {
    if (_section == BWSectionPlayer) return;
    if (_section != BWSectionQueue && _section != BWSectionLyrics) _beforePlayer = _section;
    [self showSection:BWSectionPlayer];
}

- (void)closePlayer {
    NSInteger target = _beforePlayer == BWSectionPlayer ? BWSectionHome : _beforePlayer;
    [self showSection:target];
}

- (void)openQueue {
    if (_section == BWSectionQueue) return;
    _beforeQueue = _section;
    [self showSection:BWSectionQueue];
}

- (void)closeQueue { [self showSection:_beforeQueue]; }
- (void)openLyrics { [self showSection:BWSectionLyrics]; }
- (void)closeLyrics { [self showSection:BWSectionPlayer]; }
- (void)showDeviceSection { [self showSection:BWSectionDevice]; }
- (void)showSettingsSection { [self showSection:BWSectionSettings]; }
- (void)showRecapSection { [self showSection:BWSectionRecap]; }

- (void)showDetailWithKind:(NSString *)kind title:(NSString *)title {
    NSString *key = kind;
    if ([kind isEqualToString:@"playlist"]) key = @"playlist:local-queue";
    [self openRootDetailWithKind:kind key:key title:title];
}

- (void)openRootDetailWithKind:(NSString *)kind key:(NSString *)key title:(NSString *)title {
    if (_section != BWSectionDetail) {
        _detailOriginSection = _section;
        if (_section == BWSectionLibrary && _librarySection)
            _detailOriginScrollY = _librarySection.contentOffset.y;
        else if (_section == BWSectionSearch && _list)
            _detailOriginScrollY = _list.contentOffset.y;
        else
            _detailOriginScrollY = 0;
    }
    _detailStack = [NSMutableArray array];
    _detailRoute = nil;
    [self pushDetailRoute:@{@"kind": kind ?: @"", @"key": key ?: @"", @"title": title ?: @"", @"scroll": @0}];
    [self showSection:BWSectionDetail];
}

- (void)pushDetailRoute:(NSDictionary *)route {
    if (_detailRoute && _detailList) {
        NSMutableDictionary *previous = [_detailRoute mutableCopy];
        previous[@"scroll"] = @(_detailList.contentOffset.y);
        [_detailStack addObject:previous];
    }
    _detailRoute = [route copy];
    _detailRevision++;
    [self rebuildDetailContent];
    [_detailList reloadData];
    [self restoreDetailScroll:[route[@"scroll"] doubleValue] kind:route[@"kind"] key:route[@"key"]];
}

- (void)restoreDetailScroll:(CGFloat)offsetY kind:(NSString *)kind key:(NSString *)key {
    __weak PlayerController *weakSelf = self;
    dispatch_async(dispatch_get_main_queue(), ^{
        PlayerController *s = weakSelf;
        if (!s || ![s->_detailRoute[@"kind"] isEqual:kind] || ![s->_detailRoute[@"key"] isEqual:key]) return;
        [s->_detailList layoutIfNeeded];
        CGFloat maxY = MAX(0, s->_detailList.contentSize.height - s->_detailList.bounds.size.height + s->_detailList.adjustedContentInset.bottom);
        [s->_detailList setContentOffset:CGPointMake(0, MIN(MAX(0, offsetY), maxY)) animated:NO];
    });
}

- (void)detailBack {
    if (_detailStack.count) {
        NSDictionary *previous = _detailStack.lastObject;
        [_detailStack removeLastObject];
        _detailRoute = [previous copy];
        _detailRevision++;
        [self rebuildDetailContent];
        [_detailList reloadData];
        [self restoreDetailScroll:[previous[@"scroll"] doubleValue] kind:previous[@"kind"] key:previous[@"key"]];
        return;
    }
    NSInteger target = _detailOriginSection;
    if (target == BWSectionDetail || target == BWSectionPlayer || target == BWSectionQueue || target == BWSectionLyrics)
        target = BWSectionLibrary;
    _detailRoute = nil;
    _detailRows = [NSMutableArray array];
    _detailRevision++;
    [_detailList reloadData];
    [self showSection:target];
    CGFloat offsetY = _detailOriginScrollY;
    __weak PlayerController *weakSelf = self;
    dispatch_async(dispatch_get_main_queue(), ^{
        PlayerController *s = weakSelf;
        if (!s) return;
        if (target == BWSectionLibrary && s->_librarySection && s->_section == BWSectionLibrary)
            [s->_librarySection setContentOffset:CGPointMake(0, MAX(0, offsetY)) animated:NO];
        else if (target == BWSectionSearch && s->_list && s->_section == BWSectionSearch)
            [s->_list setContentOffset:CGPointMake(0, MAX(0, offsetY)) animated:NO];
    });
}

- (void)openLikedDetail { [self openRootDetailWithKind:@"liked" key:@"liked" title:@"Lagu Disukai"]; }
- (void)openPlaylistDetail { [self openRootDetailWithKind:@"playlists" key:@"playlists" title:@"Playlist"]; }
- (void)openRecentDetail { [self openRootDetailWithKind:@"recent" key:@"recent" title:@"Baru Diputar"]; }
- (void)openArtistsDetail { [self openRootDetailWithKind:@"artists" key:@"artists" title:@"Artis"]; }
- (void)openAlbumsDetail { [self openRootDetailWithKind:@"albums" key:@"albums" title:@"Album"]; }
- (void)openSongsDetail { [self openRootDetailWithKind:@"songs" key:@"songs" title:@"Lagu"]; }
- (void)openDownloadsDetail { [self openRootDetailWithKind:@"downloads" key:@"downloads" title:@"Unduhan"]; }
- (void)openFollowedDetail { [self openRootDetailWithKind:@"followed" key:@"followed" title:@"Artis Diikuti"]; }
- (void)openPodcastsDetail { [self openRootDetailWithKind:@"podcasts" key:@"podcasts" title:@"Podcast"]; }

- (NSDictionary *)trackRowForItem:(NSDictionary *)item subtitle:(NSString *)subtitle {
    NSDictionary *track = item[@"track"];
    return @{
        @"row_type": @"track",
        @"title": [self titleForSong:track],
        @"subtitle": subtitle ?: @"",
        @"item": item,
        @"mediaKey": [self mediaIdentity:item[@"media"]]
    };
}

- (NSString *)detailSubtitleForTrack:(NSDictionary *)track includePosition:(BOOL)includePosition {
    NSMutableArray<NSString *> *parts = [NSMutableArray array];
    uint64_t disc = [track[@"disc_no"] isKindOfClass:NSNumber.class] ? [track[@"disc_no"] unsignedLongLongValue] : 0;
    uint64_t number = [track[@"track_no"] isKindOfClass:NSNumber.class] ? [track[@"track_no"] unsignedLongLongValue] : 0;
    if (includePosition) {
        if (disc > 0) [parts addObject:[NSString stringWithFormat:@"Disc %llu", disc]];
        if (number > 0) [parts addObject:[NSString stringWithFormat:@"Track %llu", number]];
    }
    NSString *artist = [self artistForSong:track];
    if (artist.length) [parts addObject:artist];
    NSString *duration = [self durationTextForTrack:track];
    if (duration.length) [parts addObject:duration];
    if ([track[@"kind"] isKindOfClass:NSString.class] && [track[@"kind"] isEqualToString:@"video"]) [parts addObject:@"Video"];
    if ([track[@"explicit"] isKindOfClass:NSNumber.class] && [track[@"explicit"] boolValue]) [parts addObject:@"Eksplisit"];
    return [parts componentsJoinedByString:@" · "];
}

- (void)rebuildDetailContent {
    if (!_detailRoute) return;
    NSString *kind = _detailRoute[@"kind"] ?: @"";
    NSString *key = _detailRoute[@"key"] ?: @"";
    NSString *title = _detailRoute[@"title"] ?: @"";
    NSString *subtitle = @"";
    NSString *emptyText = @"Belum ada lagu";
    NSMutableArray<NSDictionary *> *rows = [NSMutableArray array];
    NSArray<NSDictionary *> *all = [self allKnownItems];
    if ([kind isEqualToString:@"songs"]) {
        NSArray<NSDictionary *> *songs = [[self onlineCatalogItems] sortedArrayUsingComparator:^NSComparisonResult(NSDictionary *a, NSDictionary *b) {
            return [[self titleForSong:a[@"track"]] localizedCaseInsensitiveCompare:[self titleForSong:b[@"track"]]];
        }];
        for (NSDictionary *item in songs) {
            [rows addObject:[self trackRowForItem:item subtitle:[self detailSubtitleForTrack:item[@"track"] includePosition:NO]]];
        }
        title = title.length ? title : @"Lagu";
        subtitle = [NSString stringWithFormat:@"%lu lagu katalog", (unsigned long)songs.count];
        emptyText = @"Belum ada lagu katalog. Cari atau putar lagu untuk membangun pustaka.";
    } else if ([kind isEqualToString:@"followed"]) {
        NSMutableDictionary<NSString *, NSDictionary *> *catalog = [NSMutableDictionary dictionary];
        for (NSDictionary *artist in [self artistCatalog]) catalog[artist[@"key"]] = artist;
        for (NSDictionary *followed in _followedArtists) {
            NSDictionary *artist = catalog[followed[@"key"]];
            NSString *subtitleText = artist ? artist[@"subtitle"] : @"Artis diikuti";
            [rows addObject:@{@"row_type": @"artist", @"title": followed[@"title"] ?: @"Artis", @"subtitle": subtitleText, @"key": followed[@"key"] ?: @""}];
        }
        title = title.length ? title : @"Artis Diikuti";
        subtitle = [NSString stringWithFormat:@"%lu artis diikuti", (unsigned long)rows.count];
        emptyText = @"Belum ada artis diikuti. Buka artis lalu pilih Ikuti.";
    } else if ([kind isEqualToString:@"podcasts"]) {
        for (NSDictionary *item in [self podcastItems]) {
            [rows addObject:[self trackRowForItem:item subtitle:[self detailSubtitleForTrack:item[@"track"] includePosition:NO]]];
        }
        title = title.length ? title : @"Podcast";
        subtitle = [NSString stringWithFormat:@"%lu episode", (unsigned long)rows.count];
        emptyText = @"Belum ada podcast di BloodWave.";
    } else if ([kind isEqualToString:@"downloads"]) {
        for (NSDictionary *item in _downloads) {
            NSDictionary *validated = [self validatedItem:item];
            if (!validated) continue;
            [rows addObject:[self trackRowForItem:validated subtitle:[self detailSubtitleForTrack:validated[@"track"] includePosition:NO]]];
        }
        title = title.length ? title : @"Unduhan";
        subtitle = [NSString stringWithFormat:@"%lu lagu diunduh", (unsigned long)rows.count];
        emptyText = @"Belum ada unduhan. Simpan lagu untuk mendengarkan secara luring.";
    } else if ([kind isEqualToString:@"playlists"]) {
        for (NSDictionary *playlist in _playlists) {
            if (![self canReadPlaylist:playlist]) continue;
            NSUInteger itemCount = [(NSArray *)playlist[@"items"] count];
            NSString *description = playlist[@"description"];
            NSString *details = [NSString stringWithFormat:@"%@ · %@ · %lu lagu", playlist[@"visibility"], playlist[@"role"], (unsigned long)itemCount];
            if (description.length) details = [NSString stringWithFormat:@"%@ · %@", description, details];
            [rows addObject:@{@"row_type": @"playlist", @"title": playlist[@"name"] ?: @"Playlist", @"subtitle": details, @"key": playlist[@"id"] ?: @""}];
        }
        title = title.length ? title : @"Playlist";
        subtitle = [NSString stringWithFormat:@"%lu playlist", (unsigned long)rows.count];
        emptyText = @"Belum ada playlist. Buat playlist atau impor referensi lokal.";
    } else if ([kind isEqualToString:@"artists"]) {
        NSArray<NSDictionary *> *artists = [self artistCatalog];
        for (NSDictionary *artist in artists) {
            [rows addObject:@{@"row_type": @"artist", @"title": artist[@"title"], @"subtitle": artist[@"subtitle"], @"key": artist[@"key"]}];
        }
        title = title.length ? title : @"Artis";
        subtitle = [NSString stringWithFormat:@"%lu artis", (unsigned long)artists.count];
        emptyText = @"Belum ada artis. Putar lagu untuk membangun pustaka lokal.";
    } else if ([kind isEqualToString:@"albums"]) {
        NSArray<NSDictionary *> *albums = [self albumCatalogFromItems:all];
        for (NSDictionary *album in albums) {
            [rows addObject:@{@"row_type": @"album", @"title": album[@"title"], @"subtitle": album[@"subtitle"], @"key": album[@"key"]}];
        }
        title = title.length ? title : @"Album";
        subtitle = [NSString stringWithFormat:@"%lu album", (unsigned long)albums.count];
        emptyText = @"Belum ada album. Putar lagu untuk membangun pustaka lokal.";
    } else if ([kind isEqualToString:@"artist"]) {
        NSMutableArray<NSDictionary *> *tracks = [NSMutableArray array];
        for (NSDictionary *item in all) {
            if ([[self artistKeyForTrack:item[@"track"]] isEqualToString:key]) [tracks addObject:item];
        }
        for (NSDictionary *item in tracks) {
            [rows addObject:[self trackRowForItem:item subtitle:[self detailSubtitleForTrack:item[@"track"] includePosition:NO]]];
        }
        NSArray<NSDictionary *> *albums = [self albumCatalogFromItems:tracks];
        NSMutableSet<NSString *> *added = [NSMutableSet set];
        for (NSDictionary *album in albums) {
            if ([added containsObject:album[@"key"]]) continue;
            [added addObject:album[@"key"]];
            [rows addObject:@{@"row_type": @"album", @"title": album[@"title"], @"subtitle": album[@"subtitle"], @"key": album[@"key"]}];
        }
        if (!title.length && tracks.count) title = [self artistForSong:tracks.firstObject[@"track"]];
        if (!title.length && [key hasPrefix:@"artist-id:"]) title = [key substringFromIndex:10];
        title = title.length ? title : @"Artis";
        if (tracks.count) {
            subtitle = [NSString stringWithFormat:@"%lu lagu · %lu album",
                        (unsigned long)tracks.count, (unsigned long)albums.count];
        } else {
            subtitle = @"Data artis belum tersedia di BloodWave";
            emptyText = @"Tidak ada data lokal untuk artis ini. Coba buka dari lagu yang tersedia.";
        }
    } else if ([kind isEqualToString:@"album"]) {
        NSMutableArray<NSDictionary *> *tracks = [NSMutableArray array];
        for (NSDictionary *item in all) {
            if ([[self albumKeyForTrack:item[@"track"]] isEqualToString:key]) [tracks addObject:item];
        }
        NSArray<NSDictionary *> *sorted = [self sortedByDiscAndTrack:tracks];
        NSMutableSet<NSNumber *> *discs = [NSMutableSet set];
        for (NSDictionary *item in sorted) {
            NSDictionary *track = item[@"track"];
            uint64_t disc = [track[@"disc_no"] isKindOfClass:NSNumber.class] ? [track[@"disc_no"] unsignedLongLongValue] : 0;
            if (disc > 0) [discs addObject:@(disc)];
            [rows addObject:[self trackRowForItem:item subtitle:[self detailSubtitleForTrack:track includePosition:YES]]];
        }
        NSDictionary *firstTrack = sorted.firstObject[@"track"];
        if (!title.length && firstTrack) {
            NSString *album = firstTrack[@"album"];
            title = [album isKindOfClass:NSString.class] && album.length ? album : @"Album";
        }
        if (!title.length && [key hasPrefix:@"album-id:"]) title = [key substringFromIndex:9];
        title = title.length ? title : @"Album";
        if (sorted.count) {
            NSMutableArray<NSString *> *parts = [NSMutableArray arrayWithObject:@"Album"];
            NSString *artist = [self artistForSong:firstTrack];
            if (artist.length) [parts addObject:artist];
            [parts addObject:[NSString stringWithFormat:@"%lu lagu", (unsigned long)sorted.count]];
            if (discs.count > 1) [parts addObject:[NSString stringWithFormat:@"%lu disc", (unsigned long)discs.count]];
            id year = firstTrack[@"year"];
            if ([year isKindOfClass:NSNumber.class]) [parts addObject:[NSString stringWithFormat:@"%llu", [year unsignedLongLongValue]]];
            else if ([year isKindOfClass:NSString.class] && [year length]) [parts addObject:year];
            subtitle = [parts componentsJoinedByString:@" · "];
        } else {
            subtitle = @"Album belum tersedia di BloodWave";
            emptyText = @"Tidak ada lagu untuk album ini.";
        }
    } else if ([kind isEqualToString:@"track"] || [kind isEqualToString:@"video"]) {
        NSDictionary *current = nil;
        for (NSDictionary *item in all) {
            if ([[self mediaIdentity:item[@"media"]] isEqualToString:key]) {
                current = item;
                break;
            }
        }
        if (current) {
            NSDictionary *track = current[@"track"];
            title = [self titleForSong:track];
            if (!title.length) title = @"Lagu";
            NSString *artist = [self artistForSong:track];
            NSMutableArray<NSString *> *parts = [NSMutableArray array];
            if (artist.length) [parts addObject:artist];
            NSString *duration = [self durationTextForTrack:track];
            if (duration.length) [parts addObject:duration];
            id source = current[@"media"][@"source"];
            if ([source isKindOfClass:NSString.class] && [source length]) [parts addObject:[NSString stringWithFormat:@"Sumber: %@", source]];
            if ([track[@"explicit"] isKindOfClass:NSNumber.class] && [track[@"explicit"] boolValue]) [parts addObject:@"Eksplisit"];
            subtitle = [parts componentsJoinedByString:@" · "];
            NSMutableSet<NSString *> *seen = [NSMutableSet setWithObject:key];
            [rows addObject:[self trackRowForItem:current subtitle:[self detailSubtitleForTrack:track includePosition:NO]]];
            NSString *trackTitle = [self titleForSong:track].lowercaseString;
            NSString *trackArtistKey = [self artistKeyForTrack:track];
            for (NSDictionary *item in all) {
                NSString *itemKey = [self mediaIdentity:item[@"media"]];
                if ([seen containsObject:itemKey]) continue;
                NSString *otherTitle = [self titleForSong:item[@"track"]].lowercaseString;
                BOOL sameTitle = trackTitle.length && [otherTitle isEqualToString:trackTitle];
                BOOL sameArtist = trackArtistKey.length && [[self artistKeyForTrack:item[@"track"]] isEqualToString:trackArtistKey];
                if (!sameTitle && !sameArtist) continue;
                [seen addObject:itemKey];
                NSString *label = sameTitle ? @"Versi lain" : @"Terkait";
                [rows addObject:[self trackRowForItem:item subtitle:[NSString stringWithFormat:@"%@ · %@", label, [self detailSubtitleForTrack:item[@"track"] includePosition:NO]]]];
            }
        } else {
            title = title.length ? title : @"Lagu";
            subtitle = @"Lagu tidak tersedia di BloodWave";
            emptyText = @"Lagu ini tidak tersedia. Kembali untuk memilih lagu lain.";
        }
    } else if ([kind isEqualToString:@"playlist"]) {
        if ([key isEqualToString:@"playlist:local-queue"]) {
            uint64_t totalMs = 0;
            for (NSDictionary *entry in _songs) {
                NSDictionary *item = [self validatedItem:entry];
                if (!item) continue;
                [rows addObject:[self trackRowForItem:item subtitle:[self detailSubtitleForTrack:item[@"track"] includePosition:NO]]];
                NSDictionary *track = item[@"track"];
                if ([track[@"duration_ms"] isKindOfClass:NSNumber.class]) totalMs += [track[@"duration_ms"] unsignedLongLongValue];
            }
            title = title.length ? title : @"Playlist";
            subtitle = [NSString stringWithFormat:@"Pemilik: Kamu · Visibilitas: Pribadi · %lu lagu · %@",
                        (unsigned long)rows.count, [self formatClock:(double)totalMs / 1000.0]];
            emptyText = @"Playlist ini kosong. Tambahkan lagu dari menu atau Cari.";
        } else {
            NSInteger playlistIndex = [self playlistIndexForID:key];
            NSDictionary *playlist = playlistIndex >= 0 ? _playlists[playlistIndex] : nil;
            if (playlist && [self canReadPlaylist:playlist]) {
                for (NSDictionary *entry in playlist[@"items"]) {
                    NSDictionary *item = [self validatedItem:entry];
                    if (!item) continue;
                    NSMutableDictionary *row = [[self trackRowForItem:item subtitle:[self detailSubtitleForTrack:item[@"track"] includePosition:NO]] mutableCopy];
                    row[@"occurrence_id"] = entry[@"occurrence_id"] ?: @"";
                    [rows addObject:row];
                }
                title = playlist[@"name"];
                NSString *description = playlist[@"description"];
                NSString *details = [NSString stringWithFormat:@"Pemilik: %@ · Visibilitas: %@ · Peran: %@ · %lu lagu",
                                     playlist[@"owner"], playlist[@"visibility"], playlist[@"role"], (unsigned long)rows.count];
                subtitle = description.length ? [NSString stringWithFormat:@"%@ · %@", description, details] : details;
                emptyText = @"Playlist ini kosong. Tambahkan lagu dari hasil, album, atau antrean.";
            } else {
                title = title.length ? title : @"Playlist";
                subtitle = @"Playlist tidak tersedia";
                emptyText = @"Playlist ini bersifat pribadi atau sudah dihapus.";
            }
        }
    } else if ([kind isEqualToString:@"recent"]) {
        title = title.length ? title : @"Baru Diputar";
        for (NSDictionary *entry in _playHistory) {
            NSDictionary *item = [self validatedItem:entry];
            if (!item) continue;
            [rows addObject:[self trackRowForItem:item subtitle:[self detailSubtitleForTrack:item[@"track"] includePosition:NO]]];
        }
        subtitle = _historyPaused ? [NSString stringWithFormat:@"Riwayat dijeda · %lu lagu", (unsigned long)rows.count]
                                  : [NSString stringWithFormat:@"%lu lagu benar-benar diputar", (unsigned long)rows.count];
        emptyText = _historyPaused ? @"Riwayat dijeda. Aktifkan lagi untuk merekam lagu yang diputar." : @"Belum ada riwayat. Putar lagu untuk melihatnya di sini.";
    } else if ([kind isEqualToString:@"liked"]) {
        title = title.length ? title : @"Lagu Disukai";
        for (NSDictionary *item in _savedItems) {
            NSDictionary *validated = [self validatedItem:item];
            if (!validated) continue;
            [rows addObject:[self trackRowForItem:validated subtitle:[self detailSubtitleForTrack:validated[@"track"] includePosition:NO]]];
        }
        subtitle = [NSString stringWithFormat:@"%lu lagu", (unsigned long)rows.count];
        emptyText = @"Belum ada lagu disukai. Simpan dari menu atau halaman detail.";
    } else {
        title = title.length ? title : kind;
        subtitle = @"Halaman detail belum tersedia di BloodWave";
        emptyText = @"Data ini belum dapat dimuat di BloodWave.";
    }
    _detailRows = rows;
    _detailKind = kind;
    _detailTitle.text = title;
    _detailSubtitle.text = subtitle;
    _detailEmptyLabel.text = emptyText;
    _detailEmptyLabel.hidden = rows.count > 0;
    [self refreshDetailActions];
    [_detailList reloadData];
}

- (NSArray<NSDictionary *> *)detailPlayableItems {
    NSMutableArray<NSDictionary *> *items = [NSMutableArray array];
    for (NSDictionary *row in _detailRows) {
        id item = row[@"item"];
        if ([item isKindOfClass:NSDictionary.class]) [items addObject:item];
    }
    return items;
}

- (void)refreshDetailActions {
    if (!_detailActionStack) return;
    [self clearStack:_detailActionStack];
    NSArray<NSDictionary *> *items = [self detailPlayableItems];
    BOOL allSaved = items.count > 0;
    BOOL allDisliked = items.count > 0;
    BOOL allDownloaded = items.count > 0;
    for (NSDictionary *item in items) {
        if (![self isItemSaved:item]) allSaved = NO;
        if (![self isItemDisliked:item]) allDisliked = NO;
        if (![self isItemDownloaded:item]) allDownloaded = NO;
    }
    NSMutableArray<NSString *> *titles = [NSMutableArray arrayWithArray:@[
        @"Putar semua", @"Acak", (allSaved ? @"Tersimpan" : @"Simpan"), @"Bagikan"
    ]];
    NSMutableArray<NSString *> *selectors = [NSMutableArray arrayWithArray:@[
        NSStringFromSelector(@selector(detailPlayAll)),
        NSStringFromSelector(@selector(detailShuffle)),
        NSStringFromSelector(@selector(detailToggleSave)),
        NSStringFromSelector(@selector(detailShare))
    ]];
    NSString *kind = _detailRoute[@"kind"] ?: @"";
    NSString *key = _detailRoute[@"key"] ?: @"";
    if ([kind isEqualToString:@"artist"]) {
        BOOL followed = [self isArtistFollowedKey:key];
        [titles addObject:followed ? @"Diikuti" : @"Ikuti"];
        [selectors addObject:NSStringFromSelector(@selector(detailToggleFollow))];
    }
    if ([kind isEqualToString:@"track"] || [kind isEqualToString:@"video"] || items.count) {
        if (items.count) {
            [titles addObject:allSaved ? @"Batal suka" : @"Suka"];
            [selectors addObject:NSStringFromSelector(@selector(detailToggleLike))];
            [titles addObject:allDisliked ? @"Batal tidak suka" : @"Tidak suka"];
            [selectors addObject:NSStringFromSelector(@selector(detailToggleDislike))];
            [titles addObject:allDownloaded ? @"Hapus unduhan" : @"Unduh"];
            [selectors addObject:NSStringFromSelector(@selector(detailToggleDownload))];
            [titles addObject:@"Tambah ke playlist"];
            [selectors addObject:NSStringFromSelector(@selector(detailAddToPlaylist))];
        }
    }
    if ([kind isEqualToString:@"recent"]) {
        [titles addObject:_historyPaused ? @"Lanjutkan riwayat" : @"Jeda riwayat"];
        [selectors addObject:NSStringFromSelector(@selector(detailToggleHistoryPaused))];
    }
    if ([kind isEqualToString:@"playlists"]) {
        [titles addObject:@"Buat playlist"];
        [selectors addObject:NSStringFromSelector(@selector(detailCreatePlaylist))];
        [titles addObject:@"Impor"];
        [selectors addObject:NSStringFromSelector(@selector(detailImportPlaylist))];
    }
    if ([kind isEqualToString:@"playlist"] && ![key isEqualToString:@"playlist:local-queue"]) {
        NSInteger playlistIndex = [self playlistIndexForID:key];
        NSDictionary *playlist = playlistIndex >= 0 ? _playlists[playlistIndex] : nil;
        if (playlist) {
            BOOL canEdit = [self canEditPlaylist:playlist];
            BOOL canManage = [self canManagePlaylist:playlist];
            [titles addObject:canEdit ? @"Edit" : @"Simpan salinan"];
            [selectors addObject:NSStringFromSelector(canEdit ? @selector(detailEditPlaylist) : @selector(detailCopyPlaylist))];
            [titles addObject:@"Salin"];
            [selectors addObject:NSStringFromSelector(@selector(detailCopyPlaylist))];
            [titles addObject:@"Ekspor"];
            [selectors addObject:NSStringFromSelector(@selector(detailExportPlaylist))];
            if (canEdit) {
                [titles addObject:@"Urutkan"];
                [selectors addObject:NSStringFromSelector(@selector(detailSortPlaylist))];
                [titles addObject:@"Hapus duplikat"];
                [selectors addObject:NSStringFromSelector(@selector(detailDedupePlaylist))];
            }
            if (canManage) {
                [titles addObject:@"Hapus"];
                [selectors addObject:NSStringFromSelector(@selector(detailDeletePlaylist))];
            }
        }
    }
    for (NSUInteger i = 0; i < titles.count; i++) {
        UIButton *button = [self queueToolButton:titles[i] action:NSSelectorFromString(selectors[i])];
        [button.widthAnchor constraintGreaterThanOrEqualToConstant:76].active = YES;
        [_detailActionStack addArrangedSubview:button];
    }
}

- (void)showDetailAlert:(NSString *)title message:(NSString *)message {
    UIAlertController *alert = [UIAlertController alertControllerWithTitle:title
        message:message preferredStyle:UIAlertControllerStyleAlert];
    [alert addAction:[UIAlertAction actionWithTitle:@"Tutup" style:UIAlertActionStyleCancel handler:nil]];
    [self presentViewController:alert animated:YES completion:nil];
}

- (void)detailPlayAll {
    NSArray<NSDictionary *> *items = [self detailPlayableItems];
    if (!items.count) {
        [self showDetailAlert:@"Tidak dapat memutar" message:@"Tidak ada lagu yang dapat diputar di halaman ini."];
        return;
    }
    [self playContext:items atIndex:0 origin:@"detail"];
}

- (void)detailShuffle {
    NSMutableArray<NSDictionary *> *items = [[self detailPlayableItems] mutableCopy];
    if (!items.count) {
        [self showDetailAlert:@"Tidak dapat mengacak" message:@"Tidak ada lagu yang dapat diputar di halaman ini."];
        return;
    }
    for (NSUInteger i = items.count; i > 1; i--) {
        NSUInteger j = arc4random_uniform((uint32_t)i);
        [items exchangeObjectAtIndex:i - 1 withObjectAtIndex:j];
    }
    [self playContext:items atIndex:0 origin:@"detail-shuffle"];
}

- (void)detailToggleSave {
    NSArray<NSDictionary *> *items = [self detailPlayableItems];
    if (!items.count) {
        [self showDetailAlert:@"Tidak dapat menyimpan" message:@"Tidak ada lagu yang dapat disimpan di halaman ini."];
        return;
    }
    BOOL allSaved = YES;
    for (NSDictionary *item in items) {
        if (![self isItemSaved:item]) {
            allSaved = NO;
            break;
        }
    }
    NSMutableArray<NSDictionary *> *updated = [_savedItems mutableCopy];
    for (NSDictionary *item in items) {
        NSString *key = [self mediaIdentity:item[@"media"]];
        NSIndexSet *matches = [updated indexesOfObjectsPassingTest:^BOOL(NSDictionary *saved, NSUInteger idx, BOOL *stop) {
            return [[self mediaIdentity:saved[@"media"]] isEqualToString:key];
        }];
        if (allSaved) {
            if (matches.count) [updated removeObjectsAtIndexes:matches];
        } else if (!matches.count) {
            [updated insertObject:item atIndex:0];
        }
    }
    _savedItems = updated;
    [self saveSavedItems];
    [self refreshCounts];
    if ([_detailRoute[@"kind"] isEqualToString:@"liked"]) {
        _detailRevision++;
        [self rebuildDetailContent];
    } else {
        [self refreshDetailActions];
    }
}

- (void)detailShare {
    NSString *kind = _detailRoute[@"kind"] ?: @"";
    NSString *key = _detailRoute[@"key"] ?: @"";
    NSString *text = nil;
    if ([kind isEqualToString:@"track"]) {
        NSDictionary *item = nil;
        for (NSDictionary *candidate in [self allKnownItems]) {
            if ([[self mediaIdentity:candidate[@"media"]] isEqualToString:key]) {
                item = candidate;
                break;
            }
        }
        text = item ? [self shareTextForItems:@[item] title:@""] : nil;
    } else if ([kind isEqualToString:@"playlist"] && ![key isEqualToString:@"playlist:local-queue"]) {
        text = [self shareTextForPlaylistID:key];
    } else {
        text = [self shareTextForItems:[self detailPlayableItems] title:_detailTitle.text];
    }
    if (!text.length) {
        [self showDetailAlert:@"Tidak dapat membagikan" message:@"Tidak ada data yang dapat dibagikan di halaman ini."];
        return;
    }
    UIActivityViewController *activity = [[UIActivityViewController alloc] initWithActivityItems:@[text] applicationActivities:nil];
    activity.popoverPresentationController.sourceView = _detailSection;
    activity.popoverPresentationController.sourceRect = _detailSection.bounds;
    [self presentViewController:activity animated:YES completion:nil];
}

- (void)refreshPlaylistDetailAfterEdit:(BOOL)ok {
    if (!ok) {
        [self showDetailAlert:@"Tidak dapat mengubah" message:@"Playlist ini tidak dapat diubah atau data tidak valid."];
        return;
    }
    NSString *kind = _detailRoute[@"kind"] ?: @"";
    if ([kind isEqualToString:@"playlist"] || [kind isEqualToString:@"playlists"]) {
        _detailRevision++;
        [self rebuildDetailContent];
    }
}

- (void)detailToggleFollow {
    NSString *key = _detailRoute[@"key"] ?: @"";
    if (!key.length) return;
    [self setArtistKey:key title:_detailTitle.text followed:![self isArtistFollowedKey:key]];
}

- (void)detailToggleLike {
    NSArray<NSDictionary *> *items = [self detailPlayableItems];
    if (!items.count) return;
    BOOL allLiked = YES;
    for (NSDictionary *item in items) {
        if (![self isItemSaved:item]) {
            allLiked = NO;
            break;
        }
    }
    for (NSDictionary *item in items) {
        if ([self isItemSaved:item] != !allLiked) [self setItemLiked:item liked:!allLiked];
    }
}

- (void)detailToggleDislike {
    NSArray<NSDictionary *> *items = [self detailPlayableItems];
    if (!items.count) return;
    BOOL allDisliked = YES;
    for (NSDictionary *item in items) {
        if (![self isItemDisliked:item]) {
            allDisliked = NO;
            break;
        }
    }
    for (NSDictionary *item in items) {
        if ([self isItemDisliked:item] != !allDisliked) [self setItemDisliked:item disliked:!allDisliked];
    }
}

- (void)detailToggleDownload {
    NSArray<NSDictionary *> *items = [self detailPlayableItems];
    if (!items.count) return;
    BOOL allDownloaded = YES;
    for (NSDictionary *item in items) {
        if (![self isItemDownloaded:item]) {
            allDownloaded = NO;
            break;
        }
    }
    for (NSDictionary *item in items) {
        if ([self isItemDownloaded:item] != !allDownloaded) [self toggleDownloadedItem:item];
    }
}

- (void)detailToggleHistoryPaused {
    [self setHistoryPaused:!_historyPaused];
    if ([_detailRoute[@"kind"] isEqualToString:@"recent"]) {
        _detailRevision++;
        [self rebuildDetailContent];
    }
}

- (void)promptPlaylistField:(NSString *)ident field:(NSString *)field title:(NSString *)title initial:(NSString *)initial {
    UIAlertController *alert = [UIAlertController alertControllerWithTitle:title message:nil preferredStyle:UIAlertControllerStyleAlert];
    [alert addTextFieldWithConfigurationHandler:^(UITextField *textField) {
        textField.text = initial ?: @"";
        textField.accessibilityLabel = title;
    }];
    __weak PlayerController *weakSelf = self;
    [alert addAction:[UIAlertAction actionWithTitle:@"Simpan" style:UIAlertActionStyleDefault handler:^(__unused UIAlertAction *action) {
        PlayerController *s = weakSelf;
        if (!s) return;
        NSString *value = alert.textFields.firstObject.text ?: @"";
        BOOL ok = NO;
        if ([field isEqualToString:@"name"]) ok = [s updatePlaylistID:ident name:value description:nil cover:nil];
        else if ([field isEqualToString:@"description"]) ok = [s updatePlaylistID:ident name:nil description:value cover:nil];
        else ok = [s updatePlaylistID:ident name:nil description:nil cover:value];
        [s refreshPlaylistDetailAfterEdit:ok];
    }]];
    [alert addAction:[UIAlertAction actionWithTitle:@"Batal" style:UIAlertActionStyleCancel handler:nil]];
    [self presentViewController:alert animated:YES completion:nil];
}

- (void)promptNewPlaylistWithItems:(NSArray<NSDictionary *> *)items {
    UIAlertController *alert = [UIAlertController alertControllerWithTitle:@"Playlist baru" message:nil preferredStyle:UIAlertControllerStyleAlert];
    [alert addTextFieldWithConfigurationHandler:^(UITextField *textField) {
        textField.placeholder = @"Nama playlist";
        textField.accessibilityLabel = @"Nama playlist";
    }];
    __weak PlayerController *weakSelf = self;
    [alert addAction:[UIAlertAction actionWithTitle:@"Buat" style:UIAlertActionStyleDefault handler:^(__unused UIAlertAction *action) {
        PlayerController *s = weakSelf;
        if (!s) return;
        NSString *name = alert.textFields.firstObject.text ?: @"";
        NSString *ident = [s createPlaylistNamed:name description:@"" cover:@""];
        NSUInteger added = items.count ? [s addItems:items toPlaylistID:ident] : 0;
        if ([s->_detailRoute[@"kind"] isEqualToString:@"playlists"]) {
            s->_detailRevision++;
            [s rebuildDetailContent];
        }
        if (items.count) {
            [s showDetailAlert:@"Playlist dibuat" message:[NSString stringWithFormat:@"%lu lagu ditambahkan.", (unsigned long)added]];
        }
    }]];
    [alert addAction:[UIAlertAction actionWithTitle:@"Batal" style:UIAlertActionStyleCancel handler:nil]];
    [self presentViewController:alert animated:YES completion:nil];
}

- (void)presentAddToPlaylistForItems:(NSArray<NSDictionary *> *)items source:(UIView *)source {
    if (!items.count) {
        [self showDetailAlert:@"Tidak dapat menambah" message:@"Tidak ada lagu untuk ditambahkan."];
        return;
    }
    UIAlertController *sheet = [UIAlertController alertControllerWithTitle:@"Tambah ke playlist" message:nil preferredStyle:UIAlertControllerStyleActionSheet];
    __weak PlayerController *weakSelf = self;
    for (NSDictionary *playlist in _playlists) {
        if (![self canEditPlaylist:playlist]) continue;
        NSString *ident = playlist[@"id"];
        NSString *name = playlist[@"name"];
        [sheet addAction:[UIAlertAction actionWithTitle:[NSString stringWithFormat:@"Tambah ke %@", name] style:UIAlertActionStyleDefault handler:^(__unused UIAlertAction *action) {
            PlayerController *s = weakSelf;
            if (!s) return;
            NSUInteger added = [s addItems:items toPlaylistID:ident];
            if ([s->_detailRoute[@"kind"] isEqualToString:@"playlist"] || [s->_detailRoute[@"kind"] isEqualToString:@"playlists"]) {
                s->_detailRevision++;
                [s rebuildDetailContent];
            }
            [s showDetailAlert:@"Playlist" message:[NSString stringWithFormat:@"%lu lagu ditambahkan ke %@.", (unsigned long)added, name]];
        }]];
    }
    [sheet addAction:[UIAlertAction actionWithTitle:@"Playlist baru" style:UIAlertActionStyleDefault handler:^(__unused UIAlertAction *action) {
        PlayerController *s = weakSelf;
        if (s) [s promptNewPlaylistWithItems:items];
    }]];
    [sheet addAction:[UIAlertAction actionWithTitle:@"Batal" style:UIAlertActionStyleCancel handler:nil]];
    sheet.popoverPresentationController.sourceView = source ?: _detailSection;
    sheet.popoverPresentationController.sourceRect = source ? source.bounds : _detailSection.bounds;
    [self presentViewController:sheet animated:YES completion:nil];
}

- (void)detailAddToPlaylist {
    [self presentAddToPlaylistForItems:[self detailPlayableItems] source:_detailSection];
}

- (void)detailCreatePlaylist {
    [self promptNewPlaylistWithItems:@[]];
}

- (void)detailEditPlaylist {
    NSString *ident = _detailRoute[@"key"] ?: @"";
    NSInteger index = [self playlistIndexForID:ident];
    if (index < 0) return;
    NSDictionary *playlist = _playlists[index];
    if (![self canEditPlaylist:playlist]) {
        [self showDetailAlert:@"Hanya baca" message:@"Simpan salinan untuk mengubah playlist ini."];
        return;
    }
    UIAlertController *sheet = [UIAlertController alertControllerWithTitle:@"Edit playlist" message:nil preferredStyle:UIAlertControllerStyleActionSheet];
    __weak PlayerController *weakSelf = self;
    [sheet addAction:[UIAlertAction actionWithTitle:@"Ganti nama" style:UIAlertActionStyleDefault handler:^(__unused UIAlertAction *action) {
        PlayerController *s = weakSelf;
        if (s) [s promptPlaylistField:ident field:@"name" title:@"Ganti nama" initial:playlist[@"name"]];
    }]];
    [sheet addAction:[UIAlertAction actionWithTitle:@"Ubah deskripsi" style:UIAlertActionStyleDefault handler:^(__unused UIAlertAction *action) {
        PlayerController *s = weakSelf;
        if (s) [s promptPlaylistField:ident field:@"description" title:@"Deskripsi" initial:playlist[@"description"]];
    }]];
    [sheet addAction:[UIAlertAction actionWithTitle:@"Ubah sampul" style:UIAlertActionStyleDefault handler:^(__unused UIAlertAction *action) {
        PlayerController *s = weakSelf;
        if (s) [s promptPlaylistField:ident field:@"cover" title:@"Sampul" initial:playlist[@"cover"]];
    }]];
    if ([self canManagePlaylist:playlist]) {
        for (NSString *visibility in @[@"private", @"unlisted", @"public"]) {
            NSString *label = [NSString stringWithFormat:@"Visibilitas: %@", visibility];
            [sheet addAction:[UIAlertAction actionWithTitle:label style:UIAlertActionStyleDefault handler:^(__unused UIAlertAction *action) {
                PlayerController *s = weakSelf;
                if (!s) return;
                BOOL ok = [s setPlaylistID:ident visibility:visibility];
                [s refreshPlaylistDetailAfterEdit:ok];
            }]];
        }
        [sheet addAction:[UIAlertAction actionWithTitle:@"Hapus" style:UIAlertActionStyleDestructive handler:^(__unused UIAlertAction *action) {
            PlayerController *s = weakSelf;
            if (s) [s detailDeletePlaylist];
        }]];
    }
    [sheet addAction:[UIAlertAction actionWithTitle:@"Batal" style:UIAlertActionStyleCancel handler:nil]];
    sheet.popoverPresentationController.sourceView = _detailSection;
    sheet.popoverPresentationController.sourceRect = _detailSection.bounds;
    [self presentViewController:sheet animated:YES completion:nil];
}

- (void)detailDeletePlaylist {
    NSString *ident = _detailRoute[@"key"] ?: @"";
    if (![self requestDeletePlaylistID:ident]) {
        [self showDetailAlert:@"Tidak dapat menghapus" message:@"Hanya pemilik yang dapat menghapus playlist."];
        return;
    }
    __weak PlayerController *weakSelf = self;
    UIAlertController *confirm = [UIAlertController alertControllerWithTitle:@"Hapus playlist?" message:@"Playlist dan referensi lokalnya akan dihapus." preferredStyle:UIAlertControllerStyleAlert];
    [confirm addAction:[UIAlertAction actionWithTitle:@"Batal" style:UIAlertActionStyleCancel handler:^(__unused UIAlertAction *action) {
        PlayerController *s = weakSelf;
        if (s) [s cancelDeletePlaylistID];
    }]];
    [confirm addAction:[UIAlertAction actionWithTitle:@"Hapus" style:UIAlertActionStyleDestructive handler:^(__unused UIAlertAction *action) {
        PlayerController *s = weakSelf;
        if (!s) return;
        if ([s confirmDeletePlaylistID]) [s detailBack];
        else [s showDetailAlert:@"Tidak dapat menghapus" message:@"Playlist tidak ditemukan."];
    }]];
    [self presentViewController:confirm animated:YES completion:nil];
}

- (void)detailCopyPlaylist {
    NSString *ident = _detailRoute[@"key"] ?: @"";
    NSString *copyID = [self copyPlaylistID:ident];
    if (!copyID) {
        [self showDetailAlert:@"Tidak dapat menyalin" message:@"Playlist tidak dapat dibaca."];
        return;
    }
    [self pushDetailRoute:@{@"kind": @"playlist", @"key": copyID, @"title": @"Playlist", @"scroll": @0}];
}

- (void)detailExportPlaylist {
    NSString *ident = _detailRoute[@"key"] ?: @"";
    NSData *data = [self exportPlaylistJSONDataID:ident];
    if (!data.length) {
        [self showDetailAlert:@"Tidak dapat mengekspor" message:@"Playlist tidak dapat dibaca."];
        return;
    }
    NSURL *directory = [self.applicationDataDirectoryURL URLByAppendingPathComponent:@"Exports" isDirectory:YES];
    if (![NSFileManager.defaultManager createDirectoryAtURL:directory withIntermediateDirectories:YES attributes:nil error:NULL]) {
        [self showDetailAlert:@"Tidak dapat mengekspor" message:@"Folder ekspor tidak tersedia."];
        return;
    }
    NSURL *file = [directory URLByAppendingPathComponent:[NSString stringWithFormat:@"%@.json", ident]];
    if (![data writeToURL:file options:NSDataWritingAtomic error:NULL]) {
        [self showDetailAlert:@"Tidak dapat mengekspor" message:@"File playlist tidak dapat ditulis."];
        return;
    }
    UIActivityViewController *activity = [[UIActivityViewController alloc] initWithActivityItems:@[file] applicationActivities:nil];
    activity.popoverPresentationController.sourceView = _detailSection;
    activity.popoverPresentationController.sourceRect = _detailSection.bounds;
    [self presentViewController:activity animated:YES completion:nil];
}

- (void)detailImportPlaylist {
    _pickingPlaylistImport = YES;
    UIDocumentPickerViewController *picker = [[UIDocumentPickerViewController alloc] initForOpeningContentTypes:@[UTTypeJSON] asCopy:YES];
    picker.delegate = self;
    [self presentViewController:picker animated:YES completion:nil];
}

- (void)detailSortPlaylist {
    NSString *ident = _detailRoute[@"key"] ?: @"";
    BOOL ok = [self sortPlaylistID:ident by:@"title"];
    [self refreshPlaylistDetailAfterEdit:ok];
}

- (void)detailDedupePlaylist {
    NSString *ident = _detailRoute[@"key"] ?: @"";
    NSUInteger removed = [self dedupePlaylistID:ident];
    _detailRevision++;
    [self rebuildDetailContent];
    [self showDetailAlert:@"Hapus duplikat" message:[NSString stringWithFormat:@"%lu duplikat dihapus.", (unsigned long)removed]];
}

- (void)detailRowSelectedAtIndex:(NSInteger)index {
    if (index < 0 || index >= (NSInteger)_detailRows.count) return;
    NSDictionary *row = _detailRows[index];
    id item = row[@"item"];
    if ([item isKindOfClass:NSDictionary.class]) {
        [self playItem:item origin:@"detail"];
        return;
    }
    NSString *rowType = row[@"row_type"];
    NSString *key = row[@"key"];
    if (key.length && ([rowType isEqualToString:@"artist"] || [rowType isEqualToString:@"album"] || [rowType isEqualToString:@"playlist"])) {
        if ([rowType isEqualToString:_detailRoute[@"kind"]] && [key isEqualToString:_detailRoute[@"key"]]) return;
        [self pushDetailRoute:@{@"kind": rowType, @"key": key, @"title": row[@"title"] ?: @"", @"scroll": @0}];
        return;
    }
    [self showDetailAlert:@"Tidak tersedia" message:@"Item ini belum dapat dibuka di BloodWave."];
}

- (void)openDetailForItem:(NSDictionary *)item {
    NSDictionary *validated = [self validatedItem:item];
    if (!validated) {
        [self showDetailAlert:@"Tidak tersedia" message:@"Lagu ini tidak tersedia. Pilih lagu lain."];
        return;
    }
    NSString *key = [self mediaIdentity:validated[@"media"]];
    NSString *title = [self titleForSong:validated[@"track"]];
    NSDictionary *route = @{@"kind": @"track", @"key": key, @"title": title ?: @"", @"scroll": @0};
    if (_section == BWSectionDetail) {
        if ([_detailRoute[@"kind"] isEqualToString:@"track"] && [_detailRoute[@"key"] isEqualToString:key]) return;
        [self pushDetailRoute:route];
    } else {
        [self openRootDetailWithKind:@"track" key:key title:title];
    }
}

- (void)playItem:(NSDictionary *)item origin:(NSString *)origin {
    NSDictionary *validated = [self validatedItem:item];
    if (!validated) {
        [self showDetailAlert:@"Tidak tersedia" message:@"Lagu ini tidak tersedia. Pilih lagu lain."];
        return;
    }
    NSString *key = [self mediaIdentity:validated[@"media"]];
    for (NSUInteger i = 0; i < _songs.count; i++) {
        if ([[self mediaIdentity:_songs[i][@"media"]] isEqualToString:key]) {
            [self selectEntryAtIndex:(NSInteger)i];
            return;
        }
    }
    NSDictionary *entry = [self entryFromItem:validated entryId:_nextEntryId origin:origin ?: @"queue"];
    if (!entry) {
        [self showDetailAlert:@"Tidak tersedia" message:@"Lagu ini tidak tersedia. Pilih lagu lain."];
        return;
    }
    [self invalidateQueueUndo];
    _nextEntryId++;
    NSMutableArray<NSDictionary *> *updated = [_songs mutableCopy];
    [updated addObject:entry];
    _songs = updated;
    if (_shuffled && _shuffleOriginalIds) {
        NSMutableArray<NSNumber *> *original = [_shuffleOriginalIds mutableCopy];
        NSNumber *ident = entry[@"entry_id"];
        if ([ident isKindOfClass:NSNumber.class]) [original addObject:ident];
        _shuffleOriginalIds = original;
    }
    _queueRevision++;
    [self reloadAllTables];
    [self rebuildHome];
    [self refreshDerived];
    [self selectEntryAtIndex:(NSInteger)_songs.count - 1];
}

- (void)historyCardTapped:(UIButton *)button {
    BWRowTarget *target = [self targetForButton:button];
    if (![self validateTarget:target] || target.listId != BWListHistory) return;
    NSDictionary *entry = _playHistory[target.index];
    NSDictionary *item = [self validatedItem:@{@"media": entry[@"media"], @"track": entry[@"track"]}];
    if (item) [self playItem:item origin:@"history"];
}

- (void)historyMenu:(UIButton *)button {
    BWRowTarget *target = [self targetForButton:button];
    if (![self validateTarget:target] || target.listId != BWListHistory) return;
    [self presentMenuForTarget:target source:button];
}

- (void)detailMenu:(UIButton *)button {
    BWRowTarget *target = [self targetForButton:button];
    if (![self validateTarget:target] || target.listId != BWListDetail) return;
    [self presentMenuForTarget:target source:button];
}

- (void)moodTapped:(UIButton *)button {
    _moodIndex = button.tag;
    [self refreshMoods];
    [self rebuildHome];
}

- (BWRowTarget *)targetForButton:(UIButton *)button {
    return [button isKindOfClass:BWTargetButton.class] ? ((BWTargetButton *)button).rowTarget : nil;
}

- (void)cardTapped:(UIButton *)button { [self activateQueueTarget:[self targetForButton:button]]; }
- (void)quickTapped:(UIButton *)button { [self activateQueueTarget:[self targetForButton:button]]; }

- (void)activateQueueTarget:(BWRowTarget *)target {
    if (![self validateTarget:target] || target.listId != BWListQueue) return;
    NSInteger index = [self indexOfEntryId:target.entryId];
    if (index >= 0) [self selectEntryAtIndex:index];
}

- (void)quickMenu:(UIButton *)button {
    BWRowTarget *target = [self targetForButton:button];
    if (![self validateTarget:target]) return;
    [self presentMenuForTarget:target source:button];
}

- (void)searchMenu:(UIButton *)button {
    BWRowTarget *target = [self targetForButton:button];
    if (![self validateTarget:target]) return;
    [self presentMenuForTarget:target source:button];
}

- (void)presentMenuForTarget:(BWRowTarget *)target source:(UIView *)source {
    if (![self validateTarget:target]) return;
    NSDictionary *item = nil;
    NSString *origin = @"queue";
    if (target.listId == BWListSearch) {
        NSDictionary *searchItem = [self searchItemAtIndex:(NSInteger)target.index];
        if (!searchItem) return;
        item = @{@"media": searchItem[@"media"], @"track": searchItem[@"track"]};
        origin = @"search";
    } else if (target.listId == BWListQueue) {
        NSInteger index = [self indexOfEntryId:target.entryId];
        if (index < 0) return;
        NSDictionary *entry = _songs[index];
        item = @{@"media": entry[@"media"], @"track": entry[@"track"]};
    } else if (target.listId == BWListHistory) {
        NSDictionary *entry = _playHistory[target.index];
        item = @{@"media": entry[@"media"], @"track": entry[@"track"]};
        origin = @"history";
    } else if (target.listId == BWListDetail) {
        NSDictionary *row = _detailRows[target.index];
        item = row[@"item"];
        origin = @"detail";
    }
    if (![item isKindOfClass:NSDictionary.class]) return;
    NSDictionary *track = item[@"track"];
    NSString *title = [self titleForSong:track];
    NSString *artist = [self artistForSong:track];
    BOOL saved = [self isItemSaved:item];
    BOOL disliked = [self isItemDisliked:item];
    BOOL downloaded = [self isItemDownloaded:item];
    UIAlertController *sheet = [UIAlertController alertControllerWithTitle:title.length ? title : @"Lagu"
        message:artist.length ? artist : nil preferredStyle:UIAlertControllerStyleActionSheet];
    __weak PlayerController *weakSelf = self;
    [sheet addAction:[UIAlertAction actionWithTitle:@"Putar sekarang" style:UIAlertActionStyleDefault
        handler:^(__unused UIAlertAction *action) {
            PlayerController *s = weakSelf;
            if (!s || ![s validateTarget:target]) return;
            if (target.listId == BWListSearch) {
                [s playSearchItemAtIndex:(NSInteger)target.index];
            } else if (target.listId == BWListQueue) {
                [s activateQueueTarget:target];
            } else {
                [s playItem:item origin:origin];
            }
        }]];
    [sheet addAction:[UIAlertAction actionWithTitle:@"Putar berikutnya" style:UIAlertActionStyleDefault
        handler:^(__unused UIAlertAction *action) {
            PlayerController *s = weakSelf;
            if (!s || ![s validateTarget:target]) return;
            [s insertNextItem:item origin:origin];
        }]];
    [sheet addAction:[UIAlertAction actionWithTitle:@"Tambah ke antrean" style:UIAlertActionStyleDefault
        handler:^(__unused UIAlertAction *action) {
            PlayerController *s = weakSelf;
            if (!s || ![s validateTarget:target]) return;
            [s appendQueueItem:item origin:origin];
        }]];
    [sheet addAction:[UIAlertAction actionWithTitle:(saved ? @"Hapus dari Lagu Disukai" : @"Simpan ke Lagu Disukai")
        style:UIAlertActionStyleDefault handler:^(__unused UIAlertAction *action) {
            PlayerController *s = weakSelf;
            if (!s || ![s validateTarget:target]) return;
            [s toggleSavedItem:item];
        }]];
    [sheet addAction:[UIAlertAction actionWithTitle:(saved ? @"Batal suka" : @"Suka") style:UIAlertActionStyleDefault
        handler:^(__unused UIAlertAction *action) {
            PlayerController *s = weakSelf;
            if (!s || ![s validateTarget:target]) return;
            [s setItemLiked:item liked:!saved];
        }]];
    [sheet addAction:[UIAlertAction actionWithTitle:(disliked ? @"Batal tidak suka" : @"Tidak suka") style:UIAlertActionStyleDefault
        handler:^(__unused UIAlertAction *action) {
            PlayerController *s = weakSelf;
            if (!s || ![s validateTarget:target]) return;
            [s setItemDisliked:item disliked:!disliked];
        }]];
    [sheet addAction:[UIAlertAction actionWithTitle:(downloaded ? @"Hapus unduhan" : @"Unduh") style:UIAlertActionStyleDefault
        handler:^(__unused UIAlertAction *action) {
            PlayerController *s = weakSelf;
            if (!s || ![s validateTarget:target]) return;
            [s toggleDownloadedItem:item];
        }]];
    [sheet addAction:[UIAlertAction actionWithTitle:@"Tambah ke playlist" style:UIAlertActionStyleDefault
        handler:^(__unused UIAlertAction *action) {
            PlayerController *s = weakSelf;
            if (!s || ![s validateTarget:target]) return;
            [s presentAddToPlaylistForItems:@[item] source:source];
        }]];
    [sheet addAction:[UIAlertAction actionWithTitle:@"Lihat detail" style:UIAlertActionStyleDefault
        handler:^(__unused UIAlertAction *action) {
            PlayerController *s = weakSelf;
            if (!s || ![s validateTarget:target]) return;
            [s openDetailForItem:item];
        }]];
    if (target.listId == BWListHistory) {
        [sheet addAction:[UIAlertAction actionWithTitle:@"Hapus dari riwayat" style:UIAlertActionStyleDestructive
            handler:^(__unused UIAlertAction *action) {
                PlayerController *s = weakSelf;
                if (!s || ![s validateTarget:target]) return;
                [s removePlayHistoryAtIndex:(NSUInteger)target.index mediaKey:target.mediaKey];
            }]];
    }
    if (target.listId == BWListDetail && [_detailRoute[@"kind"] isEqualToString:@"playlist"]) {
        NSString *ident = _detailRoute[@"key"] ?: @"";
        NSString *occurrence = target.index < _detailRows.count ? (_detailRows[target.index][@"occurrence_id"] ?: @"") : @"";
        if (occurrence.length && ![ident isEqualToString:@"playlist:local-queue"]) {
            [sheet addAction:[UIAlertAction actionWithTitle:@"Naik" style:UIAlertActionStyleDefault
                handler:^(__unused UIAlertAction *action) {
                    PlayerController *s = weakSelf;
                    if (!s || ![s validateTarget:target]) return;
                    [s moveOccurrenceID:occurrence toIndex:(NSInteger)target.index - 1 inPlaylistID:ident];
                    s->_detailRevision++;
                    [s rebuildDetailContent];
                }]];
            [sheet addAction:[UIAlertAction actionWithTitle:@"Turun" style:UIAlertActionStyleDefault
                handler:^(__unused UIAlertAction *action) {
                    PlayerController *s = weakSelf;
                    if (!s || ![s validateTarget:target]) return;
                    [s moveOccurrenceID:occurrence toIndex:(NSInteger)target.index + 1 inPlaylistID:ident];
                    s->_detailRevision++;
                    [s rebuildDetailContent];
                }]];
            [sheet addAction:[UIAlertAction actionWithTitle:@"Hapus dari playlist" style:UIAlertActionStyleDestructive
                handler:^(__unused UIAlertAction *action) {
                    PlayerController *s = weakSelf;
                    if (!s || ![s validateTarget:target]) return;
                    [s removeOccurrenceID:occurrence fromPlaylistID:ident];
                    s->_detailRevision++;
                    [s rebuildDetailContent];
                }]];
        }
    }
    [sheet addAction:[UIAlertAction actionWithTitle:@"Tutup" style:UIAlertActionStyleCancel handler:nil]];
    sheet.popoverPresentationController.sourceView = source;
    sheet.popoverPresentationController.sourceRect = source ? source.bounds : CGRectZero;
    [self presentViewController:sheet animated:YES completion:nil];
}

- (NSInteger)queuePosition {
    return _index;
}

- (NSInteger)songAtPosition:(NSInteger)position {
    if (position < 0 || position >= (NSInteger)_songs.count) return -1;
    return position;
}

- (NSDictionary *)queueNextDecisionNatural:(BOOL)natural {
    if (!_songs.count) return nil;
    NSDictionary *payload = @{
        @"ids": [self entryIds],
        @"current": @([self currentEntryId]),
        @"repeat": _repeatMode ?: @"off",
        @"natural": natural ? @1 : @0
    };
    NSString *error = nil;
    id result = ApiCall(@"queue.next", payload, &error);
    return [result isKindOfClass:NSDictionary.class] ? result : nil;
}

- (NSInteger)nextPosition {
    if (_index < 0) return _songs.count ? 0 : -1;
    NSDictionary *decision = [self queueNextDecisionNatural:NO];
    if (!decision) return -1;
    NSString *action = decision[@"action"];
    if ([action isEqualToString:@"replay"]) return _index;
    if (![action isEqualToString:@"play"]) return -1;
    uint64_t entryId = [decision[@"entry_id"] unsignedLongLongValue];
    return [self indexOfEntryId:entryId];
}

- (NSInteger)nextSongIndex {
    return [self songAtPosition:[self nextPosition]];
}

- (void)shuffleQueue {
    if (!_songs.count) {
        _shuffled = YES;
        _shuffleOriginalIds = nil;
        return;
    }
    NSArray<NSNumber *> *ids = [self entryIds];
    if (!_shuffleOriginalIds) _shuffleOriginalIds = ids;
    NSDictionary *payload = @{
        @"ids": ids,
        @"current": @([self currentEntryId]),
        @"seed": @(_shuffleSeed)
    };
    NSString *error = nil;
    id result = ApiCall(@"queue.shuffle", payload, &error);
    if (![result isKindOfClass:NSDictionary.class]) return;
    NSArray *order = result[@"order"];
    id seedValue = result[@"seed"];
    if (![order isKindOfClass:NSArray.class]) return;
    if ([seedValue isKindOfClass:NSNumber.class]) _shuffleSeed = [seedValue unsignedLongLongValue];
    uint64_t current = [self currentEntryId];
    NSMutableArray<NSDictionary *> *reordered = [NSMutableArray arrayWithCapacity:_songs.count];
    for (id value in order) {
        if (![value isKindOfClass:NSNumber.class]) continue;
        NSInteger index = [self indexOfEntryId:[value unsignedLongLongValue]];
        if (index >= 0) [reordered addObject:_songs[index]];
    }
    if (reordered.count != _songs.count) return;
    _songs = reordered;
    NSInteger currentIndex = [self indexOfEntryId:current];
    if (currentIndex >= 0) _index = currentIndex;
    _shuffled = YES;
    _queueRevision++;
    [self reloadAllTables];
    [self rebuildHome];
    [self refreshDerived];
    [self saveSnapshot];
}

- (void)restoreQueueOrder {
    NSArray<NSNumber *> *original = _shuffleOriginalIds;
    _shuffled = NO;
    _shuffleOriginalIds = nil;
    [self refreshShuffleButton];
    if (!original.count || original.count != _songs.count) {
        [self refreshDerived];
        [self saveSnapshot];
        return;
    }
    uint64_t current = [self currentEntryId];
    NSMutableDictionary<NSNumber *, NSDictionary *> *byId = [NSMutableDictionary dictionary];
    for (NSDictionary *entry in _songs) {
        NSNumber *key = entry[@"entry_id"];
        if ([key isKindOfClass:NSNumber.class]) byId[key] = entry;
    }
    NSMutableArray<NSDictionary *> *restored = [NSMutableArray arrayWithCapacity:_songs.count];
    for (NSNumber *ident in original) {
        NSDictionary *entry = byId[ident];
        if (entry) [restored addObject:entry];
    }
    if (restored.count == _songs.count) {
        _songs = restored;
        NSInteger currentIndex = [self indexOfEntryId:current];
        if (currentIndex >= 0) _index = currentIndex;
        _queueRevision++;
        [self reloadAllTables];
        [self rebuildHome];
    }
    [self refreshDerived];
    [self saveSnapshot];
}

- (void)refreshShuffleButton {
    if (!_shuffleButton) return;
    _shuffleButton.selected = _shuffled;
    _shuffleButton.tintColor = _shuffled ? BWHex(@"FF7184") : BWHex(@"BDB9BC");
    _shuffleButton.accessibilityLabel = _shuffled ? @"Acak aktif" : @"Acak mati";
}

- (BOOL)playbackRequested {
    if (_player.currentItem != nil)
        return _player.timeControlStatus != AVPlayerTimeControlStatusPaused;
    return _task != nil && _active;
}

- (void)saveQueueUndo {
    _undoSongs = [_songs copy];
    _undoShuffleOriginalIds = [_shuffleOriginalIds copy];
    _undoIndex = _index;
    _undoShuffled = _shuffled;
    _undoValid = YES;
}

- (void)invalidateQueueUndo {
    _undoValid = NO;
    _undoSongs = nil;
    _undoShuffleOriginalIds = nil;
    _undoIndex = -1;
    _undoShuffled = NO;
}

- (NSArray<NSNumber *> *)filteredOriginalIdsAfterRemoving:(NSArray<NSNumber *> *)removedIds {
    if (!_shuffleOriginalIds) return nil;
    NSSet<NSNumber *> *removed = [NSSet setWithArray:removedIds ?: @[]];
    NSMutableArray<NSNumber *> *kept = [NSMutableArray arrayWithCapacity:_shuffleOriginalIds.count];
    for (NSNumber *ident in _shuffleOriginalIds) {
        if (![ident isKindOfClass:NSNumber.class]) continue;
        if ([removed containsObject:ident]) continue;
        if ([self indexOfEntryId:ident.unsignedLongLongValue] < 0) continue;
        [kept addObject:ident];
    }
    return kept.count ? kept : nil;
}

- (NSDictionary *)validatedQueueEditResult:(NSDictionary *)result {
    if (![result isKindOfClass:NSDictionary.class]) return nil;
    id rawIds = result[@"ids"];
    id rawCurrent = result[@"current"];
    if (![rawIds isKindOfClass:NSArray.class] || ![rawCurrent isKindOfClass:NSNumber.class]) return nil;
    NSArray *ids = rawIds;
    NSMutableDictionary<NSNumber *, NSDictionary *> *byId = [NSMutableDictionary dictionary];
    for (NSDictionary *entry in _songs) {
        NSNumber *ident = [entry isKindOfClass:NSDictionary.class] ? entry[@"entry_id"] : nil;
        if (![ident isKindOfClass:NSNumber.class] || byId[ident] != nil) return nil;
        byId[ident] = entry;
    }
    NSMutableArray<NSDictionary *> *reordered = [NSMutableArray arrayWithCapacity:ids.count];
    NSMutableSet<NSNumber *> *seen = [NSMutableSet setWithCapacity:ids.count];
    for (id value in ids) {
        if (![value isKindOfClass:NSNumber.class] || [seen containsObject:value]) return nil;
        NSDictionary *entry = byId[value];
        if (!entry) return nil;
        [seen addObject:value];
        [reordered addObject:entry];
    }
    return @{@"entries": reordered, @"current": rawCurrent};
}

- (void)applyQueueEdit:(NSDictionary *)edit removedIds:(NSArray<NSNumber *> *)removedIds {
    NSArray<NSDictionary *> *entries = edit[@"entries"];
    _songs = [entries mutableCopy];
    uint64_t currentId = [edit[@"current"] unsignedLongLongValue];
    _index = currentId ? [self indexOfEntryId:currentId] : -1;
    if (!_songs.count) {
        _shuffled = NO;
        _shuffleOriginalIds = nil;
    } else if (removedIds.count) {
        _shuffleOriginalIds = [self filteredOriginalIdsAfterRemoving:removedIds];
    }
    _queueRevision++;
    [self refreshShuffleButton];
    [self saveSnapshot];
}

- (void)queueRemoveEntryId:(uint64_t)entryId {
    if ([self indexOfEntryId:entryId] < 0) return;
    uint64_t oldCurrent = [self currentEntryId];
    BOOL removedActive = oldCurrent != 0 && oldCurrent == entryId;
    BOOL wasPlaying = [self playbackRequested];
    NSDictionary *payload = @{
        @"ids": [self entryIds],
        @"current": @(oldCurrent),
        @"remove": @[@(entryId)]
    };
    NSString *error = nil;
    id result = ApiCall(@"queue.remove", payload, &error);
    NSDictionary *edit = [self validatedQueueEditResult:result];
    if (!edit) return;
    NSArray<NSNumber *> *removed = @[@(entryId)];
    [self saveQueueUndo];
    [self applyQueueEdit:edit removedIds:removed];
    if (removedActive) {
        if (!_songs.count) {
            [self clear];
            _titleLabel.text = @"Belum ada lagu";
            [self setPlaybackStatus:@"Antrean kosong"];
            [self reloadAllTables];
            [self rebuildHome];
            [self refreshDerived];
        } else {
            NSInteger nextIndex = _index;
            [self selectEntryAtIndex:nextIndex autoplay:wasPlaying];
        }
    } else {
        [self reloadAllTables];
        [self rebuildHome];
        [self refreshDerived];
    }
}

- (void)queueMoveEntryId:(uint64_t)entryId direction:(NSInteger)direction {
    NSInteger existing = [self indexOfEntryId:entryId];
    NSInteger count = (NSInteger)_songs.count;
    if (existing < 0 || count < 2) return;
    NSInteger target = existing + direction;
    if (target < 0 || target >= count) return;
    NSDictionary *payload = @{
        @"ids": [self entryIds],
        @"current": @([self currentEntryId]),
        @"entry": @(entryId),
        @"to": @((uint64_t)target)
    };
    NSString *error = nil;
    id result = ApiCall(@"queue.move", payload, &error);
    NSDictionary *edit = [self validatedQueueEditResult:result];
    if (!edit) return;
    [self saveQueueUndo];
    [self applyQueueEdit:edit removedIds:nil];
    [self reloadAllTables];
    [self rebuildHome];
    [self refreshDerived];
}

- (void)queueUndo {
    if (!_undoValid || !_undoSongs) return;
    uint64_t beforeId = [self currentEntryId];
    NSArray<NSDictionary *> *songs = _undoSongs;
    NSArray<NSNumber *> *originalIds = _undoShuffleOriginalIds;
    NSInteger index = _undoIndex;
    BOOL shuffled = _undoShuffled;
    [self invalidateQueueUndo];
    _songs = [songs mutableCopy];
    _shuffleOriginalIds = [originalIds copy];
    _index = (index >= 0 && index < (NSInteger)_songs.count) ? index : -1;
    _shuffled = shuffled;
    _queueRevision++;
    [self refreshShuffleButton];
    uint64_t afterId = [self currentEntryId];
    if (afterId != 0 && afterId != beforeId) {
        BOOL wasPlaying = [self playbackRequested];
        [self selectEntryAtIndex:_index autoplay:wasPlaying];
    } else {
        [self reloadAllTables];
        [self rebuildHome];
        [self refreshDerived];
    }
    [self saveSnapshot];
}

- (void)queueClear {
    if (!_songs.count) return;
    NSArray<NSNumber *> *ids = [self entryIds];
    NSDictionary *payload = @{
        @"ids": ids,
        @"current": @([self currentEntryId]),
        @"remove": ids
    };
    NSString *error = nil;
    id result = ApiCall(@"queue.remove", payload, &error);
    NSDictionary *edit = [self validatedQueueEditResult:result];
    if (!edit) return;
    [self saveQueueUndo];
    [self applyQueueEdit:edit removedIds:ids];
    _index = -1;
    [self clear];
    _titleLabel.text = @"Belum ada lagu";
    [self setPlaybackStatus:@"Antrean kosong"];
    [self reloadAllTables];
    [self rebuildHome];
    [self refreshDerived];
    [self saveSnapshot];
}

- (void)toggleShuffle:(UIButton *)button {
    if (_shuffled) [self restoreQueueOrder];
    else [self shuffleQueue];
    button.selected = _shuffled;
    button.tintColor = _shuffled ? BWHex(@"FF7184") : BWHex(@"BDB9BC");
    button.accessibilityLabel = _shuffled ? @"Acak aktif" : @"Acak mati";
    [self refreshDerived];
}

- (void)back10 {
    double time = CMTimeGetSeconds(_player.currentTime);
    if (isfinite(time)) [_player seekToTime:CMTimeMakeWithSeconds(MAX(0, time - 10), 600)];
}

- (void)forward10 {
    double time = CMTimeGetSeconds(_player.currentTime);
    double duration = _player.currentItem ? CMTimeGetSeconds(_player.currentItem.duration) : 0;
    if (!isfinite(time)) return;
    double target = time + 10;
    if (isfinite(duration) && duration > 0) target = MIN(target, duration);
    [_player seekToTime:CMTimeMakeWithSeconds(MAX(0, target), 600)];
}

- (UITableView *)makeTable {
    UITableView *table = [[UITableView alloc] initWithFrame:CGRectZero style:UITableViewStylePlain];
    table.backgroundColor = UIColor.clearColor;
    table.dataSource = self;
    table.delegate = self;
    table.rowHeight = 64;
    table.separatorInset = UIEdgeInsetsMake(0, 20, 0, 20);
    table.separatorColor = BWHex(@"302D31");
    table.keyboardDismissMode = UIScrollViewKeyboardDismissModeOnDrag;
    table.translatesAutoresizingMaskIntoConstraints = NO;
    return table;
}

- (UIStackView *)headerWithBackAction:(SEL)back title:(NSString *)title rightButton:(UIButton *)rightButton {
    UIButton *backButton = [self roundButton:@"chevron.left" action:back accessibility:@"Kembali"];
    UILabel *titleLabel = [self makeLabel:title
        font:[UIFont systemFontOfSize:20 weight:UIFontWeightBold] color:BWHex(@"FAF8F8") lines:1];
    titleLabel.textAlignment = NSTextAlignmentCenter;
    [titleLabel setContentCompressionResistancePriority:UILayoutPriorityDefaultLow forAxis:UILayoutConstraintAxisHorizontal];
    UIView *right = rightButton;
    if (!right) {
        right = [UIView new];
        right.translatesAutoresizingMaskIntoConstraints = NO;
        [right.widthAnchor constraintEqualToConstant:48].active = YES;
        [right.heightAnchor constraintEqualToConstant:48].active = YES;
    }
    UIStackView *row = [self horizontalStack:@[backButton, titleLabel, right] spacing:12];
    row.alignment = UIStackViewAlignmentCenter;
    return row;
}

- (UIView *)libraryRowWithIcon:(NSString *)icon title:(NSString *)title action:(SEL)action
                        detail:(UILabel *__strong *)detailOut separator:(BOOL)showSeparator {
    UIView *row = [UIView new];
    row.translatesAutoresizingMaskIntoConstraints = NO;
    [row.heightAnchor constraintEqualToConstant:56].active = YES;
    UIImageView *iconView = [[UIImageView alloc] initWithImage:[self symbol:icon pointSize:20]];
    iconView.tintColor = BWHex(@"FF7184");
    iconView.contentMode = UIViewContentModeCenter;
    iconView.translatesAutoresizingMaskIntoConstraints = NO;
    UILabel *titleLabel = [self makeLabel:title
        font:[UIFont systemFontOfSize:16 weight:UIFontWeightRegular] color:BWHex(@"FAF8F8") lines:1];
    UIImageView *chevron = [[UIImageView alloc] initWithImage:[self symbol:@"chevron.right" pointSize:14]];
    chevron.tintColor = BWHex(@"BDB9BC");
    chevron.contentMode = UIViewContentModeCenter;
    chevron.translatesAutoresizingMaskIntoConstraints = NO;
    [row addSubview:iconView];
    [row addSubview:titleLabel];
    [row addSubview:chevron];
    NSMutableArray<NSLayoutConstraint *> *constraints = [NSMutableArray arrayWithArray:@[
        [iconView.leadingAnchor constraintEqualToAnchor:row.leadingAnchor constant:16],
        [iconView.centerYAnchor constraintEqualToAnchor:row.centerYAnchor],
        [iconView.widthAnchor constraintEqualToConstant:28],
        [iconView.heightAnchor constraintEqualToConstant:28],
        [titleLabel.leadingAnchor constraintEqualToAnchor:iconView.trailingAnchor constant:12],
        [titleLabel.centerYAnchor constraintEqualToAnchor:row.centerYAnchor],
        [chevron.trailingAnchor constraintEqualToAnchor:row.trailingAnchor constant:-16],
        [chevron.centerYAnchor constraintEqualToAnchor:row.centerYAnchor],
        [chevron.widthAnchor constraintEqualToConstant:28],
        [chevron.heightAnchor constraintEqualToConstant:28]
    ]];
    if (detailOut) {
        UILabel *detail = [self makeLabel:@"0 lagu"
            font:[UIFont systemFontOfSize:14 weight:UIFontWeightRegular] color:BWHex(@"BDB9BC") lines:1];
        detail.textAlignment = NSTextAlignmentRight;
        *detailOut = detail;
        [row addSubview:detail];
        [constraints addObject:[detail.trailingAnchor constraintEqualToAnchor:chevron.leadingAnchor constant:-8]];
        [constraints addObject:[detail.centerYAnchor constraintEqualToAnchor:row.centerYAnchor]];
        [constraints addObject:[titleLabel.trailingAnchor constraintLessThanOrEqualToAnchor:detail.leadingAnchor constant:-8]];
    } else {
        [constraints addObject:[titleLabel.trailingAnchor constraintLessThanOrEqualToAnchor:chevron.leadingAnchor constant:-8]];
    }
    if (showSeparator) {
        UIView *line = [UIView new];
        line.backgroundColor = BWHex(@"302D31");
        line.translatesAutoresizingMaskIntoConstraints = NO;
        [row addSubview:line];
        [constraints addObjectsFromArray:@[
            [line.leadingAnchor constraintEqualToAnchor:row.leadingAnchor constant:16],
            [line.trailingAnchor constraintEqualToAnchor:row.trailingAnchor constant:-16],
            [line.bottomAnchor constraintEqualToAnchor:row.bottomAnchor],
            [line.heightAnchor constraintEqualToConstant:1]
        ]];
    }
    UIButton *tap = [UIButton buttonWithType:UIButtonTypeCustom];
    tap.translatesAutoresizingMaskIntoConstraints = NO;
    tap.accessibilityLabel = title;
    [tap addTarget:self action:action forControlEvents:UIControlEventTouchUpInside];
    [row addSubview:tap];
    [constraints addObjectsFromArray:@[
        [tap.leadingAnchor constraintEqualToAnchor:row.leadingAnchor],
        [tap.topAnchor constraintEqualToAnchor:row.topAnchor],
        [tap.trailingAnchor constraintEqualToAnchor:row.trailingAnchor],
        [tap.bottomAnchor constraintEqualToAnchor:row.bottomAnchor]
    ]];
    [NSLayoutConstraint activateConstraints:constraints];
    return row;
}

- (UIView *)settingsRowWithIcon:(NSString *)icon title:(NSString *)title on:(BOOL)on
                          value:(NSString *)value separator:(BOOL)showSeparator {
    UIView *row = [UIView new];
    row.translatesAutoresizingMaskIntoConstraints = NO;
    [row.heightAnchor constraintEqualToConstant:56].active = YES;
    UIImageView *iconView = [[UIImageView alloc] initWithImage:[self symbol:icon pointSize:18]];
    iconView.tintColor = BWHex(@"FF7184");
    iconView.contentMode = UIViewContentModeCenter;
    iconView.translatesAutoresizingMaskIntoConstraints = NO;
    UILabel *titleLabel = [self makeLabel:title
        font:[UIFont systemFontOfSize:16 weight:UIFontWeightRegular] color:BWHex(@"FAF8F8") lines:1];
    [row addSubview:iconView];
    [row addSubview:titleLabel];
    NSMutableArray<NSLayoutConstraint *> *constraints = [NSMutableArray arrayWithArray:@[
        [iconView.leadingAnchor constraintEqualToAnchor:row.leadingAnchor constant:16],
        [iconView.centerYAnchor constraintEqualToAnchor:row.centerYAnchor],
        [iconView.widthAnchor constraintEqualToConstant:28],
        [iconView.heightAnchor constraintEqualToConstant:28],
        [titleLabel.leadingAnchor constraintEqualToAnchor:iconView.trailingAnchor constant:12],
        [titleLabel.centerYAnchor constraintEqualToAnchor:row.centerYAnchor]
    ]];
    if (value) {
        UILabel *valueLabel = [self makeLabel:value
            font:[UIFont systemFontOfSize:14 weight:UIFontWeightRegular] color:BWHex(@"BDB9BC") lines:1];
        valueLabel.textAlignment = NSTextAlignmentRight;
        [row addSubview:valueLabel];
        [constraints addObjectsFromArray:@[
            [valueLabel.trailingAnchor constraintEqualToAnchor:row.trailingAnchor constant:-16],
            [valueLabel.centerYAnchor constraintEqualToAnchor:row.centerYAnchor],
            [titleLabel.trailingAnchor constraintLessThanOrEqualToAnchor:valueLabel.leadingAnchor constant:-8]
        ]];
    } else {
        UISwitch *toggle = [UISwitch new];
        toggle.on = on;
        toggle.onTintColor = BWHex(@"DC1F3A");
        toggle.accessibilityLabel = title;
        toggle.translatesAutoresizingMaskIntoConstraints = NO;
        if ([title isEqualToString:@"Simpan riwayat"]) {
            _historySwitch = toggle;
            toggle.on = !_historyPaused;
            [toggle addTarget:self action:@selector(historySwitchChanged:) forControlEvents:UIControlEventValueChanged];
        }
        [row addSubview:toggle];
        [constraints addObjectsFromArray:@[
            [toggle.trailingAnchor constraintEqualToAnchor:row.trailingAnchor constant:-16],
            [toggle.centerYAnchor constraintEqualToAnchor:row.centerYAnchor],
            [titleLabel.trailingAnchor constraintLessThanOrEqualToAnchor:toggle.leadingAnchor constant:-8]
        ]];
    }
    if (showSeparator) {
        UIView *line = [UIView new];
        line.backgroundColor = BWHex(@"302D31");
        line.translatesAutoresizingMaskIntoConstraints = NO;
        [row addSubview:line];
        [constraints addObjectsFromArray:@[
            [line.leadingAnchor constraintEqualToAnchor:row.leadingAnchor constant:16],
            [line.trailingAnchor constraintEqualToAnchor:row.trailingAnchor constant:-16],
            [line.bottomAnchor constraintEqualToAnchor:row.bottomAnchor],
            [line.heightAnchor constraintEqualToConstant:1]
        ]];
    }
    [NSLayoutConstraint activateConstraints:constraints];
    return row;
}

- (UIView *)settingsCard:(NSArray<UIView *> *)rows {
    UIView *card = [UIView new];
    card.backgroundColor = BWHex(@"222124");
    card.layer.cornerRadius = 16;
    card.layer.masksToBounds = YES;
    card.translatesAutoresizingMaskIntoConstraints = NO;
    UIStackView *stack = [self verticalStack:rows spacing:0];
    [card addSubview:stack];
    [NSLayoutConstraint activateConstraints:@[
        [stack.leadingAnchor constraintEqualToAnchor:card.leadingAnchor],
        [stack.topAnchor constraintEqualToAnchor:card.topAnchor],
        [stack.trailingAnchor constraintEqualToAnchor:card.trailingAnchor],
        [stack.bottomAnchor constraintEqualToAnchor:card.bottomAnchor]
    ]];
    return card;
}

- (NSString *)profileID {
    return _profileID.length ? _profileID : @"guest";
}

- (NSURL *)profileURL:(NSString *)suffix {
    NSString *name = [NSString stringWithFormat:@"%@-%@", [self profileID], suffix];
    return [self.applicationDataDirectoryURL URLByAppendingPathComponent:name];
}

- (NSURL *)playHistoryURL {
    return [self profileURL:@"play-history.json"];
}

- (NSURL *)likedURL {
    return [self profileURL:@"liked.json"];
}

- (NSURL *)libraryURL {
    return [self profileURL:@"library.json"];
}

- (NSDictionary *)validatedEntry:(id)raw seenIds:(NSMutableSet<NSNumber *> *)seenIds {
    if (![raw isKindOfClass:NSDictionary.class]) return nil;
    NSDictionary *entry = (NSDictionary *)raw;
    id rawId = entry[@"entry_id"];
    if (![rawId isKindOfClass:NSNumber.class]) return nil;
    uint64_t entryId = [rawId unsignedLongLongValue];
    if (!entryId || [seenIds containsObject:@(entryId)]) return nil;
    [seenIds addObject:@(entryId)];
    NSDictionary *media = [self normalizedMedia:entry[@"media"]];
    if (!media) return nil;
    id origin = entry[@"origin"];
    if (![origin isKindOfClass:NSString.class] || ![origin length]) return nil;
    NSDictionary *track = [self validatedTrack:entry[@"track"]];
    if (!track) return nil;
    return @{
        @"entry_id": @(entryId),
        @"media": media,
        @"origin": origin,
        @"track": track
    };
}

- (void)loadPlayHistory {
    _playHistory = [NSMutableArray array];
    _historyPaused = NO;
    NSData *data = [NSData dataWithContentsOfURL:self.playHistoryURL];
    if (!data.length) return;
    id raw = [NSJSONSerialization JSONObjectWithData:data options:0 error:NULL];
    NSDictionary *dict = [raw isKindOfClass:NSDictionary.class] ? raw : nil;
    id version = dict[@"version"], profile = dict[@"profile"], paused = dict[@"paused"], rawEntries = dict[@"entries"];
    BOOL valid = dict && [version isKindOfClass:NSNumber.class] && [version unsignedLongLongValue] == 1 &&
        [profile isKindOfClass:NSString.class] && [profile isEqualToString:[self profileID]] &&
        [paused isKindOfClass:NSNumber.class] && [rawEntries isKindOfClass:NSArray.class] &&
        [(NSArray *)rawEntries count] <= 100;
    NSMutableArray<NSDictionary *> *parsed = [NSMutableArray array];
    NSMutableSet<NSNumber *> *ids = [NSMutableSet set];
    NSMutableSet<NSString *> *mediaKeys = [NSMutableSet set];
    if (valid) {
        for (id entry in (NSArray *)rawEntries) {
            NSDictionary *checked = [self validatedEntry:entry seenIds:ids];
            NSString *key = checked ? [self mediaIdentity:checked[@"media"]] : @"";
            if (!checked || !key.length || [mediaKeys containsObject:key]) {
                valid = NO;
                break;
            }
            [mediaKeys addObject:key];
            [parsed addObject:checked];
        }
    }
    if (!valid) {
        [NSFileManager.defaultManager removeItemAtURL:self.playHistoryURL error:NULL];
        return;
    }
    _historyPaused = [paused boolValue];
    _playHistory = parsed;
    _historyRevision++;
}

- (void)savePlayHistory {
    NSDictionary *payload = @{
        @"version": @1,
        @"profile": [self profileID],
        @"paused": @(_historyPaused),
        @"entries": _playHistory ?: @[]
    };
    NSData *data = [NSJSONSerialization dataWithJSONObject:payload options:0 error:NULL];
    if (!data.length) return;
    if (![NSFileManager.defaultManager createDirectoryAtURL:self.applicationDataDirectoryURL
                                                withIntermediateDirectories:YES attributes:nil error:NULL]) return;
    [data writeToURL:self.playHistoryURL options:NSDataWritingAtomic error:NULL];
}

- (void)recordPlayHistoryEntry:(NSDictionary *)entry {
    if (_historyPaused || _restoringSnapshot) return;
    NSMutableSet<NSNumber *> *ids = [NSMutableSet set];
    NSDictionary *validated = [self validatedEntry:entry seenIds:ids];
    if (!validated) return;
    NSString *key = [self mediaIdentity:validated[@"media"]];
    uint64_t entryId = [validated[@"entry_id"] unsignedLongLongValue];
    NSMutableArray<NSDictionary *> *updated = [NSMutableArray array];
    for (NSDictionary *existing in _playHistory) {
        if ([existing[@"entry_id"] unsignedLongLongValue] == entryId) continue;
        if ([[self mediaIdentity:existing[@"media"]] isEqualToString:key]) continue;
        [updated addObject:existing];
    }
    [updated insertObject:validated atIndex:0];
    while (updated.count > 100) [updated removeLastObject];
    _playHistory = updated;
    _historyRevision++;
    [self savePlayHistory];
    [self rebuildHome];
    [self refreshCounts];
}

- (void)recordCurrentPlaybackIfNeeded {
    if (_historyPaused || _restoringSnapshot) return;
    NSDictionary *entry = [self entryAtIndex:_index];
    if (!entry) return;
    NSString *key = [self mediaIdentity:entry[@"media"]];
    if (!key.length) return;
    if (_historyRecordedKey && [_historyRecordedKey isEqualToString:key]) return;
    _historyRecordedKey = key;
    [self recordPlayHistoryEntry:entry];
}

- (void)removePlayHistoryAtIndex:(NSUInteger)index mediaKey:(NSString *)mediaKey {
    if (index >= _playHistory.count) return;
    if (mediaKey.length && ![mediaKey isEqualToString:[self mediaIdentity:_playHistory[index][@"media"]]]) return;
    [_playHistory removeObjectAtIndex:index];
    _historyRevision++;
    [self savePlayHistory];
    [self rebuildHome];
    [self refreshCounts];
    if ([_detailKind isEqualToString:@"recent"] && [_detailRoute[@"kind"] isEqualToString:@"recent"]) {
        _detailRevision++;
        [self rebuildDetailContent];
    }
}

- (void)clearPlayHistory {
    [_playHistory removeAllObjects];
    _historyRevision++;
    [NSFileManager.defaultManager removeItemAtURL:self.playHistoryURL error:NULL];
    [self rebuildHome];
    [self refreshCounts];
    if ([_detailRoute[@"kind"] isEqualToString:@"recent"]) {
        _detailRevision++;
        [self rebuildDetailContent];
    }
}

- (void)setHistoryPaused:(BOOL)paused {
    _historyPaused = paused;
    _historySwitch.on = !paused;
    [self savePlayHistory];
    [self rebuildHome];
    [self refreshCounts];
    if ([_detailRoute[@"kind"] isEqualToString:@"recent"]) {
        _detailRevision++;
        [self rebuildDetailContent];
    }
}

- (void)historySwitchChanged:(UISwitch *)sender {
    [self setHistoryPaused:!sender.isOn];
}

- (void)loadSavedItems {
    _savedItems = [NSMutableArray array];
    NSData *data = [NSData dataWithContentsOfURL:self.likedURL];
    if (!data.length) return;
    id raw = [NSJSONSerialization JSONObjectWithData:data options:0 error:NULL];
    NSDictionary *dict = [raw isKindOfClass:NSDictionary.class] ? raw : nil;
    id version = dict[@"version"], profile = dict[@"profile"], rawEntries = dict[@"entries"];
    BOOL valid = dict && [version isKindOfClass:NSNumber.class] && [version unsignedLongLongValue] == 1 &&
        [profile isKindOfClass:NSString.class] && [profile isEqualToString:[self profileID]] &&
        [rawEntries isKindOfClass:NSArray.class];
    NSMutableArray<NSDictionary *> *parsed = [NSMutableArray array];
    NSMutableSet<NSString *> *mediaKeys = [NSMutableSet set];
    if (valid) {
        for (id entry in (NSArray *)rawEntries) {
            NSDictionary *item = [self validatedItem:entry];
            NSString *key = item ? [self mediaIdentity:item[@"media"]] : @"";
            if (!item || !key.length || [mediaKeys containsObject:key]) {
                valid = NO;
                break;
            }
            [mediaKeys addObject:key];
            [parsed addObject:item];
        }
    }
    if (!valid) {
        [NSFileManager.defaultManager removeItemAtURL:self.likedURL error:NULL];
        return;
    }
    _savedItems = parsed;
}

- (void)saveSavedItems {
    NSDictionary *payload = @{@"version": @1, @"profile": [self profileID], @"entries": _savedItems ?: @[]};
    NSData *data = [NSJSONSerialization dataWithJSONObject:payload options:0 error:NULL];
    if (!data.length) return;
    if (![NSFileManager.defaultManager createDirectoryAtURL:self.applicationDataDirectoryURL
                                                withIntermediateDirectories:YES attributes:nil error:NULL]) return;
    [data writeToURL:self.likedURL options:NSDataWritingAtomic error:NULL];
}

- (BOOL)isItemSaved:(NSDictionary *)item {
    NSString *key = [self mediaIdentity:item[@"media"]];
    if (!key.length) return NO;
    for (NSDictionary *saved in _savedItems) {
        if ([[self mediaIdentity:saved[@"media"]] isEqualToString:key]) return YES;
    }
    return NO;
}

- (void)toggleSavedItem:(NSDictionary *)item {
    if (![self validatedItem:item]) return;
    [self setItemLiked:item liked:![self isItemSaved:item]];
}

- (NSArray<NSDictionary *> *)validatedItemArray:(id)raw max:(NSUInteger)max {
    if (![raw isKindOfClass:NSArray.class]) return nil;
    NSArray *entries = (NSArray *)raw;
    if (entries.count > max) return nil;
    NSMutableArray<NSDictionary *> *out = [NSMutableArray array];
    NSMutableSet<NSString *> *seen = [NSMutableSet set];
    for (id entry in entries) {
        NSDictionary *item = [self validatedItem:entry];
        NSString *key = item ? [self mediaIdentity:item[@"media"]] : @"";
        if (!item || !key.length || [seen containsObject:key]) return nil;
        [seen addObject:key];
        [out addObject:item];
    }
    return out;
}

- (NSArray<NSDictionary *> *)validatedFollowedArtists:(id)raw {
    if (![raw isKindOfClass:NSArray.class] || [(NSArray *)raw count] > 500) return nil;
    NSMutableArray<NSDictionary *> *out = [NSMutableArray array];
    NSMutableSet<NSString *> *keys = [NSMutableSet set];
    for (id entry in (NSArray *)raw) {
        if (![entry isKindOfClass:NSDictionary.class]) return nil;
        NSDictionary *record = (NSDictionary *)entry;
        id key = record[@"key"], title = record[@"title"];
        if (![key isKindOfClass:NSString.class] || ![title isKindOfClass:NSString.class] ||
            ![(NSString *)key length] || ![(NSString *)title length] || [keys containsObject:key]) return nil;
        [keys addObject:key];
        [out addObject:@{@"key": key, @"title": title}];
    }
    return out;
}

- (NSArray<NSDictionary *> *)validatedDeviceIndex:(id)raw {
    if (![raw isKindOfClass:NSArray.class] || [(NSArray *)raw count] > 5000) return nil;
    NSMutableArray<NSDictionary *> *out = [NSMutableArray array];
    NSMutableSet<NSString *> *ids = [NSMutableSet set];
    for (id entry in (NSArray *)raw) {
        if (![entry isKindOfClass:NSDictionary.class]) return nil;
        NSDictionary *record = (NSDictionary *)entry;
        BOOL shaped = YES;
        for (NSString *key in @[@"id", @"path", @"title", @"artist", @"album", @"folder", @"source"]) {
            if (![record[key] isKindOfClass:NSString.class]) shaped = NO;
        }
        if (!shaped) return nil;
        NSString *ident = record[@"id"], *source = record[@"source"];
        if (!ident.length || [ids containsObject:ident]) return nil;
        if (![source isEqualToString:@"device"] && ![source isEqualToString:@"uploaded"]) return nil;
        id tags = record[@"tags"];
        if (![tags isKindOfClass:NSArray.class] || [(NSArray *)tags count] > 32) return nil;
        NSMutableArray<NSString *> *cleanTags = [NSMutableArray array];
        for (id tag in (NSArray *)tags) {
            if (![tag isKindOfClass:NSString.class]) return nil;
            [cleanTags addObject:tag];
        }
        [ids addObject:ident];
        [out addObject:@{
            @"id": ident,
            @"path": record[@"path"],
            @"title": record[@"title"],
            @"artist": record[@"artist"],
            @"album": record[@"album"],
            @"folder": record[@"folder"],
            @"source": source,
            @"tags": cleanTags
        }];
    }
    return out;
}

- (NSArray<NSDictionary *> *)validatedPlaylists:(id)raw {
    if (![raw isKindOfClass:NSArray.class] || [(NSArray *)raw count] > 500) return nil;
    NSMutableArray<NSDictionary *> *out = [NSMutableArray array];
    NSMutableSet<NSString *> *ids = [NSMutableSet set];
    for (id entry in (NSArray *)raw) {
        if (![entry isKindOfClass:NSDictionary.class]) return nil;
        NSDictionary *playlist = (NSDictionary *)entry;
        BOOL shaped = YES;
        for (NSString *key in @[@"id", @"name", @"description", @"cover", @"owner", @"role", @"visibility"]) {
            if (![playlist[key] isKindOfClass:NSString.class]) shaped = NO;
        }
        if (!shaped) return nil;
        NSString *ident = playlist[@"id"], *name = playlist[@"name"], *owner = playlist[@"owner"];
        NSString *role = playlist[@"role"], *visibility = playlist[@"visibility"];
        if (!ident.length || !name.length || !owner.length || [ids containsObject:ident]) return nil;
        if (![@[@"owner", @"collaborator", @"reader"] containsObject:role]) return nil;
        if (![@[@"public", @"unlisted", @"private"] containsObject:visibility]) return nil;
        id rawItems = playlist[@"items"];
        if (![rawItems isKindOfClass:NSArray.class] || [(NSArray *)rawItems count] > 2000) return nil;
        NSMutableArray<NSDictionary *> *items = [NSMutableArray array];
        NSMutableSet<NSString *> *occurrences = [NSMutableSet set];
        for (id rawItem in (NSArray *)rawItems) {
            if (![rawItem isKindOfClass:NSDictionary.class]) return nil;
            id occurrence = ((NSDictionary *)rawItem)[@"occurrence_id"];
            if (![occurrence isKindOfClass:NSString.class] || ![(NSString *)occurrence length] ||
                [occurrences containsObject:occurrence]) return nil;
            NSDictionary *item = [self validatedItem:rawItem];
            if (!item) return nil;
            [occurrences addObject:occurrence];
            [items addObject:@{@"occurrence_id": occurrence, @"media": item[@"media"], @"track": item[@"track"]}];
        }
        [ids addObject:ident];
        [out addObject:@{
            @"id": ident,
            @"name": name,
            @"description": playlist[@"description"],
            @"cover": playlist[@"cover"],
            @"owner": owner,
            @"role": role,
            @"visibility": visibility,
            @"items": items
        }];
    }
    return out;
}

- (void)loadLibrary {
    _dislikedItems = [NSMutableArray array];
    _downloads = [NSMutableArray array];
    _uploadedItems = [NSMutableArray array];
    _deviceIndex = [NSMutableArray array];
    _followedArtists = [NSMutableArray array];
    _playlists = [NSMutableArray array];
    _pendingDeletePlaylistID = nil;
    NSData *data = [NSData dataWithContentsOfURL:self.libraryURL];
    if (!data.length) return;
    id raw = [NSJSONSerialization JSONObjectWithData:data options:0 error:NULL];
    if (![raw isKindOfClass:NSDictionary.class]) {
        [NSFileManager.defaultManager removeItemAtURL:self.libraryURL error:NULL];
        return;
    }
    NSDictionary *dict = (NSDictionary *)raw;
    id version = dict[@"version"], profile = dict[@"profile"];
    BOOL valid = [version isKindOfClass:NSNumber.class] && [version unsignedLongLongValue] == 1 &&
        [profile isKindOfClass:NSString.class] && [(NSString *)profile isEqualToString:[self profileID]];
    NSArray<NSDictionary *> *disliked = valid ? [self validatedItemArray:dict[@"disliked"] max:5000] : nil;
    NSArray<NSDictionary *> *downloads = valid ? [self validatedItemArray:dict[@"downloads"] max:5000] : nil;
    NSArray<NSDictionary *> *uploaded = valid ? [self validatedItemArray:dict[@"uploadedItems"] max:5000] : nil;
    NSArray<NSDictionary *> *followed = valid ? [self validatedFollowedArtists:dict[@"followedArtists"]] : nil;
    NSArray<NSDictionary *> *device = valid ? [self validatedDeviceIndex:dict[@"deviceIndex"]] : nil;
    NSArray<NSDictionary *> *playlists = valid ? [self validatedPlaylists:dict[@"playlists"]] : nil;
    if (!valid || !disliked || !downloads || !uploaded || !followed || !device || !playlists) {
        [NSFileManager.defaultManager removeItemAtURL:self.libraryURL error:NULL];
        return;
    }
    _dislikedItems = [disliked mutableCopy];
    _downloads = [downloads mutableCopy];
    _uploadedItems = [uploaded mutableCopy];
    _followedArtists = [followed mutableCopy];
    _deviceIndex = [device mutableCopy];
    _playlists = [playlists mutableCopy];
}

- (void)saveLibrary {
    NSDictionary *payload = @{
        @"version": @1,
        @"profile": [self profileID],
        @"disliked": _dislikedItems ?: @[],
        @"downloads": _downloads ?: @[],
        @"uploadedItems": _uploadedItems ?: @[],
        @"followedArtists": _followedArtists ?: @[],
        @"deviceIndex": _deviceIndex ?: @[],
        @"playlists": _playlists ?: @[]
    };
    NSData *data = [NSJSONSerialization dataWithJSONObject:payload options:0 error:NULL];
    if (!data.length) return;
    if (![NSFileManager.defaultManager createDirectoryAtURL:self.applicationDataDirectoryURL
                                                withIntermediateDirectories:YES attributes:nil error:NULL]) return;
    [data writeToURL:self.libraryURL options:NSDataWritingAtomic error:NULL];
}

- (BOOL)isItemDisliked:(NSDictionary *)item {
    NSString *key = [self mediaIdentity:item[@"media"]];
    if (!key.length) return NO;
    for (NSDictionary *entry in _dislikedItems) {
        if ([[self mediaIdentity:entry[@"media"]] isEqualToString:key]) return YES;
    }
    return NO;
}

- (BOOL)isItemDownloaded:(NSDictionary *)item {
    NSString *key = [self mediaIdentity:item[@"media"]];
    if (!key.length) return NO;
    for (NSDictionary *entry in _downloads) {
        if ([[self mediaIdentity:entry[@"media"]] isEqualToString:key]) return YES;
    }
    return NO;
}

- (void)refreshItemFlagViews {
    if ([_detailRoute[@"kind"] isEqualToString:@"liked"] || [_detailRoute[@"kind"] isEqualToString:@"downloads"]) {
        _detailRevision++;
        [self rebuildDetailContent];
    } else {
        [self refreshDetailActions];
    }
    [self refreshCounts];
}

- (void)setItemLiked:(NSDictionary *)item liked:(BOOL)liked {
    NSDictionary *validated = [self validatedItem:item];
    if (!validated) return;
    NSString *key = [self mediaIdentity:validated[@"media"]];
    BOOL wasSaved = [self isItemSaved:validated];
    BOOL wasDisliked = [self isItemDisliked:validated];
    if (liked && !wasSaved) {
        NSMutableArray<NSDictionary *> *updated = [_savedItems mutableCopy];
        [updated insertObject:validated atIndex:0];
        _savedItems = updated;
        [self saveSavedItems];
    } else if (!liked && wasSaved) {
        NSIndexSet *matches = [_savedItems indexesOfObjectsPassingTest:^BOOL(NSDictionary *saved, NSUInteger idx, BOOL *stop) {
            return [[self mediaIdentity:saved[@"media"]] isEqualToString:key];
        }];
        if (matches.count) {
            NSMutableArray<NSDictionary *> *updated = [_savedItems mutableCopy];
            [updated removeObjectsAtIndexes:matches];
            _savedItems = updated;
            [self saveSavedItems];
        }
    }
    if (liked && wasDisliked) {
        NSIndexSet *matches = [_dislikedItems indexesOfObjectsPassingTest:^BOOL(NSDictionary *entry, NSUInteger idx, BOOL *stop) {
            return [[self mediaIdentity:entry[@"media"]] isEqualToString:key];
        }];
        if (matches.count) {
            NSMutableArray<NSDictionary *> *updated = [_dislikedItems mutableCopy];
            [updated removeObjectsAtIndexes:matches];
            _dislikedItems = updated;
            [self saveLibrary];
        }
    }
    [self refreshItemFlagViews];
}

- (void)setItemDisliked:(NSDictionary *)item disliked:(BOOL)disliked {
    NSDictionary *validated = [self validatedItem:item];
    if (!validated) return;
    NSString *key = [self mediaIdentity:validated[@"media"]];
    BOOL wasDisliked = [self isItemDisliked:validated];
    BOOL changed = NO;
    if (disliked && !wasDisliked) {
        NSMutableArray<NSDictionary *> *updated = [_dislikedItems mutableCopy];
        [updated insertObject:validated atIndex:0];
        _dislikedItems = updated;
        changed = YES;
    } else if (!disliked && wasDisliked) {
        NSIndexSet *matches = [_dislikedItems indexesOfObjectsPassingTest:^BOOL(NSDictionary *entry, NSUInteger idx, BOOL *stop) {
            return [[self mediaIdentity:entry[@"media"]] isEqualToString:key];
        }];
        if (matches.count) {
            NSMutableArray<NSDictionary *> *updated = [_dislikedItems mutableCopy];
            [updated removeObjectsAtIndexes:matches];
            _dislikedItems = updated;
            changed = YES;
        }
    }
    if (changed) [self saveLibrary];
    if (disliked && [self isItemSaved:validated]) [self setItemLiked:validated liked:NO];
    else [self refreshItemFlagViews];
}

- (void)toggleDownloadedItem:(NSDictionary *)item {
    NSDictionary *validated = [self validatedItem:item];
    if (!validated) return;
    NSString *key = [self mediaIdentity:validated[@"media"]];
    NSMutableArray<NSDictionary *> *updated = [NSMutableArray array];
    BOOL removed = NO;
    for (NSDictionary *entry in _downloads) {
        if ([[self mediaIdentity:entry[@"media"]] isEqualToString:key]) {
            removed = YES;
            continue;
        }
        [updated addObject:entry];
    }
    if (!removed) [updated insertObject:validated atIndex:0];
    _downloads = updated;
    [self saveLibrary];
    [self refreshItemFlagViews];
}

- (BOOL)isArtistFollowedKey:(NSString *)key {
    if (!key.length) return NO;
    for (NSDictionary *artist in _followedArtists) {
        if ([artist[@"key"] isEqualToString:key]) return YES;
    }
    return NO;
}

- (void)setArtistKey:(NSString *)key title:(NSString *)title followed:(BOOL)followed {
    if (!key.length) return;
    NSMutableArray<NSDictionary *> *updated = [NSMutableArray array];
    BOOL present = NO;
    for (NSDictionary *artist in _followedArtists) {
        if ([artist[@"key"] isEqualToString:key]) {
            present = YES;
            if (!followed) continue;
        }
        [updated addObject:artist];
    }
    if (followed && !present) {
        NSString *name = title.length ? title : key;
        [updated insertObject:@{@"key": key, @"title": name} atIndex:0];
    }
    _followedArtists = updated;
    [self saveLibrary];
    [self refreshCounts];
    if ([_detailRoute[@"kind"] isEqualToString:@"followed"] || [_detailRoute[@"kind"] isEqualToString:@"artists"] ||
        [_detailRoute[@"kind"] isEqualToString:@"artist"]) {
        _detailRevision++;
        [self rebuildDetailContent];
    } else {
        [self refreshDetailActions];
    }
}

- (NSInteger)playlistIndexForID:(NSString *)ident {
    if (!ident.length) return -1;
    for (NSUInteger i = 0; i < _playlists.count; i++) {
        if ([_playlists[i][@"id"] isEqualToString:ident]) return (NSInteger)i;
    }
    return -1;
}

- (BOOL)canEditPlaylist:(NSDictionary *)playlist {
    if (![playlist isKindOfClass:NSDictionary.class]) return NO;
    NSString *role = playlist[@"role"];
    if (![role isKindOfClass:NSString.class]) return NO;
    return [role isEqualToString:@"owner"] || [role isEqualToString:@"collaborator"];
}

- (BOOL)canManagePlaylist:(NSDictionary *)playlist {
    if (![playlist isKindOfClass:NSDictionary.class]) return NO;
    return [playlist[@"role"] isEqualToString:@"owner"] && [playlist[@"owner"] isEqualToString:[self profileID]];
}

- (BOOL)canReadPlaylist:(NSDictionary *)playlist {
    if (![playlist isKindOfClass:NSDictionary.class]) return NO;
    NSString *visibility = playlist[@"visibility"];
    if ([visibility isEqualToString:@"public"] || [visibility isEqualToString:@"unlisted"]) return YES;
    if ([playlist[@"owner"] isEqualToString:[self profileID]]) return YES;
    NSArray *roles = @[@"owner", @"collaborator", @"reader"];
    return [roles containsObject:playlist[@"role"]];
}

- (NSString *)newOccurrenceID {
    return [NSString stringWithFormat:@"occ-%@", NSUUID.UUID.UUIDString];
}

- (NSString *)createPlaylistNamed:(NSString *)name description:(NSString *)description cover:(NSString *)cover {
    NSString *trimmed = [name stringByTrimmingCharactersInSet:NSCharacterSet.whitespaceAndNewlineCharacterSet];
    if (!trimmed.length) trimmed = @"Playlist baru";
    NSString *ident = [NSString stringWithFormat:@"pl-%@", NSUUID.UUID.UUIDString];
    NSDictionary *playlist = @{
        @"id": ident,
        @"name": trimmed,
        @"description": description ?: @"",
        @"cover": cover ?: @"",
        @"owner": [self profileID],
        @"role": @"owner",
        @"visibility": @"private",
        @"items": @[]
    };
    NSMutableArray<NSDictionary *> *updated = [_playlists mutableCopy];
    [updated insertObject:playlist atIndex:0];
    _playlists = updated;
    [self saveLibrary];
    [self refreshCounts];
    return ident;
}

- (BOOL)updatePlaylistID:(NSString *)ident name:(NSString *)name description:(NSString *)description cover:(NSString *)cover {
    NSInteger index = [self playlistIndexForID:ident];
    if (index < 0) return NO;
    NSDictionary *playlist = _playlists[index];
    if (![self canEditPlaylist:playlist]) return NO;
    NSMutableDictionary *updated = [playlist mutableCopy];
    if (name) {
        NSString *trimmed = [name stringByTrimmingCharactersInSet:NSCharacterSet.whitespaceAndNewlineCharacterSet];
        if (!trimmed.length) return NO;
        updated[@"name"] = trimmed;
    }
    if (description) updated[@"description"] = description;
    if (cover) updated[@"cover"] = cover;
    _playlists[index] = updated;
    [self saveLibrary];
    [self refreshCounts];
    return YES;
}

- (BOOL)setPlaylistID:(NSString *)ident visibility:(NSString *)visibility {
    NSInteger index = [self playlistIndexForID:ident];
    if (index < 0) return NO;
    NSDictionary *playlist = _playlists[index];
    if (![self canManagePlaylist:playlist]) return NO;
    if (![@[@"public", @"unlisted", @"private"] containsObject:visibility]) return NO;
    NSMutableDictionary *updated = [playlist mutableCopy];
    updated[@"visibility"] = visibility;
    _playlists[index] = updated;
    [self saveLibrary];
    return YES;
}

- (BOOL)setPlaylistID:(NSString *)ident role:(NSString *)role {
    NSInteger index = [self playlistIndexForID:ident];
    if (index < 0) return NO;
    NSDictionary *playlist = _playlists[index];
    if (![self canManagePlaylist:playlist]) return NO;
    if (![@[@"owner", @"collaborator", @"reader"] containsObject:role]) return NO;
    NSMutableDictionary *updated = [playlist mutableCopy];
    updated[@"role"] = role;
    _playlists[index] = updated;
    [self saveLibrary];
    return YES;
}

- (NSString *)addItem:(NSDictionary *)item toPlaylistID:(NSString *)ident allowDuplicate:(BOOL)allowDuplicate {
    NSDictionary *validated = [self validatedItem:item];
    if (!validated) return nil;
    NSInteger index = [self playlistIndexForID:ident];
    if (index < 0) return nil;
    NSDictionary *playlist = _playlists[index];
    if (![self canEditPlaylist:playlist]) return nil;
    NSString *key = [self mediaIdentity:validated[@"media"]];
    NSArray<NSDictionary *> *items = playlist[@"items"];
    if (!allowDuplicate) {
        for (NSDictionary *entry in items) {
            if ([[self mediaIdentity:entry[@"media"]] isEqualToString:key]) return nil;
        }
    }
    NSString *occurrence = [self newOccurrenceID];
    NSMutableArray<NSDictionary *> *updatedItems = [items mutableCopy];
    [updatedItems addObject:@{@"occurrence_id": occurrence, @"media": validated[@"media"], @"track": validated[@"track"]}];
    NSMutableDictionary *updated = [playlist mutableCopy];
    updated[@"items"] = updatedItems;
    _playlists[index] = updated;
    [self saveLibrary];
    return occurrence;
}

- (NSUInteger)addItems:(NSArray *)items toPlaylistID:(NSString *)ident {
    NSUInteger added = 0;
    for (NSDictionary *item in items) {
        NSDictionary *validated = [self validatedItem:item];
        if (!validated) continue;
        if ([[self mediaIdentity:validated[@"media"]] length] &&
            [self addItem:validated toPlaylistID:ident allowDuplicate:NO]) added++;
    }
    return added;
}

- (BOOL)removeOccurrenceID:(NSString *)occurrence fromPlaylistID:(NSString *)ident {
    NSInteger index = [self playlistIndexForID:ident];
    if (index < 0) return NO;
    NSDictionary *playlist = _playlists[index];
    if (![self canEditPlaylist:playlist]) return NO;
    NSMutableArray<NSDictionary *> *items = [NSMutableArray array];
    BOOL removed = NO;
    for (NSDictionary *entry in playlist[@"items"]) {
        if ([entry[@"occurrence_id"] isEqualToString:occurrence]) {
            removed = YES;
            continue;
        }
        [items addObject:entry];
    }
    if (!removed) return NO;
    NSMutableDictionary *updated = [playlist mutableCopy];
    updated[@"items"] = items;
    _playlists[index] = updated;
    [self saveLibrary];
    return YES;
}

- (BOOL)moveOccurrenceID:(NSString *)occurrence toIndex:(NSInteger)target inPlaylistID:(NSString *)ident {
    NSInteger index = [self playlistIndexForID:ident];
    if (index < 0) return NO;
    NSDictionary *playlist = _playlists[index];
    if (![self canEditPlaylist:playlist]) return NO;
    NSMutableArray<NSDictionary *> *items = [playlist[@"items"] mutableCopy];
    NSInteger from = -1;
    for (NSUInteger i = 0; i < items.count; i++) {
        if ([items[i][@"occurrence_id"] isEqualToString:occurrence]) {
            from = (NSInteger)i;
            break;
        }
    }
    if (from < 0 || target < 0 || target >= (NSInteger)items.count || from == target) return NO;
    NSDictionary *entry = items[(NSUInteger)from];
    [items removeObjectAtIndex:(NSUInteger)from];
    [items insertObject:entry atIndex:(NSUInteger)target];
    NSMutableDictionary *updated = [playlist mutableCopy];
    updated[@"items"] = items;
    _playlists[index] = updated;
    [self saveLibrary];
    return YES;
}

- (BOOL)sortPlaylistID:(NSString *)ident by:(NSString *)field {
    NSInteger index = [self playlistIndexForID:ident];
    if (index < 0) return NO;
    NSDictionary *playlist = _playlists[index];
    if (![self canEditPlaylist:playlist]) return NO;
    NSString *sortField = field.length ? field : @"title";
    NSArray<NSDictionary *> *sorted = [playlist[@"items"] sortedArrayUsingComparator:^NSComparisonResult(NSDictionary *a, NSDictionary *b) {
        NSDictionary *ta = a[@"track"], *tb = b[@"track"];
        NSString *va = [sortField isEqualToString:@"artist"] ? [self artistForSong:ta] :
            ([sortField isEqualToString:@"album"] ? (ta[@"album"] ?: @"") : [self titleForSong:ta]);
        NSString *vb = [sortField isEqualToString:@"artist"] ? [self artistForSong:tb] :
            ([sortField isEqualToString:@"album"] ? (tb[@"album"] ?: @"") : [self titleForSong:tb]);
        NSComparisonResult result = [va localizedCaseInsensitiveCompare:vb];
        if (result != NSOrderedSame) return result;
        return [[self mediaIdentity:a[@"media"]] localizedCaseInsensitiveCompare:[self mediaIdentity:b[@"media"]]];
    }];
    NSMutableDictionary *updated = [playlist mutableCopy];
    updated[@"items"] = sorted;
    _playlists[index] = updated;
    [self saveLibrary];
    return YES;
}

- (NSUInteger)dedupePlaylistID:(NSString *)ident {
    NSInteger index = [self playlistIndexForID:ident];
    if (index < 0) return 0;
    NSDictionary *playlist = _playlists[index];
    if (![self canEditPlaylist:playlist]) return 0;
    NSMutableArray<NSDictionary *> *items = [NSMutableArray array];
    NSMutableSet<NSString *> *seen = [NSMutableSet set];
    for (NSDictionary *entry in playlist[@"items"]) {
        NSString *key = [self mediaIdentity:entry[@"media"]];
        if ([seen containsObject:key]) continue;
        [seen addObject:key];
        [items addObject:entry];
    }
    NSUInteger removed = [playlist[@"items"] count] - items.count;
    if (!removed) return 0;
    NSMutableDictionary *updated = [playlist mutableCopy];
    updated[@"items"] = items;
    _playlists[index] = updated;
    [self saveLibrary];
    return removed;
}

- (NSString *)copyPlaylistID:(NSString *)ident {
    NSInteger index = [self playlistIndexForID:ident];
    if (index < 0) return nil;
    NSDictionary *playlist = _playlists[index];
    if (![self canReadPlaylist:playlist]) return nil;
    NSMutableArray<NSDictionary *> *items = [NSMutableArray array];
    for (NSDictionary *entry in playlist[@"items"]) {
        [items addObject:@{@"occurrence_id": [self newOccurrenceID], @"media": entry[@"media"], @"track": entry[@"track"]}];
    }
    NSString *newID = [NSString stringWithFormat:@"pl-%@", NSUUID.UUID.UUIDString];
    NSString *name = [NSString stringWithFormat:@"%@ (salinan)", playlist[@"name"]];
    NSDictionary *copy = @{
        @"id": newID,
        @"name": name,
        @"description": playlist[@"description"] ?: @"",
        @"cover": playlist[@"cover"] ?: @"",
        @"owner": [self profileID],
        @"role": @"owner",
        @"visibility": @"private",
        @"items": items
    };
    NSMutableArray<NSDictionary *> *updated = [_playlists mutableCopy];
    [updated insertObject:copy atIndex:0];
    _playlists = updated;
    [self saveLibrary];
    [self refreshCounts];
    return newID;
}

- (NSString *)saveOtherPlaylistID:(NSString *)ident {
    return [self copyPlaylistID:ident];
}

- (BOOL)requestDeletePlaylistID:(NSString *)ident {
    NSInteger index = [self playlistIndexForID:ident];
    if (index < 0) return NO;
    if (![self canManagePlaylist:_playlists[index]]) return NO;
    _pendingDeletePlaylistID = [ident copy];
    return YES;
}

- (void)cancelDeletePlaylistID {
    _pendingDeletePlaylistID = nil;
}

- (BOOL)confirmDeletePlaylistID {
    if (!_pendingDeletePlaylistID.length) return NO;
    NSInteger index = [self playlistIndexForID:_pendingDeletePlaylistID];
    if (index < 0) {
        _pendingDeletePlaylistID = nil;
        return NO;
    }
    if (![self canManagePlaylist:_playlists[index]]) {
        _pendingDeletePlaylistID = nil;
        return NO;
    }
    [_playlists removeObjectAtIndex:(NSUInteger)index];
    _pendingDeletePlaylistID = nil;
    [self saveLibrary];
    [self refreshCounts];
    return YES;
}

- (NSDictionary *)exportPlaylistDictionaryID:(NSString *)ident {
    NSInteger index = [self playlistIndexForID:ident];
    if (index < 0) return nil;
    NSDictionary *playlist = _playlists[index];
    if (![self canReadPlaylist:playlist]) return nil;
    return @{
        @"version": @1,
        @"kind": @"bloodwave-playlist",
        @"id": playlist[@"id"],
        @"name": playlist[@"name"],
        @"description": playlist[@"description"],
        @"cover": playlist[@"cover"],
        @"owner": playlist[@"owner"],
        @"role": playlist[@"role"],
        @"visibility": playlist[@"visibility"],
        @"items": playlist[@"items"]
    };
}

- (NSData *)exportPlaylistJSONDataID:(NSString *)ident {
    NSDictionary *payload = [self exportPlaylistDictionaryID:ident];
    if (!payload) return nil;
    return [NSJSONSerialization dataWithJSONObject:payload options:NSJSONWritingPrettyPrinted error:NULL];
}

- (NSString *)importPlaylistJSONData:(NSData *)data {
    if (!data.length) return nil;
    id raw = [NSJSONSerialization JSONObjectWithData:data options:0 error:NULL];
    if (![raw isKindOfClass:NSDictionary.class]) return nil;
    NSDictionary *payload = (NSDictionary *)raw;
    if (![payload[@"version"] isKindOfClass:NSNumber.class] || [payload[@"version"] unsignedLongLongValue] != 1) return nil;
    if (![payload[@"kind"] isKindOfClass:NSString.class] || ![payload[@"kind"] isEqualToString:@"bloodwave-playlist"]) return nil;
    NSArray<NSDictionary *> *validated = [self validatedPlaylists:@[payload]];
    NSDictionary *source = validated.firstObject;
    if (!source) return nil;
    NSString *newID = [NSString stringWithFormat:@"pl-%@", NSUUID.UUID.UUIDString];
    NSString *name = [source[@"name"] stringByTrimmingCharactersInSet:NSCharacterSet.whitespaceAndNewlineCharacterSet];
    if (!name.length) name = @"Playlist impor";
    NSDictionary *playlist = @{
        @"id": newID,
        @"name": name,
        @"description": source[@"description"],
        @"cover": source[@"cover"],
        @"owner": [self profileID],
        @"role": @"owner",
        @"visibility": [@[@"public", @"unlisted", @"private"] containsObject:source[@"visibility"]] ? source[@"visibility"] : @"private",
        @"items": source[@"items"]
    };
    NSMutableArray<NSDictionary *> *updated = [_playlists mutableCopy];
    [updated insertObject:playlist atIndex:0];
    _playlists = updated;
    [self saveLibrary];
    [self refreshCounts];
    return newID;
}

- (NSString *)publicShareURLForItem:(NSDictionary *)item {
    NSDictionary *media = [item isKindOfClass:NSDictionary.class] ? [self normalizedMedia:item[@"media"]] : nil;
    if (![media[@"source"] isEqualToString:@"youtube_music"]) return nil;
    NSString *ident = media[@"id"];
    if (![ident isKindOfClass:NSString.class] || !ident.length || ident.length > 128) return nil;
    NSCharacterSet *allowed = [NSCharacterSet characterSetWithCharactersInString:@"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_-"];
    if ([ident rangeOfCharacterFromSet:[allowed invertedSet]].location != NSNotFound) return nil;
    return [NSString stringWithFormat:@"https://music.youtube.com/watch?v=%@", ident];
}

- (NSString *)shareSafeLine:(NSString *)text {
    if (![text isKindOfClass:NSString.class] || !text.length) return @"";
    NSString *lower = text.lowercaseString;
    for (NSString *blocked in @[@"file://", @"http://", @"https://", @"token", @"tmp/", @"temp/", @"/users/", @"/var/", @"/private/"]) {
        if ([lower containsString:blocked]) return @"";
    }
    NSString *clean = [[text componentsSeparatedByCharactersInSet:NSCharacterSet.newlineCharacterSet] componentsJoinedByString:@" "];
    if ([clean containsString:@"/"]) clean = clean.lastPathComponent;
    if ([clean containsString:@"\\"]) clean = clean.lastPathComponent;
    return clean.length > 200 ? [clean substringToIndex:200] : clean;
}

- (NSString *)shareTextForPlaylistID:(NSString *)ident {
    NSInteger index = [self playlistIndexForID:ident];
    if (index < 0) return nil;
    NSDictionary *playlist = _playlists[index];
    if (![self canReadPlaylist:playlist]) return nil;
    NSMutableArray<NSString *> *lines = [NSMutableArray array];
    NSString *name = [self shareSafeLine:playlist[@"name"]];
    if (name.length) [lines addObject:name];
    for (NSDictionary *entry in playlist[@"items"]) {
        NSDictionary *item = [self validatedItem:entry];
        if (!item) continue;
        NSString *title = [self shareSafeLine:[self titleForSong:item[@"track"]]];
        if (!title.length) continue;
        NSString *artist = [self shareSafeLine:[self artistForSong:item[@"track"]]];
        [lines addObject:artist.length ? [NSString stringWithFormat:@"%@ - %@", title, artist] : title];
        NSString *url = [self publicShareURLForItem:item];
        if (url) [lines addObject:url];
    }
    return [lines componentsJoinedByString:@"\n"];
}

- (NSString *)shareTextForItems:(NSArray<NSDictionary *> *)items title:(NSString *)title {
    NSMutableArray<NSString *> *lines = [NSMutableArray array];
    NSString *safeTitle = [self shareSafeLine:title];
    if (safeTitle.length) [lines addObject:safeTitle];
    for (NSDictionary *raw in items) {
        NSDictionary *item = [self validatedItem:raw];
        if (!item) continue;
        NSString *name = [self shareSafeLine:[self titleForSong:item[@"track"]]];
        if (!name.length) continue;
        NSString *artist = [self shareSafeLine:[self artistForSong:item[@"track"]]];
        [lines addObject:artist.length ? [NSString stringWithFormat:@"%@ - %@", name, artist] : name];
        NSString *url = [self publicShareURLForItem:item];
        if (url) [lines addObject:url];
    }
    return [lines componentsJoinedByString:@"\n"];
}

- (NSString *)stableFileIDForStoredURL:(NSURL *)url originalURL:(NSURL *)original {
    NSString *name = url.lastPathComponent;
    if (!name.length) name = original.lastPathComponent;
    return name.length ? name : NSUUID.UUID.UUIDString;
}

- (void)indexDeviceFileAtURL:(NSURL *)stored originalURL:(NSURL *)original source:(NSString *)source {
    if (!stored.path.length) return;
    NSString *ident = [self stableFileIDForStoredURL:stored originalURL:original];
    NSString *title = original.lastPathComponent.length ? original.lastPathComponent : stored.lastPathComponent;
    NSString *folder = original.path.stringByDeletingLastPathComponent ?: @"";
    NSMutableArray<NSDictionary *> *updated = [NSMutableArray array];
    for (NSDictionary *record in _deviceIndex) {
        if ([record[@"id"] isEqualToString:ident] || [record[@"path"] isEqualToString:stored.path]) continue;
        [updated addObject:record];
    }
    [updated insertObject:@{
        @"id": ident,
        @"path": stored.path,
        @"title": title ?: @"Audio",
        @"artist": @"",
        @"album": @"",
        @"folder": folder,
        @"source": source.length ? source : @"device",
        @"tags": @[]
    } atIndex:0];
    _deviceIndex = updated;
    NSDictionary *item = [self validatedItem:@{
        @"media": @{@"source": @"local", @"kind": @"file", @"id": stored.path},
        @"track": @{@"title": title ?: @"Audio", @"artist": @"", @"album": @"", @"video_id": @"", @"duration_ms": @0}
    }];
    if (item) {
        NSString *key = [self mediaIdentity:item[@"media"]];
        NSMutableArray<NSDictionary *> *uploaded = [NSMutableArray arrayWithObject:item];
        for (NSDictionary *entry in _uploadedItems) {
            if ([[self mediaIdentity:entry[@"media"]] isEqualToString:key]) continue;
            [uploaded addObject:entry];
        }
        _uploadedItems = uploaded;
    }
    [self saveLibrary];
}

- (NSUInteger)rescanDeviceIndex {
    NSMutableArray<NSDictionary *> *updated = [NSMutableArray array];
    NSMutableSet<NSString *> *seen = [NSMutableSet set];
    for (NSDictionary *record in _deviceIndex) {
        NSString *ident = record[@"id"];
        if (!ident.length || [seen containsObject:ident]) continue;
        if (![NSFileManager.defaultManager fileExistsAtPath:record[@"path"]]) continue;
        [seen addObject:ident];
        [updated addObject:record];
    }
    NSUInteger removed = _deviceIndex.count - updated.count;
    _deviceIndex = updated;
    [self saveLibrary];
    [self refreshCounts];
    return removed;
}

- (NSArray<NSDictionary *> *)onlineCatalogItems {
    NSMutableArray<NSDictionary *> *out = [NSMutableArray array];
    for (NSDictionary *item in [self allKnownItems]) {
        NSString *source = item[@"media"][@"source"];
        if ([source isEqualToString:@"youtube_music"]) [out addObject:item];
    }
    return out;
}

- (NSArray<NSDictionary *> *)podcastItems {
    NSMutableArray<NSDictionary *> *out = [NSMutableArray array];
    for (NSDictionary *item in [self allKnownItems]) {
        NSString *mediaKind = item[@"media"][@"kind"];
        NSString *trackKind = item[@"track"][@"kind"];
        BOOL podcast = [mediaKind isEqualToString:@"podcast"] || [mediaKind isEqualToString:@"episode"] ||
            [trackKind isEqualToString:@"podcast"] || [trackKind isEqualToString:@"episode"];
        if (podcast) [out addObject:item];
    }
    return out;
}

- (NSArray<NSDictionary *> *)allKnownItems {
    NSMutableArray<NSDictionary *> *out = [NSMutableArray array];
    NSMutableSet<NSString *> *seen = [NSMutableSet set];
    NSMutableArray<id> *sources = [NSMutableArray array];
    if (_songs) [sources addObjectsFromArray:_songs];
    if (_playHistory) [sources addObjectsFromArray:_playHistory];
    if (_searchRawResults) [sources addObjectsFromArray:_searchRawResults];
    if (_savedItems) [sources addObjectsFromArray:_savedItems];
    if (_downloads) [sources addObjectsFromArray:_downloads];
    if (_uploadedItems) [sources addObjectsFromArray:_uploadedItems];
    for (id raw in sources) {
        NSDictionary *item = [self validatedItem:raw];
        if (!item) continue;
        NSString *key = [self mediaIdentity:item[@"media"]];
        if (!key.length || [seen containsObject:key]) continue;
        [seen addObject:key];
        [out addObject:item];
    }
    return out;
}

- (NSArray<NSDictionary *> *)artistCatalog {
    NSMutableDictionary<NSString *, NSDictionary *> *byKey = [NSMutableDictionary dictionary];
    for (NSDictionary *item in [self allKnownItems]) {
        NSDictionary *track = item[@"track"];
        NSString *name = [self artistForSong:track];
        NSString *key = [self artistKeyForTrack:track];
        if (!name.length || !key.length) continue;
        NSDictionary *existing = byKey[key];
        NSInteger count = existing ? [existing[@"count"] integerValue] + 1 : 1;
        NSString *album = track[@"album"];
        NSMutableSet<NSString *> *albums = existing ? [existing[@"albums"] mutableCopy] : [NSMutableSet set];
        NSString *albumKey = [self albumKeyForTrack:track];
        if (albumKey.length && [album isKindOfClass:NSString.class] && album.length) [albums addObject:albumKey];
        byKey[key] = @{@"key": key, @"title": name, @"count": @(count), @"albums": albums};
    }
    NSArray<NSString *> *keys = [byKey.allKeys sortedArrayUsingSelector:@selector(localizedCaseInsensitiveCompare:)];
    NSMutableArray<NSDictionary *> *out = [NSMutableArray array];
    for (NSString *key in keys) {
        NSDictionary *entry = byKey[key];
        NSString *title = entry[@"title"];
        if (![title isKindOfClass:NSString.class] || !title.length) continue;
        [out addObject:@{
            @"key": key,
            @"title": title,
            @"subtitle": [NSString stringWithFormat:@"%ld lagu · %lu album",
                          (long)[entry[@"count"] integerValue], (unsigned long)[entry[@"albums"] count]]
        }];
    }
    return [out sortedArrayUsingComparator:^NSComparisonResult(NSDictionary *a, NSDictionary *b) {
        return [a[@"title"] localizedCaseInsensitiveCompare:b[@"title"]];
    }];
}

- (NSArray<NSDictionary *> *)albumCatalogFromItems:(NSArray<NSDictionary *> *)items {
    NSMutableDictionary<NSString *, NSMutableDictionary *> *byKey = [NSMutableDictionary dictionary];
    for (NSDictionary *item in items) {
        NSDictionary *track = item[@"track"];
        NSString *album = track[@"album"];
        NSString *key = [self albumKeyForTrack:track];
        if (![album isKindOfClass:NSString.class] || !album.length || !key.length) continue;
        NSMutableDictionary *entry = byKey[key];
        if (!entry) {
            entry = [@{@"key": key, @"title": album, @"count": @0, @"artist": [self artistForSong:track]} mutableCopy];
            byKey[key] = entry;
        }
        entry[@"count"] = @([entry[@"count"] integerValue] + 1);
    }
    NSMutableArray<NSDictionary *> *out = [NSMutableArray array];
    for (NSString *key in [byKey.allKeys sortedArrayUsingSelector:@selector(localizedCaseInsensitiveCompare:)]) {
        NSDictionary *entry = byKey[key];
        [out addObject:@{
            @"key": key,
            @"title": entry[@"title"],
            @"subtitle": [NSString stringWithFormat:@"%@ · %ld lagu",
                          entry[@"artist"], (long)[entry[@"count"] integerValue]]
        }];
    }
    return [out sortedArrayUsingComparator:^NSComparisonResult(NSDictionary *a, NSDictionary *b) {
        return [a[@"title"] localizedCaseInsensitiveCompare:b[@"title"]];
    }];
}

- (NSArray<NSDictionary *> *)sortedByDiscAndTrack:(NSArray<NSDictionary *> *)items {
    NSMutableArray<NSDictionary *> *decorated = [NSMutableArray arrayWithCapacity:items.count];
    for (NSUInteger i = 0; i < items.count; i++) {
        [decorated addObject:@{@"item": items[i], @"index": @(i)}];
    }
    [decorated sortUsingComparator:^NSComparisonResult(NSDictionary *a, NSDictionary *b) {
        NSDictionary *ta = a[@"item"][@"track"], *tb = b[@"item"][@"track"];
        uint64_t da = [ta[@"disc_no"] isKindOfClass:NSNumber.class] ? [ta[@"disc_no"] unsignedLongLongValue] : 0;
        uint64_t db = [tb[@"disc_no"] isKindOfClass:NSNumber.class] ? [tb[@"disc_no"] unsignedLongLongValue] : 0;
        if (da != db) return da < db ? NSOrderedAscending : NSOrderedDescending;
        uint64_t na = [ta[@"track_no"] isKindOfClass:NSNumber.class] ? [ta[@"track_no"] unsignedLongLongValue] : 0;
        uint64_t nb = [tb[@"track_no"] isKindOfClass:NSNumber.class] ? [tb[@"track_no"] unsignedLongLongValue] : 0;
        if (na != nb) return na < nb ? NSOrderedAscending : NSOrderedDescending;
        return [a[@"index"] compare:b[@"index"]];
    }];
    NSMutableArray<NSDictionary *> *out = [NSMutableArray arrayWithCapacity:decorated.count];
    for (NSDictionary *wrapper in decorated) [out addObject:wrapper[@"item"]];
    return out;
}

- (NSArray<NSArray<NSString *> *> *)moodKeywords {
    return @[
        @[],
        @[@"senja", @"akustik", @"acoustic", @"sunset"],
        @[@"fokus", @"focus", @"instrumental", @"lofi", @"lo-fi", @"study"],
        @[@"jazz", @"malam", @"night", @"blues", @"soul"],
        @[@"indie", @"lokal", @"local"]
    ];
}

- (NSString *)moodTitleAtIndex:(NSInteger)index {
    NSArray<NSString *> *titles = @[@"Semua", @"Senja akustik", @"Fokus", @"Jazz malam", @"Indie lokal"];
    return index >= 0 && index < (NSInteger)titles.count ? titles[index] : @"Semua";
}

- (BOOL)entry:(NSDictionary *)entry matchesMoodIndex:(NSInteger)index {
    if (index <= 0) return YES;
    NSDictionary *track = [entry[@"track"] isKindOfClass:NSDictionary.class] ? entry[@"track"] : @{};
    NSString *text = [NSString stringWithFormat:@"%@ %@ %@ %@",
        [self titleForSong:track], [self artistForSong:track], track[@"album"] ?: @"", track[@"kind"] ?: @""].lowercaseString;
    NSArray<NSString *> *keywords = [self moodKeywords][MIN(index, 4)];
    for (NSString *keyword in keywords) {
        if ([text rangeOfString:keyword].location != NSNotFound) return YES;
    }
    if (index == 4) {
        NSDictionary *media = entry[@"media"];
        if ([media[@"source"] isKindOfClass:NSString.class] && [media[@"source"] isEqualToString:@"local"]) return YES;
    }
    return NO;
}

- (void)loadMoreHistory {
    _historyVisibleLimit += 12;
    [self rebuildHome];
}

- (void)clearStack:(UIStackView *)stack {
    while (stack.arrangedSubviews.count) {
        UIView *view = stack.arrangedSubviews.firstObject;
        [stack removeArrangedSubview:view];
        [view removeFromSuperview];
    }
}

- (void)rebuildHome {
    if (!_homeCardsStack || !_quickStack) return;
    [self clearStack:_homeCardsStack];
    [self clearStack:_quickStack];
    NSArray<NSDictionary *> *history = _playHistory ?: @[];
    NSMutableArray<NSDictionary *> *quick = [NSMutableArray array];
    for (NSDictionary *entry in _songs) {
        if ([self entry:entry matchesMoodIndex:_moodIndex]) [quick addObject:entry];
    }
    BOOL hasHistory = history.count > 0 && !_historyPaused;
    BOOL hasQuick = quick.count > 0;
    _listenHeader.hidden = !hasHistory;
    _homeCardsScroll.hidden = !hasHistory;
    _quickHeader.hidden = !hasQuick;
    _quickSourceLabel.hidden = !hasQuick;
    _quickStack.hidden = !hasQuick;
    _homeEmptyView.hidden = hasHistory || hasQuick;
    if (_quickSourceLabel) {
        _quickSourceLabel.text = [NSString stringWithFormat:@"Sumber: Antrean · Filter: %@", [self moodTitleAtIndex:_moodIndex]];
    }
    if (!hasHistory && !hasQuick) return;
    NSString *currentKey = [self mediaIdentity:[self entryAtIndex:_index][@"media"]];
    NSUInteger visibleLimit = MAX(_historyVisibleLimit, (NSUInteger)1);
    for (NSUInteger i = 0; i < history.count && i < visibleLimit; i++) {
        NSDictionary *entry = history[i];
        NSDictionary *song = [entry[@"track"] isKindOfClass:NSDictionary.class] ? entry[@"track"] : @{};
        NSString *title = [self titleForSong:song];
        NSString *artist = [self artistForSong:song];
        NSString *key = [self mediaIdentity:entry[@"media"]];
        BOOL active = currentKey.length && [currentKey isEqualToString:key];
        BWRowTarget *rowTarget = [BWRowTarget new];
        rowTarget.listId = BWListHistory;
        rowTarget.revision = _historyRevision;
        rowTarget.entryId = [entry[@"entry_id"] unsignedLongLongValue];
        rowTarget.index = i;
        rowTarget.mediaKey = key;
        UIView *card = [UIView new];
        card.translatesAutoresizingMaskIntoConstraints = NO;
        [card.widthAnchor constraintEqualToConstant:166].active = YES;
        UIView *cover = [self coverViewForSong:song size:166];
        cover.layer.cornerRadius = 12;
        UILabel *cardTitle = [self makeLabel:title
            font:[UIFont systemFontOfSize:14 weight:UIFontWeightSemibold]
           color:(active ? BWHex(@"FF7184") : BWHex(@"FAF8F8")) lines:1];
        UILabel *cardArtist = [self makeLabel:artist
            font:[UIFont systemFontOfSize:14 weight:UIFontWeightRegular] color:BWHex(@"BDB9BC") lines:1];
        UIStackView *cardStack = [self verticalStack:@[cover, cardTitle, cardArtist] spacing:0];
        [cardStack setCustomSpacing:9 afterView:cover];
        [cardStack setCustomSpacing:7 afterView:cardTitle];
        [card addSubview:cardStack];
        BWTargetButton *cardTap = [[BWTargetButton alloc] initWithFrame:CGRectZero];
        cardTap.rowTarget = rowTarget;
        cardTap.accessibilityLabel = artist.length ? [NSString stringWithFormat:@"%@, %@", title, artist] : title;
        [cardTap addTarget:self action:@selector(historyCardTapped:) forControlEvents:UIControlEventTouchUpInside];
        cardTap.translatesAutoresizingMaskIntoConstraints = NO;
        [card addSubview:cardTap];
        BWTargetButton *menu = [[BWTargetButton alloc] initWithFrame:CGRectZero];
        menu.rowTarget = rowTarget;
        [menu setImage:[self symbol:@"ellipsis" pointSize:16 weight:UIImageSymbolWeightSemibold] forState:UIControlStateNormal];
        menu.tintColor = BWHex(@"FAF8F8");
        menu.backgroundColor = [UIColor colorWithWhite:0 alpha:0.45];
        menu.layer.cornerRadius = 18;
        menu.accessibilityLabel = @"Opsi lainnya";
        [menu addTarget:self action:@selector(historyMenu:) forControlEvents:UIControlEventTouchUpInside];
        menu.translatesAutoresizingMaskIntoConstraints = NO;
        [card addSubview:menu];
        [NSLayoutConstraint activateConstraints:@[
            [cardStack.leadingAnchor constraintEqualToAnchor:card.leadingAnchor],
            [cardStack.topAnchor constraintEqualToAnchor:card.topAnchor],
            [cardStack.trailingAnchor constraintEqualToAnchor:card.trailingAnchor],
            [cardStack.bottomAnchor constraintEqualToAnchor:card.bottomAnchor],
            [cardTap.leadingAnchor constraintEqualToAnchor:card.leadingAnchor],
            [cardTap.topAnchor constraintEqualToAnchor:card.topAnchor],
            [cardTap.trailingAnchor constraintEqualToAnchor:card.trailingAnchor],
            [cardTap.bottomAnchor constraintEqualToAnchor:card.bottomAnchor],
            [menu.topAnchor constraintEqualToAnchor:card.topAnchor constant:6],
            [menu.trailingAnchor constraintEqualToAnchor:card.trailingAnchor constant:-6],
            [menu.widthAnchor constraintEqualToConstant:36],
            [menu.heightAnchor constraintEqualToConstant:36]
        ]];
        [_homeCardsStack addArrangedSubview:card];
    }
    if (history.count > visibleLimit) {
        UIButton *more = [self pillButton:@"Muat lagi" image:nil action:@selector(loadMoreHistory)
                              background:BWHex(@"302D31") foreground:BWHex(@"FAF8F8")];
        [_homeCardsStack addArrangedSubview:more];
    }
    for (NSUInteger i = 0; i < quick.count; i++) {
        NSDictionary *entry = quick[i];
        NSDictionary *song = [entry[@"track"] isKindOfClass:NSDictionary.class] ? entry[@"track"] : @{};
        NSString *title = [self titleForSong:song];
        NSString *artist = [self artistForSong:song];
        NSString *key = [self mediaIdentity:entry[@"media"]];
        BOOL active = currentKey.length && [currentKey isEqualToString:key];
        BWRowTarget *rowTarget = [BWRowTarget new];
        rowTarget.listId = BWListQueue;
        rowTarget.revision = _queueRevision;
        rowTarget.entryId = [entry[@"entry_id"] unsignedLongLongValue];
        rowTarget.index = i;
        rowTarget.mediaKey = key;
        UIView *row = [UIView new];
        row.translatesAutoresizingMaskIntoConstraints = NO;
        [row.heightAnchor constraintEqualToConstant:60].active = YES;
        UIView *quickCover = [self coverViewForSong:song size:48];
        quickCover.layer.cornerRadius = 7;
        UILabel *quickTitle = [self makeLabel:title
            font:[UIFont systemFontOfSize:16 weight:UIFontWeightSemibold]
           color:(active ? BWHex(@"FF7184") : BWHex(@"FAF8F8")) lines:1];
        NSString *durationText = [self durationTextForTrack:song];
        NSString *quickSubtitle = artist.length
            ? (durationText.length ? [NSString stringWithFormat:@"%@  ·  %@", artist, durationText] : artist)
            : durationText;
        UILabel *quickArtist = [self makeLabel:quickSubtitle
            font:[UIFont systemFontOfSize:14 weight:UIFontWeightRegular] color:BWHex(@"BDB9BC") lines:1];
        [quickTitle setContentCompressionResistancePriority:UILayoutPriorityDefaultLow forAxis:UILayoutConstraintAxisHorizontal];
        [quickArtist setContentCompressionResistancePriority:UILayoutPriorityDefaultLow forAxis:UILayoutConstraintAxisHorizontal];
        UIStackView *labels = [self verticalStack:@[quickTitle, quickArtist] spacing:3];
        BWTargetButton *quickTap = [[BWTargetButton alloc] initWithFrame:CGRectZero];
        quickTap.rowTarget = rowTarget;
        quickTap.accessibilityLabel = artist.length ? [NSString stringWithFormat:@"%@, %@", title, artist] : title;
        [quickTap addTarget:self action:@selector(quickTapped:) forControlEvents:UIControlEventTouchUpInside];
        quickTap.translatesAutoresizingMaskIntoConstraints = NO;
        BWTargetButton *menu = [[BWTargetButton alloc] initWithFrame:CGRectZero];
        menu.rowTarget = rowTarget;
        [menu setImage:[self symbol:@"ellipsis" pointSize:18 weight:UIImageSymbolWeightSemibold] forState:UIControlStateNormal];
        menu.tintColor = BWHex(@"BDB9BC");
        menu.accessibilityLabel = @"Opsi lainnya";
        [menu addTarget:self action:@selector(quickMenu:) forControlEvents:UIControlEventTouchUpInside];
        menu.translatesAutoresizingMaskIntoConstraints = NO;
        [row addSubview:quickCover];
        [row addSubview:labels];
        [row addSubview:quickTap];
        [row addSubview:menu];
        [NSLayoutConstraint activateConstraints:@[
            [quickCover.leadingAnchor constraintEqualToAnchor:row.leadingAnchor],
            [quickCover.centerYAnchor constraintEqualToAnchor:row.centerYAnchor],
            [labels.leadingAnchor constraintEqualToAnchor:quickCover.trailingAnchor constant:14],
            [labels.centerYAnchor constraintEqualToAnchor:row.centerYAnchor],
            [labels.trailingAnchor constraintLessThanOrEqualToAnchor:menu.leadingAnchor constant:-6],
            [quickTap.leadingAnchor constraintEqualToAnchor:row.leadingAnchor],
            [quickTap.topAnchor constraintEqualToAnchor:row.topAnchor],
            [quickTap.trailingAnchor constraintEqualToAnchor:menu.leadingAnchor],
            [quickTap.bottomAnchor constraintEqualToAnchor:row.bottomAnchor],
            [menu.trailingAnchor constraintEqualToAnchor:row.trailingAnchor constant:-8],
            [menu.centerYAnchor constraintEqualToAnchor:row.centerYAnchor],
            [menu.widthAnchor constraintEqualToConstant:40],
            [menu.heightAnchor constraintEqualToConstant:48]
        ]];
        [_quickStack addArrangedSubview:row];
    }
}

- (void)refreshCounts {
    NSUInteger count = _songs.count;
    NSMutableSet<NSString *> *artists = [NSMutableSet set];
    NSMutableDictionary<NSString *, NSNumber *> *artistCounts = [NSMutableDictionary dictionary];
    for (NSDictionary *entry in _songs) {
        NSDictionary *song = [entry[@"track"] isKindOfClass:NSDictionary.class] ? entry[@"track"] : nil;
        if (!song) continue;
        NSString *artist = [self artistForSong:song];
        if (!artist.length) continue;
        [artists addObject:artist];
        artistCounts[artist] = @(artistCounts[artist].integerValue + 1);
    }
    NSString *countText = [NSString stringWithFormat:@"%lu lagu", (unsigned long)count];
    if (_libraryLikedDetail) _libraryLikedDetail.text = [NSString stringWithFormat:@"%lu lagu", (unsigned long)_savedItems.count];
    if (_libraryPlaylistDetail) _libraryPlaylistDetail.text = [NSString stringWithFormat:@"%lu playlist", (unsigned long)_playlists.count];
    if (_libraryDeviceDetail) _libraryDeviceDetail.text = [NSString stringWithFormat:@"%lu file", (unsigned long)_deviceIndex.count];
    if (_librarySongsDetail) _librarySongsDetail.text = [NSString stringWithFormat:@"%lu lagu", (unsigned long)[self onlineCatalogItems].count];
    if (_libraryDownloadsDetail) _libraryDownloadsDetail.text = [NSString stringWithFormat:@"%lu lagu", (unsigned long)_downloads.count];
    if (_libraryFollowedDetail) _libraryFollowedDetail.text = [NSString stringWithFormat:@"%lu artis", (unsigned long)_followedArtists.count];
    if (_libraryPodcastDetail) _libraryPodcastDetail.text = [NSString stringWithFormat:@"%lu episode", (unsigned long)[self podcastItems].count];
    if (_libraryRecentDetail) _libraryRecentDetail.text = [NSString stringWithFormat:@"%lu lagu", (unsigned long)_playHistory.count];
    if (_libraryAlbumsDetail) _libraryAlbumsDetail.text = [NSString stringWithFormat:@"%lu album", (unsigned long)[self albumCatalogFromItems:[self allKnownItems]].count];
    if (_libraryArtistsDetail) {
        _libraryArtistsDetail.text = [NSString stringWithFormat:@"%lu artis", (unsigned long)[self artistCatalog].count];
    }
    if (_deviceCountLabel) _deviceCountLabel.text = [NSString stringWithFormat:@"%lu file", (unsigned long)_deviceIndex.count];
    if (_deviceEmptyLabel) _deviceEmptyLabel.hidden = _deviceIndex.count > 0;
    if (_queueEmptyLabel) _queueEmptyLabel.hidden = count > 0;
    if (_detailSubtitle && !_detailRoute) {
        if (!count) _detailSubtitle.text = @"Belum ada lagu";
        else if ([_detailKind isEqualToString:@"artists"])
            _detailSubtitle.text = [NSString stringWithFormat:@"%lu artis · %lu lagu",
                                    (unsigned long)artists.count, (unsigned long)count];
        else _detailSubtitle.text = countText;
    }
    if (_detailEmptyLabel && !_detailRoute) _detailEmptyLabel.hidden = count > 0;
    if (_recapLabel && _recapDetailLabel) {
        if (!count) {
            _recapLabel.text = @"0";
            _recapDetailLabel.text = @"Belum ada lagu\nCari lagu atau buka file untuk mulai mendengarkan.";
        } else {
            _recapLabel.text = [NSString stringWithFormat:@"%lu", (unsigned long)count];
            NSString *topArtist = nil;
            NSInteger topCount = 0;
            for (NSString *artist in artistCounts) {
                NSInteger value = artistCounts[artist].integerValue;
                if (value > topCount) { topCount = value; topArtist = artist; }
            }
            if (topArtist)
                _recapDetailLabel.text = [NSString stringWithFormat:@"%lu lagu · %lu artis\nArtis teratas: %@",
                                          (unsigned long)count, (unsigned long)artists.count, topArtist];
            else
                _recapDetailLabel.text = [NSString stringWithFormat:@"%lu lagu · %lu artis",
                                          (unsigned long)count, (unsigned long)artists.count];
        }
    }
}

- (void)refreshDerived {
    NSDictionary *entry = [self entryAtIndex:_index];
    NSDictionary *song = [entry[@"track"] isKindOfClass:NSDictionary.class] ? entry[@"track"] : nil;
    NSDictionary *media = [entry[@"media"] isKindOfClass:NSDictionary.class] ? entry[@"media"] : nil;
    NSString *mediaSource = [media[@"source"] isKindOfClass:NSString.class] ? media[@"source"] : @"";
    BOOL remote = [mediaSource isEqualToString:@"youtube_music"] ||
        ([song[@"video_id"] isKindOfClass:NSString.class] && [song[@"video_id"] length]);
    NSString *title = song ? [self titleForSong:song] : (_songs.count ? @"Pilih lagu" : @"Belum ada lagu");
    NSString *artist = song ? [self artistForSong:song] : @"";
    if (!artist.length) artist = remote ? @"YouTube Music" : (song ? @"File audio" : @"Ketuk untuk memutar");
    NSString *source = artist;
    if (song && remote) {
        NSString *a = [self artistForSong:song];
        source = a.length ? [NSString stringWithFormat:@"%@  ·  YouTube Music", a] : @"YouTube Music";
    }
    _miniTitle.text = title;
    _miniArtist.text = song ? artist : @"Ketuk untuk memutar";
    _playerArtist.text = song ? source : @"Pilih lagu dari Beranda atau Cari";
    _lyricsTitle.text = title;
    _lyricsArtist.text = song ? artist : @"Belum ada lagu";
    _queueNowTitle.text = title;
    _queueNowArtist.text = song ? source : @"Belum ada lagu";
    NSString *initial = song ? [self initialForTitle:title] : @"B";
    _miniCoverLabel.text = initial;
    _playerCoverLabel.text = initial;
    _queueCoverLabel.text = initial;
    _lyricsCoverLabel.text = initial;
    id currentVideo = song ? song[@"video_id"] : nil;
    BWArtworkBind(_miniCoverLabel.superview, _miniCoverLabel, currentVideo);
    BWArtworkBind(_playerCoverLabel.superview, _playerCoverLabel, currentVideo);
    BWArtworkBind(_queueCoverLabel.superview, _queueCoverLabel, currentVideo);
    BWArtworkBind(_lyricsCoverLabel.superview, _lyricsCoverLabel, currentVideo);
    NSInteger nextPosition = [self nextPosition];
    NSInteger nextIndex = [self songAtPosition:nextPosition];
    if (nextIndex >= 0 && nextIndex < (NSInteger)_songs.count) {
        NSDictionary *nextSong = [self trackAt:nextIndex];
        NSString *nextTitle = [self titleForSong:nextSong];
        NSString *nextArtist = [self artistForSong:nextSong];
        NSMutableAttributedString *text = [[NSMutableAttributedString alloc] initWithString:nextTitle
            attributes:@{NSFontAttributeName:[UIFont systemFontOfSize:16 weight:UIFontWeightMedium],
                         NSForegroundColorAttributeName:BWHex(@"FAF8F8")}];
        if (nextArtist.length) {
            [text appendAttributedString:[[NSAttributedString alloc] initWithString:[NSString stringWithFormat:@"\n%@", nextArtist]
                attributes:@{NSFontAttributeName:[UIFont systemFontOfSize:13 weight:UIFontWeightRegular],
                             NSForegroundColorAttributeName:BWHex(@"BDB9BC")}]];
        }
        _nextLabel.numberOfLines = 2;
        _nextLabel.attributedText = text;
        _nextNumberLabel.text = [NSString stringWithFormat:@"%02ld", (long)(nextPosition + 1)];
        _nextDurationLabel.text = [self durationTextForTrack:nextSong];
        _nextCoverLabel.text = [self initialForTitle:nextTitle];
        BWArtworkBind(_nextCoverView, _nextCoverLabel, nextSong[@"video_id"]);
    } else {
        _nextLabel.text = @"Tidak ada lagu berikutnya";
        _nextNumberLabel.text = @"";
        _nextDurationLabel.text = @"";
        _nextCoverLabel.text = @"B";
        BWArtworkBind(_nextCoverView, _nextCoverLabel, nil);
    }
    [self refreshCounts];
    [self rebuildQueueSheet];
}

- (NSURL *)applicationDataDirectoryURL {
    NSURL *base = [NSFileManager.defaultManager URLForDirectory:NSApplicationSupportDirectory
        inDomain:NSUserDomainMask appropriateForURL:nil create:YES error:NULL];
    if (!base) {
        base = [NSURL fileURLWithPath:[NSHomeDirectory() stringByAppendingPathComponent:@"Library/Application Support"]
                          isDirectory:YES];
    }
    return [base URLByAppendingPathComponent:@"BloodWave" isDirectory:YES];
}

- (NSURL *)snapshotURL {
    return [self.applicationDataDirectoryURL URLByAppendingPathComponent:[NSString stringWithFormat:@"%@.json", [self profileID]]];
}

- (NSURL *)searchHistoryURL {
    return [self profileURL:@"search-history.json"];
}

- (NSURL *)localFilesDirectoryURL {
    return [self.applicationDataDirectoryURL URLByAppendingPathComponent:@"Local" isDirectory:YES];
}

- (uint64_t)snapshotPositionMs {
    if (_player.currentItem) {
        double time = CMTimeGetSeconds(_player.currentTime);
        if (isfinite(time) && time > 0) return (uint64_t)(time * 1000.0);
    }
    return _lastKnownPositionMs;
}

- (NSDictionary *)snapshotDictionary {
    NSMutableArray<NSDictionary *> *queue = [NSMutableArray arrayWithCapacity:_songs.count];
    for (NSDictionary *entry in _songs) {
        if (![entry isKindOfClass:NSDictionary.class]) continue;
        NSNumber *ident = [entry[@"entry_id"] isKindOfClass:NSNumber.class] ? entry[@"entry_id"] : nil;
        NSDictionary *media = [self normalizedMedia:entry[@"media"]];
        if (!ident || !media) continue;
        NSString *origin = ([entry[@"origin"] isKindOfClass:NSString.class] && [entry[@"origin"] length])
            ? entry[@"origin"] : @"queue";
        NSDictionary *track = [self normalizedTrack:entry[@"track"]];
        [queue addObject:@{
            @"entry_id": ident,
            @"media": media,
            @"origin": origin,
            @"track": track
        }];
    }
    long long index = (_index >= 0 && _index < (NSInteger)_songs.count) ? (long long)_index : -1;
    NSArray<NSNumber *> *original = _shuffleOriginalIds ?: [self entryIds];
    return @{
        @"version": @1,
        @"profile": [self profileID],
        @"queue": queue,
        @"index": @(index),
        @"repeat": _repeatMode ?: @"off",
        @"shuffle": @(_shuffled),
        @"original": original,
        @"seed": @((unsigned long long)_shuffleSeed),
        @"position_ms": @([self snapshotPositionMs])
    };
}

- (void)saveSnapshot {
    if (_restoringSnapshot) return;
    NSData *data = [NSJSONSerialization dataWithJSONObject:[self snapshotDictionary] options:0 error:NULL];
    if (!data.length) return;
    if (![NSFileManager.defaultManager createDirectoryAtURL:self.applicationDataDirectoryURL
                                                withIntermediateDirectories:YES attributes:nil error:NULL]) return;
    _lastSaveTime = NSDate.date.timeIntervalSinceReferenceDate;
    [data writeToURL:self.snapshotURL options:NSDataWritingAtomic error:NULL];
}

- (void)persistState {
    [self saveSnapshot];
}

- (void)saveOnNotification:(NSNotification *)note {
    [self saveSnapshot];
}

- (NSDictionary *)validatedSnapshot:(id)raw {
    if (![raw isKindOfClass:NSDictionary.class]) return nil;
    NSDictionary *dict = (NSDictionary *)raw;
    id version = dict[@"version"];
    if (![version isKindOfClass:NSNumber.class] || [version unsignedLongLongValue] != 1) return nil;
    id profile = dict[@"profile"];
    if (![profile isKindOfClass:NSString.class] || ![profile isEqualToString:[self profileID]]) return nil;
    id rawQueue = dict[@"queue"];
    if (![rawQueue isKindOfClass:NSArray.class]) return nil;
    NSMutableArray<NSDictionary *> *entries = [NSMutableArray array];
    NSMutableSet<NSNumber *> *seen = [NSMutableSet set];
    for (id candidate in (NSArray *)rawQueue) {
        if (![candidate isKindOfClass:NSDictionary.class]) return nil;
        NSDictionary *entry = (NSDictionary *)candidate;
        id rawId = entry[@"entry_id"];
        if (![rawId isKindOfClass:NSNumber.class]) return nil;
        uint64_t entryId = [rawId unsignedLongLongValue];
        if (!entryId || [seen containsObject:@(entryId)]) return nil;
        [seen addObject:@(entryId)];
        NSDictionary *media = [self normalizedMedia:entry[@"media"]];
        if (!media) return nil;
        id origin = entry[@"origin"];
        if (![origin isKindOfClass:NSString.class] || ![origin length]) return nil;
        NSDictionary *track = [self validatedTrack:entry[@"track"]];
        if (!track) return nil;
        [entries addObject:@{
            @"entry_id": @(entryId),
            @"media": media,
            @"origin": origin,
            @"track": track
        }];
    }
    id rawIndex = dict[@"index"];
    if (![rawIndex isKindOfClass:NSNumber.class]) return nil;
    double indexValue = [rawIndex doubleValue];
    if (!isfinite(indexValue)) return nil;
    long long index = [rawIndex longLongValue];
    if ((double)index != indexValue) return nil;
    if (index < -1 || index >= (long long)entries.count) return nil;
    id rawRepeat = dict[@"repeat"];
    if (![rawRepeat isKindOfClass:NSString.class]) return nil;
    NSString *repeat = (NSString *)rawRepeat;
    if (![repeat isEqualToString:@"off"] && ![repeat isEqualToString:@"all"] &&
        ![repeat isEqualToString:@"one"]) return nil;
    id rawShuffle = dict[@"shuffle"];
    if (![rawShuffle isKindOfClass:NSNumber.class]) return nil;
    id rawSeed = dict[@"seed"];
    if (![rawSeed isKindOfClass:NSNumber.class]) return nil;
    id rawOriginal = dict[@"original"];
    if (![rawOriginal isKindOfClass:NSArray.class]) return nil;
    NSMutableArray<NSNumber *> *original = [NSMutableArray array];
    NSMutableSet<NSNumber *> *originalSeen = [NSMutableSet set];
    for (id value in (NSArray *)rawOriginal) {
        if (![value isKindOfClass:NSNumber.class]) return nil;
        NSNumber *key = @([value unsignedLongLongValue]);
        if (![seen containsObject:key] || [originalSeen containsObject:key]) return nil;
        [originalSeen addObject:key];
        [original addObject:key];
    }
    id rawPosition = dict[@"position_ms"];
    if (![rawPosition isKindOfClass:NSNumber.class]) return nil;
    double positionValue = [rawPosition doubleValue];
    if (!isfinite(positionValue) || positionValue < 0) return nil;
    return @{
        @"entries": entries,
        @"index": @(index),
        @"repeat": repeat,
        @"shuffle": @([rawShuffle boolValue]),
        @"original": original,
        @"seed": @([rawSeed unsignedLongLongValue]),
        @"position_ms": @([rawPosition unsignedLongLongValue])
    };
}

- (BOOL)restoreSnapshot {
    NSURL *url = self.snapshotURL;
    NSData *data = [NSData dataWithContentsOfURL:url];
    if (!data.length) return NO;
    id raw = [NSJSONSerialization JSONObjectWithData:data options:0 error:NULL];
    NSDictionary *snapshot = [self validatedSnapshot:raw];
    if (!snapshot) {
        [NSFileManager.defaultManager removeItemAtURL:url error:NULL];
        return NO;
    }
    _restoringSnapshot = YES;
    [self invalidateQueueUndo];
    _songs = [snapshot[@"entries"] mutableCopy];
    _index = [snapshot[@"index"] integerValue];
    _repeatMode = snapshot[@"repeat"];
    _shuffled = [snapshot[@"shuffle"] boolValue];
    _shuffleSeed = [snapshot[@"seed"] unsignedLongLongValue];
    _nextEntryId = 1;
    for (NSDictionary *entry in _songs) {
        uint64_t next = [entry[@"entry_id"] unsignedLongLongValue] + 1;
        if (next > _nextEntryId) _nextEntryId = next;
    }
    NSArray<NSNumber *> *original = snapshot[@"original"];
    _shuffleOriginalIds = (_shuffled && original.count) ? [original copy] : nil;
    _queueRevision++;
    _lastKnownPositionMs = [snapshot[@"position_ms"] unsignedLongLongValue];
    [self refreshRepeatButton];
    [self refreshShuffleButton];
    if (_index >= 0 && _index < (NSInteger)_songs.count) {
        [self selectEntryAtIndex:_index autoplay:NO startPositionMs:_lastKnownPositionMs];
    } else {
        _index = -1;
    }
    _restoringSnapshot = NO;
    return YES;
}

- (void)clearProfileData {
    _restoringSnapshot = YES;
    [self clear];
    [self invalidateQueueUndo];
    _songs = [NSMutableArray array];
    _searchResults = [NSMutableArray array];
    _searchRawResults = [NSMutableArray array];
    _searchRevision++;
    _searchHistory = [NSMutableArray array];
    _searchSuggestions = [NSMutableArray array];
    _searchFilter = @"Semua";
    _searchShowingSuggestions = NO;
    _playHistory = [NSMutableArray array];
    _historyPaused = NO;
    _historyRecordedKey = nil;
    _historyRevision++;
    _historyVisibleLimit = 12;
    _savedItems = [NSMutableArray array];
    _dislikedItems = [NSMutableArray array];
    _downloads = [NSMutableArray array];
    _uploadedItems = [NSMutableArray array];
    _deviceIndex = [NSMutableArray array];
    _followedArtists = [NSMutableArray array];
    _playlists = [NSMutableArray array];
    _pendingDeletePlaylistID = nil;
    _detailRows = [NSMutableArray array];
    _detailStack = [NSMutableArray array];
    _detailRoute = nil;
    _detailRevision++;
    _detailOriginSection = BWSectionLibrary;
    _detailOriginScrollY = 0;
    _index = -1;
    _repeatMode = @"off";
    _shuffled = NO;
    _shuffleOriginalIds = nil;
    _shuffleSeed = 22222;
    _nextEntryId = 1;
    _lastKnownPositionMs = 0;
    _pendingPositionMs = 0;
    _queueRevision++;
    _restoringSnapshot = NO;
    NSFileManager *fm = NSFileManager.defaultManager;
    [fm removeItemAtURL:self.snapshotURL error:NULL];
    [fm removeItemAtURL:self.localFilesDirectoryURL error:NULL];
    [fm removeItemAtURL:self.searchHistoryURL error:NULL];
    [fm removeItemAtURL:self.playHistoryURL error:NULL];
    [fm removeItemAtURL:self.likedURL error:NULL];
    [fm removeItemAtURL:self.libraryURL error:NULL];
    _historySwitch.on = YES;
    [self refreshSearchFilterButtons];
    [self refreshSearchSuggestions];
    [self refreshRepeatButton];
    [self refreshShuffleButton];
    _status.text = @"";
    if (_titleLabel) _titleLabel.text = @"Belum ada lagu";
    [self setPlaybackStatus:@""];
    [self reloadAllTables];
    [self rebuildHome];
    [self refreshDerived];
}

- (NSURL *)persistentLocalCopyOfURL:(NSURL *)source {
    if (!source.isFileURL) return nil;
    NSFileManager *fm = NSFileManager.defaultManager;
    NSURL *directory = self.localFilesDirectoryURL;
    if (![fm createDirectoryAtURL:directory withIntermediateDirectories:YES attributes:nil error:NULL]) return nil;
    NSString *name = source.lastPathComponent.length ? source.lastPathComponent : @"audio";
    NSString *unique = [NSString stringWithFormat:@"%@-%@", NSUUID.UUID.UUIDString, name];
    NSURL *destination = [directory URLByAppendingPathComponent:unique];
    if (![fm copyItemAtURL:source toURL:destination error:NULL]) return nil;
    return destination;
}

#pragma mark - View Lifecycle

- (void)viewDidLayoutSubviews {
    [super viewDidLayoutSubviews];
    if (_homeGlowLayer && _homeSection) {
        _homeGlowLayer.frame = CGRectMake(0, 0, CGRectGetWidth(_homeSection.bounds), 360);
    }
    if (_playerGradient && _playerSection) _playerGradient.frame = _playerSection.bounds;
    if (_queueGradient && _queueSection) _queueGradient.frame = _queueSection.bounds;
    if (_lyricsGradient && _lyricsSection) _lyricsGradient.frame = _lyricsSection.bounds;
}

- (void)viewDidLoad {
    [super viewDidLoad];
    _profileID = @"guest";
    _index = -1;
    _songs = [NSMutableArray array];
    _searchResults = [NSMutableArray array];
    _searchRawResults = [NSMutableArray array];
    _searchHistory = [NSMutableArray array];
    _searchSuggestions = [NSMutableArray array];
    _searchFilters = @[@"Semua", @"Lagu", @"Video", @"Album", @"Artis", @"Playlist", @"Podcast", @"Episode"];
    _searchFilter = @"Semua";
    [self loadSearchHistory];
    _historyVisibleLimit = 12;
    _savedItems = [NSMutableArray array];
    _detailRows = [NSMutableArray array];
    _detailStack = [NSMutableArray array];
    _detailOriginSection = BWSectionLibrary;
    [self loadPlayHistory];
    [self loadSavedItems];
    [self loadLibrary];
    _durationCache = [NSMutableDictionary dictionary];
    _repeatMode = @"off";
    _nextEntryId = 1;
    _shuffleSeed = 22222;
    _moodButtons = [NSMutableArray array];
    _detailKind = @"liked";
    self.overrideUserInterfaceStyle = UIUserInterfaceStyleDark;
    self.view.backgroundColor = BWHex(@"0E0E0E");
    self.view.tintColor = BWHex(@"FF7184");

    UIView *content = [UIView new];
    content.backgroundColor = UIColor.clearColor;
    content.translatesAutoresizingMaskIntoConstraints = NO;
    [self.view addSubview:content];

    UIView *mini = [self buildMiniPlayer];
    UIView *tabBar = [self buildTabBar];
    _tabBarView = tabBar;

    UILayoutGuide *guide = self.view.safeAreaLayoutGuide;
    [NSLayoutConstraint activateConstraints:@[
        [content.topAnchor constraintEqualToAnchor:guide.topAnchor],
        [content.leadingAnchor constraintEqualToAnchor:guide.leadingAnchor],
        [content.trailingAnchor constraintEqualToAnchor:guide.trailingAnchor],
        [content.bottomAnchor constraintEqualToAnchor:mini.topAnchor constant:-10],
        [mini.leadingAnchor constraintEqualToAnchor:guide.leadingAnchor constant:16],
        [mini.trailingAnchor constraintEqualToAnchor:guide.trailingAnchor constant:-16],
        [mini.heightAnchor constraintEqualToConstant:60],
        [mini.bottomAnchor constraintEqualToAnchor:tabBar.topAnchor constant:-10],
        [tabBar.leadingAnchor constraintEqualToAnchor:guide.leadingAnchor constant:16],
        [tabBar.trailingAnchor constraintEqualToAnchor:guide.trailingAnchor constant:-16],
        [tabBar.bottomAnchor constraintEqualToAnchor:self.view.bottomAnchor constant:-26]
    ]];

    _homeSection = [self buildHomeSection:content];
    _searchSection = [self buildSearchSection:content];
    [self refreshSearchFilterButtons];
    [self refreshSearchSuggestions];
    _librarySection = [self buildLibrarySection:content];
    _detailSection = [self buildDetailSection:content];
    _deviceSection = [self buildDeviceSection:content];
    _settingsSection = [self buildSettingsSection:content];
    _recapSection = [self buildRecapSection:content];
    _playerSection = [self buildPlayerSection:content];
    _queueSection = [self buildQueueSection:content];
    _lyricsSection = [self buildLyricsSection:content];

    _sections = @[_homeSection, _searchSection, _librarySection, _detailSection, _deviceSection,
                  _settingsSection, _recapSection, _playerSection, _queueSection, _lyricsSection];
    for (UIView *sectionView in _sections) {
        sectionView.translatesAutoresizingMaskIntoConstraints = NO;
        BOOL overlay = sectionView == _playerSection || sectionView == _queueSection || sectionView == _lyricsSection;
        UIView *host = overlay ? self.view : content;
        if (overlay) [self.view bringSubviewToFront:sectionView];
        [NSLayoutConstraint activateConstraints:@[
            [sectionView.topAnchor constraintEqualToAnchor:host.topAnchor],
            [sectionView.leadingAnchor constraintEqualToAnchor:host.leadingAnchor],
            [sectionView.trailingAnchor constraintEqualToAnchor:host.trailingAnchor],
            [sectionView.bottomAnchor constraintEqualToAnchor:host.bottomAnchor]
        ]];
    }
    _player = [AVPlayer new];
    __weak PlayerController *weakSelf = self;
    _clock = [_player addPeriodicTimeObserverForInterval:CMTimeMake(1, 2)
        queue:dispatch_get_main_queue() usingBlock:^(CMTime time) { [weakSelf update:time]; }];
    [NSNotificationCenter.defaultCenter addObserver:self selector:@selector(ended:)
        name:AVPlayerItemDidPlayToEndTimeNotification object:nil];
    [NSNotificationCenter.defaultCenter addObserver:self selector:@selector(failed:)
        name:AVPlayerItemFailedToPlayToEndTimeNotification object:nil];
    [NSNotificationCenter.defaultCenter addObserver:self selector:@selector(interrupted:)
        name:AVAudioSessionInterruptionNotification object:nil];
    [NSNotificationCenter.defaultCenter addObserver:self selector:@selector(saveOnNotification:)
        name:UIApplicationWillTerminateNotification object:nil];
    [NSNotificationCenter.defaultCenter addObserver:self selector:@selector(saveOnNotification:)
        name:UIApplicationDidEnterBackgroundNotification object:nil];
    [self restoreSnapshot];
    [self showSection:BWSectionHome];
    [self rebuildHome];
    [self refreshDerived];
    [self refreshMoods];
    [self syncPlayControl:NO];
}

#pragma mark - Build Mini Player

- (UIView *)buildMiniPlayer {
    UIView *mini = [UIView new];
    mini.backgroundColor = BWHex(@"302429");
    mini.layer.cornerRadius = 20;
    mini.layer.masksToBounds = YES;
    mini.layer.borderWidth = 1;
    mini.layer.borderColor = [UIColor colorWithWhite:1 alpha:0.13].CGColor;
    mini.translatesAutoresizingMaskIntoConstraints = NO;
    [self.view addSubview:mini];
    UIView *miniCover = [self coverViewForSong:nil size:48];
    miniCover.layer.cornerRadius = 12;
    _miniCoverLabel = [self coverInitialLabel:miniCover];
    _miniTitle = [self makeLabel:@"Belum ada lagu"
        font:[UIFont systemFontOfSize:16 weight:UIFontWeightSemibold] color:BWHex(@"FAF8F8") lines:1];
    _miniArtist = [self makeLabel:@"Ketuk untuk memutar"
        font:[UIFont systemFontOfSize:14 weight:UIFontWeightRegular] color:BWHex(@"BDB9BC") lines:1];
    _miniTitle.adjustsFontSizeToFitWidth = YES;
    _miniTitle.minimumScaleFactor = 0.86;
    _miniArtist.adjustsFontSizeToFitWidth = YES;
    _miniArtist.minimumScaleFactor = 0.82;
    UIStackView *miniLabels = [self verticalStack:@[_miniTitle, _miniArtist] spacing:2];
    UIButton *miniOpen = [UIButton buttonWithType:UIButtonTypeCustom];
    miniOpen.accessibilityLabel = @"Buka pemutar";
    [miniOpen addTarget:self action:@selector(openPlayer) forControlEvents:UIControlEventTouchUpInside];
    miniOpen.translatesAutoresizingMaskIntoConstraints = NO;
    UIButton *miniPrev = [self iconButton:@"backward.end.fill" action:@selector(previous) accessibility:@"Sebelumnya" pointSize:18];
    _miniToggle = [self iconButton:@"play.fill" action:@selector(toggle) accessibility:@"Putar" pointSize:20];
    UIButton *miniNext = [self iconButton:@"forward.end.fill" action:@selector(next) accessibility:@"Berikutnya" pointSize:18];
    [miniPrev.widthAnchor constraintEqualToConstant:48].active = YES;
    [_miniToggle.widthAnchor constraintEqualToConstant:48].active = YES;
    [miniNext.widthAnchor constraintEqualToConstant:48].active = YES;
    UIView *progressTrack = [UIView new];
    progressTrack.backgroundColor = [UIColor colorWithWhite:1 alpha:0.15];
    progressTrack.layer.cornerRadius = 1.5;
    progressTrack.layer.masksToBounds = YES;
    progressTrack.translatesAutoresizingMaskIntoConstraints = NO;
    UIView *progressFill = [UIView new];
    progressFill.backgroundColor = BWHex(@"DC1F3A");
    progressFill.translatesAutoresizingMaskIntoConstraints = NO;
    [mini addSubview:miniCover];
    [mini addSubview:miniLabels];
    [mini addSubview:miniOpen];
    [mini addSubview:miniPrev];
    [mini addSubview:_miniToggle];
    [mini addSubview:miniNext];
    _miniPlayerView = mini;
    [mini addSubview:progressTrack];
    [progressTrack addSubview:progressFill];
    _miniProgressWidth = [progressFill.widthAnchor constraintEqualToConstant:0];
    [NSLayoutConstraint activateConstraints:@[
        [miniCover.leadingAnchor constraintEqualToAnchor:mini.leadingAnchor constant:8],
        [miniCover.centerYAnchor constraintEqualToAnchor:mini.centerYAnchor],
        [miniLabels.leadingAnchor constraintEqualToAnchor:miniCover.trailingAnchor constant:10],
        [miniLabels.centerYAnchor constraintEqualToAnchor:mini.centerYAnchor],
        [miniPrev.trailingAnchor constraintEqualToAnchor:_miniToggle.leadingAnchor constant:0],
        [miniPrev.centerYAnchor constraintEqualToAnchor:mini.centerYAnchor],
        [_miniToggle.trailingAnchor constraintEqualToAnchor:miniNext.leadingAnchor constant:0],
        [_miniToggle.centerYAnchor constraintEqualToAnchor:mini.centerYAnchor],
        [miniNext.trailingAnchor constraintEqualToAnchor:mini.trailingAnchor constant:-6],
        [miniNext.centerYAnchor constraintEqualToAnchor:mini.centerYAnchor],
        [miniLabels.trailingAnchor constraintLessThanOrEqualToAnchor:miniPrev.leadingAnchor constant:-4],
        [miniOpen.leadingAnchor constraintEqualToAnchor:mini.leadingAnchor],
        [miniOpen.topAnchor constraintEqualToAnchor:mini.topAnchor],
        [miniOpen.trailingAnchor constraintEqualToAnchor:miniLabels.trailingAnchor constant:12],
        [miniOpen.bottomAnchor constraintEqualToAnchor:mini.bottomAnchor],
        [progressTrack.leadingAnchor constraintEqualToAnchor:mini.leadingAnchor constant:20],
        [progressTrack.trailingAnchor constraintEqualToAnchor:mini.trailingAnchor constant:-20],
        [progressTrack.bottomAnchor constraintEqualToAnchor:mini.bottomAnchor constant:-4],
        [progressTrack.heightAnchor constraintEqualToConstant:2.5],
        [progressFill.leadingAnchor constraintEqualToAnchor:progressTrack.leadingAnchor],
        [progressFill.topAnchor constraintEqualToAnchor:progressTrack.topAnchor],
        [progressFill.bottomAnchor constraintEqualToAnchor:progressTrack.bottomAnchor],
        _miniProgressWidth
    ]];
    return mini;
}

#pragma mark - Build Tab Bar

- (UIView *)buildTabBar {
    // Custom bottom tab bar: Beranda / Cari / Pustaka (active #FF7184)
    UIView *tabBar = [UIView new];
    tabBar.backgroundColor = BWHex(@"252427");
    tabBar.layer.cornerRadius = 33;
    tabBar.layer.masksToBounds = YES;
    tabBar.layer.borderWidth = 1;
    tabBar.layer.borderColor = [UIColor colorWithWhite:1 alpha:0.13].CGColor;
    tabBar.translatesAutoresizingMaskIntoConstraints = NO;
    [self.view addSubview:tabBar];
    _tabHome = [self tabButton:@"Beranda" image:@"house.fill" action:@selector(showHomeTab)];
    _tabSearch = [self tabButton:@"Cari" image:@"magnifyingglass" action:@selector(showSearchTab)];
    _tabLibrary = [self tabButton:@"Pustaka" image:@"rectangle.stack" action:@selector(showLibraryTab)];
    [tabBar addSubview:_tabHome];
    [tabBar addSubview:_tabSearch];
    [tabBar addSubview:_tabLibrary];
    [NSLayoutConstraint activateConstraints:@[
        [_tabHome.leadingAnchor constraintEqualToAnchor:tabBar.leadingAnchor constant:5],
        [_tabHome.topAnchor constraintEqualToAnchor:tabBar.topAnchor constant:5],
        [_tabHome.bottomAnchor constraintEqualToAnchor:tabBar.bottomAnchor constant:-5],
        [_tabSearch.leadingAnchor constraintEqualToAnchor:_tabHome.trailingAnchor],
        [_tabSearch.topAnchor constraintEqualToAnchor:tabBar.topAnchor constant:5],
        [_tabSearch.bottomAnchor constraintEqualToAnchor:tabBar.bottomAnchor constant:-5],
        [_tabSearch.widthAnchor constraintEqualToAnchor:_tabHome.widthAnchor],
        [_tabLibrary.leadingAnchor constraintEqualToAnchor:_tabSearch.trailingAnchor],
        [_tabLibrary.topAnchor constraintEqualToAnchor:tabBar.topAnchor constant:5],
        [_tabLibrary.bottomAnchor constraintEqualToAnchor:tabBar.bottomAnchor constant:-5],
        [_tabLibrary.trailingAnchor constraintEqualToAnchor:tabBar.trailingAnchor constant:-5],
        [_tabLibrary.widthAnchor constraintEqualToAnchor:_tabHome.widthAnchor],
        [tabBar.heightAnchor constraintEqualToConstant:62]
    ]];
    return tabBar;
}

#pragma mark - Build Home

- (UIView *)buildHomeSection:(UIView *)content {
    // MARK: Beranda
    _homeSection = [UIScrollView new];
    _homeSection.backgroundColor = UIColor.clearColor;
    _homeSection.showsVerticalScrollIndicator = NO;
    _homeSection.translatesAutoresizingMaskIntoConstraints = NO;
    [content addSubview:_homeSection];
    CAGradientLayer *glow = [CAGradientLayer layer];
    glow.colors = @[
        (id)[UIColor colorWithRed:103.0/255.0 green:19.0/255.0 blue:35.0/255.0 alpha:0.48].CGColor,
        (id)[UIColor colorWithRed:65.0/255.0 green:17.0/255.0 blue:29.0/255.0 alpha:0.36].CGColor,
        (id)[UIColor colorWithRed:14.0/255.0 green:14.0/255.0 blue:14.0/255.0 alpha:0.0].CGColor];
    glow.locations = @[@0.0, @0.47, @1.0];
    glow.startPoint = CGPointMake(0.5, 0.0);
    glow.endPoint = CGPointMake(0.5, 1.0);
    glow.frame = CGRectMake(0, 0, 412, 360);
    [_homeSection.layer insertSublayer:glow atIndex:0];
    _homeGlowLayer = glow;
    UIView *brand = [self brandLogoView];
    UILabel *brandName = [self makeLabel:@"BloodWave"
        font:[UIFont systemFontOfSize:24 weight:UIFontWeightSemibold] color:BWHex(@"FAF8F8") lines:1];
    UIStackView *brandGroup = [self horizontalStack:@[brand, brandName] spacing:12];
    brandGroup.alignment = UIStackViewAlignmentCenter;
    UIButton *homeSearch = [self roundButton:@"magnifyingglass" action:@selector(showSearchTab) accessibility:@"Cari"];
    UIStackView *homeHeader = [self horizontalStack:@[brandGroup, [self spacerView], homeSearch] spacing:12];
    homeHeader.alignment = UIStackViewAlignmentCenter;
    UIScrollView *moodScroll = [UIScrollView new];
    moodScroll.showsHorizontalScrollIndicator = NO;
    moodScroll.translatesAutoresizingMaskIntoConstraints = NO;
    UIStackView *moodStack = [self horizontalStack:@[] spacing:10];
    moodStack.alignment = UIStackViewAlignmentCenter;
    [moodScroll addSubview:moodStack];
    [NSLayoutConstraint activateConstraints:@[
        [moodStack.topAnchor constraintEqualToAnchor:moodScroll.contentLayoutGuide.topAnchor],
        [moodStack.bottomAnchor constraintEqualToAnchor:moodScroll.contentLayoutGuide.bottomAnchor],
        [moodStack.leadingAnchor constraintEqualToAnchor:moodScroll.contentLayoutGuide.leadingAnchor],
        [moodStack.trailingAnchor constraintEqualToAnchor:moodScroll.contentLayoutGuide.trailingAnchor],
        [moodStack.heightAnchor constraintEqualToAnchor:moodScroll.frameLayoutGuide.heightAnchor],
        [moodScroll.heightAnchor constraintEqualToConstant:48]
    ]];
    NSArray<NSArray<NSString *> *> *moods = @[
        @[@"Semua", @""],
        @[@"Senja akustik", @"sunset"],
        @[@"Fokus", @"headphones"],
        @[@"Jazz malam", @"moon"],
        @[@"Indie lokal", @"mic"]
    ];
    NSArray<NSNumber *> *moodWidths = @[@86, @152, @102, @136, @132];
    for (NSUInteger i = 0; i < moods.count; i++) {
        UIButton *chip = [self moodChip:moods[i][0] image:(moods[i][1].length ? moods[i][1] : nil)
                                  width:moodWidths[i].doubleValue action:@selector(moodTapped:)];
        chip.tag = (NSInteger)i;
        [_moodButtons addObject:chip];
        [moodStack addArrangedSubview:chip];
    }
    UILabel *listenTitle = [self makeLabel:@"Dengarkan lagi"
        font:[UIFont systemFontOfSize:23 weight:UIFontWeightBold] color:BWHex(@"FAF8F8") lines:1];
    UIButton *queueLink = [self linkButton:@"Antrean" action:@selector(openQueue)];
    UIButton *clearHistoryLink = [self linkButton:@"Hapus" action:@selector(clearPlayHistory)];
    _listenHeader = [self horizontalStack:@[listenTitle, [self spacerView], clearHistoryLink, queueLink] spacing:8];
    ((UIStackView *)_listenHeader).alignment = UIStackViewAlignmentCenter;
    _homeCardsScroll = [UIScrollView new];
    _homeCardsScroll.showsHorizontalScrollIndicator = NO;
    _homeCardsScroll.translatesAutoresizingMaskIntoConstraints = NO;
    _homeCardsStack = [self horizontalStack:@[] spacing:13];
    _homeCardsStack.alignment = UIStackViewAlignmentTop;
    [_homeCardsScroll addSubview:_homeCardsStack];
    [NSLayoutConstraint activateConstraints:@[
        [_homeCardsStack.topAnchor constraintEqualToAnchor:_homeCardsScroll.contentLayoutGuide.topAnchor],
        [_homeCardsStack.bottomAnchor constraintEqualToAnchor:_homeCardsScroll.contentLayoutGuide.bottomAnchor],
        [_homeCardsStack.leadingAnchor constraintEqualToAnchor:_homeCardsScroll.contentLayoutGuide.leadingAnchor],
        [_homeCardsStack.trailingAnchor constraintEqualToAnchor:_homeCardsScroll.contentLayoutGuide.trailingAnchor],
        [_homeCardsStack.heightAnchor constraintEqualToAnchor:_homeCardsScroll.frameLayoutGuide.heightAnchor],
        [_homeCardsScroll.heightAnchor constraintEqualToConstant:216]
    ]];
    UILabel *quickTitleLabel = [self makeLabel:@"Pilihan cepat"
        font:[UIFont systemFontOfSize:23 weight:UIFontWeightBold] color:BWHex(@"FAF8F8") lines:1];
    UIButton *quickSearchLink = [self linkButton:@"Cari lagu" action:@selector(showSearchTab)];
    _quickHeader = [self horizontalStack:@[quickTitleLabel, [self spacerView], quickSearchLink] spacing:12];
    ((UIStackView *)_quickHeader).alignment = UIStackViewAlignmentCenter;
    _quickSourceLabel = [self makeLabel:@"Sumber: Antrean · Filter: Semua"
        font:[UIFont systemFontOfSize:13 weight:UIFontWeightRegular] color:BWHex(@"BDB9BC") lines:1];
    _quickStack = [self verticalStack:@[] spacing:6];
    _quickStack.alignment = UIStackViewAlignmentFill;
    UILabel *emptyTitle = [self makeLabel:@"Belum ada lagu"
        font:[UIFont systemFontOfSize:23 weight:UIFontWeightBold] color:BWHex(@"FAF8F8") lines:1];
    UILabel *emptyDetail = [self makeLabel:@"Cari lagu atau buka file audio untuk mulai mendengarkan."
        font:[UIFont systemFontOfSize:14 weight:UIFontWeightRegular] color:BWHex(@"BDB9BC") lines:0];
    UIButton *emptySearchButton = [self pillButton:@"Cari lagu" image:nil action:@selector(showSearchTab)
                                      background:BWHex(@"DC1F3A") foreground:BWHex(@"FAF8F8")];
    UIButton *emptyOpenButton = [self pillButton:@"Buka file" image:nil action:@selector(openAudio)
                                    background:BWHex(@"302D31") foreground:BWHex(@"FAF8F8")];
    [emptySearchButton.heightAnchor constraintEqualToConstant:48].active = YES;
    [emptyOpenButton.heightAnchor constraintEqualToConstant:48].active = YES;
    UIStackView *emptyActions = [self horizontalStack:@[emptySearchButton, emptyOpenButton] spacing:12];
    UIStackView *emptyStack = [self verticalStack:@[emptyTitle, emptyDetail, emptyActions] spacing:8];
    emptyStack.alignment = UIStackViewAlignmentLeading;
    UIView *emptyContainer = [UIView new];
    emptyContainer.translatesAutoresizingMaskIntoConstraints = NO;
    [emptyContainer addSubview:emptyStack];
    [NSLayoutConstraint activateConstraints:@[
        [emptyStack.topAnchor constraintEqualToAnchor:emptyContainer.topAnchor constant:9],
        [emptyStack.leadingAnchor constraintEqualToAnchor:emptyContainer.leadingAnchor],
        [emptyStack.trailingAnchor constraintEqualToAnchor:emptyContainer.trailingAnchor],
        [emptyStack.bottomAnchor constraintEqualToAnchor:emptyContainer.bottomAnchor]
    ]];
    _homeEmptyView = emptyContainer;
    UIStackView *homeStack = [self verticalStack:@[homeHeader, moodScroll, _listenHeader, _homeCardsScroll,
                                                   _quickHeader, _quickSourceLabel, _quickStack, _homeEmptyView] spacing:0];
    [homeStack setCustomSpacing:4 afterView:homeHeader];
    [homeStack setCustomSpacing:9 afterView:moodScroll];
    [homeStack setCustomSpacing:3 afterView:_listenHeader];
    [homeStack setCustomSpacing:18 afterView:_homeCardsScroll];
    [homeStack setCustomSpacing:3 afterView:_quickHeader];
    [homeStack setCustomSpacing:10 afterView:_quickSourceLabel];
    [_homeSection addSubview:homeStack];
    [NSLayoutConstraint activateConstraints:@[
        [homeStack.topAnchor constraintEqualToAnchor:_homeSection.contentLayoutGuide.topAnchor constant:12],
        [homeStack.bottomAnchor constraintEqualToAnchor:_homeSection.contentLayoutGuide.bottomAnchor constant:-16],
        [homeStack.leadingAnchor constraintEqualToAnchor:_homeSection.contentLayoutGuide.leadingAnchor constant:20],
        [homeStack.trailingAnchor constraintEqualToAnchor:_homeSection.frameLayoutGuide.trailingAnchor constant:-20]
    ]];
    return _homeSection;
}

#pragma mark - Build Search

- (UIButton *)filterChip:(NSString *)title index:(NSInteger)index {
    UIButtonConfiguration *cfg = [UIButtonConfiguration plainButtonConfiguration];
    cfg.attributedTitle = [[NSAttributedString alloc] initWithString:title
        attributes:@{NSFontAttributeName: [UIFont systemFontOfSize:14 weight:UIFontWeightSemibold]}];
    cfg.contentInsets = NSDirectionalEdgeInsetsMake(0, 14, 0, 14);
    cfg.baseForegroundColor = BWHex(@"FAF8F8");
    cfg.background.backgroundColor = BWHex(@"222124");
    cfg.background.cornerRadius = 18;
    cfg.background.strokeColor = [UIColor colorWithWhite:1 alpha:0.13];
    cfg.background.strokeWidth = 1;
    UIButton *button = [UIButton buttonWithConfiguration:cfg primaryAction:nil];
    button.tag = index;
    [button addTarget:self action:@selector(searchFilterTapped:) forControlEvents:UIControlEventTouchUpInside];
    button.accessibilityLabel = title;
    button.translatesAutoresizingMaskIntoConstraints = NO;
    [button.heightAnchor constraintGreaterThanOrEqualToConstant:40].active = YES;
    return button;
}

- (UIView *)buildSearchSection:(UIView *)content {
    _searchSection = [UIView new];
    _searchSection.backgroundColor = UIColor.clearColor;
    _searchSection.translatesAutoresizingMaskIntoConstraints = NO;
    [content addSubview:_searchSection];
    UILabel *searchTitle = [self makeLabel:@"Cari"
        font:[UIFont systemFontOfSize:34 weight:UIFontWeightBold] color:BWHex(@"FAF8F8") lines:1];
    UIButton *clearHistory = [self linkButton:@"Hapus riwayat" action:@selector(clearSearchHistory)];
    _clearHistoryButton = clearHistory;
    UIStackView *header = [self horizontalStack:@[searchTitle, [self spacerView], clearHistory] spacing:8];
    header.alignment = UIStackViewAlignmentCenter;
    UISearchBar *search = [UISearchBar new];
    _searchBar = search;
    search.placeholder = @"Cari lagu, artis, album, atau tautan";
    search.searchBarStyle = UISearchBarStyleMinimal;
    search.tintColor = BWHex(@"FF7184");
    search.searchTextField.backgroundColor = BWHex(@"302D31");
    search.searchTextField.textColor = BWHex(@"FAF8F8");
    search.searchTextField.tintColor = BWHex(@"FF7184");
    search.delegate = self;
    search.translatesAutoresizingMaskIntoConstraints = NO;
    NSMutableArray<UIButton *> *chips = [NSMutableArray arrayWithCapacity:_searchFilters.count];
    for (NSUInteger i = 0; i < _searchFilters.count; i++) {
        [chips addObject:[self filterChip:_searchFilters[i] index:(NSInteger)i]];
    }
    _filterButtons = chips;
    UIStackView *filterStack = [[UIStackView alloc] initWithArrangedSubviews:_filterButtons];
    filterStack.axis = UILayoutConstraintAxisHorizontal;
    filterStack.spacing = 8;
    filterStack.translatesAutoresizingMaskIntoConstraints = NO;
    UIScrollView *filterScroll = [UIScrollView new];
    filterScroll.showsHorizontalScrollIndicator = NO;
    filterScroll.translatesAutoresizingMaskIntoConstraints = NO;
    [filterScroll addSubview:filterStack];
    [NSLayoutConstraint activateConstraints:@[
        [filterStack.leadingAnchor constraintEqualToAnchor:filterScroll.contentLayoutGuide.leadingAnchor constant:20],
        [filterStack.trailingAnchor constraintEqualToAnchor:filterScroll.contentLayoutGuide.trailingAnchor constant:-20],
        [filterStack.topAnchor constraintEqualToAnchor:filterScroll.contentLayoutGuide.topAnchor],
        [filterStack.bottomAnchor constraintEqualToAnchor:filterScroll.contentLayoutGuide.bottomAnchor],
        [filterStack.heightAnchor constraintEqualToAnchor:filterScroll.frameLayoutGuide.heightAnchor],
        [filterScroll.heightAnchor constraintEqualToConstant:40]
    ]];
    _status = [self label:UIFontTextStyleSubheadline];
    _status.translatesAutoresizingMaskIntoConstraints = NO;
    _status.textColor = BWHex(@"BDB9BC");
    _status.text = @"Ketik lagu, artis, album, atau tempel tautan YouTube Music.";
    _list = [self makeTable];
    _list.keyboardDismissMode = UIScrollViewKeyboardDismissModeOnDrag;
    [_searchSection addSubview:header];
    [_searchSection addSubview:search];
    [_searchSection addSubview:filterScroll];
    [_searchSection addSubview:_status];
    [_searchSection addSubview:_list];
    [NSLayoutConstraint activateConstraints:@[
        [header.topAnchor constraintEqualToAnchor:_searchSection.topAnchor constant:12],
        [header.leadingAnchor constraintEqualToAnchor:_searchSection.leadingAnchor constant:20],
        [header.trailingAnchor constraintEqualToAnchor:_searchSection.trailingAnchor constant:-20],
        [search.topAnchor constraintEqualToAnchor:header.bottomAnchor constant:8],
        [search.leadingAnchor constraintEqualToAnchor:_searchSection.leadingAnchor constant:16],
        [search.trailingAnchor constraintEqualToAnchor:_searchSection.trailingAnchor constant:-16],
        [filterScroll.topAnchor constraintEqualToAnchor:search.bottomAnchor constant:8],
        [filterScroll.leadingAnchor constraintEqualToAnchor:_searchSection.leadingAnchor],
        [filterScroll.trailingAnchor constraintEqualToAnchor:_searchSection.trailingAnchor],
        [_status.topAnchor constraintEqualToAnchor:filterScroll.bottomAnchor constant:8],
        [_status.leadingAnchor constraintEqualToAnchor:_searchSection.leadingAnchor constant:20],
        [_status.trailingAnchor constraintEqualToAnchor:_searchSection.trailingAnchor constant:-20],
        [_list.topAnchor constraintEqualToAnchor:_status.bottomAnchor constant:8],
        [_list.leadingAnchor constraintEqualToAnchor:_searchSection.leadingAnchor],
        [_list.trailingAnchor constraintEqualToAnchor:_searchSection.trailingAnchor],
        [_list.bottomAnchor constraintEqualToAnchor:_searchSection.bottomAnchor]
    ]];
    return _searchSection;
}

#pragma mark - Build Library

- (UIView *)buildLibrarySection:(UIView *)content {
    // MARK: Pustaka
    _librarySection = [UIScrollView new];
    _librarySection.backgroundColor = UIColor.clearColor;
    _librarySection.showsVerticalScrollIndicator = NO;
    _librarySection.translatesAutoresizingMaskIntoConstraints = NO;
    [content addSubview:_librarySection];
    UILabel *libraryTitle = [self makeLabel:@"Pustaka"
        font:[UIFont systemFontOfSize:34 weight:UIFontWeightBold] color:BWHex(@"FAF8F8") lines:1];
    UIButton *librarySearch = [self roundButton:@"magnifyingglass" action:@selector(showSearchTab) accessibility:@"Cari"];
    UIStackView *libraryHeader = [self horizontalStack:@[libraryTitle, [self spacerView], librarySearch] spacing:12];
    libraryHeader.alignment = UIStackViewAlignmentCenter;
    UIView *recapCard = [UIView new];
    recapCard.backgroundColor = [BWHex(@"DC1F3A") colorWithAlphaComponent:0.55];
    recapCard.layer.cornerRadius = 16;
    recapCard.layer.masksToBounds = YES;
    recapCard.translatesAutoresizingMaskIntoConstraints = NO;
    [recapCard.heightAnchor constraintEqualToConstant:118].active = YES;
    UIView *recapSun = [UIView new];
    recapSun.backgroundColor = [BWHex(@"FF7184") colorWithAlphaComponent:0.85];
    recapSun.layer.cornerRadius = 40;
    recapSun.translatesAutoresizingMaskIntoConstraints = NO;
    UILabel *recapCardTitle = [self makeLabel:@"Rekap 2026"
        font:[UIFont systemFontOfSize:23 weight:UIFontWeightBold] color:BWHex(@"FAF8F8") lines:1];
    UILabel *recapCardDetail = [self makeLabel:@"Musikmu tahun ini"
        font:[UIFont systemFontOfSize:14 weight:UIFontWeightRegular] color:BWHex(@"FAF8F8") lines:1];
    UIStackView *recapLabels = [self verticalStack:@[recapCardTitle, recapCardDetail] spacing:4];
    UIImageView *recapChevron = [[UIImageView alloc] initWithImage:[self symbol:@"chevron.right" pointSize:16]];
    recapChevron.tintColor = BWHex(@"FAF8F8");
    recapChevron.contentMode = UIViewContentModeCenter;
    recapChevron.translatesAutoresizingMaskIntoConstraints = NO;
    UIButton *recapTap = [UIButton buttonWithType:UIButtonTypeCustom];
    recapTap.accessibilityLabel = @"Rekap 2026";
    [recapTap addTarget:self action:@selector(showRecapSection) forControlEvents:UIControlEventTouchUpInside];
    recapTap.translatesAutoresizingMaskIntoConstraints = NO;
    [recapCard addSubview:recapSun];
    [recapCard addSubview:recapLabels];
    [recapCard addSubview:recapChevron];
    [recapCard addSubview:recapTap];
    [NSLayoutConstraint activateConstraints:@[
        [recapSun.trailingAnchor constraintEqualToAnchor:recapCard.trailingAnchor constant:-24],
        [recapSun.centerYAnchor constraintEqualToAnchor:recapCard.centerYAnchor],
        [recapSun.widthAnchor constraintEqualToConstant:80],
        [recapSun.heightAnchor constraintEqualToConstant:80],
        [recapLabels.leadingAnchor constraintEqualToAnchor:recapCard.leadingAnchor constant:20],
        [recapLabels.centerYAnchor constraintEqualToAnchor:recapCard.centerYAnchor],
        [recapLabels.trailingAnchor constraintLessThanOrEqualToAnchor:recapSun.leadingAnchor constant:-12],
        [recapChevron.leadingAnchor constraintEqualToAnchor:recapCard.leadingAnchor constant:20],
        [recapChevron.topAnchor constraintEqualToAnchor:recapLabels.bottomAnchor constant:8],
        [recapChevron.widthAnchor constraintEqualToConstant:28],
        [recapChevron.heightAnchor constraintEqualToConstant:28],
        [recapTap.leadingAnchor constraintEqualToAnchor:recapCard.leadingAnchor],
        [recapTap.topAnchor constraintEqualToAnchor:recapCard.topAnchor],
        [recapTap.trailingAnchor constraintEqualToAnchor:recapCard.trailingAnchor],
        [recapTap.bottomAnchor constraintEqualToAnchor:recapCard.bottomAnchor]
    ]];
    UIView *libraryCard = [UIView new];
    libraryCard.backgroundColor = BWHex(@"222124");
    libraryCard.layer.cornerRadius = 16;
    libraryCard.layer.masksToBounds = YES;
    libraryCard.translatesAutoresizingMaskIntoConstraints = NO;
    UIStackView *libraryRows = [self verticalStack:@[
        [self libraryRowWithIcon:@"music.note" title:@"Lagu" action:@selector(openSongsDetail) detail:&_librarySongsDetail separator:YES],
        [self libraryRowWithIcon:@"heart.fill" title:@"Lagu Disukai" action:@selector(openLikedDetail) detail:&_libraryLikedDetail separator:YES],
        [self libraryRowWithIcon:@"list.bullet" title:@"Playlist" action:@selector(openPlaylistDetail) detail:&_libraryPlaylistDetail separator:YES],
        [self libraryRowWithIcon:@"arrow.down.circle.fill" title:@"Unduhan" action:@selector(openDownloadsDetail) detail:&_libraryDownloadsDetail separator:YES],
        [self libraryRowWithIcon:@"iphone" title:@"Lagu di Perangkat" action:@selector(showDeviceSection) detail:&_libraryDeviceDetail separator:YES],
        [self libraryRowWithIcon:@"clock.arrow.circlepath" title:@"Baru Diputar" action:@selector(openRecentDetail) detail:&_libraryRecentDetail separator:YES],
        [self libraryRowWithIcon:@"person.fill" title:@"Artis" action:@selector(openArtistsDetail) detail:&_libraryArtistsDetail separator:YES],
        [self libraryRowWithIcon:@"person.badge.plus" title:@"Artis Diikuti" action:@selector(openFollowedDetail) detail:&_libraryFollowedDetail separator:YES],
        [self libraryRowWithIcon:@"rectangle.stack" title:@"Album" action:@selector(openAlbumsDetail) detail:&_libraryAlbumsDetail separator:YES],
        [self libraryRowWithIcon:@"mic.fill" title:@"Podcast" action:@selector(openPodcastsDetail) detail:&_libraryPodcastDetail separator:NO]
    ] spacing:0];
    [libraryCard addSubview:libraryRows];
    [NSLayoutConstraint activateConstraints:@[
        [libraryRows.leadingAnchor constraintEqualToAnchor:libraryCard.leadingAnchor],
        [libraryRows.topAnchor constraintEqualToAnchor:libraryCard.topAnchor],
        [libraryRows.trailingAnchor constraintEqualToAnchor:libraryCard.trailingAnchor],
        [libraryRows.bottomAnchor constraintEqualToAnchor:libraryCard.bottomAnchor]
    ]];
    UIView *settingsCardView = [UIView new];
    settingsCardView.backgroundColor = BWHex(@"222124");
    settingsCardView.layer.cornerRadius = 16;
    settingsCardView.layer.masksToBounds = YES;
    settingsCardView.translatesAutoresizingMaskIntoConstraints = NO;
    UIStackView *settingsRowsStack = [self verticalStack:@[
        [self libraryRowWithIcon:@"gearshape.fill" title:@"Pengaturan" action:@selector(showSettingsSection) detail:NULL separator:NO]
    ] spacing:0];
    [settingsCardView addSubview:settingsRowsStack];
    [NSLayoutConstraint activateConstraints:@[
        [settingsRowsStack.leadingAnchor constraintEqualToAnchor:settingsCardView.leadingAnchor],
        [settingsRowsStack.topAnchor constraintEqualToAnchor:settingsCardView.topAnchor],
        [settingsRowsStack.trailingAnchor constraintEqualToAnchor:settingsCardView.trailingAnchor],
        [settingsRowsStack.bottomAnchor constraintEqualToAnchor:settingsCardView.bottomAnchor]
    ]];
    UIStackView *libraryStack = [self verticalStack:@[libraryHeader, recapCard, libraryCard, settingsCardView] spacing:16];
    [_librarySection addSubview:libraryStack];
    [NSLayoutConstraint activateConstraints:@[
        [libraryStack.topAnchor constraintEqualToAnchor:_librarySection.contentLayoutGuide.topAnchor constant:12],
        [libraryStack.bottomAnchor constraintEqualToAnchor:_librarySection.contentLayoutGuide.bottomAnchor constant:-16],
        [libraryStack.leadingAnchor constraintEqualToAnchor:_librarySection.contentLayoutGuide.leadingAnchor constant:20],
        [libraryStack.trailingAnchor constraintEqualToAnchor:_librarySection.frameLayoutGuide.trailingAnchor constant:-20]
    ]];
    return _librarySection;
}

#pragma mark - Build Detail

- (UIView *)buildDetailSection:(UIView *)content {
    // MARK: Detail generik (Baru Diputar / Lagu Disukai / Artis / Album / Playlist)
    _detailSection = [UIView new];
    _detailSection.backgroundColor = UIColor.clearColor;
    _detailSection.translatesAutoresizingMaskIntoConstraints = NO;
    [content addSubview:_detailSection];
    UILabel *detailTitleLabel = nil;
    UIStackView *detailHeader = [self headerWithBackAction:@selector(detailBack) title:@"Lagu Disukai"
                                              rightButton:nil];
    // header helper mengembalikan baris; label judulnya diambil dari baris yang diatur.
    detailTitleLabel = (UILabel *)detailHeader.arrangedSubviews[1];
    _detailTitle = detailTitleLabel;
    _detailSubtitle = [self makeLabel:@"0 lagu"
        font:[UIFont systemFontOfSize:14 weight:UIFontWeightRegular] color:BWHex(@"BDB9BC") lines:1];
    _detailSubtitle.textAlignment = NSTextAlignmentCenter;
    _detailList = [self makeTable];
    _detailEmptyLabel = [self makeLabel:@"Belum ada lagu"
        font:[UIFont systemFontOfSize:17 weight:UIFontWeightSemibold] color:BWHex(@"BDB9BC") lines:1];
    _detailEmptyLabel.textAlignment = NSTextAlignmentCenter;
    _detailActionsScroll = [UIScrollView new];
    _detailActionsScroll.showsHorizontalScrollIndicator = NO;
    _detailActionsScroll.translatesAutoresizingMaskIntoConstraints = NO;
    _detailActionStack = [self horizontalStack:@[] spacing:8];
    _detailActionStack.alignment = UIStackViewAlignmentCenter;
    [_detailActionsScroll addSubview:_detailActionStack];
    [NSLayoutConstraint activateConstraints:@[
        [_detailActionStack.topAnchor constraintEqualToAnchor:_detailActionsScroll.contentLayoutGuide.topAnchor],
        [_detailActionStack.bottomAnchor constraintEqualToAnchor:_detailActionsScroll.contentLayoutGuide.bottomAnchor],
        [_detailActionStack.leadingAnchor constraintEqualToAnchor:_detailActionsScroll.contentLayoutGuide.leadingAnchor constant:20],
        [_detailActionStack.trailingAnchor constraintEqualToAnchor:_detailActionsScroll.contentLayoutGuide.trailingAnchor constant:-20],
        [_detailActionStack.heightAnchor constraintEqualToAnchor:_detailActionsScroll.frameLayoutGuide.heightAnchor],
        [_detailActionsScroll.heightAnchor constraintEqualToConstant:48]
    ]];
    [_detailSection addSubview:detailHeader];
    [_detailSection addSubview:_detailSubtitle];
    [_detailSection addSubview:_detailActionsScroll];
    [_detailSection addSubview:_detailList];
    [_detailSection addSubview:_detailEmptyLabel];
    [NSLayoutConstraint activateConstraints:@[
        [detailHeader.topAnchor constraintEqualToAnchor:_detailSection.topAnchor constant:12],
        [detailHeader.leadingAnchor constraintEqualToAnchor:_detailSection.leadingAnchor constant:20],
        [detailHeader.trailingAnchor constraintEqualToAnchor:_detailSection.trailingAnchor constant:-20],
        [_detailSubtitle.topAnchor constraintEqualToAnchor:detailHeader.bottomAnchor constant:8],
        [_detailSubtitle.leadingAnchor constraintEqualToAnchor:_detailSection.leadingAnchor constant:20],
        [_detailSubtitle.trailingAnchor constraintEqualToAnchor:_detailSection.trailingAnchor constant:-20],
        [_detailActionsScroll.topAnchor constraintEqualToAnchor:_detailSubtitle.bottomAnchor constant:8],
        [_detailActionsScroll.leadingAnchor constraintEqualToAnchor:_detailSection.leadingAnchor],
        [_detailActionsScroll.trailingAnchor constraintEqualToAnchor:_detailSection.trailingAnchor],
        [_detailList.topAnchor constraintEqualToAnchor:_detailActionsScroll.bottomAnchor constant:8],
        [_detailList.leadingAnchor constraintEqualToAnchor:_detailSection.leadingAnchor],
        [_detailList.trailingAnchor constraintEqualToAnchor:_detailSection.trailingAnchor],
        [_detailList.bottomAnchor constraintEqualToAnchor:_detailSection.bottomAnchor],
        [_detailEmptyLabel.centerXAnchor constraintEqualToAnchor:_detailSection.centerXAnchor],
        [_detailEmptyLabel.centerYAnchor constraintEqualToAnchor:_detailSection.centerYAnchor],
        [_detailEmptyLabel.leadingAnchor constraintGreaterThanOrEqualToAnchor:_detailSection.leadingAnchor constant:20],
        [_detailEmptyLabel.trailingAnchor constraintLessThanOrEqualToAnchor:_detailSection.trailingAnchor constant:-20]
    ]];
    return _detailSection;
}

#pragma mark - Build Device

- (UIView *)buildDeviceSection:(UIView *)content {
    // MARK: Lagu di Perangkat
    _deviceSection = [UIView new];
    _deviceSection.backgroundColor = UIColor.clearColor;
    _deviceSection.translatesAutoresizingMaskIntoConstraints = NO;
    [content addSubview:_deviceSection];
    UIButton *deviceSearch = [self roundButton:@"magnifyingglass" action:@selector(showSearchTab) accessibility:@"Cari"];
    UIStackView *deviceHeader = [self headerWithBackAction:@selector(backToLibrary) title:@"Lagu di Perangkat"
                                             rightButton:deviceSearch];
    UILabel *fileTitle = [self makeLabel:@"File audio"
        font:[UIFont systemFontOfSize:23 weight:UIFontWeightBold] color:BWHex(@"FAF8F8") lines:1];
    UILabel *fileDetail = [self makeLabel:@"Pilih file MP3, M4A, atau WAV."
        font:[UIFont systemFontOfSize:14 weight:UIFontWeightRegular] color:BWHex(@"BDB9BC") lines:1];
    UIButton *openFileButton = [self pillButton:@"Buka file" image:@"folder" action:@selector(openAudio)
                                   background:BWHex(@"222124") foreground:BWHex(@"FAF8F8")];
    UIButton *rescanButton = [self pillButton:@"Pindai ulang" image:nil action:@selector(rescanDeviceFiles)
                                  background:BWHex(@"222124") foreground:BWHex(@"FAF8F8")];
    UILabel *deviceTitle = [self makeLabel:@"Di perangkat ini"
        font:[UIFont systemFontOfSize:20 weight:UIFontWeightBold] color:BWHex(@"FAF8F8") lines:1];
    _deviceCountLabel = [self makeLabel:@"0 lagu"
        font:[UIFont systemFontOfSize:14 weight:UIFontWeightRegular] color:BWHex(@"BDB9BC") lines:1];
    _deviceCountLabel.textAlignment = NSTextAlignmentRight;
    UIStackView *deviceCountRow = [self horizontalStack:@[deviceTitle, [self spacerView], _deviceCountLabel] spacing:12];
    deviceCountRow.alignment = UIStackViewAlignmentCenter;
    _deviceList = [self makeTable];
    _deviceEmptyLabel = [self makeLabel:@"Belum ada lagu di perangkat ini"
        font:[UIFont systemFontOfSize:17 weight:UIFontWeightSemibold] color:BWHex(@"BDB9BC") lines:1];
    _deviceEmptyLabel.textAlignment = NSTextAlignmentCenter;
    [_deviceSection addSubview:deviceHeader];
    [_deviceSection addSubview:fileTitle];
    [_deviceSection addSubview:fileDetail];
    [_deviceSection addSubview:openFileButton];
    [_deviceSection addSubview:rescanButton];
    [_deviceSection addSubview:deviceCountRow];
    [_deviceSection addSubview:_deviceList];
    [_deviceSection addSubview:_deviceEmptyLabel];
    [NSLayoutConstraint activateConstraints:@[
        [deviceHeader.topAnchor constraintEqualToAnchor:_deviceSection.topAnchor constant:12],
        [deviceHeader.leadingAnchor constraintEqualToAnchor:_deviceSection.leadingAnchor constant:20],
        [deviceHeader.trailingAnchor constraintEqualToAnchor:_deviceSection.trailingAnchor constant:-20],
        [fileTitle.topAnchor constraintEqualToAnchor:deviceHeader.bottomAnchor constant:20],
        [fileTitle.leadingAnchor constraintEqualToAnchor:_deviceSection.leadingAnchor constant:20],
        [fileTitle.trailingAnchor constraintEqualToAnchor:_deviceSection.trailingAnchor constant:-20],
        [fileDetail.topAnchor constraintEqualToAnchor:fileTitle.bottomAnchor constant:6],
        [fileDetail.leadingAnchor constraintEqualToAnchor:_deviceSection.leadingAnchor constant:20],
        [fileDetail.trailingAnchor constraintEqualToAnchor:_deviceSection.trailingAnchor constant:-20],
        [openFileButton.topAnchor constraintEqualToAnchor:fileDetail.bottomAnchor constant:12],
        [openFileButton.leadingAnchor constraintEqualToAnchor:_deviceSection.leadingAnchor constant:20],
        [rescanButton.leadingAnchor constraintEqualToAnchor:openFileButton.trailingAnchor constant:8],
        [rescanButton.centerYAnchor constraintEqualToAnchor:openFileButton.centerYAnchor],
        [deviceCountRow.topAnchor constraintEqualToAnchor:openFileButton.bottomAnchor constant:20],
        [deviceCountRow.leadingAnchor constraintEqualToAnchor:_deviceSection.leadingAnchor constant:20],
        [deviceCountRow.trailingAnchor constraintEqualToAnchor:_deviceSection.trailingAnchor constant:-20],
        [_deviceList.topAnchor constraintEqualToAnchor:deviceCountRow.bottomAnchor constant:8],
        [_deviceList.leadingAnchor constraintEqualToAnchor:_deviceSection.leadingAnchor],
        [_deviceList.trailingAnchor constraintEqualToAnchor:_deviceSection.trailingAnchor],
        [_deviceList.bottomAnchor constraintEqualToAnchor:_deviceSection.bottomAnchor],
        [_deviceEmptyLabel.centerXAnchor constraintEqualToAnchor:_deviceSection.centerXAnchor],
        [_deviceEmptyLabel.centerYAnchor constraintEqualToAnchor:_deviceSection.centerYAnchor],
        [_deviceEmptyLabel.leadingAnchor constraintGreaterThanOrEqualToAnchor:_deviceSection.leadingAnchor constant:20],
        [_deviceEmptyLabel.trailingAnchor constraintLessThanOrEqualToAnchor:_deviceSection.trailingAnchor constant:-20]
    ]];
    return _deviceSection;
}

#pragma mark - Build Settings

- (UIView *)buildSettingsSection:(UIView *)content {
    // MARK: Pengaturan
    _settingsSection = [UIScrollView new];
    _settingsSection.backgroundColor = UIColor.clearColor;
    _settingsSection.showsVerticalScrollIndicator = NO;
    _settingsSection.translatesAutoresizingMaskIntoConstraints = NO;
    [content addSubview:_settingsSection];
    UIStackView *settingsHeader = [self headerWithBackAction:@selector(backToLibrary) title:@"Pengaturan" rightButton:nil];
    UILabel *playbackGroup = [self makeLabel:@"Pemutaran"
        font:[UIFont systemFontOfSize:17 weight:UIFontWeightBold] color:BWHex(@"FAF8F8") lines:1];
    UIView *playbackCard = [self settingsCard:@[
        [self settingsRowWithIcon:@"play.fill" title:@"Putar otomatis" on:YES value:nil separator:YES],
        [self settingsRowWithIcon:@"waveform" title:@"Samakan volume" on:YES value:nil separator:YES],
        [self settingsRowWithIcon:@"arrow.left.arrow.right" title:@"Transisi lagu" on:NO value:nil separator:NO]
    ]];
    UILabel *appearanceGroup = [self makeLabel:@"Tampilan"
        font:[UIFont systemFontOfSize:17 weight:UIFontWeightBold] color:BWHex(@"FAF8F8") lines:1];
    UIView *appearanceCard = [self settingsCard:@[
        [self settingsRowWithIcon:@"moon.fill" title:@"Tema" on:NO value:@"Gelap" separator:YES],
        [self settingsRowWithIcon:@"textformat.size" title:@"Lirik besar" on:NO value:nil separator:NO]
    ]];
    UILabel *privacyGroup = [self makeLabel:@"Privasi"
        font:[UIFont systemFontOfSize:17 weight:UIFontWeightBold] color:BWHex(@"FAF8F8") lines:1];
    UIView *privacyCard = [self settingsCard:@[
        [self settingsRowWithIcon:@"clock.arrow.circlepath" title:@"Simpan riwayat" on:YES value:nil separator:YES],
        [self settingsRowWithIcon:@"chart.bar.fill" title:@"Rekap tahunan" on:YES value:nil separator:NO]
    ]];
    UIStackView *settingsStack = [self verticalStack:@[settingsHeader, playbackGroup, playbackCard,
                                                       appearanceGroup, appearanceCard, privacyGroup, privacyCard] spacing:12];
    [_settingsSection addSubview:settingsStack];
    [NSLayoutConstraint activateConstraints:@[
        [settingsStack.topAnchor constraintEqualToAnchor:_settingsSection.contentLayoutGuide.topAnchor constant:12],
        [settingsStack.bottomAnchor constraintEqualToAnchor:_settingsSection.contentLayoutGuide.bottomAnchor constant:-16],
        [settingsStack.leadingAnchor constraintEqualToAnchor:_settingsSection.contentLayoutGuide.leadingAnchor constant:20],
        [settingsStack.trailingAnchor constraintEqualToAnchor:_settingsSection.frameLayoutGuide.trailingAnchor constant:-20]
    ]];
    return _settingsSection;
}

#pragma mark - Build Recap

- (UIView *)buildRecapSection:(UIView *)content {
    // MARK: Rekap 2026
    _recapSection = [UIView new];
    _recapSection.backgroundColor = UIColor.clearColor;
    _recapSection.translatesAutoresizingMaskIntoConstraints = NO;
    [content addSubview:_recapSection];
    UIStackView *recapHeader = [self headerWithBackAction:@selector(backToLibrary) title:@"Rekap 2026" rightButton:nil];
    _recapLabel = [self makeLabel:@"0"
        font:[UIFont systemFontOfSize:40 weight:UIFontWeightBold] color:BWHex(@"FAF8F8") lines:1];
    _recapDetailLabel = [self makeLabel:@"Belum ada lagu"
        font:[UIFont systemFontOfSize:16 weight:UIFontWeightRegular] color:BWHex(@"BDB9BC") lines:0];
    [_recapSection addSubview:recapHeader];
    [_recapSection addSubview:_recapLabel];
    [_recapSection addSubview:_recapDetailLabel];
    [NSLayoutConstraint activateConstraints:@[
        [recapHeader.topAnchor constraintEqualToAnchor:_recapSection.topAnchor constant:12],
        [recapHeader.leadingAnchor constraintEqualToAnchor:_recapSection.leadingAnchor constant:20],
        [recapHeader.trailingAnchor constraintEqualToAnchor:_recapSection.trailingAnchor constant:-20],
        [_recapLabel.topAnchor constraintEqualToAnchor:recapHeader.bottomAnchor constant:24],
        [_recapLabel.leadingAnchor constraintEqualToAnchor:_recapSection.leadingAnchor constant:20],
        [_recapLabel.trailingAnchor constraintEqualToAnchor:_recapSection.trailingAnchor constant:-20],
        [_recapDetailLabel.topAnchor constraintEqualToAnchor:_recapLabel.bottomAnchor constant:8],
        [_recapDetailLabel.leadingAnchor constraintEqualToAnchor:_recapSection.leadingAnchor constant:20],
        [_recapDetailLabel.trailingAnchor constraintEqualToAnchor:_recapSection.trailingAnchor constant:-20]
    ]];
    return _recapSection;
}

#pragma mark - Build Player

- (UIScrollView *)buildPlayerSection:(UIView *)content {
    _playerSection = [UIScrollView new];
    _playerSection.contentInsetAdjustmentBehavior = UIScrollViewContentInsetAdjustmentAlways;
    _playerSection.showsVerticalScrollIndicator = NO;
    _playerSection.backgroundColor = BWHex(@"210F16");
    _playerSection.translatesAutoresizingMaskIntoConstraints = NO;
    [self.view addSubview:_playerSection];
    CAGradientLayer *grad = [CAGradientLayer layer];
    grad.colors = @[(id)BWHex(@"721F42").CGColor, (id)BWHex(@"401221").CGColor,
                    (id)BWHex(@"210F16").CGColor, (id)BWHex(@"0E0E0E").CGColor];
    grad.locations = @[@0.0, @0.333, @0.667, @1.0];
    [_playerSection.layer insertSublayer:grad atIndex:0];
    _playerGradient = grad;
    UILayoutGuide *safe = _playerSection.contentLayoutGuide;
    [safe.widthAnchor constraintEqualToAnchor:_playerSection.frameLayoutGuide.widthAnchor].active = YES;

    UIView *handle = [UIView new];
    handle.backgroundColor = [UIColor colorWithWhite:1 alpha:0.85];
    handle.layer.cornerRadius = 2.5;
    handle.translatesAutoresizingMaskIntoConstraints = NO;
    [_playerSection addSubview:handle];
    [NSLayoutConstraint activateConstraints:@[
        [handle.topAnchor constraintEqualToAnchor:safe.topAnchor constant:13],
        [handle.centerXAnchor constraintEqualToAnchor:_playerSection.centerXAnchor],
        [handle.widthAnchor constraintEqualToConstant:48],
        [handle.heightAnchor constraintEqualToConstant:5]
    ]];

    UIButton *down = [self roundButton:@"chevron.down" action:@selector(closePlayer) accessibility:@"Tutup pemutar"];
    UIButton *lyrics = [self roundButton:@"text.bubble" action:@selector(openLyrics) accessibility:@"Lirik"];
    UIButton *queue = [self roundButton:@"list.bullet" action:@selector(openQueue) accessibility:@"Antrean"];
    UILabel *heading = [self makeLabel:@"Pemutar" font:[UIFont systemFontOfSize:17 weight:UIFontWeightSemibold]
                                color:BWHex(@"FAF8F8") lines:1];
    [_playerSection addSubview:down];
    [_playerSection addSubview:lyrics];
    [_playerSection addSubview:queue];
    [_playerSection addSubview:heading];
    [NSLayoutConstraint activateConstraints:@[
        [down.topAnchor constraintEqualToAnchor:safe.topAnchor constant:23],
        [down.leadingAnchor constraintEqualToAnchor:_playerSection.leadingAnchor constant:17],
        [heading.centerYAnchor constraintEqualToAnchor:down.centerYAnchor],
        [heading.centerXAnchor constraintEqualToAnchor:_playerSection.centerXAnchor],
        [queue.topAnchor constraintEqualToAnchor:down.topAnchor],
        [queue.trailingAnchor constraintEqualToAnchor:_playerSection.trailingAnchor constant:-17],
        [lyrics.trailingAnchor constraintEqualToAnchor:queue.leadingAnchor constant:-8],
        [lyrics.centerYAnchor constraintEqualToAnchor:down.centerYAnchor]
    ]];

    UIView *playerCover = [self coverViewForSong:nil size:0];
    playerCover.backgroundColor = BWHex(@"0E0E0E");
    playerCover.layer.cornerRadius = 22;
    _playerCoverLabel = [self coverInitialLabel:playerCover];
    _playerCoverLabel.font = [UIFont systemFontOfSize:56 weight:UIFontWeightBold];
    [_playerSection addSubview:playerCover];
    NSLayoutConstraint *coverWidth = [playerCover.widthAnchor constraintEqualToAnchor:safe.widthAnchor constant:-60];
    coverWidth.priority = UILayoutPriorityDefaultHigh;
    [NSLayoutConstraint activateConstraints:@[
        [playerCover.topAnchor constraintEqualToAnchor:safe.topAnchor constant:85],
        [playerCover.centerXAnchor constraintEqualToAnchor:safe.centerXAnchor],
        coverWidth,
        [playerCover.widthAnchor constraintLessThanOrEqualToConstant:332],
        [playerCover.heightAnchor constraintEqualToAnchor:playerCover.widthAnchor]
    ]];

    UIView *titleRow = [UIView new];
    titleRow.translatesAutoresizingMaskIntoConstraints = NO;
    [_playerSection addSubview:titleRow];
    _titleLabel = [self makeLabel:@"Belum ada lagu"
        font:[UIFont systemFontOfSize:24 weight:UIFontWeightBold] color:BWHex(@"FAF8F8") lines:1];
    _playerStatus = [self makeLabel:@""
        font:[UIFont systemFontOfSize:14 weight:UIFontWeightMedium] color:BWHex(@"FF7184") lines:1];
    UIImageView *wave = [[UIImageView alloc] initWithImage:
        [self symbol:@"waveform" pointSize:16 weight:UIImageSymbolWeightSemibold]];
    wave.tintColor = BWHex(@"DC1F3A");
    wave.contentMode = UIViewContentModeScaleAspectFit;
    wave.translatesAutoresizingMaskIntoConstraints = NO;
    UIStackView *statusStack = [self horizontalStack:@[wave, _playerStatus] spacing:6];
    statusStack.alignment = UIStackViewAlignmentCenter;
    [titleRow addSubview:_titleLabel];
    [titleRow addSubview:statusStack];
    [NSLayoutConstraint activateConstraints:@[
        [titleRow.topAnchor constraintEqualToAnchor:playerCover.bottomAnchor constant:21],
        [titleRow.leadingAnchor constraintEqualToAnchor:_playerSection.leadingAnchor constant:27],
        [titleRow.trailingAnchor constraintEqualToAnchor:_playerSection.trailingAnchor constant:-27],
        [titleRow.heightAnchor constraintEqualToConstant:30],
        [_titleLabel.leadingAnchor constraintEqualToAnchor:titleRow.leadingAnchor],
        [_titleLabel.centerYAnchor constraintEqualToAnchor:titleRow.centerYAnchor],
        [_titleLabel.trailingAnchor constraintLessThanOrEqualToAnchor:statusStack.leadingAnchor constant:-8],
        [statusStack.trailingAnchor constraintEqualToAnchor:titleRow.trailingAnchor],
        [statusStack.centerYAnchor constraintEqualToAnchor:titleRow.centerYAnchor],
        [wave.widthAnchor constraintEqualToConstant:18],
        [wave.heightAnchor constraintEqualToConstant:18]
    ]];
    _playerArtist = [self makeLabel:@""
        font:[UIFont systemFontOfSize:16 weight:UIFontWeightRegular] color:BWHex(@"E7D6DA") lines:1];
    [_playerSection addSubview:_playerArtist];
    [NSLayoutConstraint activateConstraints:@[
        [_playerArtist.topAnchor constraintEqualToAnchor:titleRow.bottomAnchor constant:3],
        [_playerArtist.leadingAnchor constraintEqualToAnchor:_playerSection.leadingAnchor constant:27],
        [_playerArtist.trailingAnchor constraintEqualToAnchor:_playerSection.trailingAnchor constant:-27]
    ]];

    _position = [UISlider new];
    _position.enabled = NO;
    _position.accessibilityLabel = @"Posisi lagu";
    _position.continuous = NO;
    _position.minimumTrackTintColor = BWHex(@"DC1F3A");
    _position.maximumTrackTintColor = BWHex(@"524B4F");
    _position.tintColor = BWHex(@"DC1F3A");
    _position.translatesAutoresizingMaskIntoConstraints = NO;
    [_position addTarget:self action:@selector(seek) forControlEvents:UIControlEventValueChanged];
    [_playerSection addSubview:_position];
    [NSLayoutConstraint activateConstraints:@[
        [_position.topAnchor constraintEqualToAnchor:_playerArtist.bottomAnchor constant:20],
        [_position.leadingAnchor constraintEqualToAnchor:_playerSection.leadingAnchor constant:27],
        [_position.trailingAnchor constraintEqualToAnchor:_playerSection.trailingAnchor constant:-27],
        [_position.heightAnchor constraintEqualToConstant:28]
    ]];
    _elapsedLabel = [self makeLabel:@"0:00"
        font:[UIFont systemFontOfSize:13 weight:UIFontWeightMedium] color:BWHex(@"E3D6DA") lines:1];
    _durationLabel = [self makeLabel:@"0:00"
        font:[UIFont systemFontOfSize:13 weight:UIFontWeightMedium] color:BWHex(@"E3D6DA") lines:1];
    _durationLabel.textAlignment = NSTextAlignmentRight;
    [_playerSection addSubview:_elapsedLabel];
    [_playerSection addSubview:_durationLabel];
    [NSLayoutConstraint activateConstraints:@[
        [_elapsedLabel.topAnchor constraintEqualToAnchor:_position.bottomAnchor constant:-2],
        [_elapsedLabel.leadingAnchor constraintEqualToAnchor:_playerSection.leadingAnchor constant:27],
        [_durationLabel.topAnchor constraintEqualToAnchor:_elapsedLabel.topAnchor],
        [_durationLabel.trailingAnchor constraintEqualToAnchor:_playerSection.trailingAnchor constant:-27]
    ]];

    UIButton *prevButton = [self iconButton:@"backward.end.fill" action:@selector(previous) accessibility:@"Sebelumnya" pointSize:20];
    UIButton *backButton = [self iconButton:@"gobackward.10" action:@selector(back10) accessibility:@"Mundur 10 detik" pointSize:22];
    _toggle = [UIButton buttonWithType:UIButtonTypeSystem];
    [_toggle setImage:[self symbol:@"play.fill" pointSize:24 weight:UIImageSymbolWeightBold] forState:UIControlStateNormal];
    _toggle.tintColor = BWHex(@"FAF8F8");
    _toggle.backgroundColor = BWHex(@"DC1F3A");
    _toggle.layer.cornerRadius = 33;
    _toggle.layer.masksToBounds = YES;
    _toggle.accessibilityLabel = @"Putar";
    [_toggle addTarget:self action:@selector(toggle) forControlEvents:UIControlEventTouchUpInside];
    _toggle.translatesAutoresizingMaskIntoConstraints = NO;
    [_toggle.widthAnchor constraintEqualToConstant:66].active = YES;
    [_toggle.heightAnchor constraintEqualToConstant:66].active = YES;
    UIButton *forwardButton = [self iconButton:@"goforward.10" action:@selector(forward10) accessibility:@"Maju 10 detik" pointSize:22];
    UIButton *nextButton = [self iconButton:@"forward.end.fill" action:@selector(next) accessibility:@"Berikutnya" pointSize:20];
    [prevButton.widthAnchor constraintEqualToConstant:48].active = YES;
    [backButton.widthAnchor constraintEqualToConstant:48].active = YES;
    [forwardButton.widthAnchor constraintEqualToConstant:48].active = YES;
    [nextButton.widthAnchor constraintEqualToConstant:48].active = YES;
    UIStackView *controls = [self horizontalStack:@[prevButton, backButton, _toggle, forwardButton, nextButton] spacing:0];
    controls.alignment = UIStackViewAlignmentCenter;
    controls.distribution = UIStackViewDistributionEqualSpacing;
    __weak PlayerController *owner = self;
    _waveControls = [[WaveControls alloc] initWithFallback:controls action:^(NSInteger action) {
        PlayerController *player = owner;
        if (!player || player->_section != BWSectionPlayer) return;
        switch (action) {
            case 1: [player previous]; break;
            case 2: [player back10]; break;
            case 3: [player toggle]; break;
            case 4: [player forward10]; break;
            case 5: [player next]; break;
        }
    }];
    [self addChildViewController:_waveControls];
    UIView *transport = _waveControls.view;
    transport.translatesAutoresizingMaskIntoConstraints = NO;
    [_playerSection addSubview:transport];
    [NSLayoutConstraint activateConstraints:@[
        [transport.topAnchor constraintEqualToAnchor:_elapsedLabel.bottomAnchor constant:16],
        [transport.leadingAnchor constraintEqualToAnchor:safe.leadingAnchor constant:24],
        [transport.trailingAnchor constraintEqualToAnchor:safe.trailingAnchor constant:-24],
        [transport.heightAnchor constraintEqualToConstant:66]
    ]];
    [_waveControls didMoveToParentViewController:self];

    _shuffleButton = [self iconButton:@"shuffle" action:@selector(toggleShuffle:) accessibility:@"Acak mati" pointSize:21];
    _repeatButton = [self iconButton:@"repeat" action:@selector(repeat:) accessibility:@"Ulangi mati" pointSize:21];
    UIStackView *modes = [self horizontalStack:@[_shuffleButton, _repeatButton] spacing:12];
    for (UIButton *button in @[_shuffleButton, _repeatButton]) {
        button.tintColor = BWHex(@"BDB9BC");
        button.backgroundColor = BWHex(@"302D31");
        button.layer.cornerRadius = 24;
        [button.widthAnchor constraintEqualToConstant:96].active = YES;
    }
    [_playerSection addSubview:modes];
    [NSLayoutConstraint activateConstraints:@[
        [modes.topAnchor constraintEqualToAnchor:transport.bottomAnchor constant:8],
        [modes.centerXAnchor constraintEqualToAnchor:safe.centerXAnchor],
        [modes.heightAnchor constraintEqualToConstant:48]
    ]];

    UIView *nextCard = [UIView new];
    nextCard.backgroundColor = BWHex(@"222124");
    nextCard.layer.cornerRadius = 20;
    nextCard.layer.masksToBounds = YES;
    nextCard.translatesAutoresizingMaskIntoConstraints = NO;
    [_playerSection addSubview:nextCard];
    [NSLayoutConstraint activateConstraints:@[
        [nextCard.topAnchor constraintEqualToAnchor:modes.bottomAnchor constant:12],
        [nextCard.bottomAnchor constraintEqualToAnchor:safe.bottomAnchor constant:-16],
        [nextCard.leadingAnchor constraintEqualToAnchor:_playerSection.leadingAnchor constant:15],
        [nextCard.trailingAnchor constraintEqualToAnchor:_playerSection.trailingAnchor constant:-15],
        [nextCard.heightAnchor constraintEqualToConstant:106]
    ]];
    UILabel *nextHeading = [self makeLabel:@"Berikutnya"
        font:[UIFont systemFontOfSize:18 weight:UIFontWeightSemibold] color:BWHex(@"FAF8F8") lines:1];
    [nextCard addSubview:nextHeading];
    UIButton *nextChevron = [self iconButton:@"chevron.up" action:@selector(openQueue) accessibility:@"Buka antrean" pointSize:18];
    [nextCard addSubview:nextChevron];
    [NSLayoutConstraint activateConstraints:@[
        [nextHeading.topAnchor constraintEqualToAnchor:nextCard.topAnchor constant:11],
        [nextHeading.leadingAnchor constraintEqualToAnchor:nextCard.leadingAnchor constant:15],
        [nextChevron.topAnchor constraintEqualToAnchor:nextCard.topAnchor constant:0],
        [nextChevron.trailingAnchor constraintEqualToAnchor:nextCard.trailingAnchor constant:-14]
    ]];
    UIView *nextRow = [UIView new];
    nextRow.translatesAutoresizingMaskIntoConstraints = NO;
    [nextCard addSubview:nextRow];
    [NSLayoutConstraint activateConstraints:@[
        [nextRow.topAnchor constraintEqualToAnchor:nextCard.topAnchor constant:39],
        [nextRow.leadingAnchor constraintEqualToAnchor:nextCard.leadingAnchor constant:15],
        [nextRow.trailingAnchor constraintEqualToAnchor:nextCard.trailingAnchor constant:-15],
        [nextRow.heightAnchor constraintEqualToConstant:60]
    ]];
    _nextNumberLabel = [self makeLabel:@""
        font:[UIFont systemFontOfSize:13 weight:UIFontWeightMedium] color:BWHex(@"AAA5A9") lines:1];
    _nextCoverView = [self coverViewForSong:nil size:48];
    _nextCoverView.layer.cornerRadius = 12;
    _nextCoverLabel = [self coverInitialLabel:_nextCoverView];
    _nextLabel = [self makeLabel:@"Tidak ada lagu berikutnya"
        font:[UIFont systemFontOfSize:16 weight:UIFontWeightMedium] color:BWHex(@"FAF8F8") lines:2];
    _nextDurationLabel = [self makeLabel:@""
        font:[UIFont systemFontOfSize:13 weight:UIFontWeightMedium] color:BWHex(@"BDB9BC") lines:1];
    _nextDurationLabel.textAlignment = NSTextAlignmentRight;
    UIButton *nextTap = [UIButton buttonWithType:UIButtonTypeCustom];
    nextTap.accessibilityLabel = @"Buka antrean";
    [nextTap addTarget:self action:@selector(openQueue) forControlEvents:UIControlEventTouchUpInside];
    nextTap.translatesAutoresizingMaskIntoConstraints = NO;
    [nextRow addSubview:_nextNumberLabel];
    [nextRow addSubview:_nextCoverView];
    [nextRow addSubview:_nextLabel];
    [nextRow addSubview:_nextDurationLabel];
    [nextCard addSubview:nextTap];
    [NSLayoutConstraint activateConstraints:@[
        [_nextNumberLabel.leadingAnchor constraintEqualToAnchor:nextRow.leadingAnchor],
        [_nextNumberLabel.centerYAnchor constraintEqualToAnchor:nextRow.centerYAnchor],
        [_nextNumberLabel.widthAnchor constraintEqualToConstant:26],
        [_nextCoverView.leadingAnchor constraintEqualToAnchor:nextRow.leadingAnchor constant:26],
        [_nextCoverView.centerYAnchor constraintEqualToAnchor:nextRow.centerYAnchor],
        [_nextLabel.leadingAnchor constraintEqualToAnchor:_nextCoverView.trailingAnchor constant:11],
        [_nextLabel.centerYAnchor constraintEqualToAnchor:nextRow.centerYAnchor],
        [_nextLabel.trailingAnchor constraintLessThanOrEqualToAnchor:_nextDurationLabel.leadingAnchor constant:-6],
        [_nextDurationLabel.trailingAnchor constraintEqualToAnchor:nextRow.trailingAnchor],
        [_nextDurationLabel.centerYAnchor constraintEqualToAnchor:nextRow.centerYAnchor],
        [_nextDurationLabel.widthAnchor constraintEqualToConstant:48],
        [nextTap.leadingAnchor constraintEqualToAnchor:nextCard.leadingAnchor],
        [nextTap.topAnchor constraintEqualToAnchor:nextCard.topAnchor],
        [nextTap.trailingAnchor constraintEqualToAnchor:nextCard.trailingAnchor],
        [nextTap.bottomAnchor constraintEqualToAnchor:nextCard.bottomAnchor]
    ]];
    return _playerSection;
}

#pragma mark - Build Queue

- (UIView *)buildQueueSection:(UIView *)content {
    _queueSection = [UIView new];
    _queueSection.backgroundColor = BWHex(@"210F16");
    _queueSection.translatesAutoresizingMaskIntoConstraints = NO;
    [self.view addSubview:_queueSection];
    CAGradientLayer *grad = [CAGradientLayer layer];
    grad.colors = @[(id)BWHex(@"721F42").CGColor, (id)BWHex(@"401221").CGColor,
                    (id)BWHex(@"210F16").CGColor, (id)BWHex(@"0E0E0E").CGColor];
    grad.locations = @[@0.0, @0.333, @0.667, @1.0];
    [_queueSection.layer insertSublayer:grad atIndex:0];
    _queueGradient = grad;
    UILayoutGuide *safe = _queueSection.safeAreaLayoutGuide;

    UIView *handle = [UIView new];
    handle.backgroundColor = [UIColor colorWithWhite:1 alpha:0.85];
    handle.layer.cornerRadius = 2.5;
    handle.translatesAutoresizingMaskIntoConstraints = NO;
    [_queueSection addSubview:handle];
    [NSLayoutConstraint activateConstraints:@[
        [handle.topAnchor constraintEqualToAnchor:safe.topAnchor constant:13],
        [handle.centerXAnchor constraintEqualToAnchor:_queueSection.centerXAnchor],
        [handle.widthAnchor constraintEqualToConstant:48],
        [handle.heightAnchor constraintEqualToConstant:5]
    ]];
    UIButton *down = [self roundButton:@"chevron.down" action:@selector(closeQueue) accessibility:@"Tutup antrean"];
    UILabel *heading = [self makeLabel:@"Antrean" font:[UIFont systemFontOfSize:17 weight:UIFontWeightSemibold]
                                color:BWHex(@"FAF8F8") lines:1];
    UIButton *activeQueue = [self roundButton:@"list.bullet" action:@selector(closeQueue) accessibility:@"Antrean"];
    activeQueue.backgroundColor = BWHex(@"DC1F3A");
    activeQueue.layer.borderWidth = 0;
    activeQueue.tintColor = BWHex(@"FAF8F8");
    [_queueSection addSubview:down];
    [_queueSection addSubview:heading];
    [_queueSection addSubview:activeQueue];
    [NSLayoutConstraint activateConstraints:@[
        [down.topAnchor constraintEqualToAnchor:safe.topAnchor constant:23],
        [down.leadingAnchor constraintEqualToAnchor:_queueSection.leadingAnchor constant:17],
        [heading.centerYAnchor constraintEqualToAnchor:down.centerYAnchor],
        [heading.centerXAnchor constraintEqualToAnchor:_queueSection.centerXAnchor],
        [activeQueue.topAnchor constraintEqualToAnchor:down.topAnchor],
        [activeQueue.trailingAnchor constraintEqualToAnchor:_queueSection.trailingAnchor constant:-17]
    ]];

    UIView *queueCover = [self coverViewForSong:nil size:84];
    queueCover.backgroundColor = BWHex(@"0E0E0E");
    queueCover.layer.cornerRadius = 16;
    _queueCoverLabel = [self coverInitialLabel:queueCover];
    [_queueSection addSubview:queueCover];
    [NSLayoutConstraint activateConstraints:@[
        [queueCover.topAnchor constraintEqualToAnchor:safe.topAnchor constant:88],
        [queueCover.leadingAnchor constraintEqualToAnchor:_queueSection.leadingAnchor constant:22]
    ]];
    _queueNowTitle = [self makeLabel:@"Belum ada lagu"
        font:[UIFont systemFontOfSize:21 weight:UIFontWeightBold] color:BWHex(@"FAF8F8") lines:1];
    _queueNowArtist = [self makeLabel:@""
        font:[UIFont systemFontOfSize:16 weight:UIFontWeightRegular] color:BWHex(@"E7D6DA") lines:1];
    [_queueSection addSubview:_queueNowTitle];
    [_queueSection addSubview:_queueNowArtist];
    [NSLayoutConstraint activateConstraints:@[
        [_queueNowTitle.topAnchor constraintEqualToAnchor:safe.topAnchor constant:104],
        [_queueNowTitle.leadingAnchor constraintEqualToAnchor:_queueSection.leadingAnchor constant:121],
        [_queueNowTitle.trailingAnchor constraintEqualToAnchor:_queueSection.trailingAnchor constant:-20],
        [_queueNowArtist.topAnchor constraintEqualToAnchor:safe.topAnchor constant:136],
        [_queueNowArtist.leadingAnchor constraintEqualToAnchor:_queueSection.leadingAnchor constant:121],
        [_queueNowArtist.trailingAnchor constraintEqualToAnchor:_queueSection.trailingAnchor constant:-20]
    ]];

    _queuePosition = [UISlider new];
    _queuePosition.enabled = NO;
    _queuePosition.continuous = NO;
    _queuePosition.minimumTrackTintColor = BWHex(@"DC1F3A");
    _queuePosition.maximumTrackTintColor = BWHex(@"524B4F");
    _queuePosition.tintColor = BWHex(@"DC1F3A");
    _queuePosition.translatesAutoresizingMaskIntoConstraints = NO;
    [_queuePosition addTarget:self action:@selector(queueSeekChanged) forControlEvents:UIControlEventValueChanged];
    [_queueSection addSubview:_queuePosition];
    _queueElapsed = [self makeLabel:@"0:00"
        font:[UIFont systemFontOfSize:13 weight:UIFontWeightMedium] color:BWHex(@"E3D6DA") lines:1];
    _queueDuration = [self makeLabel:@"0:00"
        font:[UIFont systemFontOfSize:13 weight:UIFontWeightMedium] color:BWHex(@"E3D6DA") lines:1];
    _queueDuration.textAlignment = NSTextAlignmentRight;
    [_queueSection addSubview:_queueElapsed];
    [_queueSection addSubview:_queueDuration];
    [NSLayoutConstraint activateConstraints:@[
        [_queuePosition.topAnchor constraintEqualToAnchor:safe.topAnchor constant:183],
        [_queuePosition.leadingAnchor constraintEqualToAnchor:_queueSection.leadingAnchor constant:27],
        [_queuePosition.trailingAnchor constraintEqualToAnchor:_queueSection.trailingAnchor constant:-27],
        [_queuePosition.heightAnchor constraintEqualToConstant:28],
        [_queueElapsed.topAnchor constraintEqualToAnchor:safe.topAnchor constant:208],
        [_queueElapsed.leadingAnchor constraintEqualToAnchor:_queueSection.leadingAnchor constant:27],
        [_queueDuration.topAnchor constraintEqualToAnchor:_queueElapsed.topAnchor],
        [_queueDuration.trailingAnchor constraintEqualToAnchor:_queueSection.trailingAnchor constant:-27]
    ]];

    UIButton *prev = [self iconButton:@"backward.end.fill" action:@selector(previous) accessibility:@"Sebelumnya" pointSize:20];
    UIButton *back = [self iconButton:@"gobackward.10" action:@selector(back10) accessibility:@"Mundur 10 detik" pointSize:22];
    _queueToggle = [UIButton buttonWithType:UIButtonTypeSystem];
    [_queueToggle setImage:[self symbol:@"play.fill" pointSize:24 weight:UIImageSymbolWeightBold] forState:UIControlStateNormal];
    _queueToggle.tintColor = BWHex(@"FAF8F8");
    _queueToggle.backgroundColor = BWHex(@"DC1F3A");
    _queueToggle.layer.cornerRadius = 33;
    _queueToggle.layer.masksToBounds = YES;
    _queueToggle.accessibilityLabel = @"Putar";
    [_queueToggle addTarget:self action:@selector(toggle) forControlEvents:UIControlEventTouchUpInside];
    _queueToggle.translatesAutoresizingMaskIntoConstraints = NO;
    [_queueToggle.widthAnchor constraintEqualToConstant:66].active = YES;
    [_queueToggle.heightAnchor constraintEqualToConstant:66].active = YES;
    UIButton *forward = [self iconButton:@"goforward.10" action:@selector(forward10) accessibility:@"Maju 10 detik" pointSize:22];
    _queueNext = [self iconButton:@"forward.end.fill" action:@selector(next) accessibility:@"Berikutnya" pointSize:20];
    [prev.widthAnchor constraintEqualToConstant:48].active = YES;
    [back.widthAnchor constraintEqualToConstant:48].active = YES;
    [forward.widthAnchor constraintEqualToConstant:48].active = YES;
    [_queueNext.widthAnchor constraintEqualToConstant:48].active = YES;
    UIStackView *controls = [self horizontalStack:@[prev, back, _queueToggle, forward, _queueNext] spacing:12];
    controls.alignment = UIStackViewAlignmentCenter;
    [controls setCustomSpacing:22 afterView:prev];
    [controls setCustomSpacing:22 afterView:forward];
    [_queueSection addSubview:controls];
    [NSLayoutConstraint activateConstraints:@[
        [controls.topAnchor constraintEqualToAnchor:safe.topAnchor constant:249],
        [controls.leadingAnchor constraintEqualToAnchor:_queueSection.leadingAnchor constant:32],
        [controls.trailingAnchor constraintEqualToAnchor:_queueSection.trailingAnchor constant:-32],
        [controls.heightAnchor constraintEqualToConstant:66]
    ]];

    UIView *sheet = [UIView new];
    sheet.backgroundColor = BWHex(@"19181A");
    sheet.layer.cornerRadius = 30;
    sheet.layer.maskedCorners = kCALayerMinXMinYCorner | kCALayerMaxXMinYCorner;
    sheet.layer.masksToBounds = YES;
    sheet.translatesAutoresizingMaskIntoConstraints = NO;
    [_queueSection addSubview:sheet];
    [NSLayoutConstraint activateConstraints:@[
        [sheet.topAnchor constraintEqualToAnchor:safe.topAnchor constant:338],
        [sheet.leadingAnchor constraintEqualToAnchor:_queueSection.leadingAnchor],
        [sheet.trailingAnchor constraintEqualToAnchor:_queueSection.trailingAnchor],
        [sheet.bottomAnchor constraintEqualToAnchor:_queueSection.bottomAnchor]
    ]];
    UIScrollView *scroll = [UIScrollView new];
    scroll.showsVerticalScrollIndicator = NO;
    scroll.translatesAutoresizingMaskIntoConstraints = NO;
    [sheet addSubview:scroll];
    _queueSheetStack = [[UIStackView alloc] initWithArrangedSubviews:@[]];
    _queueSheetStack.axis = UILayoutConstraintAxisVertical;
    _queueSheetStack.spacing = 0;
    _queueSheetStack.alignment = UIStackViewAlignmentFill;
    _queueSheetStack.translatesAutoresizingMaskIntoConstraints = NO;
    [scroll addSubview:_queueSheetStack];
    [NSLayoutConstraint activateConstraints:@[
        [scroll.topAnchor constraintEqualToAnchor:sheet.topAnchor],
        [scroll.leadingAnchor constraintEqualToAnchor:sheet.leadingAnchor],
        [scroll.trailingAnchor constraintEqualToAnchor:sheet.trailingAnchor],
        [scroll.bottomAnchor constraintEqualToAnchor:sheet.bottomAnchor],
        [_queueSheetStack.topAnchor constraintEqualToAnchor:scroll.contentLayoutGuide.topAnchor constant:20],
        [_queueSheetStack.bottomAnchor constraintEqualToAnchor:scroll.contentLayoutGuide.bottomAnchor constant:-24],
        [_queueSheetStack.leadingAnchor constraintEqualToAnchor:scroll.contentLayoutGuide.leadingAnchor constant:20],
        [_queueSheetStack.trailingAnchor constraintEqualToAnchor:scroll.contentLayoutGuide.trailingAnchor constant:-20],
        [_queueSheetStack.widthAnchor constraintEqualToAnchor:scroll.frameLayoutGuide.widthAnchor constant:-40]
    ]];
    return _queueSection;
}

- (void)queueSeekChanged {
    double target = MAX(0, _queuePosition.value);
    [_player seekToTime:CMTimeMakeWithSeconds(target, 600)];
    _queueElapsed.text = [self formatClock:target];
    _lastKnownPositionMs = (uint64_t)(target * 1000.0);
    [self saveSnapshot];
}

- (void)queueRowTapped:(UIButton *)sender {
    BWRowTarget *target = [self targetForButton:sender];
    if (![self validateTarget:target] || target.listId != BWListQueue) return;
    NSInteger index = [self indexOfEntryId:target.entryId];
    if (index < 0) return;
    [self selectEntryAtIndex:index];
    [self closeQueue];
}

- (void)queueRowMenu:(UIButton *)button {
    BWRowTarget *target = [self targetForButton:button];
    if (![self validateTarget:target] || target.listId != BWListQueue) return;
    NSInteger index = [self indexOfEntryId:target.entryId];
    if (index < 0) return;
    NSDictionary *entry = _songs[index];
    NSDictionary *song = [entry[@"track"] isKindOfClass:NSDictionary.class] ? entry[@"track"] : @{};
    NSString *title = [self titleForSong:song];
    NSString *artist = [self artistForSong:song];
    UIAlertController *sheet = [UIAlertController alertControllerWithTitle:title.length ? title : @"Lagu"
        message:artist.length ? artist : nil preferredStyle:UIAlertControllerStyleActionSheet];
    __weak PlayerController *weakSelf = self;
    uint64_t entryId = target.entryId;
    [sheet addAction:[UIAlertAction actionWithTitle:@"Hapus" style:UIAlertActionStyleDestructive
        handler:^(__unused UIAlertAction *action) {
            PlayerController *s = weakSelf;
            if (!s || ![s validateTarget:target]) return;
            [s queueRemoveEntryId:entryId];
        }]];
    UIAlertAction *up = [UIAlertAction actionWithTitle:@"Pindah ke atas" style:UIAlertActionStyleDefault
        handler:^(__unused UIAlertAction *action) {
            PlayerController *s = weakSelf;
            if (!s || ![s validateTarget:target]) return;
            [s queueMoveEntryId:entryId direction:-1];
        }];
    up.enabled = index > 0;
    [sheet addAction:up];
    UIAlertAction *down = [UIAlertAction actionWithTitle:@"Pindah ke bawah" style:UIAlertActionStyleDefault
        handler:^(__unused UIAlertAction *action) {
            PlayerController *s = weakSelf;
            if (!s || ![s validateTarget:target]) return;
            [s queueMoveEntryId:entryId direction:1];
        }];
    down.enabled = index + 1 < (NSInteger)_songs.count;
    [sheet addAction:down];
    [sheet addAction:[UIAlertAction actionWithTitle:@"Tutup" style:UIAlertActionStyleCancel handler:nil]];
    sheet.popoverPresentationController.sourceView = button;
    sheet.popoverPresentationController.sourceRect = button ? button.bounds : CGRectZero;
    [self presentViewController:sheet animated:YES completion:nil];
}

- (UIButton *)queueToolButton:(NSString *)title action:(SEL)action {
    UIButtonConfiguration *cfg = [UIButtonConfiguration plainButtonConfiguration];
    cfg.attributedTitle = [[NSAttributedString alloc] initWithString:title
        attributes:@{NSFontAttributeName: [UIFont systemFontOfSize:13 weight:UIFontWeightSemibold]}];
    cfg.baseForegroundColor = BWHex(@"FAF8F8");
    cfg.background.backgroundColor = BWHex(@"302D31");
    cfg.background.cornerRadius = 16;
    cfg.contentInsets = NSDirectionalEdgeInsetsMake(8, 6, 8, 6);
    UIButton *button = [UIButton buttonWithConfiguration:cfg primaryAction:nil];
    [button addTarget:self action:action forControlEvents:UIControlEventTouchUpInside];
    button.accessibilityLabel = title;
    button.titleLabel.adjustsFontSizeToFitWidth = YES;
    button.titleLabel.minimumScaleFactor = 0.75;
    button.translatesAutoresizingMaskIntoConstraints = NO;
    [button.heightAnchor constraintGreaterThanOrEqualToConstant:48].active = YES;
    return button;
}

- (UIView *)queueToolbarView {
    UIButton *undo = [self queueToolButton:@"Urungkan" action:@selector(queueUndo)];
    UIButton *clear = [self queueToolButton:@"Kosongkan" action:@selector(queueClear)];
    UIButton *restore = [self queueToolButton:@"Pulihkan urutan" action:@selector(restoreQueueOrder)];
    undo.enabled = _undoValid;
    undo.alpha = _undoValid ? 1.0 : 0.45;
    BOOL hasSongs = _songs.count > 0;
    clear.enabled = hasSongs;
    clear.alpha = hasSongs ? 1.0 : 0.45;
    BOOL canRestore = _shuffled || _shuffleOriginalIds.count > 0;
    restore.enabled = canRestore;
    restore.alpha = canRestore ? 1.0 : 0.45;
    UIStackView *row = [self horizontalStack:@[undo, clear, restore] spacing:8];
    row.distribution = UIStackViewDistributionFillProportionally;
    row.alignment = UIStackViewAlignmentFill;
    return row;
}

- (void)addQueueSheetGap {
    UIView *gap = [UIView new];
    gap.translatesAutoresizingMaskIntoConstraints = NO;
    [gap.heightAnchor constraintEqualToConstant:20].active = YES;
    [_queueSheetStack addArrangedSubview:gap];
}

- (UIView *)queueHeadingView:(NSString *)text {
    UIView *box = [UIView new];
    box.translatesAutoresizingMaskIntoConstraints = NO;
    [box.heightAnchor constraintEqualToConstant:39].active = YES;
    UILabel *label = [self makeLabel:text
        font:[UIFont systemFontOfSize:22 weight:UIFontWeightBold] color:BWHex(@"FAF8F8") lines:1];
    [box addSubview:label];
    [NSLayoutConstraint activateConstraints:@[
        [label.topAnchor constraintEqualToAnchor:box.topAnchor],
        [label.leadingAnchor constraintEqualToAnchor:box.leadingAnchor],
        [label.trailingAnchor constraintLessThanOrEqualToAnchor:box.trailingAnchor]
    ]];
    return box;
}

- (UIView *)queueRowViewForIndex:(NSInteger)position {
    NSInteger index = [self songAtPosition:position];
    if (index < 0) return [UIView new];
    NSDictionary *entry = _songs[index];
    NSDictionary *song = [entry[@"track"] isKindOfClass:NSDictionary.class] ? entry[@"track"] : @{};
    UIView *row = [UIView new];
    row.translatesAutoresizingMaskIntoConstraints = NO;
    [row.heightAnchor constraintEqualToConstant:69].active = YES;
    UILabel *num = [self makeLabel:[NSString stringWithFormat:@"%02ld", (long)(position + 1)]
        font:[UIFont systemFontOfSize:13 weight:UIFontWeightMedium] color:BWHex(@"AAA5A9") lines:1];
    UIView *cover = [self coverViewForSong:song size:48];
    cover.layer.cornerRadius = 12;
    UILabel *title = [self makeLabel:[self titleForSong:song]
        font:[UIFont systemFontOfSize:17 weight:UIFontWeightMedium]
       color:index == _index ? BWHex(@"FF7184") : BWHex(@"FAF8F8") lines:1];
    UILabel *artist = [self makeLabel:[self artistForSong:song]
        font:[UIFont systemFontOfSize:14 weight:UIFontWeightRegular] color:BWHex(@"BDB9BC") lines:1];
    UIView *line = [UIView new];
    line.backgroundColor = [UIColor colorWithWhite:1 alpha:0.10];
    line.translatesAutoresizingMaskIntoConstraints = NO;
    BWRowTarget *target = [BWRowTarget new];
    target.listId = BWListQueue;
    target.revision = _queueRevision;
    target.entryId = [entry[@"entry_id"] unsignedLongLongValue];
    target.index = (uint64_t)index;
    BWTargetButton *tap = [[BWTargetButton alloc] initWithFrame:CGRectZero];
    tap.rowTarget = target;
    tap.accessibilityLabel = [self titleForSong:song];
    [tap addTarget:self action:@selector(queueRowTapped:) forControlEvents:UIControlEventTouchUpInside];
    tap.translatesAutoresizingMaskIntoConstraints = NO;
    BWTargetButton *menu = [[BWTargetButton alloc] initWithFrame:CGRectZero];
    menu.rowTarget = target;
    [menu setImage:[self symbol:@"ellipsis" pointSize:18 weight:UIImageSymbolWeightSemibold] forState:UIControlStateNormal];
    menu.tintColor = BWHex(@"BDB9BC");
    menu.accessibilityLabel = @"Opsi lainnya";
    [menu addTarget:self action:@selector(queueRowMenu:) forControlEvents:UIControlEventTouchUpInside];
    menu.translatesAutoresizingMaskIntoConstraints = NO;
    [row addSubview:num];
    [row addSubview:cover];
    [row addSubview:title];
    [row addSubview:artist];
    [row addSubview:line];
    [row addSubview:tap];
    [row addSubview:menu];
    [NSLayoutConstraint activateConstraints:@[
        [num.leadingAnchor constraintEqualToAnchor:row.leadingAnchor],
        [num.centerYAnchor constraintEqualToAnchor:row.centerYAnchor],
        [num.widthAnchor constraintEqualToConstant:28],
        [cover.leadingAnchor constraintEqualToAnchor:row.leadingAnchor constant:28],
        [cover.centerYAnchor constraintEqualToAnchor:row.centerYAnchor],
        [title.leadingAnchor constraintEqualToAnchor:row.leadingAnchor constant:88],
        [title.topAnchor constraintEqualToAnchor:row.topAnchor constant:12],
        [title.trailingAnchor constraintLessThanOrEqualToAnchor:menu.leadingAnchor constant:-6],
        [artist.leadingAnchor constraintEqualToAnchor:title.leadingAnchor],
        [artist.topAnchor constraintEqualToAnchor:row.topAnchor constant:36],
        [artist.trailingAnchor constraintLessThanOrEqualToAnchor:menu.leadingAnchor constant:-6],
        [line.leadingAnchor constraintEqualToAnchor:row.leadingAnchor constant:88],
        [line.trailingAnchor constraintEqualToAnchor:row.trailingAnchor],
        [line.bottomAnchor constraintEqualToAnchor:row.bottomAnchor],
        [line.heightAnchor constraintEqualToConstant:1],
        [tap.leadingAnchor constraintEqualToAnchor:row.leadingAnchor],
        [tap.topAnchor constraintEqualToAnchor:row.topAnchor],
        [tap.trailingAnchor constraintEqualToAnchor:menu.leadingAnchor],
        [tap.bottomAnchor constraintEqualToAnchor:row.bottomAnchor],
        [menu.trailingAnchor constraintEqualToAnchor:row.trailingAnchor constant:-8],
        [menu.centerYAnchor constraintEqualToAnchor:row.centerYAnchor],
        [menu.widthAnchor constraintEqualToConstant:40],
        [menu.heightAnchor constraintEqualToConstant:48]
    ]];
    return row;
}

- (void)rebuildQueueSheet {
    if (!_queueSheetStack) return;
    [self clearStack:_queueSheetStack];
    [_queueSheetStack addArrangedSubview:[self queueToolbarView]];
    [self addQueueSheetGap];
    if (!_songs.count) {
        UILabel *empty = [self makeLabel:@"Antrean kosong"
            font:[UIFont systemFontOfSize:17 weight:UIFontWeightMedium] color:BWHex(@"BDB9BC") lines:1];
        [_queueSheetStack addArrangedSubview:empty];
        return;
    }
    NSInteger cur = [self queuePosition];
    NSInteger count = (NSInteger)_songs.count;
    BOOL anyPrev = cur > 0;
    BOOL anyActive = cur >= 0 && cur < count;
    NSInteger nextStart = anyActive ? cur + 1 : 0;
    BOOL anyNext = nextStart < count;
    BOOL added = NO;
    if (anyPrev) {
        [_queueSheetStack addArrangedSubview:[self queueHeadingView:@"Sebelumnya"]];
        for (NSInteger i = 0; i < cur; i++) [_queueSheetStack addArrangedSubview:[self queueRowViewForIndex:i]];
        added = YES;
    }
    if (anyActive) {
        if (added) [self addQueueSheetGap];
        [_queueSheetStack addArrangedSubview:[self queueHeadingView:@"Sedang diputar"]];
        [_queueSheetStack addArrangedSubview:[self queueRowViewForIndex:cur]];
        added = YES;
    }
    if (anyNext) {
        if (added) [self addQueueSheetGap];
        [_queueSheetStack addArrangedSubview:[self queueHeadingView:@"Berikutnya"]];
        for (NSInteger i = nextStart; i < count; i++)
            [_queueSheetStack addArrangedSubview:[self queueRowViewForIndex:i]];
    }
}

#pragma mark - Build Lyrics

- (UIView *)buildLyricsSection:(UIView *)content {
    _lyricsSection = [UIView new];
    _lyricsSection.backgroundColor = BWHex(@"0E0E0E");
    _lyricsSection.translatesAutoresizingMaskIntoConstraints = NO;
    [self.view addSubview:_lyricsSection];
    CAGradientLayer *grad = [CAGradientLayer layer];
    grad.colors = @[(id)BWHex(@"351722").CGColor, (id)BWHex(@"0E0E0E").CGColor];
    grad.locations = @[@0.0, @0.55];
    [_lyricsSection.layer insertSublayer:grad atIndex:0];
    _lyricsGradient = grad;
    UILayoutGuide *safe = _lyricsSection.safeAreaLayoutGuide;
    UIButton *lyricsBack = [self roundButton:@"chevron.left" action:@selector(closeLyrics) accessibility:@"Kembali"];
    UILabel *lyricsTitleLabel = [self makeLabel:@"Lirik"
        font:[UIFont systemFontOfSize:18 weight:UIFontWeightSemibold] color:BWHex(@"FAF8F8") lines:1];
    lyricsTitleLabel.textAlignment = NSTextAlignmentCenter;
    UIButton *lyricsQueue = [self roundButton:@"list.bullet" action:@selector(openQueue) accessibility:@"Antrean"];
    [_lyricsSection addSubview:lyricsBack];
    [_lyricsSection addSubview:lyricsTitleLabel];
    [_lyricsSection addSubview:lyricsQueue];
    [NSLayoutConstraint activateConstraints:@[
        [lyricsBack.topAnchor constraintEqualToAnchor:safe.topAnchor constant:18],
        [lyricsBack.leadingAnchor constraintEqualToAnchor:_lyricsSection.leadingAnchor constant:16],
        [lyricsTitleLabel.centerYAnchor constraintEqualToAnchor:lyricsBack.centerYAnchor],
        [lyricsTitleLabel.centerXAnchor constraintEqualToAnchor:_lyricsSection.centerXAnchor],
        [lyricsQueue.topAnchor constraintEqualToAnchor:lyricsBack.topAnchor],
        [lyricsQueue.trailingAnchor constraintEqualToAnchor:_lyricsSection.trailingAnchor constant:-16]
    ]];
    UIView *lyricsCover = [self coverViewForSong:nil size:64];
    lyricsCover.layer.cornerRadius = 16;
    _lyricsCoverLabel = [self coverInitialLabel:lyricsCover];
    _lyricsTitle = [self makeLabel:@"Belum ada lagu"
        font:[UIFont systemFontOfSize:20 weight:UIFontWeightBold] color:BWHex(@"FAF8F8") lines:1];
    _lyricsArtist = [self makeLabel:@""
        font:[UIFont systemFontOfSize:16 weight:UIFontWeightMedium] color:BWHex(@"F2D5DC") lines:1];
    UIStackView *lyricsLabels = [self verticalStack:@[_lyricsTitle, _lyricsArtist] spacing:2];
    [_lyricsSection addSubview:lyricsCover];
    [_lyricsSection addSubview:lyricsLabels];
    [NSLayoutConstraint activateConstraints:@[
        [lyricsCover.topAnchor constraintEqualToAnchor:safe.topAnchor constant:73],
        [lyricsCover.leadingAnchor constraintEqualToAnchor:_lyricsSection.leadingAnchor constant:22],
        [lyricsLabels.leadingAnchor constraintEqualToAnchor:lyricsCover.trailingAnchor constant:14],
        [lyricsLabels.centerYAnchor constraintEqualToAnchor:lyricsCover.centerYAnchor],
        [lyricsLabels.trailingAnchor constraintLessThanOrEqualToAnchor:_lyricsSection.trailingAnchor constant:-20]
    ]];
    UILabel *lyricsUnavailable = [self makeLabel:@"Lirik belum tersedia"
        font:[UIFont systemFontOfSize:23 weight:UIFontWeightBold] color:BWHex(@"BDB9BC") lines:1];
    lyricsUnavailable.textAlignment = NSTextAlignmentCenter;
    [_lyricsSection addSubview:lyricsUnavailable];
    [NSLayoutConstraint activateConstraints:@[
        [lyricsUnavailable.topAnchor constraintEqualToAnchor:lyricsCover.bottomAnchor constant:36],
        [lyricsUnavailable.leadingAnchor constraintEqualToAnchor:_lyricsSection.leadingAnchor constant:20],
        [lyricsUnavailable.trailingAnchor constraintEqualToAnchor:_lyricsSection.trailingAnchor constant:-20]
    ]];
    return _lyricsSection;
}

#pragma mark - Playback Logic

#if TARGET_OS_SIMULATOR
- (void)runSmokeTest {
    if (![NSProcessInfo.processInfo.arguments containsObject:@"--smoke"]) return;
    NSURL *fixture = [NSBundle.mainBundle URLForResource:@"fixture" withExtension:@"wav"];
    NSData *legacyData = [@"{\"musicResponsiveListItemRenderer\":{\"navigationEndpoint\":{\"watchEndpoint\":{\"videoId\":\"abc\"}}}}" dataUsingEncoding:NSUTF8StringEncoding];
    NSData *parsed = Transform(2, legacyData);
    NSString *tracks = [[NSString alloc] initWithData:parsed encoding:NSUTF8StringEncoding];
    if (!self.view.window || !fixture || ![tracks containsString:@"abc"] || bw_next(0, 2, false) != 1) abort();

    NSString *duration185 = ApiFormatDuration(185000);
    NSString *durationUnknown = ApiFormatDuration(0);
    if (![duration185 isEqualToString:@"3:05"]) abort();
    if (durationUnknown.length != 0) abort();

    NSString *searchJSON = @"{\"contents\":{\"musicResponsiveListItemRenderer\":{\"navigationEndpoint\":{\"watchEndpoint\":{\"videoId\":\"abc\"}},\"flexColumns\":[{\"musicResponsiveListItemFlexColumnRenderer\":{\"text\":{\"runs\":[{\"text\":\"Lagu Uji \\u00e9\"}]}}},{\"musicResponsiveListItemFlexColumnRenderer\":{\"text\":{\"runs\":[{\"text\":\"Artis\"}]}}},{\"musicResponsiveListItemFlexColumnRenderer\":{\"text\":{\"runs\":[{\"text\":\"3:05\"}]}}}]}}}";
    NSDictionary *searchPayload = [NSJSONSerialization JSONObjectWithData:[searchJSON dataUsingEncoding:NSUTF8StringEncoding] options:0 error:NULL];
    NSString *apiError = nil;
    id catalogPage = ApiCall(@"catalog.search.parse", searchPayload, &apiError);
    if (![catalogPage isKindOfClass:NSDictionary.class]) abort();
    NSArray *catalogItems = catalogPage[@"items"];
    if (![catalogItems isKindOfClass:NSArray.class] || catalogItems.count != 1) abort();
    NSDictionary *catalogItem = catalogItems[0];
    if (![catalogItem[@"media"][@"source"] isEqualToString:@"youtube_music"] ||
        ![catalogItem[@"media"][@"id"] isEqualToString:@"abc"] ||
        [catalogItem[@"track"][@"duration_ms"] unsignedLongLongValue] != 185000 ||
        ![[self durationTextForTrack:catalogItem[@"track"]] isEqualToString:@"3:05"]) abort();

    NSString *urlError = nil;
    id parsedMedia = ApiCall(@"search.parse_url", @{@"text": @" https://music.youtube.com/watch?v=abc123_- "}, &urlError);
    if (![parsedMedia isKindOfClass:NSDictionary.class] ||
        ![parsedMedia[@"source"] isEqualToString:@"youtube_music"] ||
        ![parsedMedia[@"kind"] isEqualToString:@"track"] ||
        ![parsedMedia[@"id"] isEqualToString:@"abc123_-"]) abort();
    parsedMedia = ApiCall(@"search.parse_url", @{@"text": @"https://youtu.be/abc123"}, NULL);
    if (![parsedMedia isKindOfClass:NSDictionary.class] ||
        ![parsedMedia[@"kind"] isEqualToString:@"track"] ||
        ![parsedMedia[@"id"] isEqualToString:@"abc123"]) abort();
    parsedMedia = ApiCall(@"search.parse_url", @{@"text": @"https://music.youtube.com/playlist?list=PL123"}, NULL);
    if (![parsedMedia isKindOfClass:NSDictionary.class] ||
        ![parsedMedia[@"kind"] isEqualToString:@"playlist"] ||
        ![parsedMedia[@"id"] isEqualToString:@"PL123"]) abort();
    parsedMedia = ApiCall(@"search.parse_url", @{@"text": @"https://music.youtube.com/channel/UC123"}, NULL);
    if (![parsedMedia isKindOfClass:NSDictionary.class] ||
        ![parsedMedia[@"kind"] isEqualToString:@"artist"] ||
        ![parsedMedia[@"id"] isEqualToString:@"UC123"]) abort();
    urlError = nil;
    if (ApiCall(@"search.parse_url", @{@"text": @"http://youtube.com/watch?v=abc123"}, &urlError) != nil ||
        ![urlError isEqualToString:@"invalidData"]) abort();
    if (ApiCall(@"search.parse_url", @{@"text": @"https://evil.example/watch?v=abc123"}, NULL) != nil) abort();

    NSArray *filterTracks = @[
        @{@"video_id": @"v1", @"title": @"Satu", @"artist": @"Artis", @"album": @"Album", @"duration_ms": @185000},
        @{@"video_id": @"v2", @"title": @"Dua", @"artist": @"", @"album": @"", @"duration_ms": @0}
    ];
    id filtered = ApiCall(@"search.filter_tracks", @{@"filter": @"Semua", @"tracks": filterTracks}, NULL);
    if (![filtered isKindOfClass:NSArray.class] || [filtered count] != 2) abort();
    filtered = ApiCall(@"search.filter_tracks", @{@"filter": @"lagu", @"tracks": filterTracks}, NULL);
    if (![filtered isKindOfClass:NSArray.class] || [filtered count] != 2) abort();
    filtered = ApiCall(@"search.filter_tracks", @{@"filter": @"Album", @"tracks": filterTracks}, NULL);
    if (![filtered isKindOfClass:NSArray.class] || [filtered count] != 1 ||
        ![filtered[0][@"video_id"] isEqualToString:@"v1"]) abort();
    filtered = ApiCall(@"search.filter_tracks", @{@"filter": @"artis", @"tracks": filterTracks}, NULL);
    if (![filtered isKindOfClass:NSArray.class] || [filtered count] != 1 ||
        ![filtered[0][@"video_id"] isEqualToString:@"v1"]) abort();
    filtered = ApiCall(@"search.filter_tracks", @{@"filter": @"Video", @"tracks": filterTracks}, NULL);
    if (![filtered isKindOfClass:NSArray.class] || [filtered count] != 0) abort();
    filtered = ApiCall(@"search.filter_tracks", @{@"filter": @"Podcast", @"tracks": filterTracks}, NULL);
    if (![filtered isKindOfClass:NSArray.class] || [filtered count] != 0) abort();
    filtered = ApiCall(@"search.filter_tracks", @{@"filter": @"Episode", @"tracks": filterTracks}, NULL);
    if (![filtered isKindOfClass:NSArray.class] || [filtered count] != 0) abort();

    [self clearSearchHistory];
    for (NSUInteger i = 0; i < 22; i++)
        [self recordSearchQuery:[NSString stringWithFormat:@"q%lu", (unsigned long)i]];
    if (_searchHistory.count != 20 || ![_searchHistory[0] isEqualToString:@"q21"] ||
        ![_searchHistory[19] isEqualToString:@"q2"]) abort();
    [self recordSearchQuery:@"q10"];
    if (_searchHistory.count != 20 || ![_searchHistory[0] isEqualToString:@"q10"]) abort();
    if (![NSFileManager.defaultManager fileExistsAtPath:self.searchHistoryURL.path]) abort();
    _searchHistory = [NSMutableArray array];
    [self loadSearchHistory];
    if (_searchHistory.count != 20 || ![_searchHistory[0] isEqualToString:@"q10"] ||
        ![_searchHistory[1] isEqualToString:@"q21"]) abort();
    [self clearSearchHistory];
    if (_searchHistory.count != 0 || [NSFileManager.defaultManager fileExistsAtPath:self.searchHistoryURL.path]) abort();

    NSArray<NSNumber *> *ids = @[@1, @2, @3];
    NSDictionary *decision = ApiCall(@"queue.next", @{@"ids": ids, @"current": @3, @"repeat": @"off", @"natural": @0}, NULL);
    if (![decision[@"action"] isEqualToString:@"stop"]) abort();
    decision = ApiCall(@"queue.next", @{@"ids": ids, @"current": @3, @"repeat": @"all", @"natural": @0}, NULL);
    if (![decision[@"action"] isEqualToString:@"play"] || [decision[@"entry_id"] unsignedLongLongValue] != 1 ||
        ![decision[@"wrap"] boolValue]) abort();
    decision = ApiCall(@"queue.next", @{@"ids": ids, @"current": @2, @"repeat": @"one", @"natural": @1}, NULL);
    if (![decision[@"action"] isEqualToString:@"replay"] || [decision[@"entry_id"] unsignedLongLongValue] != 2) abort();
    decision = ApiCall(@"queue.next", @{@"ids": ids, @"current": @2, @"repeat": @"one", @"natural": @0}, NULL);
    if (![decision[@"action"] isEqualToString:@"play"] || [decision[@"entry_id"] unsignedLongLongValue] != 3) abort();
    decision = ApiCall(@"queue.previous", @{@"ids": ids, @"current": @2, @"position_ms": @3500, @"repeat": @"off"}, NULL);
    if (![decision[@"action"] isEqualToString:@"replay"] || [decision[@"entry_id"] unsignedLongLongValue] != 2) abort();
    decision = ApiCall(@"queue.previous", @{@"ids": ids, @"current": @2, @"position_ms": @500, @"repeat": @"off"}, NULL);
    if (![decision[@"action"] isEqualToString:@"play"] || [decision[@"entry_id"] unsignedLongLongValue] != 1) abort();
    decision = ApiCall(@"queue.previous", @{@"ids": ids, @"current": @1, @"position_ms": @500, @"repeat": @"all"}, NULL);
    if (![decision[@"action"] isEqualToString:@"play"] || [decision[@"entry_id"] unsignedLongLongValue] != 3 ||
        ![decision[@"wrap"] boolValue]) abort();
    NSDictionary *shuffled = ApiCall(@"queue.shuffle", @{@"ids": ids, @"current": @2, @"seed": @7}, NULL);
    NSArray *order = shuffled[@"order"];
    if (![order isKindOfClass:NSArray.class] || order.count != 3 ||
        [order[0] unsignedLongLongValue] != 2 ||
        ![[NSSet setWithArray:order] isEqualToSet:[NSSet setWithArray:ids]]) abort();
    id repeatMode = ApiCall(@"queue.repeat", @{@"mode": @"one"}, NULL);
    if (![repeatMode isKindOfClass:NSString.class] || ![repeatMode isEqualToString:@"off"]) abort();

    NSDictionary *removed = ApiCall(@"queue.remove", @{@"ids": ids, @"current": @2, @"remove": @[@2]}, NULL);
    if (![removed isKindOfClass:NSDictionary.class] ||
        ![removed[@"ids"] isEqualToArray:@[@1, @3]] ||
        [removed[@"current"] unsignedLongLongValue] != 3) abort();
    removed = ApiCall(@"queue.remove", @{@"ids": ids, @"current": @3, @"remove": @[@3]}, NULL);
    if (![removed isKindOfClass:NSDictionary.class] ||
        ![removed[@"ids"] isEqualToArray:@[@1, @2]] ||
        [removed[@"current"] unsignedLongLongValue] != 2) abort();
    removed = ApiCall(@"queue.remove", @{@"ids": ids, @"current": @1, @"remove": @[@1, @2, @3]}, NULL);
    if (![removed isKindOfClass:NSDictionary.class] ||
        ![removed[@"ids"] isKindOfClass:NSArray.class] || [removed[@"ids"] count] != 0 ||
        [removed[@"current"] unsignedLongLongValue] != 0) abort();
    removed = ApiCall(@"queue.remove", @{@"ids": ids, @"current": @2, @"remove": @[@9]}, NULL);
    if (![removed isKindOfClass:NSDictionary.class] ||
        ![removed[@"ids"] isEqualToArray:ids] ||
        [removed[@"current"] unsignedLongLongValue] != 2) abort();
    if (ApiCall(@"queue.remove", @{@"ids": ids, @"current": @2}, NULL) != nil) abort();
    NSDictionary *moved = ApiCall(@"queue.move", @{@"ids": ids, @"current": @2, @"entry": @1, @"to": @2}, NULL);
    if (![moved isKindOfClass:NSDictionary.class] ||
        ![moved[@"ids"] isEqualToArray:@[@2, @3, @1]] ||
        [moved[@"current"] unsignedLongLongValue] != 2) abort();
    moved = ApiCall(@"queue.move", @{@"ids": ids, @"current": @2, @"entry": @1, @"to": @9}, NULL);
    if (![moved isKindOfClass:NSDictionary.class] ||
        ![moved[@"ids"] isEqualToArray:@[@2, @3, @1]] ||
        [moved[@"current"] unsignedLongLongValue] != 2) abort();
    moved = ApiCall(@"queue.move", @{@"ids": ids, @"current": @2, @"entry": @9, @"to": @0}, NULL);
    if (![moved isKindOfClass:NSDictionary.class] ||
        ![moved[@"ids"] isEqualToArray:ids] ||
        [moved[@"current"] unsignedLongLongValue] != 2) abort();
    moved = ApiCall(@"queue.move", @{@"ids": ids, @"current": @2, @"entry": @2, @"to": @1}, NULL);
    if (![moved isKindOfClass:NSDictionary.class] ||
        ![moved[@"ids"] isEqualToArray:ids] ||
        [moved[@"current"] unsignedLongLongValue] != 2) abort();
    if (ApiCall(@"queue.move", @{@"ids": ids, @"current": @2, @"entry": @1}, NULL) != nil) abort();

    NSDictionary *song = @{@"file": fixture, @"title": @"Fixture"};
    [self replace:@[song, song, song]];
    if (_songs.count != 3 || [_songs[0][@"entry_id"] isEqual:_songs[1][@"entry_id"]]) abort();
    [self showSection:BWSectionPlayer];
    if (!_shuffleButton.window || !_repeatButton.window) abort();
    _index = 2;
    [_repeatButton sendActionsForControlEvents:UIControlEventTouchUpInside];
    if (![_repeatMode isEqualToString:@"all"] || !_repeatButton.selected || [self nextSongIndex] != 0) abort();
    [_repeatButton sendActionsForControlEvents:UIControlEventTouchUpInside];
    if (![_repeatMode isEqualToString:@"one"] || !_repeatButton.selected || [self nextSongIndex] != -1) abort();
    [_repeatButton sendActionsForControlEvents:UIControlEventTouchUpInside];
    if (![_repeatMode isEqualToString:@"off"] || _repeatButton.selected || [self nextSongIndex] != -1) abort();

    uint64_t queueRevision = _queueRevision;
    uint64_t queueEntryId = [self currentEntryId];
    NSInteger indexSnapshot = _index;
    NSUInteger searchToken = ++_searchGeneration;
    [self applySearchPage:catalogPage token:searchToken];
    if (_searchResults.count != 1 || _queueRevision != queueRevision || [self currentEntryId] != queueEntryId ||
        _index != indexSnapshot || _songs.count != 3) abort();
    if (![[self durationTextForTrack:_searchResults[0][@"track"]] isEqualToString:@"3:05"]) abort();
    _searchFilter = @"Video";
    [self refreshSearchFilterButtons];
    [self applyCurrentSearchFilter];
    if (_searchResults.count != 0 || _queueRevision != queueRevision || [self currentEntryId] != queueEntryId ||
        _index != indexSnapshot || _songs.count != 3) abort();
    _searchFilter = @"Semua";
    [self refreshSearchFilterButtons];
    [self applyCurrentSearchFilter];
    if (_searchResults.count != 1 || _songs.count != 3) abort();
    NSUInteger staleRevision = _searchRevision;
    [self applySearchPage:catalogPage token:searchToken - 1];
    if (_searchRevision != staleRevision) abort();
    [self insertNextItem:_searchResults[0] origin:@"search"];
    if (_songs.count != 4 || _index != indexSnapshot || [self currentEntryId] != queueEntryId ||
        ![_songs[indexSnapshot + 1][@"media"][@"id"] isEqualToString:@"abc"]) abort();
    [self applySearchFailureForToken:searchToken];
    if (_searchResults.count != 1 || _songs.count != 4 || [self currentEntryId] != queueEntryId) abort();

    [_shuffleButton sendActionsForControlEvents:UIControlEventTouchUpInside];
    if (!_shuffleButton.selected || [self queuePosition] != 0 || [self nextSongIndex] < 0) abort();
    NSSet *entryIds = [NSSet setWithArray:[self entryIds]];
    if (entryIds.count != _songs.count) abort();
    [_shuffleButton sendActionsForControlEvents:UIControlEventTouchUpInside];
    if (_shuffleButton.selected || _index != indexSnapshot || [self currentEntryId] != queueEntryId ||
        [self nextSongIndex] < 0) abort();

    uint64_t editRevision = _queueRevision;
    [self queueRemoveEntryId:1];
    if (_songs.count != 3 || [self currentEntryId] != queueEntryId || _index != indexSnapshot - 1 ||
        _queueRevision <= editRevision || !_undoValid) abort();
    if (![[self entryIds] isEqualToArray:@[@2, @3, @4]]) abort();
    [self queueUndo];
    if (_undoValid || _songs.count != 4 || _index != indexSnapshot || [self currentEntryId] != queueEntryId) abort();
    if (![[self entryIds] isEqualToArray:@[@1, @2, @3, @4]]) abort();

    editRevision = _queueRevision;
    [self queueMoveEntryId:4 direction:-1];
    if (_songs.count != 4 || [self currentEntryId] != queueEntryId || _index != indexSnapshot + 1 ||
        _queueRevision <= editRevision || !_undoValid) abort();
    if (![[self entryIds] isEqualToArray:@[@1, @2, @4, @3]]) abort();
    [self queueMoveEntryId:1 direction:-1];
    if (!_undoValid || ![[self entryIds] isEqualToArray:@[@1, @2, @4, @3]]) abort();
    [self queueUndo];
    if (_undoValid || _songs.count != 4 || _index != indexSnapshot || [self currentEntryId] != queueEntryId) abort();
    if (![[self entryIds] isEqualToArray:@[@1, @2, @3, @4]]) abort();

    editRevision = _queueRevision;
    [self queueClear];
    if (_songs.count != 0 || _index != -1 || [self currentEntryId] != 0 ||
        _queueRevision <= editRevision || !_undoValid || _player.currentItem != nil) abort();
    [self queueUndo];
    if (_undoValid || _songs.count != 4 || _index != indexSnapshot || [self currentEntryId] != queueEntryId) abort();
    if (![[self entryIds] isEqualToArray:@[@1, @2, @3, @4]]) abort();

    [self queueMoveEntryId:4 direction:-1];
    [self queueMoveEntryId:4 direction:-1];
    if (![[self entryIds] isEqualToArray:@[@1, @4, @2, @3]] || [self currentEntryId] != queueEntryId) abort();
    editRevision = _queueRevision;
    [self queueRemoveEntryId:3];
    if (_songs.count != 3 || [self currentEntryId] != 2 || _index != 2 ||
        _queueRevision <= editRevision || !_undoValid) abort();
    if (![[self entryIds] isEqualToArray:@[@1, @4, @2]]) abort();
    [self queueUndo];
    if (_undoValid || _songs.count != 4 || [self currentEntryId] != queueEntryId || _index != 3) abort();
    if (![[self entryIds] isEqualToArray:@[@1, @4, @2, @3]]) abort();

    NSFileManager *fileManager = NSFileManager.defaultManager;
    NSURL *snapshotURL = self.snapshotURL;
    [fileManager createDirectoryAtURL:self.applicationDataDirectoryURL
          withIntermediateDirectories:YES attributes:nil error:NULL];
    [fileManager removeItemAtURL:snapshotURL error:NULL];
    [fileManager removeItemAtURL:self.localFilesDirectoryURL error:NULL];

    [[@"{not json" dataUsingEncoding:NSUTF8StringEncoding] writeToURL:snapshotURL atomically:YES];
    if ([self restoreSnapshot] || [fileManager fileExistsAtPath:snapshotURL.path]) abort();

    NSDictionary *unknownVersion = @{
        @"version": @2, @"profile": @"guest", @"queue": @[], @"index": @(-1),
        @"repeat": @"off", @"shuffle": @NO, @"original": @[], @"seed": @22222, @"position_ms": @0
    };
    NSData *unknownData = [NSJSONSerialization dataWithJSONObject:unknownVersion options:0 error:NULL];
    [unknownData writeToURL:snapshotURL atomically:YES];
    if ([self restoreSnapshot] || [fileManager fileExistsAtPath:snapshotURL.path]) abort();

    NSURL *copiedFixture = [self persistentLocalCopyOfURL:fixture];
    if (!copiedFixture || ![fileManager fileExistsAtPath:copiedFixture.path]) abort();
    NSDictionary *localSong = @{@"file": copiedFixture, @"title": @"Fixture"};
    [self replace:@[localSong, catalogItem]];
    _index = 1;
    _repeatMode = @"one";
    _shuffled = NO;
    _shuffleOriginalIds = nil;
    _shuffleSeed = 22222;
    _lastKnownPositionMs = 4200;
    [self refreshRepeatButton];
    [self refreshShuffleButton];
    [self saveSnapshot];
    if (![fileManager fileExistsAtPath:snapshotURL.path]) abort();

    NSMutableDictionary *duplicateEntry = [_songs[1] mutableCopy];
    duplicateEntry[@"entry_id"] = @1;
    NSDictionary *duplicateSnapshot = @{
        @"version": @1, @"profile": @"guest", @"queue": @[_songs[0], duplicateEntry],
        @"index": @0, @"repeat": @"off", @"shuffle": @NO, @"original": @[@1, @2],
        @"seed": @22222, @"position_ms": @0
    };
    NSData *duplicateData = [NSJSONSerialization dataWithJSONObject:duplicateSnapshot options:0 error:NULL];
    [duplicateData writeToURL:snapshotURL options:NSDataWritingAtomic error:NULL];
    if ([self restoreSnapshot] || [fileManager fileExistsAtPath:snapshotURL.path]) abort();

    [self clearProfileData];
    if ([fileManager fileExistsAtPath:snapshotURL.path] || _songs.count != 0 || _index != -1) abort();
    if (![fileManager fileExistsAtPath:fixture.path]) abort();
    if ([fileManager fileExistsAtPath:copiedFixture.path]) abort();

    NSURL *secondCopy = [self persistentLocalCopyOfURL:fixture];
    if (!secondCopy || ![fileManager fileExistsAtPath:secondCopy.path]) abort();
    NSDictionary *secondLocalSong = @{@"file": secondCopy, @"title": @"Fixture"};
    [self replace:@[secondLocalSong, catalogItem]];
    _index = 1;
    _repeatMode = @"one";
    _shuffled = YES;
    _shuffleOriginalIds = @[@2, @1];
    _shuffleSeed = 33333;
    _lastKnownPositionMs = 4200;
    [self refreshRepeatButton];
    [self refreshShuffleButton];
    [self saveSnapshot];
    if (![self restoreSnapshot]) abort();
    if (_songs.count != 2 || _index != 1 || [self currentEntryId] != 2 ||
        ![_repeatMode isEqualToString:@"one"] || !_shuffled ||
        ![_shuffleOriginalIds isEqualToArray:@[@2, @1]] || _shuffleSeed != 33333 ||
        _lastKnownPositionMs < 4000 ||
        ![_songs[0][@"media"][@"source"] isEqualToString:@"local"] ||
        ![_songs[0][@"media"][@"id"] isEqualToString:secondCopy.path] ||
        ![_songs[1][@"media"][@"source"] isEqualToString:@"youtube_music"] ||
        ![_songs[1][@"track"][@"title"] isEqualToString:@"Lagu Uji é"] ||
        [_songs[1][@"track"][@"duration_ms"] unsignedLongLongValue] != 185000) abort();
    if (_player.timeControlStatus == AVPlayerTimeControlStatusPlaying) abort();
    [self clearProfileData];

    NSDictionary *itemA = [self validatedItem:@{
        @"media": @{@"source": @"local", @"kind": @"file", @"id": @"/private/var/tmp/token-secret/alpha.mp3"},
        @"track": @{@"video_id": @"", @"title": @"Alpha", @"artist": @"Artis A", @"album": @"", @"duration_ms": @0}
    }];
    NSDictionary *itemB = [self validatedItem:@{
        @"media": @{@"source": @"youtube_music", @"kind": @"track", @"id": @"safe_id-1"},
        @"track": @{@"video_id": @"safe_id-1", @"title": @"Beta", @"artist": @"Artis B", @"album": @"Album B", @"duration_ms": @125000}
    }];
    NSDictionary *itemC = [self validatedItem:@{
        @"media": @{@"source": @"youtube_music", @"kind": @"track", @"id": @"gamma_id-2"},
        @"track": @{@"video_id": @"gamma_id-2", @"title": @"Gamma", @"artist": @"Artis C", @"album": @"Album C", @"duration_ms": @90000}
    }];
    if (!itemA || !itemB || !itemC) abort();

    [self setItemLiked:catalogItem liked:YES];
    if (![self isItemSaved:catalogItem] || [self isItemDisliked:catalogItem]) abort();
    [self setItemLiked:catalogItem liked:NO];
    if ([self isItemSaved:catalogItem]) abort();
    [self setItemDisliked:catalogItem disliked:YES];
    if (![self isItemDisliked:catalogItem] || [self isItemSaved:catalogItem]) abort();
    [self setItemLiked:catalogItem liked:YES];
    if (![self isItemSaved:catalogItem] || [self isItemDisliked:catalogItem]) abort();
    [self setItemDisliked:itemB disliked:YES];
    if (![self isItemDisliked:itemB] || ![self isItemSaved:catalogItem]) abort();
    [self toggleDownloadedItem:catalogItem];
    if (![self isItemDownloaded:catalogItem]) abort();
    [self setArtistKey:@"artist-id:smoke" title:@"Artis Ikut" followed:YES];
    if (![self isArtistFollowedKey:@"artist-id:smoke"] || _followedArtists.count != 1) abort();

    NSURL *deviceCopy1 = [self persistentLocalCopyOfURL:fixture];
    NSURL *deviceCopy2 = [self persistentLocalCopyOfURL:fixture];
    if (!deviceCopy1 || !deviceCopy2) abort();
    [self indexDeviceFileAtURL:deviceCopy1 originalURL:fixture source:@"device"];
    [self indexDeviceFileAtURL:deviceCopy1 originalURL:fixture source:@"device"];
    if (_deviceIndex.count != 1) abort();
    [self indexDeviceFileAtURL:deviceCopy2 originalURL:fixture source:@"uploaded"];
    if (_deviceIndex.count != 2) abort();
    NSArray<NSDictionary *> *withDuplicate = [_deviceIndex arrayByAddingObject:_deviceIndex.firstObject];
    _deviceIndex = [withDuplicate mutableCopy];
    if ([self rescanDeviceIndex] != 1 || _deviceIndex.count != 2) abort();
    if ([self onlineCatalogItems].count != 1 ||
        ![[self onlineCatalogItems][0][@"media"][@"source"] isEqualToString:@"youtube_music"]) abort();

    [self setHistoryPaused:YES];
    if (!_historyPaused) abort();
    NSDictionary *historyEntry1 = [self entryFromItem:catalogItem entryId:1 origin:@"smoke"];
    NSDictionary *historyEntry2 = [self entryFromItem:itemB entryId:2 origin:@"smoke"];
    if (!historyEntry1 || !historyEntry2) abort();
    [self recordPlayHistoryEntry:historyEntry1];
    if (_playHistory.count != 0) abort();
    [self setHistoryPaused:NO];
    [self recordPlayHistoryEntry:historyEntry1];
    [self recordPlayHistoryEntry:historyEntry2];
    if (_playHistory.count != 2) abort();
    _playHistory = [NSMutableArray array];
    [self loadPlayHistory];
    if (_playHistory.count != 2 || _historyPaused) abort();
    [self setHistoryPaused:YES];
    _playHistory = [NSMutableArray array];
    [self loadPlayHistory];
    if (_playHistory.count != 2 || !_historyPaused) abort();
    [self setHistoryPaused:NO];
    [self removePlayHistoryAtIndex:0 mediaKey:@"wrong"];
    if (_playHistory.count != 2) abort();
    [self removePlayHistoryAtIndex:0 mediaKey:[self mediaIdentity:itemB[@"media"]]];
    if (_playHistory.count != 1) abort();
    [self clearPlayHistory];
    if (_playHistory.count != 0 || [fileManager fileExistsAtPath:self.playHistoryURL.path]) abort();

    NSString *playlistID = [self createPlaylistNamed:@"Favorit" description:@"Deskripsi" cover:@"cover.jpg"];
    if (!playlistID.length || _playlists.count != 1) abort();
    NSDictionary *initialPlaylist = _playlists[0];
    if (![self canEditPlaylist:initialPlaylist] || ![self canManagePlaylist:initialPlaylist] ||
        ![self canReadPlaylist:initialPlaylist] || ![initialPlaylist[@"visibility"] isEqualToString:@"private"] ||
        ![initialPlaylist[@"role"] isEqualToString:@"owner"] || ![initialPlaylist[@"owner"] isEqualToString:@"guest"]) abort();
    if (![self updatePlaylistID:playlistID name:@"Favorit Baru" description:@"Deskripsi Baru" cover:@"cover2.jpg"]) abort();
    if ([self updatePlaylistID:playlistID name:@"  " description:nil cover:nil]) abort();
    if ([self setPlaylistID:playlistID visibility:@"invalid"]) abort();
    if (![self setPlaylistID:playlistID visibility:@"public"]) abort();
    if (![self setPlaylistID:playlistID visibility:@"unlisted"]) abort();
    if (![self setPlaylistID:playlistID visibility:@"private"]) abort();
    NSString *occA1 = [self addItem:itemA toPlaylistID:playlistID allowDuplicate:NO];
    NSString *occB = [self addItem:itemB toPlaylistID:playlistID allowDuplicate:NO];
    NSString *occC = [self addItem:itemC toPlaylistID:playlistID allowDuplicate:NO];
    if (!occA1 || !occB || !occC) abort();
    if ([self addItem:itemB toPlaylistID:playlistID allowDuplicate:NO] != nil) abort();
    NSString *occA2 = [self addItem:itemA toPlaylistID:playlistID allowDuplicate:YES];
    if (!occA2 || [occA2 isEqualToString:occA1] || [occA2 isEqualToString:occC]) abort();
    NSDictionary *playlist = _playlists[[self playlistIndexForID:playlistID]];
    if ([(NSArray *)playlist[@"items"] count] != 4) abort();
    if (![self moveOccurrenceID:occC toIndex:0 inPlaylistID:playlistID]) abort();
    if ([self moveOccurrenceID:occC toIndex:99 inPlaylistID:playlistID]) abort();
    playlist = _playlists[[self playlistIndexForID:playlistID]];
    if (![(NSString *)playlist[@"items"][0][@"occurrence_id"] isEqualToString:occC]) abort();
    if (![self sortPlaylistID:playlistID by:@"title"]) abort();
    playlist = _playlists[[self playlistIndexForID:playlistID]];
    if (![playlist[@"items"][0][@"track"][@"title"] isEqualToString:@"Alpha"] ||
        ![playlist[@"items"][1][@"track"][@"title"] isEqualToString:@"Alpha"] ||
        ![playlist[@"items"][2][@"track"][@"title"] isEqualToString:@"Beta"] ||
        ![playlist[@"items"][3][@"track"][@"title"] isEqualToString:@"Gamma"]) abort();
    if ([self dedupePlaylistID:playlistID] != 1) abort();
    playlist = _playlists[[self playlistIndexForID:playlistID]];
    if ([(NSArray *)playlist[@"items"] count] != 3) abort();
    NSString *occC2 = [self addItem:itemC toPlaylistID:playlistID allowDuplicate:YES];
    if (!occC2) abort();
    NSData *exported = [self exportPlaylistJSONDataID:playlistID];
    if (!exported.length) abort();
    NSString *importedID = [self importPlaylistJSONData:exported];
    if (!importedID.length || [importedID isEqualToString:playlistID]) abort();
    NSDictionary *imported = _playlists[[self playlistIndexForID:importedID]];
    NSDictionary *original = _playlists[[self playlistIndexForID:playlistID]];
    if (!imported || ![[imported[@"name"] description] length] ||
        [(NSArray *)imported[@"items"] count] != [(NSArray *)original[@"items"] count]) abort();
    for (NSUInteger i = 0; i < [(NSArray *)original[@"items"] count]; i++) {
        NSDictionary *a = original[@"items"][i], *b = imported[@"items"][i];
        if (![a[@"occurrence_id"] isEqualToString:b[@"occurrence_id"]] ||
            ![[self mediaIdentity:a[@"media"]] isEqualToString:[self mediaIdentity:b[@"media"]]]) abort();
    }
    NSString *copyID = [self copyPlaylistID:importedID];
    NSString *otherCopyID = [self saveOtherPlaylistID:copyID];
    if (!copyID || [copyID isEqualToString:importedID] || !otherCopyID) abort();
    NSDictionary *copy = _playlists[[self playlistIndexForID:copyID]];
    if (![copy[@"owner"] isEqualToString:@"guest"] || ![copy[@"role"] isEqualToString:@"owner"] ||
        ![copy[@"visibility"] isEqualToString:@"private"] || [(NSArray *)copy[@"items"] count] != 4 ||
        ![copy[@"name"] containsString:@"salinan"]) abort();

    NSDictionary *ownerRule = @{@"owner": @"guest", @"role": @"owner", @"visibility": @"private"};
    NSDictionary *collabRule = @{@"owner": @"other", @"role": @"collaborator", @"visibility": @"private"};
    NSDictionary *readerRule = @{@"owner": @"other", @"role": @"reader", @"visibility": @"private"};
    NSDictionary *publicReader = @{@"owner": @"other", @"role": @"reader", @"visibility": @"public"};
    if (![self canEditPlaylist:ownerRule] || ![self canManagePlaylist:ownerRule] || ![self canReadPlaylist:ownerRule]) abort();
    if (![self canEditPlaylist:collabRule] || [self canManagePlaylist:collabRule] || ![self canReadPlaylist:collabRule]) abort();
    if ([self canEditPlaylist:readerRule] || [self canManagePlaylist:readerRule] || ![self canReadPlaylist:readerRule]) abort();
    if ([self canEditPlaylist:publicReader] || ![self canReadPlaylist:publicReader]) abort();

    NSString *rolePlaylistID = [self createPlaylistNamed:@"Hanya Baca" description:@"" cover:@""];
    [self addItem:itemA toPlaylistID:rolePlaylistID allowDuplicate:NO];
    if (![self setPlaylistID:rolePlaylistID role:@"reader"]) abort();
    if ([self updatePlaylistID:rolePlaylistID name:@"Gagal" description:nil cover:nil]) abort();
    if ([self addItem:itemB toPlaylistID:rolePlaylistID allowDuplicate:YES] != nil) abort();
    if ([self requestDeletePlaylistID:rolePlaylistID]) abort();
    NSString *savedRoleCopy = [self saveOtherPlaylistID:rolePlaylistID];
    if (!savedRoleCopy || [[_playlists[[self playlistIndexForID:savedRoleCopy]] objectForKey:@"role"] isEqualToString:@"reader"]) abort();

    NSString *deleteID = [self createPlaylistNamed:@"Hapus" description:@"" cover:@""];
    if (![self requestDeletePlaylistID:deleteID] || ![self confirmDeletePlaylistID]) abort();
    if ([self playlistIndexForID:deleteID] >= 0) abort();
    NSString *cancelID = [self createPlaylistNamed:@"Batal Hapus" description:@"" cover:@""];
    if (![self requestDeletePlaylistID:cancelID]) abort();
    [self cancelDeletePlaylistID];
    if ([self confirmDeletePlaylistID] || [self playlistIndexForID:cancelID] < 0) abort();

    NSString *shareText = [self shareTextForPlaylistID:playlistID];
    if (!shareText.length || ![shareText containsString:@"Favorit Baru"] ||
        ![shareText containsString:@"Alpha"] ||
        ![shareText containsString:@"https://music.youtube.com/watch?v=safe_id-1"]) abort();
    for (NSString *forbidden in @[@"/private", @"token", @"file://", @"tmp/", @"temp/"]) {
        if ([shareText containsString:forbidden]) abort();
    }

    if (![fileManager fileExistsAtPath:self.libraryURL.path]) abort();
    _playlists = [NSMutableArray array];
    _dislikedItems = [NSMutableArray array];
    _downloads = [NSMutableArray array];
    _uploadedItems = [NSMutableArray array];
    _deviceIndex = [NSMutableArray array];
    _followedArtists = [NSMutableArray array];
    _savedItems = [NSMutableArray array];
    [self loadLibrary];
    [self loadSavedItems];
    if (_playlists.count < 4 || [self playlistIndexForID:playlistID] < 0 ||
        _dislikedItems.count != 1 || _downloads.count != 1 || _followedArtists.count != 1 ||
        _deviceIndex.count != 2 || _savedItems.count != 1) abort();
    if ([(NSArray *)_playlists[[self playlistIndexForID:playlistID]][@"items"] count] != 4) abort();

    NSURL *guestLibraryURL = self.libraryURL;
    _profileID = @"other";
    [self loadLibrary];
    if (_playlists.count != 0 || _dislikedItems.count != 0 || _followedArtists.count != 0 ||
        [self.libraryURL isEqual:guestLibraryURL]) abort();
    _profileID = @"guest";
    [self loadLibrary];
    if (_playlists.count < 4 || _deviceIndex.count != 2) abort();

    _songs = [NSMutableArray array];
    _index = -1;
    [self saveSnapshot];
    [self loadLibrary];
    if (_playlists.count < 4) abort();

    [self setHistoryPaused:NO];
    [self recordPlayHistoryEntry:historyEntry1];
    if (_playHistory.count != 1) abort();
    [self setHistoryPaused:YES];
    [fileManager removeItemAtURL:self.libraryURL error:NULL];
    [@"{not json" writeToURL:self.libraryURL atomically:YES encoding:NSUTF8StringEncoding error:NULL];
    [self loadLibrary];
    if (_playlists.count != 0 || [fileManager fileExistsAtPath:self.libraryURL.path]) abort();
    NSDictionary *badLibrary = @{@"version": @1, @"profile": @"guest", @"playlists": @[]};
    NSData *badLibraryData = [NSJSONSerialization dataWithJSONObject:badLibrary options:0 error:NULL];
    [badLibraryData writeToURL:self.libraryURL atomically:YES];
    [self loadLibrary];
    if ([fileManager fileExistsAtPath:self.libraryURL.path]) abort();
    [self clearProfileData];

    [self replace:@[song]];
    [self selectSongAtIndex:0];
}
#endif

- (void)dealloc {
    [_task cancel];
    [_searchTask cancel];
    if (_clock) [_player removeTimeObserver:_clock];
    [NSNotificationCenter.defaultCenter removeObserver:self];
}

- (void)setForeground:(BOOL)active {
    _active = active;
    if (!active) [self pause];
}

- (void)pause {
    [_player pause];
    if (_player.currentItem) {
        double time = CMTimeGetSeconds(_player.currentTime);
        if (isfinite(time) && time >= 0 && (time > 0 || _lastKnownPositionMs == 0))
            _lastKnownPositionMs = (uint64_t)(time * 1000.0);
    }
    [self syncPlayControl:NO];
    if (_player.currentItem) [self setPlaybackStatus:@"Dijeda"];
    [AVAudioSession.sharedInstance setActive:NO withOptions:AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation error:NULL];
    [self saveSnapshot];
}

- (void)clear {
    _generation++;
    _historyRecordedKey = nil;
    [_task cancel];
    _task = nil;
    [self pause];
    [_player replaceCurrentItemWithPlayerItem:nil];
    _pendingPositionMs = 0;
    _lastKnownPositionMs = 0;
    _position.enabled = NO;
    _position.value = 0;
    _elapsedLabel.text = @"0:00";
    _durationLabel.text = @"0:00";
    _queuePosition.enabled = NO;
    _queuePosition.value = 0;
    _queueElapsed.text = @"0:00";
    _queueDuration.text = @"0:00";
    _miniProgressWidth.constant = 0;
    [self setPlaybackStatus:@""];
}

- (void)replace:(NSArray *)songs {
    [self clear];
    [self invalidateQueueUndo];
    NSMutableArray<NSDictionary *> *entries = [NSMutableArray array];
    uint64_t next = 1;
    for (id song in songs) {
        NSDictionary *entry = [self entryFromItem:song entryId:next origin:@"queue"];
        if (!entry) continue;
        [entries addObject:entry];
        next++;
    }
    _songs = entries;
    _nextEntryId = next;
    _index = -1;
    _shuffled = NO;
    _shuffleOriginalIds = nil;
    _queueRevision++;
    _titleLabel.text = @"Pilih lagu";
    [self setPlaybackStatus:[NSString stringWithFormat:@"%lu lagu di antrean", (unsigned long)entries.count]];
    [self reloadAllTables];
    [self rebuildHome];
    [self refreshDerived];
    [self saveSnapshot];
}

- (void)refreshSearchFilterButtons {
    for (NSUInteger i = 0; i < _filterButtons.count; i++) {
        UIButton *button = _filterButtons[i];
        BOOL selected = i < _searchFilters.count && [_searchFilters[i] isEqualToString:_searchFilter];
        UIButtonConfiguration *cfg = button.configuration;
        cfg.baseForegroundColor = selected ? BWHex(@"FAF8F8") : BWHex(@"BDB9BC");
        cfg.background.backgroundColor = selected ? BWHex(@"DC1F3A") : BWHex(@"222124");
        cfg.background.strokeColor = selected ? UIColor.clearColor : [UIColor colorWithWhite:1 alpha:0.13];
        cfg.background.strokeWidth = selected ? 0 : 1;
        button.configuration = cfg;
        button.accessibilityTraits = selected ? (UIAccessibilityTraitButton | UIAccessibilityTraitSelected)
                                              : UIAccessibilityTraitButton;
    }
}

- (void)loadSearchHistory {
    _searchHistory = [NSMutableArray array];
    NSData *data = [NSData dataWithContentsOfURL:self.searchHistoryURL];
    if (!data.length) return;
    id raw = [NSJSONSerialization JSONObjectWithData:data options:0 error:NULL];
    if (![raw isKindOfClass:NSDictionary.class]) return;
    id entries = ((NSDictionary *)raw)[@"entries"];
    if (![entries isKindOfClass:NSArray.class] || [(NSArray *)entries count] > 20) return;
    NSMutableArray<NSString *> *parsed = [NSMutableArray array];
    for (id item in (NSArray *)entries) {
        if (![item isKindOfClass:NSString.class]) return;
        NSString *query = (NSString *)item;
        if (!query.length || query.length > 4096 ||
            ![query isEqualToString:[query stringByTrimmingCharactersInSet:NSCharacterSet.whitespaceAndNewlineCharacterSet]] ||
            [parsed containsObject:query]) return;
        [parsed addObject:query];
    }
    _searchHistory = parsed;
}

- (void)saveSearchHistory {
    NSDictionary *payload = @{@"entries": _searchHistory ?: @[]};
    NSData *data = [NSJSONSerialization dataWithJSONObject:payload options:0 error:NULL];
    if (!data.length) return;
    if (![NSFileManager.defaultManager createDirectoryAtURL:self.applicationDataDirectoryURL
                                                withIntermediateDirectories:YES attributes:nil error:NULL]) return;
    [data writeToURL:self.searchHistoryURL options:NSDataWritingAtomic error:NULL];
}

- (void)refreshSearchSuggestions {
    if (!_searchSuggestions) _searchSuggestions = [NSMutableArray array];
    [_searchSuggestions removeAllObjects];
    NSString *text = _searchBar ? [_searchBar.text stringByTrimmingCharactersInSet:NSCharacterSet.whitespaceAndNewlineCharacterSet] : @"";
    if (!text.length) {
        [_searchSuggestions addObjectsFromArray:_searchHistory ?: @[]];
    } else {
        NSString *lower = text.lowercaseString;
        for (NSString *entry in _searchHistory) {
            if ([entry.lowercaseString hasPrefix:lower]) [_searchSuggestions addObject:entry];
        }
    }
    _clearHistoryButton.enabled = _searchHistory.count > 0;
    _clearHistoryButton.alpha = _searchHistory.count > 0 ? 1.0 : 0.35;
    if (_searchShowingSuggestions) {
        _status.text = _searchHistory.count ? @"Riwayat pencarian" : @"Ketik lagu, artis, album, atau tempel tautan YouTube Music.";
        [_list reloadData];
    }
}

- (void)recordSearchQuery:(NSString *)text {
    NSString *query = [text stringByTrimmingCharactersInSet:NSCharacterSet.whitespaceAndNewlineCharacterSet];
    if (!query.length) return;
    if (!_searchHistory) _searchHistory = [NSMutableArray array];
    [_searchHistory removeObject:query];
    [_searchHistory insertObject:query atIndex:0];
    while (_searchHistory.count > 20) [_searchHistory removeLastObject];
    [self saveSearchHistory];
    [self refreshSearchSuggestions];
}

- (void)clearSearchHistory {
    [_searchHistory removeAllObjects];
    [_searchSuggestions removeAllObjects];
    [NSFileManager.defaultManager removeItemAtURL:self.searchHistoryURL error:NULL];
    [self refreshSearchSuggestions];
}

- (void)searchFilterTapped:(UIButton *)sender {
    NSInteger index = sender.tag;
    if (index < 0 || index >= (NSInteger)_searchFilters.count) return;
    NSString *filter = _searchFilters[index];
    if ([filter isEqualToString:_searchFilter]) return;
    _searchFilter = filter;
    [self refreshSearchFilterButtons];
    [self applyCurrentSearchFilter];
}

- (void)applyCurrentSearchFilter {
    NSArray<NSDictionary *> *raw = _searchRawResults ?: @[];
    NSMutableArray<NSDictionary *> *visible = [NSMutableArray array];
    if ([_searchFilter isEqualToString:@"Semua"] || [_searchFilter isEqualToString:@"Lagu"]) {
        [visible addObjectsFromArray:raw];
    } else if (raw.count) {
        NSMutableArray *tracks = [NSMutableArray arrayWithCapacity:raw.count];
        for (NSDictionary *item in raw) {
            if ([item[@"track"] isKindOfClass:NSDictionary.class]) [tracks addObject:item[@"track"]];
        }
        NSString *error = nil;
        id filtered = ApiCall(@"search.filter_tracks", @{@"filter": _searchFilter ?: @"Semua", @"tracks": tracks}, &error);
        if ([filtered isKindOfClass:NSArray.class]) {
            NSUInteger cursor = 0;
            for (id candidate in (NSArray *)filtered) {
                if (![candidate isKindOfClass:NSDictionary.class]) continue;
                for (NSUInteger i = cursor; i < raw.count; i++) {
                    if ([raw[i][@"track"] isEqualToDictionary:candidate]) {
                        [visible addObject:raw[i]];
                        cursor = i + 1;
                        break;
                    }
                }
            }
        }
    }
    _searchResults = visible;
    _searchRevision++;
    if (_searchShowingSuggestions) return;
    [_list reloadData];
    if (!raw.count) _status.text = @"Tidak ada lagu ditemukan.";
    else if (!visible.count) _status.text = [NSString stringWithFormat:@"Tidak ada hasil untuk filter %@.", _searchFilter];
    else if (visible.count != raw.count) _status.text = [NSString stringWithFormat:@"%lu dari %lu hasil",
        (unsigned long)visible.count, (unsigned long)raw.count];
    else _status.text = [NSString stringWithFormat:@"%lu hasil", (unsigned long)visible.count];
}

- (BOOL)looksLikeURL:(NSString *)text {
    NSString *lower = text.lowercaseString;
    if ([lower rangeOfString:@"://"].location != NSNotFound || [lower hasPrefix:@"youtu.be/"] ||
        [lower hasPrefix:@"youtube.com/"] || [lower hasPrefix:@"www.youtube.com/"] ||
        [lower hasPrefix:@"music.youtube.com/"] || [lower hasPrefix:@"m.youtube.com/"]) return YES;
    return [lower rangeOfString:@"youtube.com"].location != NSNotFound ||
        [lower rangeOfString:@"youtu.be"].location != NSNotFound;
}

- (void)openExternalMedia:(NSDictionary *)media {
    NSString *kind = media[@"kind"];
    NSString *ident = media[@"id"];
    NSString *label = [kind isEqualToString:@"playlist"] ? @"Playlist" : @"Artis";
    NSString *urlString = [kind isEqualToString:@"playlist"]
        ? [NSString stringWithFormat:@"https://music.youtube.com/playlist?list=%@", ident]
        : [NSString stringWithFormat:@"https://music.youtube.com/channel/%@", ident];
    _status.text = [NSString stringWithFormat:@"%@ dikenali. Buka di YouTube Music untuk melanjutkan.", label];
    UIAlertController *alert = [UIAlertController alertControllerWithTitle:label
        message:[NSString stringWithFormat:@"Halaman %@ belum dapat dimuat langsung di BloodWave. Buka di YouTube Music?", label.lowercaseString]
        preferredStyle:UIAlertControllerStyleAlert];
    NSURL *url = [NSURL URLWithString:urlString];
    [alert addAction:[UIAlertAction actionWithTitle:@"Buka di YouTube Music" style:UIAlertActionStyleDefault
        handler:^(__unused UIAlertAction *action) {
            if (url) [UIApplication.sharedApplication openURL:url options:@{} completionHandler:nil];
        }]];
    [alert addAction:[UIAlertAction actionWithTitle:@"Tutup" style:UIAlertActionStyleCancel handler:nil]];
    [self presentViewController:alert animated:YES completion:nil];
}

- (void)handleParsedMedia:(NSDictionary *)media {
    if ([media[@"kind"] isEqualToString:@"track"]) {
        NSString *videoId = media[@"id"];
        NSDictionary *track = [self normalizedTrack:@{@"video_id": videoId, @"title": videoId}];
        _status.text = [NSString stringWithFormat:@"Memutar tautan %@", videoId];
        [self playContext:@[@{@"media": media, @"track": track}] atIndex:0 origin:@"url"];
        return;
    }
    [self openExternalMedia:media];
}

- (void)runSearchForText:(NSString *)text {
    NSString *query = [text stringByTrimmingCharactersInSet:NSCharacterSet.whitespaceAndNewlineCharacterSet];
    if (!query.length) return;
    [self recordSearchQuery:query];
    [_searchTask cancel];
    _searchTask = nil;
    NSString *urlError = nil;
    id media = ApiCall(@"search.parse_url", @{@"text": query}, &urlError);
    if ([media isKindOfClass:NSDictionary.class]) {
        NSDictionary *normalized = [self normalizedMedia:media];
        if (normalized) {
            _searchShowingSuggestions = NO;
            ++_searchGeneration;
            [self handleParsedMedia:normalized];
            return;
        }
    }
    if ([self looksLikeURL:query]) {
        _searchShowingSuggestions = NO;
        ++_searchGeneration;
        _status.text = @"Tautan tidak valid. Gunakan tautan https YouTube Music atau YouTube yang publik dan didukung.";
        [_list reloadData];
        return;
    }
    NSUInteger token = ++_searchGeneration;
    _searchShowingSuggestions = NO;
    _status.text = @"Mencari…";
    [_list reloadData];
    __weak PlayerController *owner = self;
    _searchTask = FetchCatalog(query, ^(id page, NSString *error) {
        PlayerController *s = owner;
        if (!s || token != s->_searchGeneration) return;
        s->_searchTask = nil;
        if (error) [s applySearchFailureForToken:token reason:error];
        else [s applySearchPage:page token:token];
    });
}

- (void)submitSuggestionAtIndex:(NSInteger)index {
    if (index < 0 || index >= (NSInteger)_searchSuggestions.count) return;
    NSString *query = _searchSuggestions[index];
    _searchBar.text = query;
    _searchShowingSuggestions = NO;
    [_searchBar resignFirstResponder];
    [self runSearchForText:query];
}

- (void)applySearchFailureForToken:(NSUInteger)token reason:(NSString *)reason {
    if (token != _searchGeneration) return;
    _searchShowingSuggestions = NO;
    if ([reason isEqualToString:@"network"]) {
        _status.text = @"Pencarian gagal. Periksa koneksi lalu coba lagi; tautan rusak, privat, atau dibatasi wilayah dapat dibuka di YouTube Music. Hasil sebelumnya tetap tersedia.";
    } else {
        _status.text = @"Pencarian gagal. Data tidak valid atau tautan rusak, privat, atau dibatasi wilayah; coba lagi, buka file audio, atau buka di YouTube Music. Hasil sebelumnya tetap tersedia.";
    }
    [_list reloadData];
}

- (void)applySearchFailureForToken:(NSUInteger)token {
    [self applySearchFailureForToken:token reason:nil];
}

- (void)applySearchPage:(id)page token:(NSUInteger)token {
    if (token != _searchGeneration) return;
    if (![page isKindOfClass:NSDictionary.class] || ![page[@"items"] isKindOfClass:NSArray.class]) {
        [self applySearchFailureForToken:token reason:@"invalidData"];
        return;
    }
    NSArray *items = page[@"items"];
    NSMutableArray<NSDictionary *> *normalized = [NSMutableArray arrayWithCapacity:items.count];
    for (id raw in items) {
        if (![raw isKindOfClass:NSDictionary.class]) continue;
        NSDictionary *entry = [self entryFromItem:raw entryId:0 origin:@"search"];
        if ([entry[@"track"] isKindOfClass:NSDictionary.class] &&
            [entry[@"media"] isKindOfClass:NSDictionary.class])
            [normalized addObject:@{@"media": entry[@"media"], @"track": entry[@"track"]}];
    }
    _searchRawResults = normalized;
    _searchShowingSuggestions = NO;
    [self applyCurrentSearchFilter];
}

- (void)searchBarSearchButtonClicked:(UISearchBar *)search {
    [search resignFirstResponder];
    [self runSearchForText:search.text];
}

- (void)searchBarTextDidBeginEditing:(UISearchBar *)searchBar {
    if (![searchBar.text stringByTrimmingCharactersInSet:NSCharacterSet.whitespaceAndNewlineCharacterSet].length) {
        _searchShowingSuggestions = YES;
        [self refreshSearchSuggestions];
    }
}

- (void)searchBar:(UISearchBar *)searchBar textDidChange:(NSString *)searchText {
    NSString *trimmed = [searchText stringByTrimmingCharactersInSet:NSCharacterSet.whitespaceAndNewlineCharacterSet];
    _searchShowingSuggestions = trimmed.length == 0;
    if (_searchShowingSuggestions) {
        [self refreshSearchSuggestions];
    } else {
        [_searchSuggestions removeAllObjects];
        [_list reloadData];
    }
}

- (void)searchBarCancelButtonClicked:(UISearchBar *)searchBar {
    searchBar.text = @"";
    [searchBar resignFirstResponder];
    _searchShowingSuggestions = YES;
    [self refreshSearchSuggestions];
}

- (void)openAudio {
    UIDocumentPickerViewController *picker = [[UIDocumentPickerViewController alloc]
        initForOpeningContentTypes:@[UTTypeAudio] asCopy:YES];
    picker.allowsMultipleSelection = YES;
    picker.delegate = self;
    [self presentViewController:picker animated:YES completion:nil];
}

- (void)documentPicker:(UIDocumentPickerViewController *)controller didPickDocumentsAtURLs:(NSArray<NSURL *> *)urls {
    if (_pickingPlaylistImport) {
        _pickingPlaylistImport = NO;
        NSURL *url = urls.firstObject;
        NSData *data = url.isFileURL ? [NSData dataWithContentsOfURL:url] : nil;
        NSString *ident = data.length ? [self importPlaylistJSONData:data] : nil;
        if (!ident.length) {
            [self showDetailAlert:@"Impor gagal" message:@"File playlist tidak valid."];
            return;
        }
        [self openRootDetailWithKind:@"playlist" key:ident title:@"Playlist"];
        return;
    }
    NSMutableArray *queue = [NSMutableArray array];
    for (NSURL *url in urls) {
        if (!url.isFileURL) continue;
        NSURL *stored = [self persistentLocalCopyOfURL:url] ?: url;
        [self indexDeviceFileAtURL:stored originalURL:url source:@"device"];
        NSString *title = url.lastPathComponent.length ? url.lastPathComponent : stored.lastPathComponent;
        [queue addObject:@{@"title": title ?: @"", @"file": stored}];
    }
    if (queue.count) {
        [self replace:queue];
        [self refreshCounts];
        [_deviceList reloadData];
    }
}

- (void)rescanDeviceFiles {
    NSUInteger removed = [self rescanDeviceIndex];
    [_deviceList reloadData];
    [self showDetailAlert:@"Pindai ulang" message:[NSString stringWithFormat:@"%lu file tersedia, %lu duplikat atau hilang dibersihkan.", (unsigned long)_deviceIndex.count, (unsigned long)removed]];
}

- (void)insertNextItem:(id)item origin:(NSString *)origin {
    NSDictionary *entry = [self entryFromItem:item entryId:_nextEntryId origin:origin];
    if (!entry) return;
    [self invalidateQueueUndo];
    _nextEntryId++;
    NSMutableArray<NSDictionary *> *updated = [_songs mutableCopy];
    NSInteger at = updated.count;
    if (_index >= 0 && _index < (NSInteger)updated.count) at = _index + 1;
    if (at < 0) at = 0;
    if (at > (NSInteger)updated.count) at = updated.count;
    [updated insertObject:entry atIndex:at];
    _songs = updated;
    if (_index < 0 && _songs.count == 1) _index = 0;
    if (_shuffled && _shuffleOriginalIds) {
        NSMutableArray<NSNumber *> *original = [_shuffleOriginalIds mutableCopy];
        NSNumber *ident = entry[@"entry_id"];
        if ([ident isKindOfClass:NSNumber.class]) [original addObject:ident];
        _shuffleOriginalIds = original;
    }
    _queueRevision++;
    [self reloadAllTables];
    [self rebuildHome];
    [self refreshDerived];
    [self saveSnapshot];
}

- (void)appendQueueItem:(id)item origin:(NSString *)origin {
    NSDictionary *entry = [self entryFromItem:item entryId:_nextEntryId origin:origin];
    if (!entry) return;
    [self invalidateQueueUndo];
    _nextEntryId++;
    NSMutableArray<NSDictionary *> *updated = [_songs mutableCopy];
    [updated addObject:entry];
    _songs = updated;
    if (_index < 0 && _songs.count == 1) _index = 0;
    if (_shuffled && _shuffleOriginalIds) {
        NSMutableArray<NSNumber *> *original = [_shuffleOriginalIds mutableCopy];
        NSNumber *ident = entry[@"entry_id"];
        if ([ident isKindOfClass:NSNumber.class]) [original addObject:ident];
        _shuffleOriginalIds = original;
    }
    _queueRevision++;
    [self reloadAllTables];
    [self rebuildHome];
    [self refreshDerived];
    [self saveSnapshot];
}

- (void)playContext:(NSArray *)items atIndex:(NSInteger)index origin:(NSString *)origin {
    NSMutableArray<NSDictionary *> *entries = [NSMutableArray array];
    uint64_t next = 1;
    NSInteger target = -1;
    for (id item in items) {
        NSDictionary *entry = [self entryFromItem:item entryId:next origin:origin];
        if (!entry) continue;
        if ((NSInteger)entries.count == index) target = (NSInteger)entries.count;
        [entries addObject:entry];
        next++;
    }
    if (!entries.count) return;
    if (target < 0) target = MIN(MAX(index, 0), (NSInteger)entries.count - 1);
    [self invalidateQueueUndo];
    _songs = entries;
    _nextEntryId = next;
    _index = target;
    _shuffled = NO;
    _shuffleOriginalIds = nil;
    _queueRevision++;
    [self reloadAllTables];
    [self rebuildHome];
    [self refreshDerived];
    [self selectEntryAtIndex:_index];
}

- (void)playSearchItemAtIndex:(NSInteger)index {
    if (index < 0 || index >= (NSInteger)_searchResults.count) return;
    [self playContext:_searchResults atIndex:index origin:@"search"];
}

- (NSInteger)tableView:(UITableView *)table numberOfRowsInSection:(NSInteger)section {
    if (table == _list) return _searchShowingSuggestions ? _searchSuggestions.count : _searchResults.count;
    if (table == _detailList) return _detailRows.count;
    if (table == _deviceList) return _deviceIndex.count;
    return _songs.count;
}

- (UITableViewCell *)tableView:(UITableView *)table cellForRowAtIndexPath:(NSIndexPath *)path {
    UITableViewCell *cell = [table dequeueReusableCellWithIdentifier:@"song"];
    if (!cell) cell = [[UITableViewCell alloc] initWithStyle:UITableViewCellStyleSubtitle reuseIdentifier:@"song"];
    cell.backgroundColor = UIColor.clearColor;
    cell.selectionStyle = UITableViewCellSelectionStyleNone;
    cell.textLabel.font = [UIFont systemFontOfSize:16 weight:UIFontWeightSemibold];
    cell.detailTextLabel.font = [UIFont systemFontOfSize:14 weight:UIFontWeightRegular];
    cell.detailTextLabel.textColor = UIColor.secondaryLabelColor;
    if (table == _list) {
        if (_searchShowingSuggestions) {
            NSString *suggestion = path.row < (NSInteger)_searchSuggestions.count ? _searchSuggestions[path.row] : @"";
            cell.textLabel.text = suggestion;
            cell.detailTextLabel.text = @"Riwayat pencarian";
            cell.textLabel.textColor = BWHex(@"FAF8F8");
            cell.accessibilityLabel = [NSString stringWithFormat:@"Cari %@", suggestion];
            cell.accessoryView = nil;
            return cell;
        }
        NSDictionary *item = [self searchItemAtIndex:path.row];
        NSDictionary *track = [item[@"track"] isKindOfClass:NSDictionary.class] ? item[@"track"] : @{};
        NSString *title = [self titleForSong:track];
        NSString *artist = [self artistForSong:track];
        NSString *duration = [self durationTextForTrack:track];
        NSString *subtitle = artist.length
            ? (duration.length ? [NSString stringWithFormat:@"%@  ·  %@", artist, duration] : artist)
            : duration;
        cell.textLabel.text = title;
        cell.detailTextLabel.text = subtitle.length ? subtitle : nil;
        cell.textLabel.textColor = BWHex(@"FAF8F8");
        cell.accessibilityLabel = artist.length ? [NSString stringWithFormat:@"%@, %@", title, artist] : title;
        BWRowTarget *target = [BWRowTarget new];
        target.listId = BWListSearch;
        target.revision = _searchRevision;
        target.entryId = 0;
        target.index = path.row;
        BWTargetButton *menu = [[BWTargetButton alloc] initWithFrame:CGRectMake(0, 0, 48, 48)];
        menu.rowTarget = target;
        [menu setImage:[self symbol:@"ellipsis" pointSize:18 weight:UIImageSymbolWeightSemibold] forState:UIControlStateNormal];
        menu.tintColor = BWHex(@"BDB9BC");
        menu.accessibilityLabel = @"Opsi lainnya";
        [menu addTarget:self action:@selector(searchMenu:) forControlEvents:UIControlEventTouchUpInside];
        cell.accessoryView = menu;
    } else if (table == _detailList) {
        NSDictionary *row = path.row < (NSInteger)_detailRows.count ? _detailRows[path.row] : @{};
        cell.textLabel.text = row[@"title"] ?: @"";
        cell.detailTextLabel.text = [row[@"subtitle"] length] ? row[@"subtitle"] : nil;
        cell.textLabel.textColor = BWHex(@"FAF8F8");
        if ([row[@"row_type"] isEqualToString:@"track"]) {
            NSString *key = row[@"mediaKey"] ?: @"";
            NSString *currentKey = [self mediaIdentity:[self entryAtIndex:_index][@"media"]];
            if (key.length && [key isEqualToString:currentKey]) cell.textLabel.textColor = BWHex(@"FF7184");
            BWRowTarget *target = [BWRowTarget new];
            target.listId = BWListDetail;
            target.revision = _detailRevision;
            target.entryId = 0;
            target.index = path.row;
            target.mediaKey = key;
            BWTargetButton *menu = [[BWTargetButton alloc] initWithFrame:CGRectMake(0, 0, 48, 48)];
            menu.rowTarget = target;
            [menu setImage:[self symbol:@"ellipsis" pointSize:18 weight:UIImageSymbolWeightSemibold] forState:UIControlStateNormal];
            menu.tintColor = BWHex(@"BDB9BC");
            menu.accessibilityLabel = @"Opsi lainnya";
            [menu addTarget:self action:@selector(detailMenu:) forControlEvents:UIControlEventTouchUpInside];
            cell.accessoryView = menu;
        } else {
            UIImageView *chevron = [[UIImageView alloc] initWithImage:[self symbol:@"chevron.right" pointSize:14]];
            chevron.tintColor = BWHex(@"BDB9BC");
            chevron.contentMode = UIViewContentModeCenter;
            chevron.frame = CGRectMake(0, 0, 48, 48);
            cell.accessoryView = chevron;
        }
    } else if (table == _deviceList) {
        NSDictionary *record = path.row < (NSInteger)_deviceIndex.count ? _deviceIndex[path.row] : @{};
        NSString *title = record[@"title"] ?: @"Audio";
        NSString *folder = record[@"folder"] ?: @"";
        NSString *source = [record[@"source"] isEqualToString:@"uploaded"] ? @"Diunggah" : @"Perangkat";
        cell.textLabel.text = title;
        cell.detailTextLabel.text = folder.length ? [NSString stringWithFormat:@"%@ · %@", source, folder] : source;
        cell.textLabel.textColor = BWHex(@"FAF8F8");
        cell.accessibilityLabel = title;
        cell.accessoryView = nil;
    } else {
        NSDictionary *track = [self trackAt:path.row];
        NSString *title = [self titleForSong:track];
        NSString *artist = [self artistForSong:track];
        NSString *duration = [self durationTextForTrack:track];
        NSString *subtitle = artist.length
            ? (duration.length ? [NSString stringWithFormat:@"%@  ·  %@", artist, duration] : artist)
            : duration;
        cell.textLabel.text = title;
        cell.detailTextLabel.text = subtitle.length ? subtitle : nil;
        cell.textLabel.textColor = path.row == _index ? BWHex(@"FF7184") : BWHex(@"FAF8F8");
        cell.accessibilityLabel = artist.length ? [NSString stringWithFormat:@"%@, %@", title, artist] : title;
        cell.accessoryView = nil;
    }
    return cell;
}

- (void)tableView:(UITableView *)table didSelectRowAtIndexPath:(NSIndexPath *)path {
    [self.view endEditing:YES];
    if (table == _list) {
        if (_searchShowingSuggestions) {
            [self submitSuggestionAtIndex:path.row];
            return;
        }
        if (path.row < (NSInteger)_searchResults.count) [self playSearchItemAtIndex:path.row];
        return;
    }
    if (table == _detailList) {
        [self detailRowSelectedAtIndex:path.row];
        return;
    }
    if (table == _deviceList) {
        if (path.row >= (NSInteger)_deviceIndex.count) return;
        NSDictionary *record = _deviceIndex[path.row];
        if (![NSFileManager.defaultManager fileExistsAtPath:record[@"path"]]) return;
        NSDictionary *item = @{
            @"media": @{@"source": @"local", @"kind": @"file", @"id": record[@"path"]},
            @"track": @{
                @"video_id": @"",
                @"title": record[@"title"] ?: @"Audio",
                @"artist": record[@"artist"] ?: @"",
                @"album": record[@"album"] ?: @"",
                @"duration_ms": @0
            }
        };
        [self playItem:item origin:@"device"];
        return;
    }
    NSDictionary *entry = [self entryAtIndex:path.row];
    if (!entry) return;
    BWRowTarget *target = [BWRowTarget new];
    target.listId = BWListQueue;
    target.revision = _queueRevision;
    target.entryId = [entry[@"entry_id"] unsignedLongLongValue];
    target.index = path.row;
    if (![self validateTarget:target]) return;
    NSInteger index = [self indexOfEntryId:target.entryId];
    if (index >= 0) [self selectEntryAtIndex:index];
}

- (void)selectSongAtIndex:(NSInteger)index {
    if (index < 0 || index >= (NSInteger)_songs.count) return;
    [self selectEntryAtIndex:index];
}

- (void)selectEntryAtIndex:(NSInteger)index {
    [self selectEntryAtIndex:index autoplay:_active startPositionMs:0];
}

- (void)selectEntryAtIndex:(NSInteger)index autoplay:(BOOL)autoplay {
    [self selectEntryAtIndex:index autoplay:autoplay startPositionMs:0];
}

- (void)selectEntryAtIndex:(NSInteger)index autoplay:(BOOL)autoplay startPositionMs:(uint64_t)startPositionMs {
    if (index < 0 || index >= (NSInteger)_songs.count) return;
    [self clear];
    _index = index;
    _pendingPositionMs = startPositionMs;
    _lastKnownPositionMs = startPositionMs;
    [self reloadAllTables];
    NSDictionary *entry = _songs[index];
    NSDictionary *track = [entry[@"track"] isKindOfClass:NSDictionary.class] ? entry[@"track"] : @{};
    NSDictionary *media = [entry[@"media"] isKindOfClass:NSDictionary.class] ? entry[@"media"] : @{};
    _titleLabel.text = [self titleForSong:track];
    [self setPlaybackStatus:@"Memuat…"];
    [self rebuildHome];
    [self refreshDerived];
    [self saveSnapshot];
    NSString *source = [media[@"source"] isKindOfClass:NSString.class] ? media[@"source"] : @"";
    if ([source isEqualToString:@"local"]) {
        NSString *path = [media[@"id"] isKindOfClass:NSString.class] ? media[@"id"] : @"";
        [self prepare:path.length ? [NSURL fileURLWithPath:path] : nil autoplay:autoplay];
        return;
    }
    NSString *videoId = [media[@"id"] isKindOfClass:NSString.class] ? media[@"id"] : @"";
    if (!videoId.length && [track[@"video_id"] isKindOfClass:NSString.class]) videoId = track[@"video_id"];
    if (!videoId.length) {
        [self prepare:nil autoplay:autoplay];
        return;
    }
    NSUInteger token = _generation;
    __weak PlayerController *owner = self;
    _task = Fetch(YES, videoId, ^(id result) {
        PlayerController *s = owner;
        if (!s || token != s->_generation) return;
        s->_task = nil;
        [s prepare:result autoplay:autoplay];
    });
}

- (void)prepare:(NSURL *)url autoplay:(BOOL)autoplay {
    if (!url) {
        [self setPlaybackStatus:@"Lagu tidak tersedia. Pilih lagu lain."];
        return;
    }
    if (url.isFileURL && ![[NSFileManager defaultManager] fileExistsAtPath:url.path]) {
        [self setPlaybackStatus:@"File tidak ditemukan. Pilih lagu lain."];
        return;
    }
    [_player replaceCurrentItemWithPlayerItem:[AVPlayerItem playerItemWithURL:url]];
    uint64_t startMs = _pendingPositionMs;
    _pendingPositionMs = 0;
    if (startMs > 0) {
        double seconds = (double)startMs / 1000.0;
        [_player seekToTime:CMTimeMakeWithSeconds(seconds, 600)
            toleranceBefore:kCMTimeZero toleranceAfter:kCMTimeZero];
        _lastKnownPositionMs = startMs;
        _position.value = (float)seconds;
        _elapsedLabel.text = [self formatClock:seconds];
        _queuePosition.value = (float)seconds;
        _queueElapsed.text = [self formatClock:seconds];
    }
    if (autoplay && _active) [self play];
    else [self setPlaybackStatus:@"Siap"];
}

- (void)play {
    AVAudioSession *session = AVAudioSession.sharedInstance;
    if (![session setCategory:AVAudioSessionCategoryPlayback error:NULL] || ![session setActive:YES error:NULL]) {
        [self setPlaybackStatus:@"Audio sibuk. Tekan Putar untuk mencoba lagi."];
        return;
    }
    [_player play];
    [self syncPlayControl:YES];
    [self setPlaybackStatus:@"Diputar"];
    [self recordCurrentPlaybackIfNeeded];
}

- (void)toggle {
    if (!_player.currentItem) {
        NSInteger index = _index >= 0 ? _index : [self songAtPosition:0];
        if (index >= 0) [self selectEntryAtIndex:index];
    } else if (_player.timeControlStatus == AVPlayerTimeControlStatusPaused) [self play];
    else [self pause];
}

- (void)refreshRepeatButton {
    BOOL active = ![_repeatMode isEqualToString:@"off"];
    _repeatButton.selected = active;
    _repeatButton.tintColor = active ? BWHex(@"FF7184") : BWHex(@"BDB9BC");
    NSString *imageName = [_repeatMode isEqualToString:@"one"] ? @"repeat.1" : @"repeat";
    UIImage *image = [self symbol:imageName pointSize:21];
    [_repeatButton setImage:image forState:UIControlStateNormal];
    if ([_repeatMode isEqualToString:@"all"]) _repeatButton.accessibilityLabel = @"Ulangi semua aktif";
    else if ([_repeatMode isEqualToString:@"one"]) _repeatButton.accessibilityLabel = @"Ulangi satu aktif";
    else _repeatButton.accessibilityLabel = @"Ulangi mati";
}

- (void)repeat:(UIButton *)button {
    NSString *error = nil;
    id result = ApiCall(@"queue.repeat", @{@"mode": _repeatMode ?: @"off"}, &error);
    if ([result isKindOfClass:NSString.class]) _repeatMode = result;
    [self refreshRepeatButton];
    [self refreshDerived];
    [self saveSnapshot];
}

- (void)finishNatural {
    if (!_songs.count) return;
    NSDictionary *decision = [self queueNextDecisionNatural:YES];
    if (!decision) return;
    NSString *action = decision[@"action"];
    if ([action isEqualToString:@"play"]) {
        NSInteger index = [self indexOfEntryId:[decision[@"entry_id"] unsignedLongLongValue]];
        if (index >= 0) [self selectEntryAtIndex:index];
    } else if ([action isEqualToString:@"replay"]) {
        NSInteger index = [self indexOfEntryId:[decision[@"entry_id"] unsignedLongLongValue]];
        if (index >= 0 && index != _index) [self selectEntryAtIndex:index];
        else [self replayCurrentResume:YES];
    } else {
        [self clear];
        [self setPlaybackStatus:@"Akhir antrean"];
        [self saveSnapshot];
    }
}

- (void)replayCurrentResume:(BOOL)resume {
    if (_player.currentItem) {
        [_player seekToTime:kCMTimeZero];
        _lastKnownPositionMs = 0;
        [self saveSnapshot];
        if (resume && _active) [self play];
    } else if (_index >= 0 && _index < (NSInteger)_songs.count) {
        [self selectEntryAtIndex:_index];
    }
}

- (void)next {
    if (!_songs.count) return;
    NSDictionary *decision = [self queueNextDecisionNatural:NO];
    if (!decision) return;
    NSString *action = decision[@"action"];
    if ([action isEqualToString:@"play"]) {
        NSInteger index = [self indexOfEntryId:[decision[@"entry_id"] unsignedLongLongValue]];
        if (index >= 0) [self selectEntryAtIndex:index];
    } else if ([action isEqualToString:@"replay"]) {
        [self replayCurrentResume:YES];
    } else {
        [self clear];
        [self setPlaybackStatus:@"Akhir antrean"];
        [self saveSnapshot];
    }
}

- (void)previous {
    double time = CMTimeGetSeconds(_player.currentTime);
    uint64_t positionMs = (isfinite(time) && time > 0) ? (uint64_t)(time * 1000.0) : 0;
    NSDictionary *payload = @{
        @"ids": [self entryIds],
        @"current": @([self currentEntryId]),
        @"position_ms": @(positionMs),
        @"repeat": _repeatMode ?: @"off"
    };
    NSString *error = nil;
    id result = ApiCall(@"queue.previous", payload, &error);
    if (![result isKindOfClass:NSDictionary.class]) return;
    NSDictionary *decision = result;
    NSString *action = decision[@"action"];
    if ([action isEqualToString:@"play"]) {
        NSInteger index = [self indexOfEntryId:[decision[@"entry_id"] unsignedLongLongValue]];
        if (index >= 0) [self selectEntryAtIndex:index];
    } else if ([action isEqualToString:@"replay"]) {
        [self replayCurrentResume:NO];
    }
}

- (void)seek {
    double target = MAX(0, _position.value);
    [_player seekToTime:CMTimeMakeWithSeconds(target, 600)];
    _lastKnownPositionMs = (uint64_t)(target * 1000.0);
    [self saveSnapshot];
}

- (void)update:(CMTime)time {
    if (!_player.currentItem) return;
    if (_player.currentItem.status == AVPlayerItemStatusFailed) {
        [self clear];
        [self setPlaybackStatus:@"Pemutaran gagal. Pilih lagu lain."];
        return;
    }
#if TARGET_OS_SIMULATOR
    if ([NSProcessInfo.processInfo.arguments containsObject:@"--smoke"] && CMTimeGetSeconds(time) > 0.2) {
        if (!_waveControls.ready) return;
        puts("BloodWave WaveUI frame OK");
        puts("BloodWave playback OK");
        fflush(stdout);
        exit(0);
    }
#endif
    double duration = CMTimeGetSeconds(_player.currentItem.duration);
    _position.enabled = isfinite(duration) && duration > 0;
    if (_position.enabled && !_position.tracking) {
        _position.maximumValue = duration;
        _position.value = CMTimeGetSeconds(time);
    }
    double current = CMTimeGetSeconds(time);
    if (isfinite(current) && current >= 0 && (current > 0 || _lastKnownPositionMs == 0))
        _lastKnownPositionMs = (uint64_t)(current * 1000.0);
    _elapsedLabel.text = [self formatClock:current];
    _durationLabel.text = [self formatClock:duration];
    _queueElapsed.text = [self formatClock:current];
    _queueDuration.text = [self formatClock:duration];
    if (_queuePosition.enabled && !_queuePosition.tracking) {
        _queuePosition.maximumValue = duration;
        _queuePosition.value = current;
    }
    if (_miniProgressWidth) {
        double fraction = (isfinite(duration) && duration > 0 && isfinite(current))
            ? MIN(1, MAX(0, current / duration)) : 0;
        _miniProgressWidth.constant = fraction * MAX(0, _miniPlayerView.bounds.size.width - 40);
    }
    NSTimeInterval now = NSDate.date.timeIntervalSinceReferenceDate;
    if (_player.timeControlStatus == AVPlayerTimeControlStatusPlaying && now - _lastSaveTime >= 5.0) {
        [self saveSnapshot];
    }
}

- (void)ended:(NSNotification *)note { if (note.object == _player.currentItem) [self finishNatural]; }
- (void)failed:(NSNotification *)note {
    if (note.object == _player.currentItem) {
        [self clear];
        [self setPlaybackStatus:@"Pemutaran gagal. Pilih lagu lain."];
    }
}
- (void)interrupted:(NSNotification *)note {
    if ([note.userInfo[AVAudioSessionInterruptionTypeKey] unsignedIntegerValue] == AVAudioSessionInterruptionTypeBegan)
        [self pause];
}
@end

@interface SceneDelegate : UIResponder <UIWindowSceneDelegate>
@property (strong, nonatomic) UIWindow *window;
@end
@implementation SceneDelegate
- (void)scene:(UIScene *)scene willConnectToSession:(UISceneSession *)session options:(UISceneConnectionOptions *)options {
    self.window = [[UIWindow alloc] initWithWindowScene:(UIWindowScene *)scene];
    self.window.rootViewController = [PlayerController new];
    [self.window makeKeyAndVisible];
}
- (void)sceneDidBecomeActive:(UIScene *)scene {
    [(PlayerController *)self.window.rootViewController setForeground:YES];
#if TARGET_OS_SIMULATOR
    [(PlayerController *)self.window.rootViewController runSmokeTest];
#endif
}
- (void)sceneWillResignActive:(UIScene *)scene {
    [(PlayerController *)self.window.rootViewController setForeground:NO];
}
- (void)sceneDidEnterBackground:(UIScene *)scene {
    [(PlayerController *)self.window.rootViewController persistState];
}
- (void)sceneDidDisconnect:(UIScene *)scene {
    [(PlayerController *)self.window.rootViewController persistState];
}
@end

@interface AppDelegate : UIResponder <UIApplicationDelegate>
@end
@implementation AppDelegate
@end

int main(int argc, char **argv) {
    @autoreleasepool {
        return UIApplicationMain(argc, argv, nil, NSStringFromClass(AppDelegate.class));
    }
}
