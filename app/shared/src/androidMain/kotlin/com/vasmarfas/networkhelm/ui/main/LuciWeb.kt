package com.vasmarfas.networkhelm.ui.main

import android.annotation.SuppressLint
import android.net.Uri
import android.net.http.SslError
import android.security.NetworkSecurityPolicy
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal actual fun LuciWeb(url: String, allowUntrusted: Boolean, modifier: Modifier, onFailure: (LuciFailure) -> Unit) {
    val context = LocalContext.current
    val origin = remember(url) { Uri.parse(url) }
    if (origin.scheme == "http" && !NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted(origin.host)) {
        LaunchedEffect(url) { onFailure(LuciFailure.Blocked) }
        return
    }
    val view = remember(context, url, allowUntrusted) {
        try {
            WebView(context)
        } catch (e: RuntimeException) {
            null
        }
    }
    if (view == null) {
        LaunchedEffect(url) { onFailure(LuciFailure.Unavailable) }
        return
    }
    AndroidView(
        factory = {
            view.apply {
                settings.apply {
                    allowFileAccess = false
                    allowContentAccess = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    setSupportMultipleWindows(false)
                }
                webViewClient = object : WebViewClient() {
                    override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                        val target = Uri.parse(error.url)
                        val here = origin.scheme == "https" && target.scheme == origin.scheme &&
                            target.encodedAuthority == origin.encodedAuthority && target.userInfo == null
                        if (allowUntrusted && here) {
                            handler.proceed()
                        } else {
                            handler.cancel()
                            if (here) onFailure(LuciFailure.Failed)
                        }
                    }

                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        val target = request.url
                        return target.scheme != origin.scheme || target.encodedAuthority != origin.encodedAuthority
                    }

                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                        if (request.isForMainFrame) onFailure(LuciFailure.Failed)
                    }

                    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, error: WebResourceResponse) {
                        if (request.isForMainFrame && error.statusCode >= 400 && error.statusCode !in listOf(401, 403)) onFailure(LuciFailure.Failed)
                    }

                    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                        onFailure(LuciFailure.Failed)
                        return true
                    }
                }
                loadUrl(url)
            }
        },
        modifier = modifier,
        onRelease = {
            if (allowUntrusted) it.clearSslPreferences()
            it.stopLoading()
            it.webViewClient = WebViewClient()
            it.destroy()
        },
    )
}
