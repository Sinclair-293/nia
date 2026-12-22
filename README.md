# api_connection

서버 없이 앱에서 OpenRouter API를 직접 호출하는 개인용 Android AI 스튜디오입니다.
Kotlin, Jetpack Compose, Material3, OkHttp(SSE), WebView를 사용합니다.

## 빌드

Android Studio에서 이 폴더를 열고 실행하거나, 명령줄에서 빌드합니다. JDK 17 이상과 Android SDK 36이 필요합니다.

```bash
./gradlew :app:assembleRelease      # app/build/outputs/apk/release/app-release.apk
./gradlew :app:testDebugUnitTest    # 단위 테스트
```

Galaxy S24+와 Galaxy Tab S11 전용으로 minSdk 34(Android 14), targetSdk 36입니다. 업데이트 설치에는 같은 서명 키가 필요하므로, 배포받은 `nia.keystore`를 저장소 루트에 두고 빌드합니다(커밋되지 않음). 처음 실행하면 설정에서 OpenRouter API 키를 입력합니다.

## 구조

| 경로 (`app/src/main/java/com/nia/studio`) | 역할 |
|---|---|
| `GenerationService.kt` | 답변을 받는 동안 다른 앱으로 옮겨도 연결을 유지 |
| `ChatViewModel.kt` | 화면 상태, 전송, 거절 감지 후 재시도, 크레딧·한도 검사 |
| `logic/Tokens.kt`, `logic/Netcat.kt`, `logic/OcrLayout.kt` | 토크나이저, `/nc` 해석과 출력, OCR 줄 배치 |
| `net/TcpClient.kt`, `data/TextScanner.kt` | 원시 TCP 통신, 오프라인 OCR |
| `net/OpenRouterClient.kt` | SSE 스트리밍, 모델 목록, 잔액·비용 조회, 요청 본문 |
| `GitHubState.kt`, `net/GitHubClient.kt` | 저장소 탐색, 파일 읽기, 커밋과 푸시 |
| `logic/` | 시스템 프롬프트 병합, 거절 감지, 모델 검색, 비용 계산, 파일 판별, 코드 블록 파싱, 미리보기 문서 |
| `data/` | 모델 정의, SharedPreferences, 세션·첨부 파일, 백업 |
| `ui/` | Compose 화면 |

## 알아둘 점

- **API 키**는 사용자가 앱에서 입력합니다. OpenRouter에 확인한 뒤 앱 전용 SharedPreferences에 평문으로 저장하며, 백업 파일에는 넣지 않습니다.
- **모델 목록**은 `GET /models?output_modalities=all`로 전부 받아 옵니다. 이미지·음성·배치 전용처럼 채팅 API를 지원하지 않는 모델은 목록에 보이지만 선택할 수 없습니다.
- **선불 크레딧**: OpenRouter는 `max_tokens`까지 포함한 최대 비용을 미리 확보합니다. 앱은 잔액과 남은 사용 한도에 맞춰 `max_tokens`를 줄이고, 256토큰도 받을 수 없으면 보내지 않습니다. 전송 전 토큰 수는 추정값이고 PDF, 웹 검색 비용은 계산에 들어가지 않으므로 조금 넘을 수 있습니다.
- **잔액**(`/credits`)은 키 종류에 따라 403이 날 수 있습니다. 이때는 `/key`의 키 한도 잔여액을 표시합니다. 둘 다 없으면 잔액 검사를 건너뜁니다.
- **사용액**은 이 앱에서 보낸 요청만 집계합니다. 중단한 요청의 비용은 잠시 뒤 `/generation`으로 조회해 더합니다.
- **로컬 명령**은 API를 호출하지 않습니다. `/hex <10진수>`, `/offset <주소1> <주소2>`(16진수), `/기억해 <내용>`.
- **위장 화면**은 상단 `api_connection`을 길게 누르면 켜지고, 화면을 다시 길게 누르면 꺼집니다. 가짜 로그만 보여주며 잠금 기능은 아닙니다.
- **`/nc <IP> <PORT> [페이로드]`**는 기기에서 바로 TCP로 연결합니다. 연결과 무응답 제한은 각각 3초, 전체 30초, 수신은 64KB까지입니다. 페이로드에는 `\x90 \n \r \t \0 \\`를 쓸 수 있고 줄바꿈은 자동으로 붙지 않습니다.
- **OCR 스캔**: ML Kit 한글·영문 모델이 앱에 들어 있어 사진은 기기 밖으로 나가지 않고 읽은 글자만 입력창에 들어갑니다. 한글이 두 글자 이상 있으면 한글 모델(영문도 함께 읽음), 없으면 영문 모델의 결과를 씁니다. ML Kit는 성능·사용 통계를 Google에 보낼 수 있습니다.
- **수정/분기**: 이전 메시지 아래 아이콘을 누르면 그 메시지부터 뒤를 뺀 새 갈래를 열고 원래 글과 첨부를 입력창에 되돌립니다. 원래 대화는 목록에 남습니다.
- **토큰 수**: 응답 하단의 `↑입력 ↓출력`은 서버가 센 실제 값입니다. `~`는 중단 등으로 서버 값을 받지 못해 앱이 추정했다는 뜻입니다. 전송 전 `약 N토큰`은 앱에 넣은 o200k_base 토크나이저로 세고, 모델별로 서버의 실제 값과 비교해 보정합니다. PDF와 웹 검색 결과는 셀 수 없습니다.
- **모델 목록**은 앱을 열 때 새로 받고, 모델 메뉴나 설정에서 직접 새로고침할 수 있습니다. 시간대·요일·입력 길이에 따라 가격이 다른 모델은 지금 적용되는 가격을 표시합니다.
- **글꼴**은 JetBrains Mono NL 2.304(OFL)입니다. 한글 글리프가 없어 한글은 시스템 글꼴로 보입니다.
- `o200k_base.bin`은 OpenAI tiktoken(MIT)의 공개 토큰 사전을 압축하기 쉬운 형식으로 바꾼 파일입니다.
- **첨부**는 PDF 10MB, 텍스트 512KB까지입니다. 대화를 이어가면 이전 첨부도 매번 다시 전송되어 과금됩니다. 백업 파일에는 첨부 내용이 들어가지 않습니다.
- **미리보기**의 Three.js는 CDN에서 받으므로 인터넷이 필요합니다.
- **압축 전송**은 공백과 중복 줄을 정리하고, 이득이 있을 때만 저가 모델(`openai/gpt-4o-mini` 등)로 글을 줄인 뒤 보냅니다. 코드 블록은 바꾸지 않으며, 숫자나 주소가 빠진 결과는 버립니다. 원문은 말풍선에서 다시 볼 수 있습니다.
- **roulette**는 쓸 수 있는 채팅 모델 중 하나를 무작위로 고릅니다.
- **GitHub**: 설정에서 Personal Access Token, 저장소, 브랜치를 입력하면 상단 아이콘으로 파일을 찾아 열거나 AI 질문에 첨부하고, Artifacts의 `GitHub Push`로 커밋합니다. 토큰은 API 키처럼 앱 전용 SharedPreferences에 평문으로 저장하며 백업 파일에는 넣지 않습니다. 저장소 하나만 고른 fine-grained 토큰에 Contents: Read and write 권한만 주는 것을 권합니다.
- **GitHub 파일**은 512KB 이하의 UTF-8 텍스트만 열 수 있습니다. CRLF 줄바꿈은 푸시할 때 되돌립니다. 읽은 뒤 원격이 바뀌었거나 기존 파일을 새 코드로 바꾸게 되면 덮어쓰기 전에 묻습니다.
- **직접 편집**한 코드는 보기, 미리보기, 콘솔, 복사, 저장, 채팅 첨부에 바로 쓰입니다. 화면을 벗어날 때마다 수정본과 입력하던 글을 최근 30개까지 저장해, 앱이 종료돼도 같은 코드를 다시 열면 이어집니다.
- **콘솔 실행**은 Python(Pyodide)과 JavaScript만 지원합니다. Pyodide는 CDN에서 받으며, `input()`, 소켓, pwntools, 네이티브 바이너리 실행은 되지 않습니다.
- **저장**은 Android 10 이상에서 Download 폴더에 바로 쓰고, 그 이하에서는 위치 선택 창을 띄웁니다.
- **자물쇠 모델**은 채팅용이 아니거나, 제공사가 승인한 조직의 자체 키가 있어야 하는 모델입니다. 승인 여부는 OpenRouter 설명문으로 판별합니다.
- **화면 배치**는 창 너비로 정합니다. 600dp 이상은 태블릿 글자 크기, 840dp 이상은 대화 목록과 Artifacts를 채팅 옆에 표시합니다.
- **키보드 단축키**: Ctrl+Enter 전송, 편집기에서 Tab, Ctrl+Z, Ctrl+Y.
