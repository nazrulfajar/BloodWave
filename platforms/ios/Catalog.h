#import <Foundation/Foundation.h>
#import "bloodwave.h"

typedef void (^BWReply)(id result);

static NSData *Transform(uint64_t operation, NSData *input) {
    if (!input || input.length > 8 * 1024 * 1024) return nil;
    NSMutableData *out = [NSMutableData dataWithLength:1024 * 1024];
    uint64_t length = bw_mobile(operation, input.bytes, input.length, out.mutableBytes, out.length);
    if (!length || length > out.length) return nil;
    out.length = length;
    return out;
}

static NSURLSessionDataTask *Fetch(BOOL player, NSString *value, BWReply reply) {
    uint64_t op = player ? 3 : 1;
    NSData *spec = Transform(op, [value dataUsingEncoding:NSUTF8StringEncoding]);
    NSDictionary *request = spec ? [NSJSONSerialization JSONObjectWithData:spec options:0 error:NULL] : nil;
    if (!request) {
        reply(nil);
        return nil;
    }
    NSMutableURLRequest *post = [NSMutableURLRequest requestWithURL:[NSURL URLWithString:request[@"url"]]];
    post.HTTPMethod = @"POST";
    post.timeoutInterval = 15;
    post.HTTPBody = [NSJSONSerialization dataWithJSONObject:request[@"body"] options:0 error:NULL];
    post.allHTTPHeaderFields = @{
        @"Content-Type": @"application/json", @"User-Agent": request[@"agent"],
        @"X-YouTube-Client-Name": request[@"client"], @"X-YouTube-Client-Version": request[@"version"]
    };
    if (player) [post setValue:@"https://www.youtube.com" forHTTPHeaderField:@"Origin"];
    NSURLSessionDataTask *task = [NSURLSession.sharedSession dataTaskWithRequest:post
        completionHandler:^(NSData *data, NSURLResponse *response, NSError *error) {
            if (error.code == NSURLErrorCancelled) return;
            NSData *result = nil;
            if (!error && [(NSHTTPURLResponse *)response statusCode] == 200)
                result = Transform(op + 1, data);
            id parsed = nil;
            if (result) {
                if (player) parsed = [NSURL URLWithString:[[NSString alloc] initWithData:result encoding:NSUTF8StringEncoding]];
                else parsed = [NSJSONSerialization JSONObjectWithData:result options:0 error:NULL];
            }
            dispatch_async(dispatch_get_main_queue(), ^{ reply(parsed); });
        }];
    [task resume];
    return task;
}
