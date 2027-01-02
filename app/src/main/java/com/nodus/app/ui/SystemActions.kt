package com.nodus.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.nodus.app.tr

@Composable
fun rememberCopy(): (String) -> Unit {
    val context = LocalContext.current
    val fail = LocalFail.current
    return remember(context, fail) {
        { text ->
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            // 복사 완료 알림은 시스템이 직접 띄운다. 약 50만 자가 넘으면 프로세스 간 전송 한도(1MB)에 걸려 예외가 난다.
            try {
                clipboard.setPrimaryClip(ClipData.newPlainText("Caerbannog", text))
            } catch (_: RuntimeException) {
                fail(tr("내용이 너무 길어 복사할 수 없습니다. 파일로 저장하세요.", "The content is too long to copy. Save it as a file."))
            }
        }
    }
}

/** 시스템 공유 창으로 글을 내보낸다. */
@Composable
fun rememberShare(): (String) -> Unit {
    val context = LocalContext.current
    val fail = LocalFail.current
    return remember(context, fail) {
        { text ->
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            // 복사와 마찬가지로 너무 긴 글은 프로세스 간 전송 한도에 걸린다.
            try {
                context.startActivity(Intent.createChooser(send, null))
            } catch (_: RuntimeException) {
                fail(tr("내용이 너무 길어 공유할 수 없습니다. 파일로 저장하세요.", "The content is too long to share. Save it as a file."))
            }
        }
    }
}

/** 크레딧은 OpenRouter 웹에서만 충전할 수 있다. */
@Composable
fun rememberTopUp(): () -> Unit = rememberAccountPage("credits")

/** OpenRouter 계정의 설정 화면을 브라우저로 연다. */
@Composable
fun rememberAccountPage(page: String): () -> Unit {
    val context = LocalContext.current
    val fail = LocalFail.current
    return remember(context, fail, page) {
        {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://openrouter.ai/settings/$page")))
            }.onFailure { fail(tr("브라우저를 열 수 없습니다.", "Could not open a browser.")) }
        }
    }
}
