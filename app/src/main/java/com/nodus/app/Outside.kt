package com.nodus.app

import android.os.SystemClock
import com.nodus.app.data.DeviceAuth
import com.nodus.app.data.MlKitReader
import com.nodus.app.data.SecretBox
import com.nodus.app.data.SshKeys
import com.nodus.app.data.TextReader
import java.util.Locale

/**
 * 앱 바깥에 딸린 것을 모은 곳: 서버 주소, 기기의 보안 저장소와 인증, 시계, 언어, 글자 인식.
 *
 * 앱은 여기 적힌 기본값만 쓰고 바꾸지 않는다. 컴퓨터에서 돌리는 테스트에는 이런 것이 없으므로,
 * 앱이 시작되기 전에 가짜로 바꿔 끼운다(app/src/test의 TestApp). 새로 바깥에 의존하는 코드를 만들면 여기에 더한다.
 */
object Outside {
    /** 주소는 모두 /로 끝난다. */
    class Urls(
        val openRouter: String = "https://openrouter.ai/api/v1/",
        val gitHub: String = "https://api.github.com/",
        val anthropic: String = "https://api.anthropic.com/v1/",
        val openAi: String = "https://api.openai.com/v1/",
        val osv: String = "https://api.osv.dev/",
    )

    @Volatile var urls = Urls()

    /** API 키와 토큰을 암호화해 저장하는 데 쓴다. */
    @Volatile var secretBox: SecretBox = SecretBox.device()

    @Volatile var sshKeys: SshKeys = SshKeys.device()

    /** null이면 기기의 지문이나 화면 잠금으로 인증한다. */
    @Volatile var auth: DeviceAuth? = null

    /** 자동 잠금 시간을 재는 시계(밀리초). 사용자가 시각을 바꿔도 흔들리지 않는다. */
    @Volatile var clock: () -> Long = SystemClock::elapsedRealtime

    /** 시스템 설정의 언어 */
    @Volatile var locale: () -> Locale = Locale::getDefault

    @Volatile var textReader: TextReader = MlKitReader
}
