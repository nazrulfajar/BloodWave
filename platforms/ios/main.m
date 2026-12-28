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

@interface PlayerController : UIViewController
    <UITableViewDataSource, UITableViewDelegate, UISearchBarDelegate, UIDocumentPickerDelegate>
@end

@implementation PlayerController {
    WaveControls *_waveControls;
    UITableView *_list;
    UILabel *_status, *_titleLabel;
    UIButton *_toggle;
    UISlider *_position;
    NSArray<NSDictionary *> *_songs;
    NSInteger _index;
    BOOL _repeat, _active;
    NSUInteger _generation;
    NSURLSessionDataTask *_task;
    AVPlayer *_player;
    id _clock;
    // UI sections/state (FigCraft mobile)
    UIScrollView *_homeSection, *_librarySection, *_settingsSection, *_playerSection;
    UIView *_searchSection, *_detailSection, *_deviceSection;
    UIView *_recapSection, *_queueSection, *_lyricsSection;
    NSArray<UIView *> *_sections;
    NSInteger _section, _beforePlayer, _beforeQueue, _tabIndex, _moodIndex;
    BOOL _shuffle;
    UIButton *_tabHome, *_tabSearch, *_tabLibrary, *_miniToggle, *_shuffleButton, *_repeatButton;
    UIView *_miniPlayerView;
    UILabel *_miniTitle, *_miniArtist, *_miniCoverLabel;
    NSLayoutConstraint *_miniProgressWidth;
    UILabel *_playerArtist, *_playerStatus, *_playerCoverLabel, *_elapsedLabel, *_durationLabel, *_nextLabel;
    UILabel *_queueNowTitle, *_queueNowArtist, *_queueCoverLabel, *_queueEmptyLabel;
    UILabel *_lyricsTitle, *_lyricsArtist, *_lyricsCoverLabel;
    UILabel *_detailTitle, *_detailSubtitle, *_detailEmptyLabel;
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
    return [UIImage systemImageNamed:name
      withConfiguration:[UIImageSymbolConfiguration configurationWithPointSize:point
                                                  weight:UIImageSymbolWeightSemibold]];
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
    UIButton *button = [self iconButton:name action:action accessibility:accessibility pointSize:20];
    button.backgroundColor = BWHex(@"222124");
    button.layer.cornerRadius = 24;
    button.layer.masksToBounds = YES;
    [button.widthAnchor constraintEqualToConstant:48].active = YES;
    [button.heightAnchor constraintEqualToConstant:48].active = YES;
    return button;
}

- (UIButton *)pillButton:(NSString *)title image:(NSString *)image action:(SEL)action
              background:(UIColor *)background foreground:(UIColor *)foreground {
    UIButtonConfiguration *cfg = [UIButtonConfiguration plainButtonConfiguration];
    cfg.attributedTitle = [[NSAttributedString alloc] initWithString:title
        attributes:@{NSFontAttributeName: [UIFont systemFontOfSize:16 weight:UIFontWeightSemibold]}];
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
    if (image.length) {
        cfg.image = [self symbol:image pointSize:18];
        cfg.imagePlacement = NSDirectionalRectEdgeLeading;
        cfg.imagePadding = 4;
    }
    cfg.baseForegroundColor = BWHex(@"FAF8F8");
    cfg.background.backgroundColor = BWHex(@"222124");
    cfg.background.cornerRadius = 11;
    cfg.contentInsets = NSDirectionalEdgeInsetsMake(8, 4, 8, 4);
    UIButton *button = [UIButton buttonWithConfiguration:cfg primaryAction:nil];
    [button addTarget:self action:action forControlEvents:UIControlEventTouchUpInside];
    button.accessibilityLabel = title;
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

- (NSString *)formatClock:(double)seconds {
    if (!isfinite(seconds) || seconds < 0) return @"0:00";
    NSInteger total = (NSInteger)seconds;
    return [NSString stringWithFormat:@"%ld:%02ld", (long)(total / 60), (long)(total % 60)];
}

- (UIView *)coverViewForSong:(NSDictionary *)song size:(CGFloat)size {
    UIView *cover = [UIView new];
    cover.backgroundColor = BWHex(@"222124");
    cover.layer.cornerRadius = size >= 100 ? 16 : 10;
    cover.layer.masksToBounds = YES;
    cover.translatesAutoresizingMaskIntoConstraints = NO;
    UILabel *initial = [self makeLabel:(song ? [self initialForTitle:[self titleForSong:song]] : @"BW")
        font:[UIFont systemFontOfSize:(size >= 100 ? 28 : 16) weight:UIFontWeightBold]
         color:BWHex(@"FF7184") lines:1];
    initial.tag = 99;
    initial.textAlignment = NSTextAlignmentCenter;
    [cover addSubview:initial];
    [NSLayoutConstraint activateConstraints:@[
        [initial.centerXAnchor constraintEqualToAnchor:cover.centerXAnchor],
        [initial.centerYAnchor constraintEqualToAnchor:cover.centerYAnchor],
        [initial.leadingAnchor constraintGreaterThanOrEqualToAnchor:cover.leadingAnchor],
        [initial.trailingAnchor constraintLessThanOrEqualToAnchor:cover.trailingAnchor]
    ]];
    if (size > 0) {
        [cover.widthAnchor constraintEqualToConstant:size].active = YES;
        [cover.heightAnchor constraintEqualToConstant:size].active = YES;
    }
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
    if (_playerStatus) _playerStatus.text = playing ? @"Diputar" : @"Dijeda";
}

- (void)reloadAllTables {
    [_list reloadData];
    [_queueList reloadData];
    [_deviceList reloadData];
    [_detailList reloadData];
}

- (void)refreshTabs {
    NSArray<UIButton *> *tabs = @[_tabHome, _tabSearch, _tabLibrary];
    for (NSUInteger i = 0; i < tabs.count; i++) {
        UIButton *button = tabs[i];
        if (!button) continue;
        BOOL active = i == (NSUInteger)_tabIndex;
        UIButtonConfiguration *cfg = button.configuration;
        cfg.baseForegroundColor = active ? BWHex(@"FF7184") : BWHex(@"BDB9BC");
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
        cfg.baseForegroundColor = selected ? BWHex(@"FAF8F8") : BWHex(@"FAF8F8");
        cfg.background.backgroundColor = selected ? BWHex(@"DC1F3A") : BWHex(@"222124");
        button.configuration = cfg;
        button.accessibilityTraits = selected ? (UIAccessibilityTraitButton | UIAccessibilityTraitSelected)
                                              : UIAccessibilityTraitButton;
    }
}

- (void)showSection:(NSInteger)section {
    if (section < 0 || section >= (NSInteger)_sections.count) return;
    _section = section;
    for (UIView *view in _sections) view.hidden = (view != _sections[section]);
    if (section == BWSectionHome) _tabIndex = 0;
    else if (section == BWSectionSearch) _tabIndex = 1;
    else if (section == BWSectionLibrary || section == BWSectionDetail || section == BWSectionDevice ||
             section == BWSectionSettings || section == BWSectionRecap) _tabIndex = 2;
    [self refreshTabs];
}

- (void)showHomeTab { [self showSection:BWSectionHome]; }
- (void)showSearchTab { [self showSection:BWSectionSearch]; }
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
    _detailKind = kind;
    _detailTitle.text = title;
    [self refreshCounts];
    [_detailList reloadData];
    [self showSection:BWSectionDetail];
}

- (void)openLikedDetail { [self showDetailWithKind:@"liked" title:@"Lagu Disukai"]; }
- (void)openPlaylistDetail { [self showDetailWithKind:@"playlist" title:@"Playlist"]; }
- (void)openRecentDetail { [self showDetailWithKind:@"recent" title:@"Baru Diputar"]; }
- (void)openArtistsDetail { [self showDetailWithKind:@"artists" title:@"Artis"]; }
- (void)openAlbumsDetail { [self showDetailWithKind:@"albums" title:@"Album"]; }

- (void)moodTapped:(UIButton *)button {
    _moodIndex = button.tag;
    [self refreshMoods];
}

- (void)cardTapped:(UIButton *)button { [self selectSongAtIndex:button.tag]; }
- (void)quickTapped:(UIButton *)button { [self selectSongAtIndex:button.tag]; }

- (void)quickMenu:(UIButton *)button {
    NSInteger index = button.tag;
    if (index < 0 || index >= (NSInteger)_songs.count) return;
    NSDictionary *song = _songs[index];
    NSString *title = [self titleForSong:song];
    NSString *artist = [self artistForSong:song];
    UIAlertController *sheet = [UIAlertController alertControllerWithTitle:title.length ? title : @"Lagu"
        message:artist.length ? artist : nil preferredStyle:UIAlertControllerStyleActionSheet];
    __weak PlayerController *weakSelf = self;
    [sheet addAction:[UIAlertAction actionWithTitle:@"Putar" style:UIAlertActionStyleDefault
        handler:^(__unused UIAlertAction *action) {
            PlayerController *s = weakSelf;
            if (s) s->_status.text = [NSString stringWithFormat:@"Putar \"%@\" — belum dimulai dari menu", title];
        }]];
    [sheet addAction:[UIAlertAction actionWithTitle:@"Acak" style:UIAlertActionStyleDefault
        handler:^(__unused UIAlertAction *action) {
            PlayerController *s = weakSelf;
            if (s) s->_status.text = @"Acak belum dimulai dari menu";
        }]];
    [sheet addAction:[UIAlertAction actionWithTitle:@"Lihat artis" style:UIAlertActionStyleDefault
        handler:^(__unused UIAlertAction *action) {
            PlayerController *s = weakSelf;
            if (s) s->_status.text = artist.length ? [NSString stringWithFormat:@"Artis: %@", artist]
                                                  : @"Artis tidak tersedia untuk lagu ini";
        }]];
    [sheet addAction:[UIAlertAction actionWithTitle:@"Tutup" style:UIAlertActionStyleCancel handler:nil]];
    sheet.popoverPresentationController.sourceView = button;
    sheet.popoverPresentationController.sourceRect = button.bounds;
    [self presentViewController:sheet animated:YES completion:nil];
}

- (void)toggleShuffle:(UIButton *)button {
    _shuffle = !_shuffle;
    button.tintColor = _shuffle ? BWHex(@"FF7184") : BWHex(@"BDB9BC");
    button.accessibilityLabel = _shuffle ? @"Acak aktif" : @"Acak";
    button.accessibilityTraits = _shuffle ? (UIAccessibilityTraitButton | UIAccessibilityTraitSelected)
                                          : UIAccessibilityTraitButton;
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
    BOOL empty = _songs.count == 0;
    _homeEmptyView.hidden = !empty;
    _listenHeader.hidden = empty;
    _homeCardsScroll.hidden = empty;
    _quickHeader.hidden = empty;
    _quickStack.hidden = empty;
    if (empty) return;
    for (NSUInteger i = 0; i < _songs.count; i++) {
        NSDictionary *song = [_songs[i] isKindOfClass:NSDictionary.class] ? _songs[i] : @{};
        NSString *title = [self titleForSong:song];
        NSString *artist = [self artistForSong:song];
        BOOL active = (NSInteger)i == _index;
        // Horizontal card (Dengarkan lagi)
        UIView *card = [UIView new];
        card.translatesAutoresizingMaskIntoConstraints = NO;
        [card.widthAnchor constraintEqualToConstant:140].active = YES;
        UIView *cover = [self coverViewForSong:song size:140];
        UILabel *cardTitle = [self makeLabel:title
            font:[UIFont systemFontOfSize:16 weight:UIFontWeightSemibold]
           color:(active ? BWHex(@"FF7184") : BWHex(@"FAF8F8")) lines:1];
        UILabel *cardArtist = [self makeLabel:artist
            font:[UIFont systemFontOfSize:14 weight:UIFontWeightRegular] color:BWHex(@"BDB9BC") lines:1];
        UIStackView *cardStack = [self verticalStack:@[cover, cardTitle, cardArtist] spacing:6];
        [card addSubview:cardStack];
        UIButton *cardTap = [UIButton buttonWithType:UIButtonTypeCustom];
        cardTap.tag = (NSInteger)i;
        cardTap.accessibilityLabel = artist.length ? [NSString stringWithFormat:@"%@, %@", title, artist] : title;
        [cardTap addTarget:self action:@selector(cardTapped:) forControlEvents:UIControlEventTouchUpInside];
        cardTap.translatesAutoresizingMaskIntoConstraints = NO;
        [card addSubview:cardTap];
        [NSLayoutConstraint activateConstraints:@[
            [cardStack.leadingAnchor constraintEqualToAnchor:card.leadingAnchor],
            [cardStack.topAnchor constraintEqualToAnchor:card.topAnchor],
            [cardStack.trailingAnchor constraintEqualToAnchor:card.trailingAnchor],
            [cardStack.bottomAnchor constraintEqualToAnchor:card.bottomAnchor],
            [cardTap.leadingAnchor constraintEqualToAnchor:card.leadingAnchor],
            [cardTap.topAnchor constraintEqualToAnchor:card.topAnchor],
            [cardTap.trailingAnchor constraintEqualToAnchor:card.trailingAnchor],
            [cardTap.bottomAnchor constraintEqualToAnchor:card.bottomAnchor]
        ]];
        [_homeCardsStack addArrangedSubview:card];
        // Quick row (Pilihan cepat), 64pt
        UIView *row = [UIView new];
        row.translatesAutoresizingMaskIntoConstraints = NO;
        [row.heightAnchor constraintEqualToConstant:64].active = YES;
        UIView *quickCover = [self coverViewForSong:song size:48];
        UILabel *quickTitle = [self makeLabel:title
            font:[UIFont systemFontOfSize:16 weight:UIFontWeightSemibold]
           color:(active ? BWHex(@"FF7184") : BWHex(@"FAF8F8")) lines:1];
        UILabel *quickArtist = [self makeLabel:artist
            font:[UIFont systemFontOfSize:14 weight:UIFontWeightRegular] color:BWHex(@"BDB9BC") lines:1];
        [quickTitle setContentCompressionResistancePriority:UILayoutPriorityDefaultLow forAxis:UILayoutConstraintAxisHorizontal];
        [quickArtist setContentCompressionResistancePriority:UILayoutPriorityDefaultLow forAxis:UILayoutConstraintAxisHorizontal];
        UIStackView *labels = [self verticalStack:@[quickTitle, quickArtist] spacing:2];
        UIView *line = [UIView new];
        line.backgroundColor = BWHex(@"302D31");
        line.translatesAutoresizingMaskIntoConstraints = NO;
        UIButton *quickTap = [UIButton buttonWithType:UIButtonTypeCustom];
        quickTap.tag = (NSInteger)i;
        quickTap.accessibilityLabel = artist.length ? [NSString stringWithFormat:@"%@, %@", title, artist] : title;
        [quickTap addTarget:self action:@selector(quickTapped:) forControlEvents:UIControlEventTouchUpInside];
        quickTap.translatesAutoresizingMaskIntoConstraints = NO;
        UIButton *menu = [self iconButton:@"ellipsis" action:@selector(quickMenu:) accessibility:@"Opsi lainnya" pointSize:20];
        menu.tag = (NSInteger)i;
        menu.tintColor = BWHex(@"BDB9BC");
        [row addSubview:quickCover];
        [row addSubview:labels];
        [row addSubview:line];
        [row addSubview:quickTap];
        [row addSubview:menu];
        [NSLayoutConstraint activateConstraints:@[
            [quickCover.leadingAnchor constraintEqualToAnchor:row.leadingAnchor],
            [quickCover.centerYAnchor constraintEqualToAnchor:row.centerYAnchor],
            [labels.leadingAnchor constraintEqualToAnchor:quickCover.trailingAnchor constant:12],
            [labels.centerYAnchor constraintEqualToAnchor:row.centerYAnchor],
            [labels.trailingAnchor constraintLessThanOrEqualToAnchor:menu.leadingAnchor constant:-8],
            [line.leadingAnchor constraintEqualToAnchor:labels.leadingAnchor],
            [line.trailingAnchor constraintEqualToAnchor:row.trailingAnchor],
            [line.bottomAnchor constraintEqualToAnchor:row.bottomAnchor],
            [line.heightAnchor constraintEqualToConstant:1],
            [quickTap.leadingAnchor constraintEqualToAnchor:row.leadingAnchor],
            [quickTap.topAnchor constraintEqualToAnchor:row.topAnchor],
            [quickTap.trailingAnchor constraintEqualToAnchor:menu.leadingAnchor],
            [quickTap.bottomAnchor constraintEqualToAnchor:row.bottomAnchor],
            [menu.trailingAnchor constraintEqualToAnchor:row.trailingAnchor constant:-8],
            [menu.centerYAnchor constraintEqualToAnchor:row.centerYAnchor]
        ]];
        [_quickStack addArrangedSubview:row];
    }
}

- (void)refreshCounts {
    NSUInteger count = _songs.count;
    NSMutableSet<NSString *> *artists = [NSMutableSet set];
    NSMutableDictionary<NSString *, NSNumber *> *artistCounts = [NSMutableDictionary dictionary];
    for (NSDictionary *song in _songs) {
        if (![song isKindOfClass:NSDictionary.class]) continue;
        NSString *artist = [self artistForSong:song];
        if (!artist.length) continue;
        [artists addObject:artist];
        artistCounts[artist] = @(artistCounts[artist].integerValue + 1);
    }
    NSString *countText = [NSString stringWithFormat:@"%lu lagu", (unsigned long)count];
    if (_libraryLikedDetail) _libraryLikedDetail.text = countText;
    if (_libraryPlaylistDetail) _libraryPlaylistDetail.text = countText;
    if (_libraryDeviceDetail) _libraryDeviceDetail.text = countText;
    if (_libraryRecentDetail) _libraryRecentDetail.text = countText;
    if (_libraryAlbumsDetail) _libraryAlbumsDetail.text = countText;
    if (_libraryArtistsDetail) {
        _libraryArtistsDetail.text = [NSString stringWithFormat:@"%lu artis", (unsigned long)artists.count];
    }
    if (_deviceCountLabel) _deviceCountLabel.text = countText;
    if (_deviceEmptyLabel) _deviceEmptyLabel.hidden = count > 0;
    if (_queueEmptyLabel) _queueEmptyLabel.hidden = count > 0;
    if (_detailSubtitle) {
        if (!count) _detailSubtitle.text = @"Belum ada lagu";
        else if ([_detailKind isEqualToString:@"artists"])
            _detailSubtitle.text = [NSString stringWithFormat:@"%lu artis · %lu lagu",
                                    (unsigned long)artists.count, (unsigned long)count];
        else if ([_detailKind isEqualToString:@"albums"])
            _detailSubtitle.text = countText;
        else _detailSubtitle.text = countText;
    }
    if (_detailEmptyLabel) _detailEmptyLabel.hidden = count > 0;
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
    NSDictionary *song = nil;
    if (_index >= 0 && _index < (NSInteger)_songs.count && [_songs[_index] isKindOfClass:NSDictionary.class])
        song = _songs[_index];
    NSString *title = song ? [self titleForSong:song] : (_songs.count ? @"Select a track" : @"Nothing playing");
    NSString *artist = song ? [self artistForSong:song] : @"";
    if (!artist.length)
        artist = (song && song[@"video_id"]) ? @"YouTube Music"
                 : (_songs.count ? @"Belum ada lagu yang dipilih" : @"Ketuk untuk memutar");
    _miniTitle.text = title;
    _miniArtist.text = artist;
    _playerArtist.text = artist;
    _lyricsTitle.text = title;
    _lyricsArtist.text = song ? [self artistForSong:song] : @"";
    _queueNowTitle.text = title;
    _queueNowArtist.text = artist;
    NSString *initial = song ? [self initialForTitle:title] : @"BW";
    _miniCoverLabel.text = initial;
    _playerCoverLabel.text = initial;
    _queueCoverLabel.text = initial;
    _lyricsCoverLabel.text = initial;
    NSString *nextText = @"Antrean kosong";
    if (_songs.count) {
        NSInteger nextIndex = -1;
        if (_index >= 0) {
            uint64_t next = bw_next(_index, _songs.count, _repeat);
            nextIndex = next < _songs.count ? (NSInteger)next : -1;
        } else {
            nextIndex = 0;
        }
        if (nextIndex >= 0 && [_songs[nextIndex] isKindOfClass:NSDictionary.class]) {
            NSDictionary *nextSong = _songs[nextIndex];
            NSString *nextTitle = [self titleForSong:nextSong];
            NSString *nextArtist = [self artistForSong:nextSong];
            nextText = nextArtist.length ? [NSString stringWithFormat:@"%@ · %@", nextTitle, nextArtist] : nextTitle;
        } else if (_index >= 0) {
            nextText = @"Akhir antrean";
        }
    }
    _nextLabel.text = nextText;
    [self refreshCounts];
}

#pragma mark - View Lifecycle

- (void)viewDidLayoutSubviews {
    [super viewDidLayoutSubviews];
    if (_homeGlowLayer && _homeSection) {
        _homeGlowLayer.frame = CGRectMake(0, 0, CGRectGetWidth(_homeSection.bounds), 360);
    }
}

- (void)viewDidLoad {
    [super viewDidLoad];
    _index = -1;
    _songs = @[];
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

    UILayoutGuide *guide = self.view.safeAreaLayoutGuide;
    [NSLayoutConstraint activateConstraints:@[
        [content.topAnchor constraintEqualToAnchor:guide.topAnchor],
        [content.leadingAnchor constraintEqualToAnchor:guide.leadingAnchor],
        [content.trailingAnchor constraintEqualToAnchor:guide.trailingAnchor],
        [content.bottomAnchor constraintEqualToAnchor:mini.topAnchor constant:-8],
        [mini.leadingAnchor constraintEqualToAnchor:guide.leadingAnchor constant:16],
        [mini.trailingAnchor constraintEqualToAnchor:guide.trailingAnchor constant:-16],
        [mini.heightAnchor constraintEqualToConstant:68],
        [mini.bottomAnchor constraintEqualToAnchor:tabBar.topAnchor constant:-8],
        [tabBar.leadingAnchor constraintEqualToAnchor:guide.leadingAnchor constant:16],
        [tabBar.trailingAnchor constraintEqualToAnchor:guide.trailingAnchor constant:-16],
        [tabBar.bottomAnchor constraintEqualToAnchor:guide.bottomAnchor constant:-8]
    ]];

    _homeSection = [self buildHomeSection:content];
    _searchSection = [self buildSearchSection:content];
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
        [NSLayoutConstraint activateConstraints:@[
            [sectionView.topAnchor constraintEqualToAnchor:content.topAnchor],
            [sectionView.leadingAnchor constraintEqualToAnchor:content.leadingAnchor],
            [sectionView.trailingAnchor constraintEqualToAnchor:content.trailingAnchor],
            [sectionView.bottomAnchor constraintEqualToAnchor:content.bottomAnchor]
        ]];
    }
    [self showSection:BWSectionHome];
    [self rebuildHome];
    [self refreshDerived];
    [self refreshMoods];
    [self syncPlayControl:NO];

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
}

#pragma mark - Build Mini Player

- (UIView *)buildMiniPlayer {
    // Mini player (above the custom tab bar)
    UIView *mini = [UIView new];
    mini.backgroundColor = BWHex(@"302429");
    mini.layer.cornerRadius = 20;
    mini.layer.masksToBounds = YES;
    mini.translatesAutoresizingMaskIntoConstraints = NO;
    [self.view addSubview:mini];
    UIView *miniCover = [self coverViewForSong:nil size:48];
    _miniCoverLabel = [self coverInitialLabel:miniCover];
    _miniTitle = [self makeLabel:@"Nothing playing"
        font:[UIFont systemFontOfSize:16 weight:UIFontWeightSemibold] color:BWHex(@"FAF8F8") lines:1];
    _miniArtist = [self makeLabel:@"Ketuk untuk memutar"
        font:[UIFont systemFontOfSize:14 weight:UIFontWeightRegular] color:BWHex(@"BDB9BC") lines:1];
    UIStackView *miniLabels = [self verticalStack:@[_miniTitle, _miniArtist] spacing:2];
    UIButton *miniOpen = [UIButton buttonWithType:UIButtonTypeCustom];
    miniOpen.accessibilityLabel = @"Buka pemutar";
    [miniOpen addTarget:self action:@selector(openPlayer) forControlEvents:UIControlEventTouchUpInside];
    miniOpen.translatesAutoresizingMaskIntoConstraints = NO;
    UIButton *miniPrev = [self iconButton:@"backward.end.fill" action:@selector(previous) accessibility:@"Sebelumnya" pointSize:20];
    _miniToggle = [self iconButton:@"play.fill" action:@selector(toggle) accessibility:@"Putar" pointSize:22];
    UIButton *miniNext = [self iconButton:@"forward.end.fill" action:@selector(next) accessibility:@"Berikutnya" pointSize:20];
    UIView *progressTrack = [UIView new];
    progressTrack.backgroundColor = [UIColor colorWithWhite:1 alpha:0.15];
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
        [miniLabels.trailingAnchor constraintLessThanOrEqualToAnchor:miniPrev.leadingAnchor constant:-8],
        [miniOpen.leadingAnchor constraintEqualToAnchor:mini.leadingAnchor],
        [miniOpen.topAnchor constraintEqualToAnchor:mini.topAnchor],
        [miniOpen.trailingAnchor constraintEqualToAnchor:miniLabels.trailingAnchor constant:12],
        [miniOpen.bottomAnchor constraintEqualToAnchor:mini.bottomAnchor],
        [progressTrack.leadingAnchor constraintEqualToAnchor:mini.leadingAnchor constant:20],
        [progressTrack.trailingAnchor constraintEqualToAnchor:mini.trailingAnchor constant:-20],
        [progressTrack.bottomAnchor constraintEqualToAnchor:mini.bottomAnchor],
        [progressTrack.heightAnchor constraintEqualToConstant:3],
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
    tabBar.translatesAutoresizingMaskIntoConstraints = NO;
    [self.view addSubview:tabBar];
    _tabHome = [self tabButton:@"Beranda" image:@"house" action:@selector(showHomeTab)];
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
        [tabBar.heightAnchor constraintEqualToConstant:66]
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
    UILabel *brand = [self makeLabel:@"BloodWave"
        font:[UIFont systemFontOfSize:26 weight:UIFontWeightBold] color:BWHex(@"FAF8F8") lines:1];
    UIButton *homeSearch = [self roundButton:@"magnifyingglass" action:@selector(showSearchTab) accessibility:@"Cari"];
    UIStackView *homeHeader = [self horizontalStack:@[brand, [self spacerView], homeSearch] spacing:12];
    homeHeader.alignment = UIStackViewAlignmentCenter;
    UIScrollView *moodScroll = [UIScrollView new];
    moodScroll.showsHorizontalScrollIndicator = NO;
    moodScroll.translatesAutoresizingMaskIntoConstraints = NO;
    UIStackView *moodStack = [self horizontalStack:@[] spacing:10];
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
        @[@"Senja akustik", @"sunset.fill"],
        @[@"Fokus", @"headphones"],
        @[@"Jazz malam", @"moon.fill"],
        @[@"Indie lokal", @"music.note"]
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
    UIButton *queueLink = [self pillButton:@"Antrean" image:@"chevron.right" action:@selector(openQueue)
                              background:UIColor.clearColor foreground:BWHex(@"FF7184")];
    _listenHeader = [self horizontalStack:@[listenTitle, [self spacerView], queueLink] spacing:12];
    ((UIStackView *)_listenHeader).alignment = UIStackViewAlignmentCenter;
    _homeCardsScroll = [UIScrollView new];
    _homeCardsScroll.showsHorizontalScrollIndicator = NO;
    _homeCardsScroll.translatesAutoresizingMaskIntoConstraints = NO;
    _homeCardsStack = [self horizontalStack:@[] spacing:16];
    [_homeCardsScroll addSubview:_homeCardsStack];
    [NSLayoutConstraint activateConstraints:@[
        [_homeCardsStack.topAnchor constraintEqualToAnchor:_homeCardsScroll.contentLayoutGuide.topAnchor],
        [_homeCardsStack.bottomAnchor constraintEqualToAnchor:_homeCardsScroll.contentLayoutGuide.bottomAnchor],
        [_homeCardsStack.leadingAnchor constraintEqualToAnchor:_homeCardsScroll.contentLayoutGuide.leadingAnchor],
        [_homeCardsStack.trailingAnchor constraintEqualToAnchor:_homeCardsScroll.contentLayoutGuide.trailingAnchor],
        [_homeCardsStack.heightAnchor constraintEqualToAnchor:_homeCardsScroll.frameLayoutGuide.heightAnchor],
        [_homeCardsScroll.heightAnchor constraintEqualToConstant:192]
    ]];
    UILabel *quickTitleLabel = [self makeLabel:@"Pilihan cepat"
        font:[UIFont systemFontOfSize:23 weight:UIFontWeightBold] color:BWHex(@"FAF8F8") lines:1];
    UIButton *quickSearchLink = [self pillButton:@"Cari lagu" image:@"chevron.right" action:@selector(showSearchTab)
                                    background:UIColor.clearColor foreground:BWHex(@"FF7184")];
    _quickHeader = [self horizontalStack:@[quickTitleLabel, [self spacerView], quickSearchLink] spacing:12];
    ((UIStackView *)_quickHeader).alignment = UIStackViewAlignmentCenter;
    _quickStack = [self verticalStack:@[] spacing:8];
    UILabel *emptyTitle = [self makeLabel:@"Belum ada lagu"
        font:[UIFont systemFontOfSize:23 weight:UIFontWeightBold] color:BWHex(@"FAF8F8") lines:1];
    UILabel *emptyDetail = [self makeLabel:@"Cari lagu atau buka file audio dari perangkatmu."
        font:[UIFont systemFontOfSize:14 weight:UIFontWeightRegular] color:BWHex(@"BDB9BC") lines:0];
    UIButton *emptySearchButton = [self pillButton:@"Cari lagu" image:@"magnifyingglass" action:@selector(showSearchTab)
                                      background:BWHex(@"DC1F3A") foreground:BWHex(@"FAF8F8")];
    UIButton *emptyOpenButton = [self pillButton:@"Buka file" image:@"folder" action:@selector(openAudio)
                                    background:BWHex(@"222124") foreground:BWHex(@"FAF8F8")];
    UIStackView *emptyActions = [self horizontalStack:@[emptySearchButton, emptyOpenButton] spacing:12];
    UIStackView *emptyStack = [self verticalStack:@[emptyTitle, emptyDetail, emptyActions] spacing:12];
    emptyStack.alignment = UIStackViewAlignmentLeading;
    _homeEmptyView = emptyStack;
    UIStackView *homeStack = [self verticalStack:@[homeHeader, moodScroll, _listenHeader, _homeCardsScroll,
                                                   _quickHeader, _quickStack, _homeEmptyView] spacing:16];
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

- (UIView *)buildSearchSection:(UIView *)content {
    // MARK: Cari (search bar + _list existing dipertahankan)
    _searchSection = [UIView new];
    _searchSection.backgroundColor = UIColor.clearColor;
    _searchSection.translatesAutoresizingMaskIntoConstraints = NO;
    [content addSubview:_searchSection];
    UILabel *searchTitle = [self makeLabel:@"Cari"
        font:[UIFont systemFontOfSize:34 weight:UIFontWeightBold] color:BWHex(@"FAF8F8") lines:1];
    UISearchBar *search = [UISearchBar new];
    search.placeholder = @"Cari lagu, artis, atau album";
    search.searchBarStyle = UISearchBarStyleMinimal;
    search.tintColor = BWHex(@"FF7184");
    search.searchTextField.backgroundColor = BWHex(@"302D31");
    search.searchTextField.textColor = BWHex(@"FAF8F8");
    search.searchTextField.tintColor = BWHex(@"FF7184");
    search.delegate = self;
    search.translatesAutoresizingMaskIntoConstraints = NO;
    _status = [self label:UIFontTextStyleSubheadline];
    _status.translatesAutoresizingMaskIntoConstraints = NO;
    _status.textColor = BWHex(@"BDB9BC");
    _status.text = @"Search for a song or open an audio file.";
    _list = [self makeTable];
    _list.keyboardDismissMode = UIScrollViewKeyboardDismissModeOnDrag;
    [_searchSection addSubview:searchTitle];
    [_searchSection addSubview:search];
    [_searchSection addSubview:_status];
    [_searchSection addSubview:_list];
    [NSLayoutConstraint activateConstraints:@[
        [searchTitle.topAnchor constraintEqualToAnchor:_searchSection.topAnchor constant:12],
        [searchTitle.leadingAnchor constraintEqualToAnchor:_searchSection.leadingAnchor constant:20],
        [searchTitle.trailingAnchor constraintEqualToAnchor:_searchSection.trailingAnchor constant:-20],
        [search.topAnchor constraintEqualToAnchor:searchTitle.bottomAnchor constant:8],
        [search.leadingAnchor constraintEqualToAnchor:_searchSection.leadingAnchor constant:16],
        [search.trailingAnchor constraintEqualToAnchor:_searchSection.trailingAnchor constant:-16],
        [_status.topAnchor constraintEqualToAnchor:search.bottomAnchor constant:8],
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
        [self libraryRowWithIcon:@"heart.fill" title:@"Lagu Disukai" action:@selector(openLikedDetail) detail:&_libraryLikedDetail separator:YES],
        [self libraryRowWithIcon:@"list.bullet" title:@"Playlist" action:@selector(openPlaylistDetail) detail:&_libraryPlaylistDetail separator:YES],
        [self libraryRowWithIcon:@"iphone" title:@"Lagu di Perangkat" action:@selector(showDeviceSection) detail:&_libraryDeviceDetail separator:YES],
        [self libraryRowWithIcon:@"clock.arrow.circlepath" title:@"Baru Diputar" action:@selector(openRecentDetail) detail:&_libraryRecentDetail separator:YES],
        [self libraryRowWithIcon:@"person.fill" title:@"Artis" action:@selector(openArtistsDetail) detail:&_libraryArtistsDetail separator:YES],
        [self libraryRowWithIcon:@"rectangle.stack" title:@"Album" action:@selector(openAlbumsDetail) detail:&_libraryAlbumsDetail separator:NO]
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
    UIStackView *detailHeader = [self headerWithBackAction:@selector(backToLibrary) title:@"Lagu Disukai"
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
    [_detailSection addSubview:detailHeader];
    [_detailSection addSubview:_detailSubtitle];
    [_detailSection addSubview:_detailList];
    [_detailSection addSubview:_detailEmptyLabel];
    [NSLayoutConstraint activateConstraints:@[
        [detailHeader.topAnchor constraintEqualToAnchor:_detailSection.topAnchor constant:12],
        [detailHeader.leadingAnchor constraintEqualToAnchor:_detailSection.leadingAnchor constant:20],
        [detailHeader.trailingAnchor constraintEqualToAnchor:_detailSection.trailingAnchor constant:-20],
        [_detailSubtitle.topAnchor constraintEqualToAnchor:detailHeader.bottomAnchor constant:12],
        [_detailSubtitle.leadingAnchor constraintEqualToAnchor:_detailSection.leadingAnchor constant:20],
        [_detailSubtitle.trailingAnchor constraintEqualToAnchor:_detailSection.trailingAnchor constant:-20],
        [_detailList.topAnchor constraintEqualToAnchor:_detailSubtitle.bottomAnchor constant:12],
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

- (UIView *)buildPlayerSection:(UIView *)content {
    // MARK: Pemutar (overlay di atas area konten; _position tetap di hierarki)
    _playerSection = [UIScrollView new];
    _playerSection.backgroundColor = BWHex(@"19181A");
    _playerSection.showsVerticalScrollIndicator = NO;
    _playerSection.translatesAutoresizingMaskIntoConstraints = NO;
    [content addSubview:_playerSection];
    UIButton *closePlayerButton = [self roundButton:@"chevron.down" action:@selector(closePlayer) accessibility:@"Kembali"];
    UILabel *playerTitle = [self makeLabel:@"Pemutar"
        font:[UIFont systemFontOfSize:17 weight:UIFontWeightBold] color:BWHex(@"FAF8F8") lines:1];
    playerTitle.textAlignment = NSTextAlignmentCenter;
    [playerTitle setContentCompressionResistancePriority:UILayoutPriorityDefaultLow forAxis:UILayoutConstraintAxisHorizontal];
    UIButton *lyricsButton = [self roundButton:@"quote.bubble" action:@selector(openLyrics) accessibility:@"Lirik"];
    UIButton *queueButton = [self roundButton:@"list.bullet" action:@selector(openQueue) accessibility:@"Antrean"];
    UIStackView *playerHeader = [self horizontalStack:@[closePlayerButton, playerTitle, lyricsButton, queueButton] spacing:12];
    playerHeader.alignment = UIStackViewAlignmentCenter;
    UIView *coverWrapper = [UIView new];
    coverWrapper.translatesAutoresizingMaskIntoConstraints = NO;
    UIView *playerCover = [self coverViewForSong:nil size:0];
    _playerCoverLabel = [self coverInitialLabel:playerCover];
    _playerCoverLabel.font = [UIFont systemFontOfSize:40 weight:UIFontWeightBold];
    [coverWrapper addSubview:playerCover];
    [NSLayoutConstraint activateConstraints:@[
        [playerCover.centerXAnchor constraintEqualToAnchor:coverWrapper.centerXAnchor],
        [playerCover.topAnchor constraintEqualToAnchor:coverWrapper.topAnchor],
        [playerCover.bottomAnchor constraintEqualToAnchor:coverWrapper.bottomAnchor],
        [playerCover.widthAnchor constraintEqualToAnchor:coverWrapper.widthAnchor multiplier:0.62],
        [playerCover.heightAnchor constraintEqualToAnchor:playerCover.widthAnchor]
    ]];
    _titleLabel = [self label:UIFontTextStyleHeadline];
    _titleLabel.font = [UIFont systemFontOfSize:23 weight:UIFontWeightBold];
    _titleLabel.textColor = BWHex(@"FAF8F8");
    _titleLabel.text = @"Nothing playing";
    _titleLabel.numberOfLines = 2;
    _titleLabel.translatesAutoresizingMaskIntoConstraints = NO;
    _playerStatus = [self makeLabel:@"Dijeda"
        font:[UIFont systemFontOfSize:14 weight:UIFontWeightMedium] color:BWHex(@"FF7184") lines:1];
    _playerStatus.textAlignment = NSTextAlignmentRight;
    UIStackView *playerTitleRow = [self horizontalStack:@[_titleLabel, _playerStatus] spacing:12];
    playerTitleRow.alignment = UIStackViewAlignmentCenter;
    _playerArtist = [self makeLabel:@""
        font:[UIFont systemFontOfSize:16 weight:UIFontWeightRegular] color:BWHex(@"BDB9BC") lines:1];
    _position = [UISlider new];
    _position.enabled = NO;
    _position.accessibilityLabel = @"Track position";
    _position.continuous = NO;
    _position.minimumTrackTintColor = BWHex(@"DC1F3A");
    _position.maximumTrackTintColor = BWHex(@"302D31");
    _position.tintColor = BWHex(@"DC1F3A");
    _position.translatesAutoresizingMaskIntoConstraints = NO;
    [_position addTarget:self action:@selector(seek) forControlEvents:UIControlEventValueChanged];
    _elapsedLabel = [self makeLabel:@"0:00"
        font:[UIFont systemFontOfSize:14 weight:UIFontWeightRegular] color:BWHex(@"BDB9BC") lines:1];
    _durationLabel = [self makeLabel:@"0:00"
        font:[UIFont systemFontOfSize:14 weight:UIFontWeightRegular] color:BWHex(@"BDB9BC") lines:1];
    _durationLabel.textAlignment = NSTextAlignmentRight;
    UIStackView *timeRow = [self horizontalStack:@[_elapsedLabel, [self spacerView], _durationLabel] spacing:12];
    UIButton *prevButton = [self iconButton:@"backward.end.fill" action:@selector(previous) accessibility:@"Sebelumnya" pointSize:24];
    UIButton *backButton = [self iconButton:@"gobackward.10" action:@selector(back10) accessibility:@"Mundur 10 detik" pointSize:24];
    _toggle = [UIButton buttonWithType:UIButtonTypeSystem];
    [_toggle setImage:[self symbol:@"play.fill" pointSize:28] forState:UIControlStateNormal];
    _toggle.tintColor = BWHex(@"FAF8F8");
    _toggle.backgroundColor = BWHex(@"DC1F3A");
    _toggle.layer.cornerRadius = 35;
    _toggle.layer.masksToBounds = YES;
    _toggle.accessibilityLabel = @"Putar";
    [_toggle addTarget:self action:@selector(toggle) forControlEvents:UIControlEventTouchUpInside];
    _toggle.translatesAutoresizingMaskIntoConstraints = NO;
    [_toggle.heightAnchor constraintEqualToConstant:70].active = YES;
    UIButton *forwardButton = [self iconButton:@"goforward.10" action:@selector(forward10) accessibility:@"Maju 10 detik" pointSize:24];
    UIButton *nextButton = [self iconButton:@"forward.end.fill" action:@selector(next) accessibility:@"Berikutnya" pointSize:24];
    UIStackView *controls = [self horizontalStack:@[prevButton, backButton, _toggle, forwardButton, nextButton] spacing:8];
    controls.distribution = UIStackViewDistributionFillEqually;
    controls.alignment = UIStackViewAlignmentCenter;
    _shuffleButton = [self iconButton:@"shuffle" action:@selector(toggleShuffle:) accessibility:@"Acak" pointSize:20];
    _shuffleButton.tintColor = BWHex(@"BDB9BC");
    _repeatButton = [self button:@"Repeat off" action:@selector(repeat:)];
    _repeatButton.tintColor = BWHex(@"BDB9BC");
    _repeatButton.titleLabel.font = [UIFont systemFontOfSize:14 weight:UIFontWeightMedium];
    _repeatButton.backgroundColor = BWHex(@"222124");
    _repeatButton.layer.cornerRadius = 24;
    _repeatButton.layer.masksToBounds = YES;
    UIStackView *secondaryRow = [self horizontalStack:@[_shuffleButton, _repeatButton] spacing:12];
    secondaryRow.distribution = UIStackViewDistributionFillEqually;
    secondaryRow.alignment = UIStackViewAlignmentCenter;
    UILabel *modeLabel = [self makeLabel:@"Mode=Geser"
        font:[UIFont systemFontOfSize:12 weight:UIFontWeightRegular] color:BWHex(@"BDB9BC") lines:1];
    modeLabel.textAlignment = NSTextAlignmentCenter;
    UIView *nextCard = [UIView new];
    nextCard.backgroundColor = BWHex(@"222124");
    nextCard.layer.cornerRadius = 16;
    nextCard.layer.masksToBounds = YES;
    nextCard.translatesAutoresizingMaskIntoConstraints = NO;
    [nextCard.heightAnchor constraintGreaterThanOrEqualToConstant:72].active = YES;
    UILabel *nextHeading = [self makeLabel:@"Berikutnya"
        font:[UIFont systemFontOfSize:16 weight:UIFontWeightBold] color:BWHex(@"FAF8F8") lines:1];
    _nextLabel = [self makeLabel:@"Antrean kosong"
        font:[UIFont systemFontOfSize:14 weight:UIFontWeightRegular] color:BWHex(@"BDB9BC") lines:2];
    UIStackView *nextLabels = [self verticalStack:@[nextHeading, _nextLabel] spacing:2];
    UIImageView *nextChevron = [[UIImageView alloc] initWithImage:[self symbol:@"chevron.up" pointSize:16]];
    nextChevron.tintColor = BWHex(@"FAF8F8");
    nextChevron.contentMode = UIViewContentModeCenter;
    nextChevron.translatesAutoresizingMaskIntoConstraints = NO;
    UIButton *nextTap = [UIButton buttonWithType:UIButtonTypeCustom];
    nextTap.accessibilityLabel = @"Berikutnya, buka antrean";
    [nextTap addTarget:self action:@selector(openQueue) forControlEvents:UIControlEventTouchUpInside];
    nextTap.translatesAutoresizingMaskIntoConstraints = NO;
    [nextCard addSubview:nextLabels];
    [nextCard addSubview:nextChevron];
    [nextCard addSubview:nextTap];
    [NSLayoutConstraint activateConstraints:@[
        [nextLabels.leadingAnchor constraintEqualToAnchor:nextCard.leadingAnchor constant:16],
        [nextLabels.centerYAnchor constraintEqualToAnchor:nextCard.centerYAnchor],
        [nextLabels.trailingAnchor constraintLessThanOrEqualToAnchor:nextChevron.leadingAnchor constant:-12],
        [nextChevron.trailingAnchor constraintEqualToAnchor:nextCard.trailingAnchor constant:-16],
        [nextChevron.centerYAnchor constraintEqualToAnchor:nextCard.centerYAnchor],
        [nextChevron.widthAnchor constraintEqualToConstant:28],
        [nextChevron.heightAnchor constraintEqualToConstant:28],
        [nextTap.leadingAnchor constraintEqualToAnchor:nextCard.leadingAnchor],
        [nextTap.topAnchor constraintEqualToAnchor:nextCard.topAnchor],
        [nextTap.trailingAnchor constraintEqualToAnchor:nextCard.trailingAnchor],
        [nextTap.bottomAnchor constraintEqualToAnchor:nextCard.bottomAnchor]
    ]];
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
    [transport.heightAnchor constraintEqualToConstant:70].active = YES;
    UIStackView *playerStack = [self verticalStack:@[playerHeader, coverWrapper, playerTitleRow, _playerArtist,
                                                     _position, timeRow, transport, secondaryRow, modeLabel, nextCard] spacing:12];
    [_playerSection addSubview:playerStack];
    [_waveControls didMoveToParentViewController:self];
    [NSLayoutConstraint activateConstraints:@[
        [playerStack.topAnchor constraintEqualToAnchor:_playerSection.contentLayoutGuide.topAnchor constant:12],
        [playerStack.bottomAnchor constraintEqualToAnchor:_playerSection.contentLayoutGuide.bottomAnchor constant:-16],
        [playerStack.leadingAnchor constraintEqualToAnchor:_playerSection.contentLayoutGuide.leadingAnchor constant:20],
        [playerStack.trailingAnchor constraintEqualToAnchor:_playerSection.frameLayoutGuide.trailingAnchor constant:-20]
    ]];
    return _playerSection;
}

#pragma mark - Build Queue

- (UIView *)buildQueueSection:(UIView *)content {
    // MARK: Antrean
    _queueSection = [UIView new];
    _queueSection.backgroundColor = BWHex(@"19181A");
    _queueSection.translatesAutoresizingMaskIntoConstraints = NO;
    [content addSubview:_queueSection];
    UIButton *closeQueueButton = [self roundButton:@"chevron.down" action:@selector(closeQueue) accessibility:@"Kembali"];
    UILabel *queueTitleLabel = [self makeLabel:@"Antrean"
        font:[UIFont systemFontOfSize:17 weight:UIFontWeightBold] color:BWHex(@"FAF8F8") lines:1];
    queueTitleLabel.textAlignment = NSTextAlignmentCenter;
    [queueTitleLabel setContentCompressionResistancePriority:UILayoutPriorityDefaultLow forAxis:UILayoutConstraintAxisHorizontal];
    UIButton *queueHeaderButton = [self roundButton:@"list.bullet" action:@selector(openQueue) accessibility:@"Antrean"];
    queueHeaderButton.backgroundColor = BWHex(@"DC1F3A");
    queueHeaderButton.tintColor = BWHex(@"FAF8F8");
    UIStackView *queueHeader = [self horizontalStack:@[closeQueueButton, queueTitleLabel, queueHeaderButton] spacing:12];
    queueHeader.alignment = UIStackViewAlignmentCenter;
    UIView *queueCover = [self coverViewForSong:nil size:48];
    _queueCoverLabel = [self coverInitialLabel:queueCover];
    _queueNowTitle = [self makeLabel:@"Nothing playing"
        font:[UIFont systemFontOfSize:17 weight:UIFontWeightBold] color:BWHex(@"FAF8F8") lines:1];
    _queueNowArtist = [self makeLabel:@""
        font:[UIFont systemFontOfSize:14 weight:UIFontWeightRegular] color:BWHex(@"BDB9BC") lines:1];
    UIStackView *queueNowLabels = [self verticalStack:@[_queueNowTitle, _queueNowArtist] spacing:2];
    UIStackView *queueNowRow = [self horizontalStack:@[queueCover, queueNowLabels] spacing:12];
    queueNowRow.alignment = UIStackViewAlignmentCenter;
    _queueList = [self makeTable];
    _queueEmptyLabel = [self makeLabel:@"Antrean kosong"
        font:[UIFont systemFontOfSize:17 weight:UIFontWeightSemibold] color:BWHex(@"BDB9BC") lines:1];
    _queueEmptyLabel.textAlignment = NSTextAlignmentCenter;
    [_queueSection addSubview:queueHeader];
    [_queueSection addSubview:queueNowRow];
    [_queueSection addSubview:_queueList];
    [_queueSection addSubview:_queueEmptyLabel];
    [NSLayoutConstraint activateConstraints:@[
        [queueHeader.topAnchor constraintEqualToAnchor:_queueSection.topAnchor constant:12],
        [queueHeader.leadingAnchor constraintEqualToAnchor:_queueSection.leadingAnchor constant:20],
        [queueHeader.trailingAnchor constraintEqualToAnchor:_queueSection.trailingAnchor constant:-20],
        [queueNowRow.topAnchor constraintEqualToAnchor:queueHeader.bottomAnchor constant:16],
        [queueNowRow.leadingAnchor constraintEqualToAnchor:_queueSection.leadingAnchor constant:20],
        [queueNowRow.trailingAnchor constraintEqualToAnchor:_queueSection.trailingAnchor constant:-20],
        [_queueList.topAnchor constraintEqualToAnchor:queueNowRow.bottomAnchor constant:12],
        [_queueList.leadingAnchor constraintEqualToAnchor:_queueSection.leadingAnchor],
        [_queueList.trailingAnchor constraintEqualToAnchor:_queueSection.trailingAnchor],
        [_queueList.bottomAnchor constraintEqualToAnchor:_queueSection.bottomAnchor],
        [_queueEmptyLabel.centerXAnchor constraintEqualToAnchor:_queueSection.centerXAnchor],
        [_queueEmptyLabel.centerYAnchor constraintEqualToAnchor:_queueSection.centerYAnchor],
        [_queueEmptyLabel.leadingAnchor constraintGreaterThanOrEqualToAnchor:_queueSection.leadingAnchor constant:20],
        [_queueEmptyLabel.trailingAnchor constraintLessThanOrEqualToAnchor:_queueSection.trailingAnchor constant:-20]
    ]];
    return _queueSection;
}

#pragma mark - Build Lyrics

- (UIView *)buildLyricsSection:(UIView *)content {
    // MARK: Lirik
    _lyricsSection = [UIView new];
    _lyricsSection.backgroundColor = BWHex(@"19181A");
    _lyricsSection.translatesAutoresizingMaskIntoConstraints = NO;
    [content addSubview:_lyricsSection];
    UIButton *lyricsBack = [self roundButton:@"chevron.left" action:@selector(closeLyrics) accessibility:@"Kembali"];
    UILabel *lyricsTitleLabel = [self makeLabel:@"Lirik"
        font:[UIFont systemFontOfSize:17 weight:UIFontWeightBold] color:BWHex(@"FAF8F8") lines:1];
    lyricsTitleLabel.textAlignment = NSTextAlignmentCenter;
    [lyricsTitleLabel setContentCompressionResistancePriority:UILayoutPriorityDefaultLow forAxis:UILayoutConstraintAxisHorizontal];
    UIButton *lyricsQueue = [self roundButton:@"list.bullet" action:@selector(openQueue) accessibility:@"Antrean"];
    UIStackView *lyricsHeader = [self horizontalStack:@[lyricsBack, lyricsTitleLabel, lyricsQueue] spacing:12];
    lyricsHeader.alignment = UIStackViewAlignmentCenter;
    UIView *lyricsCover = [self coverViewForSong:nil size:48];
    _lyricsCoverLabel = [self coverInitialLabel:lyricsCover];
    _lyricsTitle = [self makeLabel:@"Nothing playing"
        font:[UIFont systemFontOfSize:17 weight:UIFontWeightBold] color:BWHex(@"FAF8F8") lines:1];
    _lyricsArtist = [self makeLabel:@""
        font:[UIFont systemFontOfSize:14 weight:UIFontWeightRegular] color:BWHex(@"BDB9BC") lines:1];
    UIStackView *lyricsLabels = [self verticalStack:@[_lyricsTitle, _lyricsArtist] spacing:2];
    UIStackView *lyricsSongRow = [self horizontalStack:@[lyricsCover, lyricsLabels] spacing:12];
    lyricsSongRow.alignment = UIStackViewAlignmentCenter;
    UILabel *lyricsUnavailable = [self makeLabel:@"Lirik belum tersedia"
        font:[UIFont systemFontOfSize:23 weight:UIFontWeightBold] color:BWHex(@"BDB9BC") lines:1];
    lyricsUnavailable.textAlignment = NSTextAlignmentCenter;
    [_lyricsSection addSubview:lyricsHeader];
    [_lyricsSection addSubview:lyricsSongRow];
    [_lyricsSection addSubview:lyricsUnavailable];
    [NSLayoutConstraint activateConstraints:@[
        [lyricsHeader.topAnchor constraintEqualToAnchor:_lyricsSection.topAnchor constant:12],
        [lyricsHeader.leadingAnchor constraintEqualToAnchor:_lyricsSection.leadingAnchor constant:20],
        [lyricsHeader.trailingAnchor constraintEqualToAnchor:_lyricsSection.trailingAnchor constant:-20],
        [lyricsSongRow.topAnchor constraintEqualToAnchor:lyricsHeader.bottomAnchor constant:16],
        [lyricsSongRow.leadingAnchor constraintEqualToAnchor:_lyricsSection.leadingAnchor constant:20],
        [lyricsSongRow.trailingAnchor constraintEqualToAnchor:_lyricsSection.trailingAnchor constant:-20],
        [lyricsUnavailable.topAnchor constraintEqualToAnchor:lyricsSongRow.bottomAnchor constant:32],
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
    NSData *data = [@"{\"musicResponsiveListItemRenderer\":{\"navigationEndpoint\":{\"watchEndpoint\":{\"videoId\":\"abc\"}}}}" dataUsingEncoding:NSUTF8StringEncoding];
    NSData *parsed = Transform(2, data);
    NSString *tracks = [[NSString alloc] initWithData:parsed encoding:NSUTF8StringEncoding];
    if (!self.view.window || !fixture || ![tracks containsString:@"abc"] || bw_next(0, 2, false) != 1) abort();
    [self replace:@[@{@"file": fixture, @"title": @"Fixture"}]];
    [self showSection:BWSectionPlayer];
    [self selectSongAtIndex:0];
}
#endif

- (void)dealloc {
    [_task cancel];
    if (_clock) [_player removeTimeObserver:_clock];
    [NSNotificationCenter.defaultCenter removeObserver:self];
}

- (void)setForeground:(BOOL)active {
    _active = active;
    if (!active) [self pause];
}

- (void)pause {
    [_player pause];
    [self syncPlayControl:NO];
    if (_player.currentItem) _status.text = @"Paused";
    [AVAudioSession.sharedInstance setActive:NO withOptions:AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation error:NULL];
}

- (void)clear {
    _generation++;
    [_task cancel];
    _task = nil;
    [self pause];
    [_player replaceCurrentItemWithPlayerItem:nil];
    _position.enabled = NO;
    _position.value = 0;
    _elapsedLabel.text = @"0:00";
    _durationLabel.text = @"0:00";
    _miniProgressWidth.constant = 0;
}

- (void)replace:(NSArray *)songs {
    [self clear];
    _songs = songs;
    _index = -1;
    _titleLabel.text = @"Select a track";
    _status.text = [NSString stringWithFormat:@"%lu in queue", (unsigned long)songs.count];
    [self reloadAllTables];
    [self rebuildHome];
    [self refreshDerived];
}

- (void)searchBarSearchButtonClicked:(UISearchBar *)search {
    [search resignFirstResponder];
    NSString *text = [search.text stringByTrimmingCharactersInSet:NSCharacterSet.whitespaceAndNewlineCharacterSet];
    if (!text.length) return;
    [_task cancel];
    NSUInteger token = ++_generation;
    _status.text = @"Searching…";
    __weak PlayerController *owner = self;
    _task = Fetch(NO, text, ^(id result) {
        PlayerController *s = owner;
        if (!s || token != s->_generation) return;
        if (![result isKindOfClass:NSArray.class]) s->_status.text = @"Search failed. Try again or open audio.";
        else if (![result count]) s->_status.text = @"No tracks found.";
        else [s replace:result];
    });
}

- (void)openAudio {
    UIDocumentPickerViewController *picker = [[UIDocumentPickerViewController alloc]
        initForOpeningContentTypes:@[UTTypeAudio] asCopy:YES];
    picker.allowsMultipleSelection = YES;
    picker.delegate = self;
    [self presentViewController:picker animated:YES completion:nil];
}

- (void)documentPicker:(UIDocumentPickerViewController *)controller didPickDocumentsAtURLs:(NSArray<NSURL *> *)urls {
    NSMutableArray *queue = [NSMutableArray array];
    for (NSURL *url in urls) {
        if (url.isFileURL) [queue addObject:@{@"title":url.lastPathComponent, @"file":url}];
    }
    if (queue.count) [self replace:queue];
}

- (NSInteger)tableView:(UITableView *)table numberOfRowsInSection:(NSInteger)section { return _songs.count; }

- (UITableViewCell *)tableView:(UITableView *)table cellForRowAtIndexPath:(NSIndexPath *)path {
    UITableViewCell *cell = [table dequeueReusableCellWithIdentifier:@"song"];
    if (!cell) cell = [[UITableViewCell alloc] initWithStyle:UITableViewCellStyleSubtitle reuseIdentifier:@"song"];
    NSDictionary *song = _songs[path.row];
    NSString *title = [self titleForSong:song];
    NSString *artist = [self artistForSong:song];
    cell.backgroundColor = UIColor.clearColor;
    cell.selectionStyle = UITableViewCellSelectionStyleNone;
    cell.textLabel.font = [UIFont systemFontOfSize:16 weight:UIFontWeightSemibold];
    cell.detailTextLabel.font = [UIFont systemFontOfSize:14 weight:UIFontWeightRegular];
    cell.textLabel.text = title;
    cell.detailTextLabel.text = artist.length ? artist : nil;
    cell.textLabel.textColor = path.row == _index ? BWHex(@"FF7184") : BWHex(@"FAF8F8");
    cell.detailTextLabel.textColor = UIColor.secondaryLabelColor;
    cell.accessibilityLabel = artist.length ? [NSString stringWithFormat:@"%@, %@", title, artist] : title;
    return cell;
}

- (void)tableView:(UITableView *)table didSelectRowAtIndexPath:(NSIndexPath *)path {
    [self.view endEditing:YES];
    [self selectSongAtIndex:path.row];
}

- (void)selectSongAtIndex:(NSInteger)index {
    if (index < 0 || index >= (NSInteger)_songs.count) return;
    [self clear];
    _index = index;
    [self reloadAllTables];
    NSDictionary *song = _songs[index];
    _titleLabel.text = [self titleForSong:song];
    _status.text = @"Loading…";
    [self rebuildHome];
    [self refreshDerived];
    if (song[@"file"]) {
        [self prepare:song[@"file"]];
        return;
    }
    NSUInteger token = _generation;
    __weak PlayerController *owner = self;
    _task = Fetch(YES, song[@"video_id"], ^(id result) {
        PlayerController *s = owner;
        if (s && token == s->_generation) [s prepare:result];
    });
}

- (void)prepare:(NSURL *)url {
    if (!url) {
        _status.text = @"Track unavailable. Choose another song.";
        return;
    }
    [_player replaceCurrentItemWithPlayerItem:[AVPlayerItem playerItemWithURL:url]];
    if (_active) [self play];
    else _status.text = @"Ready";
}

- (void)play {
    AVAudioSession *session = AVAudioSession.sharedInstance;
    if (![session setCategory:AVAudioSessionCategoryPlayback error:NULL] || ![session setActive:YES error:NULL]) {
        _status.text = @"Audio busy. Press Play to retry.";
        return;
    }
    [_player play];
    [self syncPlayControl:YES];
    _status.text = @"Playing";
}

- (void)toggle {
    if (!_player.currentItem) [self selectSongAtIndex:MAX(0, _index)];
    else if (_player.timeControlStatus == AVPlayerTimeControlStatusPaused) [self play];
    else [self pause];
}

- (void)repeat:(UIButton *)button {
    _repeat = !_repeat;
    [button setTitle:_repeat ? @"Repeat all" : @"Repeat off" forState:UIControlStateNormal];
    button.tintColor = _repeat ? BWHex(@"FF7184") : BWHex(@"BDB9BC");
    if (_repeatButton && _repeatButton != button) {
        [_repeatButton setTitle:_repeat ? @"Repeat all" : @"Repeat off" forState:UIControlStateNormal];
        _repeatButton.tintColor = button.tintColor;
    }
    [self refreshDerived];
}

- (void)next {
    if (_index < 0) return;
    uint64_t next = bw_next(_index, _songs.count, _repeat);
    if (next < _songs.count) [self selectSongAtIndex:next];
    else {
        [self clear];
        _status.text = @"End of queue";
    }
}

- (void)previous {
    if (CMTimeGetSeconds(_player.currentTime) > 3) [_player seekToTime:kCMTimeZero];
    else if (_index > 0) [self selectSongAtIndex:_index - 1];
    else if (_index == 0) [self selectSongAtIndex:_repeat ? _songs.count - 1 : 0];
}

- (void)seek { [_player seekToTime:CMTimeMakeWithSeconds(_position.value, 600)]; }

- (void)update:(CMTime)time {
    if (!_player.currentItem) return;
    if (_player.currentItem.status == AVPlayerItemStatusFailed) {
        [self clear];
        _status.text = @"Playback failed. Choose another song.";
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
    _elapsedLabel.text = [self formatClock:current];
    _durationLabel.text = [self formatClock:duration];
    if (_miniProgressWidth) {
        double fraction = (isfinite(duration) && duration > 0 && isfinite(current))
            ? MIN(1, MAX(0, current / duration)) : 0;
        _miniProgressWidth.constant = fraction * _miniPlayerView.bounds.size.width;
    }
}

- (void)ended:(NSNotification *)note { if (note.object == _player.currentItem) [self next]; }
- (void)failed:(NSNotification *)note {
    if (note.object == _player.currentItem) {
        [self clear];
        _status.text = @"Playback failed. Choose another song.";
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
