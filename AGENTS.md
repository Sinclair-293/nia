# Caerbannog: AI agent를 위한 안내

서버 없이 폰에서 AI API를 직접 부르는 개인용 Android 앱입니다. Kotlin, Compose, OkHttp, JSch를 쓰고 모듈은 `app` 하나입니다.
파일별로 맡은 일은 [README의 구조](README.md#구조), 테스트 목록은 [app/src/test/README.md](app/src/test/README.md)에 있습니다. 이 문서는 고치기 전에 알아야 하는 것만 적습니다.

## 명령

```bash
./gradlew :app:compileReleaseKotlin -q                                # 앱만 컴파일 (약 1분, 출력이 없으면 정상)
./gradlew :app:testDebugUnitTest --tests '*.LogicTest'                # 테스트 클래스 하나
./gradlew :app:testDebugUnitTest -PtestForks=3                        # 전체. CPU 4개, 메모리 16GB 기준 3이 적당하다
sudo app/src/test/ssh/setup.sh                                        # SSH 테스트용 서버. 없으면 SSH 테스트는 SKIPPED로 나온다
./gradlew :app:lintRelease :app:assembleRelease                       # 린트와 서명된 APK
```

- JDK 17 이상, Android SDK 36(`ANDROID_HOME`), 가짜 AI 서버를 띄울 `python3`이 필요합니다. 기기나 에뮬레이터는 필요 없습니다.
- `setup.sh`는 계정을 만들므로 버려도 되는 컨테이너에서만 돌립니다.
- 화면을 바꿨으면 `app/build/test-out/shots`의 캡처를 직접 봅니다. 폰은 `*.UiTestDesign`, 태블릿은 `*.UiTestS11Land`, 폭 320dp는 `*.UiTestD320`, 영어는 `*.UiTestEnPhone`이 만듭니다.
- 실제 API는 테스트에서 부르지 않습니다. `test/mock/server.py`가 대신 답합니다.

## 코드가 흐르는 방향

```
ui  →  ChatViewModel  →  state  →  net, data  →  logic
```

- `ui`는 `ChatViewModel`이 내놓은 것만 씁니다. 화면에서 네트워크나 파일을 직접 부르지 않습니다.
- `ChatViewModel`은 창구입니다. 부품을 만들어 잇고, 한 줄로 넘깁니다. 흐름은 `state`에 둡니다.
- `logic`은 계산만 합니다. 안드로이드 화면, 네트워크, 시계를 쓰지 않아 바로 시험할 수 있습니다. 판단 규칙은 여기에 둡니다.
- 앱 밖의 것(서버 주소, Keystore, 인증, 시계, 언어, 글자 인식)은 `Outside.kt`를 거칩니다. 테스트는 이것만 바꿔 끼웁니다.

## 바꾸려는 것과 고칠 곳

| 하려는 일 | 고칠 곳 |
|---|---|
| 설정 추가 | `data/Settings.kt`의 `AppSettings`에 기본값과 함께 더하고, `ui/Settings*.kt`의 알맞은 `Section`에서 `vm.updateSettings { it.copy(...) }` |
| 보내기 전 검사 | `state/SendCheck.kt`(키, 모델, 비용), `state/SecretGuard.kt`(비밀 값) |
| 보내고 답변 받기 | `state/ChatSender.kt` → `state/AnswerGenerator.kt` → `state/AnswerBuilder.kt` |
| 요청 본문, 응답 해석 | `net/ChatRequest.kt`, `net/ChatStream.kt`, `net/EventStream.kt` |
| 다른 AI 서버 | `logic/Endpoints.kt`, `net/EndpointClient.kt`, `state/EndpointState.kt`, `ui/SettingsEndpoints.kt` |
| `/명령` 추가 | `logic/LocalCommands.kt`(계산), `logic/CommandHints.kt`(안내), `state/ChatSender.kt`(연결) |
| 위험한 명령, 비밀 값의 규칙 | `logic/Danger.kt`, `logic/Secrets.kt` |
| SSH 접속과 실행 | `net/SshClient.kt`, `state/SshState.kt`, 승인 흐름은 `state/SshFlow.kt` |
| 오류 문구 | `state/ErrorText.kt` |
| 간격, 글자 크기, 넓이 | `ui/Golden.kt` |

### 병렬 작업

`ParallelFlow`(버튼과 계획 창) → `ParallelWork`(시작, 중단, 재실행) → 아래 클래스로 나뉩니다. 모두 `state/`에 있습니다.

| 클래스 | 맡은 일 |
|---|---|
| `PlanJudge` | 나눌 수 있는지 묻고 첫 계획을 만든다 |
| `PlannedRun` | 결과가 나올 때마다 Planner에게 다음 일을 묻는 되풀이 |
| `TaskRefiner` | Planner의 일을 Worker가 실행할 지시와 판정 기준으로 다듬는다 |
| `PieceRunner`, `ShellWorker` | 조각 하나를 실행한다. 뒤의 것은 명령을 실행하며 되풀이한다 |
| `PieceBoard`, `ServerKnowledge` | 조각끼리 주고받는 사실, 서버 지도 |
| `ResultMerger` | 결과를 합치고 `logic/MergeCheck`로 원본과 대조한다 |
| `WorkRecord` | 대화에 적힌 작업 기록. 읽고 쓰는 길은 이것 하나다 |
| `ModelCall` | 모델 호출 하나. 재전송, 이어 쓰기, 요금 확인 |

프롬프트와 판정 규칙은 `logic/Planner.kt`, `Refiner.kt`, `Parallel.kt`, `Evidence.kt`, `Fixes.kt`에 있습니다.

## 지켜야 하는 것

사용자가 정한 것입니다. 바꾸려면 먼저 묻습니다.

1. **앱이 스스로 상한을 두지 않습니다.** 횟수, 시간, 금액 제한은 모두 설정으로 두고 기본은 끔입니다.
2. **도는 명령을 앱이 멈추지 않습니다.** 사용자가 중단을 눌렀을 때만 멈춥니다. '명령 자동 실행'을 켜면 명령을 더 막지 않습니다.
3. **AI가 낸 SSH 명령은 승인받아야 실행합니다.** '명령 자동 실행'을 켰을 때만 예외입니다. 창에 보여 준 문자열이 그대로 실행되어야 합니다.
4. **SSH 키는 인증을 거쳐야 쓸 수 있습니다.** 확인한 연결 하나를 잠길 때까지 씁니다. 임시 대화의 명령은 기록하지 않습니다.
5. **'매우 위험' 설정은 늘 보입니다.** SSH가 꺼져 있어도 숨기지 않습니다.
6. **병렬 작업은 오류 없음, 정확함, 속도 순서로 중요합니다.** 동시에 도는 Worker 수에 고정된 상한이 없고, Worker는 서로의 폴더를 건드리지 않습니다. 서버 지도는 줄이거나 빼지 않습니다.
7. **규칙으로 알 수 있는 검사는 기기에서 합니다.** 버튼을 누르지 않았는데 AI를 부르지 않습니다.
8. **비밀 값은 기기 밖으로 묻지 않고 나가지 않습니다.** 보내는 길을 새로 만들면 `SecretGuard`를 거칩니다. 오류 문구와 로그에 키를 적지 않습니다.
9. **진단 정보를 보내지 않습니다.** 분석 라이브러리를 넣지 않습니다. 새 접속지가 생기면 `ui/AboutScreen.kt`의 설명도 고칩니다.

## 화면 규칙

- 치수는 모두 황금비(1:1.618)에서 나옵니다. `ui`에 `12.dp`나 `14.sp`를 직접 쓰지 않고 `Space`, `TextSize`, `Width`, `Touch`를 씁니다. 화면을 둘로 나눌 때는 `LONG`(0.618)과 `SHORT`(0.382)입니다.
- 꼭 필요한 예외는 `ProjectRulesTest`의 목록에 이유와 함께 적습니다. 이 테스트가 새로 생긴 숫자를 찾아냅니다.
- 화면의 글은 `tr("한국어", "English")`로 두 언어를 함께 적습니다. 이모지는 쓰지 않습니다. 배경은 순수한 검정입니다.
- 버튼을 눌렀는데 할 수 없으면 이유를 알립니다. 아무 반응이 없는 버튼을 만들지 않습니다.
- 아이콘은 `ui/Glyphs.kt`에 그려 넣습니다. 아이콘 라이브러리는 앱에 넣지 않습니다.

## 걸리기 쉬운 곳

- 저장되는 이름은 바꾸지 않습니다. `AppSettings`, `ChatMessage`, `Parallel`의 필드와 enum 이름은 설정과 대화 파일, 백업에 그대로 적힙니다. 새 필드는 기본값을 둡니다. 이전 파일에는 그 필드가 없습니다.
- 1.30.0 전의 앱 이름은 Nodus입니다. 화면에 보이는 이름만 Caerbannog이고, 패키지(`com.nodus.app`), 저장 파일과 키의 이름, 백업 형식(`nodus-backup`), 서버의 `~/nodus` 폴더와 `nodus-*` 식별자는 그대로 둡니다. 바꾸면 업데이트 설치가 막히거나 저장한 대화, 키, 서버 등록을 잃습니다.
- 패키지 이름은 `com.nodus.app`이고 서명 키가 같아야 업데이트로 설치됩니다. `versionCode`는 늘 올립니다.
- 기기의 정규식 엔진(ICU)은 컴퓨터와 다릅니다. 긴 글에 되풀이가 겹친 정규식을 쓰면 폰에서만 종료될 수 있어, 긴 입력은 줄 단위로 직접 훑습니다.
- 답변을 받는 동안에는 초당 수십 번 다시 그립니다. 메시지 목록에서 무거운 계산은 `remember`나 `Dispatchers.Default`로 옮깁니다.
- 중단해도 이미 쓴 요금은 뒤늦게 확인됩니다(`late`). 요금을 더하는 코드를 고치면 이 길도 봅니다.
- 서버에서 돌리는 스크립트(`logic/Ssh.kt`, `logic/ServerSetup.kt`)는 bash와 dash, 로그인 셸이 tcsh인 계정에서도 돌아야 합니다.
- 설정은 같은 테스트 클래스의 다음 테스트까지 남습니다. 필요한 값은 테스트마다 정합니다.
- `Outside`를 바꾸는 것은 `TestApp`뿐입니다. 앱 코드에서 바꾸지 않습니다.

## 고친 뒤

1. 관련 테스트를 돌리고, 버그를 고쳤으면 그 버그를 잡는 테스트를 더합니다. 마지막에는 전체를 돌립니다.
2. 파일을 만들거나 옮겼으면 README의 구조와 이 문서의 표를 고칩니다. `ProjectRulesTest`가 없는 파일을 가리키는 곳을 찾습니다.
3. `local.properties`, 키 파일(`*.keystore`, `*.jks`), `keystore.properties`는 커밋하지 않습니다.
4. 주석은 한국어로, 코드만 봐서는 알 수 없는 이유를 적습니다.
