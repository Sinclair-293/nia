package com.nodus.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.util.Log
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebViewRenderProcess
import android.webkit.WebViewRenderProcessClient

/**
 * AI가 만들었거나 사용자가 고친 신뢰할 수 없는 코드를 실행하므로 앱 데이터에 닿을 통로를 두지 않는다:
 * addJavascriptInterface를 쓰지 않고, 파일/콘텐츠 접근을 끄고, 실제로 존재하지 않는 출처에서 실행한다.
 *
 * @param origin 출처가 같은 문서끼리는 저장한 데이터를 서로 읽을 수 있다. sandboxOrigin으로 나눈다.
 */
@SuppressLint("SetJavaScriptEnabled")
fun createSandbox(
    context: Context,
    document: String,
    origin: String,
    onConsole: (ConsoleMessage) -> Unit,
    onLoaded: (WebView) -> Unit = {},
    onGone: () -> Unit,
): WebView = WebView(context).apply {
    setBackgroundColor(Color.BLACK)
    settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        allowFileAccess = false
        allowContentAccess = false
        useWideViewPort = true
        loadWithOverviewMode = true
        mediaPlaybackRequiresUserGesture = true
    }
    webChromeClient = object : WebChromeClient() {
        override fun onConsoleMessage(message: ConsoleMessage): Boolean {
            onConsole(message)
            return true
        }
    }
    webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame) return false
            // 사용자가 직접 누른 웹 링크만 외부 브라우저로 넘기고 나머지 이동은 막는다.
            if (request.hasGesture() && request.url.scheme in setOf("http", "https")) {
                runCatching { view.context.startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
            }
            return true
        }

        override fun onPageFinished(view: WebView, url: String) = onLoaded(view)

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            onGone()
            return true // false를 돌려주면 앱 프로세스까지 종료된다.
        }
    }
    // 모든 WebView가 렌더러 하나를 함께 쓰므로 무한 루프에 빠진 문서를 두면 다음 미리보기와 콘솔까지 멈춘다.
    webViewRenderProcessClient = object : WebViewRenderProcessClient() {
        private var strikes = 0

        // 응답이 없는 동안 5초 이상의 간격으로 거듭 호출된다.
        override fun onRenderProcessUnresponsive(view: WebView, renderer: WebViewRenderProcess?) {
            if (++strikes >= 3) renderer?.terminate()
        }

        override fun onRenderProcessResponsive(view: WebView, renderer: WebViewRenderProcess?) {
            strikes = 0
        }
    }
    loadDataWithBaseURL(origin, document, "text/html", "utf-8", null)
}

/** 미리보기나 콘솔에서 실행한 코드가 localStorage 등에 남긴 데이터를 지운다. */
fun clearSandboxStorage(origins: Collection<String>) {
    try {
        val storage = WebStorage.getInstance()
        origins.forEach(storage::deleteOrigin)
    } catch (e: RuntimeException) {
        Log.e("Sandbox", "저장 공간을 지울 수 없음", e)
    }
}

/** 시스템 WebView가 업데이트 중이거나 꺼져 있으면 생성자가 예외를 던진다. 그때는 빈 화면을 두고 onFail을 부른다. */
fun sandboxOrBlank(context: Context, onFail: () -> Unit, create: () -> WebView): View = try {
    create()
} catch (e: RuntimeException) {
    Log.e("Sandbox", "WebView를 만들 수 없음", e)
    View(context).apply { post(onFail) }
}
