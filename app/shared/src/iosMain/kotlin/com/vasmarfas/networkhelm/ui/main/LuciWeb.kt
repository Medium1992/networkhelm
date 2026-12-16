@file:OptIn(ExperimentalForeignApi::class)

package com.vasmarfas.networkhelm.ui.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitView
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.cValue
import platform.CoreGraphics.CGRect
import platform.Foundation.NSError
import platform.Foundation.NSURL
import platform.Foundation.NSURLAuthenticationChallenge
import platform.Foundation.NSURLAuthenticationMethodServerTrust
import platform.Foundation.NSURLCredential
import platform.Foundation.NSURLRequest
import platform.Foundation.NSURLSessionAuthChallengeDisposition
import platform.Foundation.NSURLSessionAuthChallengePerformDefaultHandling
import platform.Foundation.NSURLSessionAuthChallengeUseCredential
import platform.Foundation.credentialForTrust
import platform.Foundation.serverTrust
import platform.WebKit.WKNavigation
import platform.WebKit.WKNavigationAction
import platform.WebKit.WKNavigationActionPolicy
import platform.WebKit.WKNavigationDelegateProtocol
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration
import platform.WebKit.WKWebsiteDataStore
import platform.darwin.NSObject

@Composable
internal actual fun LuciWeb(url: String, allowUntrusted: Boolean, modifier: Modifier, onFailure: (LuciFailure) -> Unit) {
    val origin = remember(url) { NSURL(string = url) }
    val delegate = remember(origin, allowUntrusted) {
        object : NSObject(), WKNavigationDelegateProtocol {
            override fun webView(
                webView: WKWebView,
                didReceiveAuthenticationChallenge: NSURLAuthenticationChallenge,
                completionHandler: (NSURLSessionAuthChallengeDisposition, NSURLCredential?) -> Unit,
            ) {
                val space = didReceiveAuthenticationChallenge.protectionSpace
                val trust = space.serverTrust
                if (allowUntrusted && origin.scheme == "https" && space.authenticationMethod == NSURLAuthenticationMethodServerTrust &&
                    trust != null && space.host == origin.host && space.port == (origin.port?.longValue ?: 443L)
                ) {
                    completionHandler(NSURLSessionAuthChallengeUseCredential, NSURLCredential.credentialForTrust(trust))
                } else completionHandler(NSURLSessionAuthChallengePerformDefaultHandling, null)
            }

            override fun webView(webView: WKWebView, decidePolicyForNavigationAction: WKNavigationAction, decisionHandler: (WKNavigationActionPolicy) -> Unit) {
                val target = decidePolicyForNavigationAction.request.URL
                val local = target != null && target.host == origin.host && target.scheme == origin.scheme &&
                    target.port == origin.port && target.user == null && target.password == null
                decisionHandler(if (local) WKNavigationActionPolicy.WKNavigationActionPolicyAllow else WKNavigationActionPolicy.WKNavigationActionPolicyCancel)
            }

            override fun webView(webView: WKWebView, didFailProvisionalNavigation: WKNavigation?, withError: NSError) {
                if (withError.code != -999L) onFailure(LuciFailure.Failed)
            }

            override fun webViewWebContentProcessDidTerminate(webView: WKWebView) {
                onFailure(LuciFailure.Failed)
            }
        }
    }
    UIKitView(
        factory = {
            val config = WKWebViewConfiguration().apply {
                websiteDataStore = WKWebsiteDataStore.nonPersistentDataStore()
            }
            WKWebView(cValue<CGRect>(), config).apply {
                navigationDelegate = delegate
                loadRequest(NSURLRequest.requestWithURL(origin))
            }
        },
        modifier = modifier,
        onRelease = {
            it.navigationDelegate = null
            it.stopLoading()
        },
    )
}
