#import <UIKit/UIKit.h>
#import <AVFoundation/AVFoundation.h>
#import <UniformTypeIdentifiers/UniformTypeIdentifiers.h>
#import "Catalog.h"

@interface PlayerController : UIViewController
    <UITableViewDataSource, UITableViewDelegate, UISearchBarDelegate, UIDocumentPickerDelegate>
@end

@implementation PlayerController {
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
}

- (UILabel *)label:(UIFontTextStyle)style {
    UILabel *label = [UILabel new];
    label.font = [UIFont preferredFontForTextStyle:style];
    label.adjustsFontForContentSizeCategory = YES;
    label.numberOfLines = 2;
    return label;
}

- (UIButton *)button:(NSString *)name action:(SEL)action {
    UIButton *button = [UIButton buttonWithType:UIButtonTypeSystem];
    [button setTitle:name forState:UIControlStateNormal];
    [button addTarget:self action:action forControlEvents:UIControlEventTouchUpInside];
    [button.heightAnchor constraintGreaterThanOrEqualToConstant:44].active = YES;
    button.titleLabel.adjustsFontSizeToFitWidth = YES;
    return button;
}

- (void)viewDidLoad {
    [super viewDidLoad];
    _index = -1;
    _songs = @[];
    self.overrideUserInterfaceStyle = UIUserInterfaceStyleDark;
    self.view.backgroundColor = [UIColor colorWithRed:.114 green:.078 blue:.125 alpha:1];
    self.view.tintColor = [UIColor colorWithRed:1 green:.588 blue:.714 alpha:1];
    UILabel *heading = [self label:UIFontTextStyleTitle1];
    heading.text = @"BloodWave";
    UIStackView *header = [[UIStackView alloc] initWithArrangedSubviews:@[
        heading, [self button:@"Open audio" action:@selector(openAudio)]]];
    UISearchBar *search = [UISearchBar new];
    search.placeholder = @"Search YouTube Music";
    search.searchBarStyle = UISearchBarStyleMinimal;
    search.delegate = self;
    _status = [self label:UIFontTextStyleSubheadline];
    _status.textColor = UIColor.secondaryLabelColor;
    _status.text = @"Search for a song or open an audio file.";
    _list = [[UITableView alloc] initWithFrame:CGRectZero style:UITableViewStylePlain];
    _list.backgroundColor = UIColor.clearColor;
    _list.dataSource = self;
    _list.delegate = self;
    _list.keyboardDismissMode = UIScrollViewKeyboardDismissModeOnDrag;
    _titleLabel = [self label:UIFontTextStyleHeadline];
    _titleLabel.text = @"Nothing playing";
    _position = [UISlider new];
    _position.enabled = NO;
    _position.accessibilityLabel = @"Track position";
    _position.continuous = NO;
    [_position addTarget:self action:@selector(seek) forControlEvents:UIControlEventValueChanged];
    _toggle = [self button:@"Play" action:@selector(toggle)];
    UIStackView *controls = [[UIStackView alloc] initWithArrangedSubviews:@[
        [self button:@"Prev" action:@selector(previous)], _toggle,
        [self button:@"Next" action:@selector(next)], [self button:@"Repeat off" action:@selector(repeat:)]
    ]];
    controls.distribution = UIStackViewDistributionFillEqually;
    UIStackView *stack = [[UIStackView alloc] initWithArrangedSubviews:@[
        header, search, _status, _list, _titleLabel, _position, controls
    ]];
    stack.axis = UILayoutConstraintAxisVertical;
    stack.spacing = 8;
    stack.translatesAutoresizingMaskIntoConstraints = NO;
    [self.view addSubview:stack];
    UILayoutGuide *guide = self.view.safeAreaLayoutGuide;
    [NSLayoutConstraint activateConstraints:@[
        [stack.topAnchor constraintEqualToAnchor:guide.topAnchor constant:8],
        [stack.bottomAnchor constraintEqualToAnchor:guide.bottomAnchor constant:-8],
        [stack.leadingAnchor constraintEqualToAnchor:guide.leadingAnchor constant:18],
        [stack.trailingAnchor constraintEqualToAnchor:guide.trailingAnchor constant:-18]
    ]];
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

#if TARGET_OS_SIMULATOR
- (void)runSmokeTest {
    if (![NSProcessInfo.processInfo.arguments containsObject:@"--smoke"]) return;
    NSURL *fixture = [NSBundle.mainBundle URLForResource:@"fixture" withExtension:@"wav"];
    NSData *data = [@"{\"musicResponsiveListItemRenderer\":{\"navigationEndpoint\":{\"watchEndpoint\":{\"videoId\":\"abc\"}}}}" dataUsingEncoding:NSUTF8StringEncoding];
    NSData *parsed = Transform(2, data);
    NSString *tracks = [[NSString alloc] initWithData:parsed encoding:NSUTF8StringEncoding];
    if (!self.view.window || !fixture || ![tracks containsString:@"abc"] || bw_next(0, 2, false) != 1) abort();
    [self replace:@[@{@"file": fixture, @"title": @"Fixture"}]];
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
    [_toggle setTitle:@"Play" forState:UIControlStateNormal];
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
}

- (void)replace:(NSArray *)songs {
    [self clear];
    _songs = songs;
    _index = -1;
    _titleLabel.text = @"Select a track";
    _status.text = [NSString stringWithFormat:@"%lu in queue", (unsigned long)songs.count];
    [_list reloadData];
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
    cell.backgroundColor = UIColor.clearColor;
    cell.textLabel.text = [song[@"title"] length] ? song[@"title"] : song[@"video_id"];
    cell.detailTextLabel.text = song[@"artist"];
    cell.textLabel.textColor = path.row == _index ? self.view.tintColor : UIColor.labelColor;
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
    [_list reloadData];
    NSDictionary *song = _songs[index];
    _titleLabel.text = [song[@"title"] length] ? song[@"title"] : song[@"video_id"];
    _status.text = @"Loading…";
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
    [_toggle setTitle:@"Pause" forState:UIControlStateNormal];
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
