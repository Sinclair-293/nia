# NIA Studio

서버 없이 앱에서 OpenRouter API를 직접 호출하는 개인용 Android AI 스튜디오입니다.
Kotlin, Jetpack Compose, Material3, OkHttp(SSE), WebView를 사용합니다.

## 빌드

Android Studio에서 이 폴더를 열고 실행하거나, 명령줄에서 빌드합니다. JDK 17 이상과 Android SDK 36이 필요합니다.

```bash
./gradlew :app:assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:testDebugUnitTest    # 단위 테스트
```

minSdk 26(Android 8.0), targetSdk 36입니다. 처음 실행하면 설정에서 OpenRouter API 키를 입력합니다.

## 구조

| 경로 (`app/src/main/java/com/nia/studio`) | 역할 |
|---|---|
| `ChatViewModel.kt` | 화면 상태, 전송, 거절 감지 후 재시도, 한도 검사 |
| `net/OpenRouterClient.kt` | SSE 스트리밍, 잔액·비용 조회, 요청 본문 |
| `logic/` | 시스템 프롬프트 병합, 거절 감지, 한도 계산, 코드 블록 파싱, 미리보기 문서 |
| `data/` | 모델 정의, SharedPreferences, 세션 파일, 백업 |
| `ui/` | Compose 화면 |

## 알아둘 점

- **사용 한도**는 전송 전에 검사합니다. 마지막 답변 하나의 비용만큼 한도를 넘을 수 있습니다. 확실한 상한이 필요하면 OpenRouter에서 키 자체에 한도를 거세요.
- **사용액**은 이 앱에서 보낸 요청만 집계합니다. 중단한 요청의 비용은 잠시 뒤 `/generation`으로 조회해 더합니다.
- **잔액**(`/credits`)은 키 종류에 따라 403이 날 수 있습니다. 이때는 `/key`의 키 한도 잔여액을 표시합니다.
- **API 키와 설정**은 앱 전용 SharedPreferences에 평문으로 저장됩니다. 백업 파일에는 키가 들어가지 않습니다.
- **미리보기**의 Three.js는 CDN에서 받으므로 인터넷이 필요합니다.
