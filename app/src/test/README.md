# 테스트

컴퓨터에서 Robolectric으로 앱을 그대로 띄우고, 가짜 AI 서버와 실제 `sshd`에 연결해 확인합니다. 돌리는 명령은 저장소 맨 위의 `AGENTS.md`에 있습니다.

- 파일은 주제별 폴더에 있고 패키지는 모두 `com.nodus.app`입니다. `--tests '*.클래스이름'`으로 고릅니다.
- `support/TestApp.kt`가 `Outside`를 가짜로 바꾸고, `support/Fakes.kt`에 가짜 키와 인증이 있습니다.
- `support/MockServer.kt`가 `mock/server.py`를 테스트 프로세스마다 하나씩 띄웁니다. 메시지에 든 낱말과 API 키로 답을 고릅니다. 예: 키 `GOODKEY`는 잔액 $4.82, `ZEROKEY`는 $0.
- SSH 테스트는 `ssh/setup.sh`가 만든 계정을 씁니다. 새로 쓸 때는 `SshAccounts.use("계정")`을 먼저 부릅니다. 함께 도는 다른 클래스와 겹치지 않게 합니다.
- 화면 테스트는 `UiBase`를 이어받습니다. `ready()`로 키를 등록하고, `shot("이름")`이 `app/build/test-out/shots`에 캡처를 남깁니다.

### `chat/` 채팅

| 파일 | 확인하는 것 | 클래스 |
|---|---|---|
| `MainScreens.kt` | 큰 화면 테스트 모음과 바탕 클래스 UiBase: 채팅, 편집기, 태블릿, 압축, GitHub, 첨부, 이어 쓰기, 공유, 직접 연결 | `UiTestDesign`, `UiTestBackend`, `UiTestEditor`, `UiTestTablet`, `UiTestPortrait`, `UiTestCompress` 외 35개 |
| `ChatRules.kt` | 가격, 제목, 프롬프트, 거절 감지 같은 계산 규칙 | `LogicTest` |
| `ChatTools.kt` | 명령, 토큰 수, 압축, 코드 블록 해석 | `ToolsTest` |
| `FollowUp.kt` | 검토 맡기기, 이어 쓰기, 라이선스 고지 | `FollowUpTest` |
| `SendWithoutMoney.kt` | 잔액이 0이거나 마이너스일 때 보낼 수 있는 것 | `Fix57Search` |
| `LinksAndCost.kt` | 숨은 글자, 링크 표시, 요금 상한 | `Audit31Unit`, `UiTestAudit31` |
| `SearchPerQuestion.kt` | 웹 검색을 질문마다 한 번만 하는지 | `QuestA` |
| `WebSearchRules.kt` | 웹 검색 요청과 출처 | `WebSearchTest` |
| `WebSearchButton.kt` | 웹 검색 버튼 | `UiTestSearch` |
| `PromptCaching.kt` | 프롬프트 캐시 | `PromptCacheTest` |
| `PromptLanguages.kt` | 시스템 프롬프트의 언어와 길이 | `PromptTokensTest` |
| `CommandHints.kt` | 입력창의 / 명령 안내 | `HintUnit`, `HintPhone`, `HintLand`, `HintTab`, `HintTight` |
| `RouteAndSizes.kt` | GitHub 경로, 예비 모델, 상단 바, 설정의 두 열 | `UiTestRoute`, `UiTestBarS11L`, `UiTestBarS11P`, `UiTestBarPhone`, `UiTestBarPhoneL`, `UiTestBarBig` 외 5개 |
| `LockedArtifactAndPush.kt` | 잠긴 동안의 Artifacts, 충돌한 푸시 | `Fix58Lock`, `Fix58Push` |
| `BrokenBackups.kt` | 이상한 백업과 아주 긴 글 | `Aud2A`, `Aud2B`, `Aud2C`, `Aud2D` |
| `UsageAndPreview.kt` | 사용량 초기화, 미리보기 새로고침 | `Btn54` |

### `servers/` AI 서버와 모델

| 파일 | 확인하는 것 | 클래스 |
|---|---|---|
| `EndpointsTest.kt` | OpenRouter 외 AI 서버의 등록, 연결, 오류 | `Fix59Unit`, `Fix59Ui`, `Fix59List` |
| `OpenRouterClient.kt` | OpenRouter 연결 | `OpenRouterClientTest` |
| `DirectClient.kt` | Anthropic·OpenAI 직접 연결 | `DirectClientTest` |
| `GitHubClient.kt` | GitHub 연결 | `GitHubClientTest` |
| `ModelListScreen.kt` | 모델 목록의 검색과 잠금 | `UiTestModels` |
| `DataPolicyRules.kt` | 대화 데이터 보호 규칙 | `DataPolicyTest` |
| `DataPolicyScreen.kt` | 대화 데이터 보호 화면 | `UiTestPolicy` |

### `parallel/` 병렬 작업

| 파일 | 확인하는 것 | 클래스 |
|---|---|---|
| `ParallelRules.kt` | 나누기 판단과 합치기 대조 규칙 | `Par21Unit` |
| `ParallelFlow.kt` | 나누고 실행하고 합치는 흐름. 바탕 클래스 ParBase | `ParUiA`, `ParUiB`, `ParUiC`, `ParUiD`, `ParUiKill`, `ParUiE` 외 6개 |
| `PlannerFlow.kt` | 이어서 계획하는 흐름. 바탕 클래스 PlanBase | `PlanUnit`, `PlanA`, `PlanB`, `PlanC`, `PlanTab` |
| `PlannerInterrupted.kt` | 도는 중에 대화가 지워질 때 | `PlanD` |
| `PlannerSharing.kt` | 조각끼리 알리기, 많은 조각, 긴 명령, 무료 모델 | `ShareUnit`, `PlanE`, `PlanF`, `FreeA`, `FreeB`, `FreeC` |
| `RefinerTest.kt` | Refiner | `RefUnit`, `RefA`, `RefTab` |
| `WorkerWebSearch.kt` | 조각의 웹 검색 | `WebUnit`, `WebA`, `WebTab` |
| `WorkerShellTest.kt` | 조각의 명령 실행. 바탕 클래스 WorkBase | `WorkA`, `WorkB`, `WorkC`, `WorkD`, `WorkE`, `WorkF` |
| `WorkerFolders.kt` | 조각마다 다른 폴더, 토큰 한도, 서버 준비 명령 | `SetupUnit`, `PartReal`, `NewA`, `NewB`, `StopSure` |
| `JoinWithoutMerge.kt` | 합치지 않고 이어 붙이기 | `New54Join`, `New54Plan` |
| `ProofAndMap.kt` | 근거 대조, 서버 지도, 재검증. 바탕 클래스 ArtBase | `ArtUnit`, `ArtA`, `ArtB` |
| `ServerMapLimit.kt` | 서버 지도의 길이 제한 | `MapCut` |
| `ServerMapFile.kt` | 서버 지도 저장, 알림에서 앱 열기 | `LastA` |
| `PlannerFixes.kt` | 틀린 정보 바로잡기, 늦게 끝난 조각, 화면이 꺼진 동안 | `FixUnit`, `FixC`, `KeepUnit`, `KeepUi`, `SaveUnit` |
| `Reconnect.kt` | 연결이 끊긴 호출의 재전송, 토큰 수 캐시, CVE 조회 중단 | `Fix55Cut`, `Fix55Cve`, `Fix55Key`, `Fix55Save`, `Fix55Tokens` |
| `PieceModels.kt` | 동시에 실행할 수와 고를 수 있는 모델 수 | `Bug23Slots`, `Bug23B` |
| `StopPending.kt` | 중단한 뒤 기다리던 조각 | `StopLeakA`, `StopLeakB` |

### `ssh/` SSH (ssh/setup.sh 필요)

| 파일 | 확인하는 것 | 클래스 |
|---|---|---|
| `SshRules.kt` | SSH 명령 해석 규칙 | `SshUnit` |
| `SshClientReal.kt` | 실제 sshd 여러 종류에 접속. 바탕 클래스 SshRealBase | `Each`, `SshRealA`, `SshRealB`, `SshRealC`, `SshRealD` |
| `SshScreens.kt` | 서버 등록과 명령 실행 화면. 바탕 클래스 SshUiBase | `SshUiA`, `SshUiB`, `SshUiC` |
| `SshLock.kt` | 잠금, 인증, 키 바꾸기, 캡처 방지. 바탕 클래스 SecBase | `SshSecLock`, `SshSecOff`, `SshSecSwap`, `SshSecApp`, `SshSecAsk`, `SshSecCap` 외 2개 |
| `AutoRun.kt` | 묻지 않고 실행. 바탕 클래스 AutoBase | `AutoA`, `AutoB`, `AutoC` |
| `KeyRenewal.kt` | 키를 바꾸는 중의 명령과 중단. 바탕 클래스 FixBase | `FixR`, `FixA`, `FixB` |
| `EnrollInterrupted.kt` | 등록 도중에 중단 | `Fix56Enroll` |
| `SshResults.kt` | 종료 코드, SSH가 든 대화의 제목과 잠금 | `Bug23Unit`, `Bug23A` |
| `ManyCommands.kt` | 한 연결에서 여러 명령 | `Link22` |
| `LostConnection.kt` | 실행 중에 끊긴 연결. 바탕 클래스 DropBase | `DropLost`, `DropWhole` |
| `StalledNetwork.kt` | 멈췄다 이어지는 네트워크 | `StallNet` |
| `SecurityCheckAndCve.kt` | 보안 점검, CVE 조회, 허용 목록, 병렬 프리셋 | `New53Cve`, `New53Ssh`, `New53Plan` |

### `security/` 비밀 값과 개인정보

| 파일 | 확인하는 것 | 클래스 |
|---|---|---|
| `SecretStorage.kt` | 키 암호화 | `SecretBoxTest` |
| `DangerAndSecrets.kt` | 위험한 명령과 비밀 값 찾기 | `Sec20Unit` |
| `OpenAiKeys.kt` | OpenAI 키 찾기 | `OpenAiKeyUnit` |
| `SecretsAtCuts.kt` | 잘린 자리의 비밀 값 | `LeakUnit` |
| `HiddenText.kt` | 보이지 않는 글자 | `HiddenTextTest` |
| `HiddenTextScreen.kt` | 보이지 않는 글자의 경고 | `UiTestHidden` |
| `NoTelemetry.kt` | 앱에 진단 전송 코드가 없는지 | `NoTelemetryTest` |
| `MlKitOffline.kt` | ML Kit이 밖으로 보내지 않는지 | `TeleTest` |
| `HostileInput.kt` | 악의적인 서버, 파일, 백업 | `RedUnit`, `RedFlood`, `StuckFiles`, `RedUi` |

### `robust/` 이상한 입력과 속도

| 파일 | 확인하는 것 | 클래스 |
|---|---|---|
| `BadInput.kt` | 잘못된 입력과 응답 | `RobustnessTest` |
| `Fuzz.kt` | 무작위 입력 | `FuzzTest` |
| `Monkey.kt` | 무작위로 누르기 | `MonkeyA`, `MonkeyB`, `MonkeyC` |
| `Stress.kt` | 큰 자료의 속도 | `StressTest` |
| `LongTexts.kt` | 아주 긴 글, 저장 실패 | `SameAsOld`, `SaveFail`, `LongText`, `LongChat` |
| `TextSpeed.kt` | 글 처리 속도 | `Perf55` |
| `ChatSpeed.kt` | 답변을 받는 동안의 화면 속도 | `Perf56` |
| `SettingsKept.kt` | 테스트 사이에 설정이 남는지 | `PersistTest` |

### `screens/` 화면과 버튼

| 파일 | 확인하는 것 | 클래스 |
|---|---|---|
| `PressEverything.kt` | 모든 버튼을 누르고 반응 없는 것을 모은다. 바탕 클래스 CrawlBase | `CrawlChat`, `CrawlPar`, `CrawlSet`, `CrawlRest` |
| `ButtonEffects.kt` | 버튼마다 무엇이 바뀌는지 적는다(build/test-out/buttons). 바탕 클래스 EffBase | `EffChat`, `EffInput`, `EffSetA`, `EffSetB`, `EffFirst`, `EffPar` 외 3개 |
| `NoDeadButtons.kt` | 반응 없는 버튼이 없는지 | `UiTestDeadChat`, `UiTestDeadDrawer`, `UiTestDeadSet`, `UiTestDeadMem`, `UiTestDeadArt`, `UiTestDeadPop` |
| `SilentButtons.kt` | 이유를 알리지 않던 버튼 | `RedSilent` |
| `BalanceAndMenus.kt` | 잔액 새로고침, 대화 메뉴, 모델 변경, 사용량 초기화 | `Fix60Buttons` |
| `ScreenSizes.kt` | 폭 320~915dp에서 넘치지 않는지 | `UiTestD320`, `UiTestD360`, `UiTestD360big`, `UiTestD412`, `UiTestD673`, `UiTestD600` 외 1개 |
| `EnglishScreens.kt` | 영어 화면 | `UiTestEnPhone`, `UiTestEnPhone2`, `UiTestEnTablet`, `UiTestEnTablet2`, `UiTestEnTall` |
| `LanguageChoice.kt` | 언어 고르기 | `LanguageTest` |
| `CodeColors.kt` | 언어별 코드 강조 | `LanguagesTest` |
| `Icons.kt` | 아이콘이 원본과 같은지 | `GlyphSame` |
| `SavingAndNotices.kt` | 파일 저장 이름, 알림, 백업 | `FakeMedia`, `FinalTest` |
| `OcrOffline.kt` | 글자 인식이 기기 안에서 도는지 | `OcrPathA`, `OcrPathB` |
