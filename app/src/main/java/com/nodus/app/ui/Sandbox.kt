package com.nodus.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebViewRenderProcess
import android.webkit.WebViewRenderProcessClient
import java.io.ByteArrayInputStream

private const val MAX_DIALOGS = 20

/**
 * AI가 만들었거나 사용자가 고친 신뢰할 수 없는 코드를 실행하므로 앱 데이터에 닿을 통로를 두지 않는다:
 * addJavascriptInterface를 쓰지 않고, 파일/콘텐츠 접근과 쿠키를 끄고, 실제로 존재하지 않는 출처에서 실행한다.
 *
 * @param origin 출처가 같은 문서끼리는 저장한 데이터를 서로 읽을 수 있다. sandboxOrigin으로 나눈다.
 * @param dialogs alert, confirm, prompt를 띄워도 되는지. 창 위에 따로 뜨므로 잠금 화면도 가린다.
 */
@SuppressLint("SetJavaScriptEnabled")
fun createSandbox(
    context: Context,
    document: String,
    origin: String,
    dialogs: () -> Boolean,
    onConsole: (ConsoleMessage) -> Unit,
    onGone: () -> Unit,
): WebView = WebView(context).apply {
    // 정하지 않으면 높이가 WRAP_CONTENT가 되고, WebView는 그때 문서에 화면 높이를 0으로 알려 100vh나 innerHeight를 쓰는 그림이 잘린다.
    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    // 쿠키는 상위 도메인에 저장할 수 있어 출처를 나눠도 다른 코드의 미리보기가 읽는다.
    CookieManager.getInstance().setAcceptCookie(false)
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
        private var shown = 0

        /** 반복해서 띄우면 앱을 쓸 수 없게 되므로 문서마다 횟수를 제한한다. true면 띄우지 않고 취소로 답했다. */
        private fun block(result: JsResult): Boolean {
            if (dialogs() && ++shown <= MAX_DIALOGS) return false
            result.cancel()
            return true
        }

        override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult) = block(result)
        override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult) = block(result)
        override fun onJsPrompt(view: WebView, url: String, message: String, default: String?, result: JsPromptResult) = block(result)

        // 미리보기에는 떠나면 잃을 것이 없으므로 묻지 않는다.
        override fun onJsBeforeUnload(view: WebView, url: String, message: String, result: JsResult): Boolean {
            result.confirm()
            return true
        }

        override fun onConsoleMessage(message: ConsoleMessage): Boolean {
            onConsole(message)
            return true
        }
    }
    webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame) return false
            // 사용자가 직접 누른 웹 링크만 외부 브라우저로 넘기고 나머지 이동은 막는다.
            // POST로 보내는 양식에서는 불리지 않아 다른 페이지가 열릴 수 있지만, 그 페이지에도 위의 제한이 똑같이 적용된다.
            if (request.hasGesture() && request.url.scheme in setOf("http", "https")) {
                runCatching { view.context.startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
            }
            return true
        }

        /** 앱이 http를 허용하는 것은 등록한 AI 서버 때문이다. 미리보기의 코드가 암호화하지 않고 접속하거나 집 안의 기기를 부르지 못하게 한다. */
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
            if (request.url.scheme.equals("http", ignoreCase = true)) WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0))) else null

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            onGone()
            return true // false를 돌려주면 앱 프로세스까지 종료된다.
        }
    }
    // 모든 WebView가 렌더러 하나를 함께 쓰므로 무한 루프에 빠진 문서를 두면 다음 미리보기까지 멈춘다.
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

/**
 * 미리보기에서 실행한 모든 코드가 localStorage 등에 남긴 데이터를 지운다.
 * 출처 하나만 지우는 deleteOrigin은 Web SQL만 지운다고 문서에 적혀 있어 쓰지 않는다.
 */
fun clearSandboxStorage() {
    try {
        WebStorage.getInstance().deleteAllData()
        CookieManager.getInstance().removeAllCookies(null)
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
