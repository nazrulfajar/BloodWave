#import <Foundation/Foundation.h>
#import "bloodwave.h"

typedef void (^BWReply)(id result);
typedef void (^BWCatalogReply)(id page, NSString *error);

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

static uint64_t BWApiCounter = 0;

static id ApiCall(NSString *operation, id payload, NSString **errorOut) {
    if (errorOut) *errorOut = nil;
    if (![operation isKindOfClass:NSString.class] || !operation.length) {
        if (errorOut) *errorOut = @"invalidData";
        return nil;
    }
    uint64_t requestID = __atomic_add_fetch(&BWApiCounter, 1, __ATOMIC_RELAXED);
    NSDictionary *envelope = @{
        @"v": @1,
        @"id": @(requestID),
        @"op": operation,
        @"payload": payload ?: [NSNull null]
    };
    NSData *input = [NSJSONSerialization dataWithJSONObject:envelope options:0 error:NULL];
    if (!input.length || input.length > 8u * 1024u * 1024u) {
        if (errorOut) *errorOut = @"invalidData";
        return nil;
    }
    const NSUInteger maximum = 8u * 1024u * 1024u;
    NSUInteger capacity = 1024u * 1024u;
    NSMutableData *out = nil;
    uint64_t length = 0;
    for (;;) {
        out = [NSMutableData dataWithLength:capacity];
        length = bw_api(input.bytes, input.length, out.mutableBytes, out.length);
        if (!length) {
            if (errorOut) *errorOut = @"invalidData";
            return nil;
        }
        if (length <= out.length) break;
        if (capacity >= maximum) {
            if (errorOut) *errorOut = @"tooLarge";
            return nil;
        }
        NSUInteger next = capacity * 2;
        while (next < length && next < maximum) next *= 2;
        capacity = MIN(next, maximum);
    }
    out.length = (NSUInteger)length;
    id response = [NSJSONSerialization JSONObjectWithData:out options:0 error:NULL];
    if (![response isKindOfClass:NSDictionary.class]) {
        if (errorOut) *errorOut = @"invalidData";
        return nil;
    }
    NSDictionary *dict = response;
    id version = dict[@"v"];
    id responseID = dict[@"id"];
    if (![version isKindOfClass:NSNumber.class] || [version unsignedLongLongValue] != 1 ||
        ![responseID isKindOfClass:NSNumber.class] || [responseID unsignedLongLongValue] != requestID) {
        if (errorOut) *errorOut = @"invalidData";
        return nil;
    }
    id ok = dict[@"ok"];
    if (![ok isKindOfClass:NSNumber.class] || ![ok boolValue]) {
        id code = dict[@"error"];
        if (errorOut) *errorOut = [code isKindOfClass:NSString.class] ? code : @"invalidData";
        return nil;
    }
    id result = dict[@"result"];
    if (!result) {
        if (errorOut) *errorOut = @"invalidData";
        return nil;
    }
    return result;
}

static NSString *ApiFormatDuration(uint64_t ms) {
    NSString *error = nil;
    id result = ApiCall(@"media.format_duration", @{@"ms": @(ms)}, &error);
    return [result isKindOfClass:NSString.class] ? result : @"";
}

static NSURLSessionDataTask *FetchCatalog(NSString *value, BWCatalogReply reply) {
    NSData *spec = Transform(1, [value dataUsingEncoding:NSUTF8StringEncoding]);
    NSDictionary *request = spec ? [NSJSONSerialization JSONObjectWithData:spec options:0 error:NULL] : nil;
    if (![request isKindOfClass:NSDictionary.class] || ![request[@"url"] isKindOfClass:NSString.class]) {
        reply(nil, @"invalidData");
        return nil;
    }
    NSMutableURLRequest *post = [NSMutableURLRequest requestWithURL:[NSURL URLWithString:request[@"url"]]];
    post.HTTPMethod = @"POST";
    post.timeoutInterval = 15;
    id body = request[@"body"];
    post.HTTPBody = [NSJSONSerialization isValidJSONObject:body]
        ? [NSJSONSerialization dataWithJSONObject:body options:0 error:NULL] : nil;
    post.allHTTPHeaderFields = @{
        @"Content-Type": @"application/json",
        @"User-Agent": (request[@"agent"] ?: @""),
        @"X-YouTube-Client-Name": (request[@"client"] ?: @""),
        @"X-YouTube-Client-Version": (request[@"version"] ?: @"")
    };
    NSURLSessionDataTask *task = [NSURLSession.sharedSession dataTaskWithRequest:post
        completionHandler:^(NSData *data, NSURLResponse *response, NSError *error) {
            if (error.code == NSURLErrorCancelled) return;
            NSHTTPURLResponse *http = [response isKindOfClass:NSHTTPURLResponse.class]
                ? (NSHTTPURLResponse *)response : nil;
            if (error || http.statusCode != 200) {
                dispatch_async(dispatch_get_main_queue(), ^{ reply(nil, @"network"); });
                return;
            }
            id payload = data.length
                ? [NSJSONSerialization JSONObjectWithData:data options:0 error:NULL] : nil;
            if (![payload isKindOfClass:NSDictionary.class]) {
                dispatch_async(dispatch_get_main_queue(), ^{ reply(nil, @"invalidData"); });
                return;
            }
            NSString *apiError = nil;
            id page = ApiCall(@"catalog.search.parse", payload, &apiError);
            dispatch_async(dispatch_get_main_queue(), ^{
                if (![page isKindOfClass:NSDictionary.class]) reply(nil, apiError ?: @"invalidData");
                else reply(page, nil);
            });
        }];
    [task resume];
    return task;
}
