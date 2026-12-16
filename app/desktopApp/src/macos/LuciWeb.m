#import <Cocoa/Cocoa.h>
#import <WebKit/WebKit.h>

@interface LuciWeb : NSObject <WKNavigationDelegate>
@property(nonatomic, strong) WKWebView *view;
@property(nonatomic, strong) NSURL *site;
@property(nonatomic) BOOL allowUntrusted;
@property(atomic) BOOL failed;
@end

@implementation LuciWeb
- (void)webView:(WKWebView *)webView didReceiveAuthenticationChallenge:(NSURLAuthenticationChallenge *)challenge
    completionHandler:(void (^)(NSURLSessionAuthChallengeDisposition, NSURLCredential *))handler {
    NSURLProtectionSpace *space = challenge.protectionSpace;
    if (self.allowUntrusted && [self.site.scheme isEqualToString:@"https"] &&
        [space.authenticationMethod isEqualToString:NSURLAuthenticationMethodServerTrust] && space.serverTrust &&
        [space.host isEqualToString:self.site.host] && space.port == (self.site.port ? self.site.port.integerValue : 443)) {
        handler(NSURLSessionAuthChallengeUseCredential, [NSURLCredential credentialForTrust:space.serverTrust]);
    } else {
        handler(NSURLSessionAuthChallengePerformDefaultHandling, nil);
    }
}

- (void)webView:(WKWebView *)webView decidePolicyForNavigationAction:(WKNavigationAction *)action
    decisionHandler:(void (^)(WKNavigationActionPolicy))handler {
    NSURL *url = action.request.URL;
    BOOL local = [url.host isEqualToString:self.site.host] && [url.scheme isEqualToString:self.site.scheme]
        && (url.port == self.site.port || [url.port isEqual:self.site.port]) && !url.user && !url.password;
    handler(local ? WKNavigationActionPolicyAllow : WKNavigationActionPolicyCancel);
}

- (void)webView:(WKWebView *)webView didFailProvisionalNavigation:(WKNavigation *)navigation withError:(NSError *)error {
    if (error.code != NSURLErrorCancelled) self.failed = YES;
}

- (void)webViewWebContentProcessDidTerminate:(WKWebView *)webView {
    self.failed = YES;
}
@end

void *luciOpen(long handle, const char *address, int allowUntrusted) {
    LuciWeb *panel = [LuciWeb new];
    panel.allowUntrusted = allowUntrusted == 1;
    panel.site = [NSURL URLWithString:[NSString stringWithUTF8String:address]];
    dispatch_async(dispatch_get_main_queue(), ^{
        for (NSWindow *window in NSApp.windows) {
            if ((long)(__bridge void *)window != handle) continue;
            WKWebViewConfiguration *config = [WKWebViewConfiguration new];
            config.websiteDataStore = [WKWebsiteDataStore nonPersistentDataStore];
            panel.view = [[WKWebView alloc] initWithFrame:NSZeroRect configuration:config];
            panel.view.navigationDelegate = panel;
            [window.contentView addSubview:panel.view];
            [panel.view loadRequest:[NSURLRequest requestWithURL:panel.site]];
            return;
        }
        panel.failed = YES;
    });
    return (__bridge_retained void *)panel;
}

void luciResize(void *ptr, int x, int y, int width, int height) {
    LuciWeb *panel = (__bridge LuciWeb *)ptr;
    dispatch_async(dispatch_get_main_queue(), ^{
        NSView *parent = panel.view.superview;
        NSRect rect = NSMakeRect(x, NSHeight(parent.window.frame) - y - height, width, height);
        panel.view.frame = [parent convertRect:rect fromView:nil];
    });
}

int luciFailed(void *ptr) {
    return ((__bridge LuciWeb *)ptr).failed;
}

void luciClose(void *ptr) {
    LuciWeb *panel = (__bridge_transfer LuciWeb *)ptr;
    dispatch_async(dispatch_get_main_queue(), ^{
        panel.view.navigationDelegate = nil;
        [panel.view stopLoading];
        [panel.view removeFromSuperview];
        panel.view = nil;
    });
}
