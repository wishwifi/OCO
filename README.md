# OCO (오코) — On-device AI agent for Android

**OCO** is a free, open-source Android AI agent that works on your phone the way a personal assistant
does: it reads the screen, taps, types, scrolls and switches apps for you, remembers what you tell
it, speaks and listens — and bridges to a **coding agent on your PC** (OpenCode) when you want code
fixed from your phone.

- **Package:** `com.wishwifi.oco` · **App name:** OCO (Korean: 오코) · **Min SDK:** 26 (Android 8.0) · **Target SDK:** 35
- **Cost model:** $0 server. Bring your own **free** AI API key (Gemini / Groq / OpenRouter / any
  OpenAI-compatible endpoint) or plug in an on-device model later.
- **Ads:** one slim AdMob **banner pinned at the very top** of the app + optional **rewarded ads**
  that top up the daily token allowance (opt-in only, policy compliant).
- **English-first** UI (`res/values/strings.xml`) with a full Korean translation (`res/values-ko/strings.xml`).

> OCO is an independent project by **wishwifi**. It is not affiliated with or endorsed by Google,
> OpenCode, Kiro/AWS, OpenPhoneUse, open-jarvis or MobileClaw. See [NOTICE.md](NOTICE.md).

---

## 1. What OCO does

| Feature | Where |
| --- | --- |
| 🤖 **Phone agent loop** — screen → LLM plan (JSON) → safety gate → accessibility action, up to 10 steps, Stop any time | `ui/AgentViewModel.kt`, `agent/AgentPrompt.kt`, `core/PlanParser.kt`, `service/OcoAccessibilityService.kt` |
| ⚡ **Quick actions via official Android intents** (`play` + `full`) — open app, alarm, timer, dialer pre-fill (`ACTION_DIAL` only, never `ACTION_CALL`), SMS e-mail draft (`ACTION_SENDTO`), map search (`geo:0,0?q=`), calendar draft (`ACTION_INSERT`); no LLM call, no accessibility | `core/quick/QuickIntent.kt`, `core/quick/QuickIntentParser.kt`, `quick/QuickIntentExecutor.kt` |
| 🔁 **Free API auto-failover** — primary key → backup Groq / OpenRouter key on HTTP 429, 5xx or timeout; the model that answered is shown under the chat (`답변 모델` / `Answered by`) | `llm/LlmFallback.kt`, Settings → *Backup API keys* |
| 💬 **Persistent chat history** — `files/chats/conversation.json` + per-day / archive JSON on the device, restored on app restart, **New chat** / **Delete chat history** buttons, secrets masked before writing | `data/ConversationStore.kt`, `core/ConversationFormat.kt` |
| 🏛️ **Local-government AI search hand-off** — official site button + copy-question button for 광명·수원·용인·성남·아산·구리 (official pages only; no scraping, no API bypass) | `core/LocalGovHandoff.kt` |
| 📊 **Daily token quota** — 20,000 tokens free per day, resets at **local midnight (device time zone)**, live HUD | `core/QuotaCore.kt`, `data/DailyQuotaManager.kt`, quota bar in `ui/OcoRoot.kt` |
| 🎁 **Rewarded ad top-up** — opt-in dialog, +10,000 tokens per completed ad, max 5/day, 60 s cooldown, granted only from AdMob's earned-reward callback | `ads/RewardedAdManager.kt`, `ui/Dialogs.kt` (`RewardOptInDialog`) |
| 📢 **Top banner ad** — anchored adaptive banner (≈54 dp) right under the status bar | `ads/BannerAd.kt` (`AdBannerTopBar`) |
| 🛡️ **Safety gate** — confirmation before payment/transfer, security changes, deletion, sending, setting changes; password fields are handed back to the user | `core/SafetyCore.kt`, `ui/Dialogs.kt` (`SafetyConfirmDialog`) |
| ♿ **Accessibility disclosure** — mandatory Play disclosure dialog *before* the user is sent to system accessibility settings | `ui/Dialogs.kt` (`AccessibilityDisclosureDialog`) |
| 🎤 **Voice input & TTS** — Android `SpeechRecognizer` + `TextToSpeech` | `voice/SpeechInput.kt`, `voice/TtsEngine.kt` |
| 🧠 **Local memory** — `MEMORY.md` + daily notes on device, injected into the prompt | `data/MemoryStore.kt`, `core/MemoryFormat.kt` |
| 📝 **Prompt library** — curated phone-task prompts, one tap to load | `data/PromptLibrary.kt` |
| 🔌 **Multi-LLM adapter** — Gemini, Groq, OpenRouter, OpenAI-compatible, on-device stub (LiteRT-LM / Gemma extension point) | `llm/*.kt` |
| 💻 **Coding (PC) tab** — OpenCode bridge on LAN/Tailscale, Plan (read-only) vs Build (approval required), Kiro-style specs, Undo (`/undo`) | `core/coding/*.kt`, `ui/CodingScreen.kt`, [docs/PC_CODING_BRIDGE.md](docs/PC_CODING_BRIDGE.md) |
| 🌍 **Consent (GDPR/EEA)** — Google UMP consent flow before any ad is requested | `ads/ConsentManager.kt` |

### Play (`play`) vs full (`full`) flavor

- **`play`** — the build for Google Play. Its merged manifest has **no** `OcoAccessibilityService`
  (no screen reading / tapping / typing). Voice input, local memory, prompts, ads, the PC coding
  bridge (OpenCode), **quick actions** (official intents), **backup-key failover**, **persistent chat
  history** and the **local-government AI search hand-off** all work. Any other command gets a short,
  factual explanation of what works instead (`msg_automation_unavailable_play` — no external APK link).
- **`full`** — adds the accessibility screen agent on top of everything above. Distributed outside Play only.

After `assemblePlayRelease` / `assembleFullRelease`, the merged manifest of `playRelease` contains
`0` occurrences of `OcoAccessibilityService` and `fullRelease` contains `1`.

### How the agent flow works

1. You type (or dictate) a command, e.g. *"Turn on Wi-Fi"*.
2. OCO minimises itself so the screen you were on stays visible, and reads the accessibility tree
   into a numbered list (`[12] Switch "Wi-Fi" (clickable) @540,820`).
3. Your chosen LLM replies with strict JSON: `{"say": "...", "actions": [{"type":"tap","node":12,...}]}`.
4. Each action passes the **safety gate**:
   - `MONEY`, `SECURITY`, `DELETE` → always ask (OCO returns to the foreground with a dialog).
   - `SEND`, `CHANGE` → ask when *"Also ask before messages and setting changes"* is on (default).
   - Typing into a password field → never done; handed back to you.
5. The action runs through the accessibility service; the loop repeats until `done` or **Stop**.
6. Tokens reported by the model (or estimated) are deducted from today's allowance.

---

## 2. Build & test

### GitHub Actions (automatic)

Every push to `main` runs [`.github/workflows/android-build.yml`](.github/workflows/android-build.yml):
unit tests → debug APK → uploads the `oco-debug-apk` and `unit-test-report` artifacts.

### Locally

Requirements: JDK 17, Android SDK with platform 36 + build-tools 35.0.0 (Android Studio Ladybug or
newer works out of the box).

```bash
./gradlew testPlayDebugUnitTest testFullDebugUnitTest   # 94 JVM unit tests per flavor (quota, safety, parser, payloads, screen summary, coding bridge, quick intents, failover, chat log, local-gov hand-off)
./gradlew assemblePlayDebug           # app/build/outputs/apk/play/debug/app-play-debug.apk
./gradlew assemblePlayRelease         # app/build/outputs/apk/play/release/app-play-release-unsigned.apk
./gradlew assembleFullRelease         # app/build/outputs/apk/full/release/app-full-release-unsigned.apk (outside Play only)
./gradlew assembleRelease        # unsigned release APK/AAB-ready build
```

Toolchain versions live in [`gradle/libs.versions.toml`](gradle/libs.versions.toml)
(AGP 8.10.0 · Kotlin 2.2.0 · Gradle 8.11.1 · Compose BOM 2025.03.00 · Play Services Ads 23.5.0 · UMP 3.1.0).

---

## 3. Ads — safe by default, policy compliant

OCO **never commits real AdMob IDs**. `app/build.gradle.kts` defaults to Google's official test IDs:

| Slot | Test ID |
| --- | --- |
| App ID | `ca-app-pub-3940256099942544~3347511713` |
| Banner | `ca-app-pub-3940256099942544/6300978111` |
| Rewarded | `ca-app-pub-3940256099942544/5224354917` |

To use real IDs locally, create `local.properties` (git-ignored):

```properties
admob.app.id=ca-app-pub-xxxxxxxxxxxxxxxx~yyyyyyyyyy
admob.banner.id=ca-app-pub-xxxxxxxxxxxxxxxx/zzzzzzzzzz
admob.rewarded.id=ca-app-pub-xxxxxxxxxxxxxxxx/wwwwwwwwww
```

or set the GitHub Secrets `ADMOB_APP_ID`, `ADMOB_BANNER_ID`, `ADMOB_REWARDED_ID` (read by the
workflow). This keeps test builds from ever sending real impressions to the production AdMob
account — protecting the account from invalid-traffic flags and keeping `wishwifi.com`'s AdSense
separate.

**Policy rules OCO follows**

- Banner: fixed at the top, never overlaps content or buttons, no overlays, no "tap the ad" nudges.
- Rewarded ad: shown **only** after the user taps *"Watch ad · +10,000"* inside an opt-in dialog
  that explains the bonus, that watching is optional, and that skipping still resets at midnight.
- Tokens are credited **only** inside AdMob's `OnUserEarnedRewardListener`; dismissing the ad
  early, or any button tap, never credits tokens.
- Tokens have no cash value, cannot be exchanged for money, and are capped (5 ads/day, 60 s cooldown).
- **UMP (GDPR/EEA/UK)**: `ConsentManager` calls `requestConsentInfoUpdate` → 
  `loadAndShowConsentFormIfRequired` at launch; ads are only requested when `canRequestAds()` is
  true. A *Privacy options* entry appears in Settings when the region requires it. Create the
  GDPR message in AdMob → *Privacy & messaging* before going live in EEA/UK.

See [docs/PLAY_STORE_CHECKLIST.md](docs/PLAY_STORE_CHECKLIST.md) for the full Play submission guide.

---

## 4. Daily token quota

| Rule | Value | Code |
| --- | --- | --- |
| Free allowance per day | **20,000 tokens** | `QuotaPolicy.BASE_DAILY_TOKENS` |
| Reset | **local midnight of the device's time zone** (`ZoneId.systemDefault()`) | `QuotaCore.rollover` |
| Rewarded top-up | **+10,000 tokens** per completed ad | `QuotaPolicy.REWARD_TOKENS` |
| Top-up limit | 5 ads/day, 60 s cooldown | `QuotaPolicy.MAX_REWARDS_PER_DAY`, `REWARD_COOLDOWN_MS` |
| Persistence | private `SharedPreferences` (`oco_quota`) | `DailyQuotaManager` |

The HUD under the banner shows remaining/total tokens, a progress bar, time until reset, the
device's time zone label, the *"Watch ad · +10,000"* button, and the red **■ Stop** button while the
agent is running.

---

## 5. Privacy & permissions

- `INTERNET` — calls the AI provider you configured (or your PC's OpenCode server).
- `ACCESS_NETWORK_STATE` — basic connectivity checks.
- `RECORD_AUDIO` — only when you tap the 🎤 voice button.
- **Accessibility service** — reads the visible screen and performs taps/typing/scrolling **only
  while a task you started is running**. No background collection, no screen logs.
- API keys are stored in private SharedPreferences on the device and sent only to the provider you
  chose. Nothing is sent to wishwifi.
- Formatted privacy policy: [`docs/privacy-policy.html`](docs/privacy-policy.html)
  (publish it at `https://wishwifi.com/oco/privacy-policy.html` for Play Console).

---

## 6. Project structure

```
app/src/main/java/com/wishwifi/oco/
├── MainActivity.kt              Compose host, UMP consent, mic permission
├── OcoApp.kt                    Application (AdMob auto-init via manifest meta-data)
├── ads/                         AdIds, ConsentManager (UMP), RewardedAdManager, BannerAd (AdBannerTopBar)
├── agent/AgentPrompt.kt         System prompt + app package map
├── core/
│   ├── QuotaCore.kt             Pure quota rules (local-midnight rollover, rewards, cooldown)
│   ├── SafetyCore.kt            Risk categories, confirmation policy, password hand-off
│   ├── PlanParser.kt            Strict-JSON plan parser (tolerant of fences/prose)
│   ├── ScreenCore.kt            ScreenNode + ScreenSummary (numbered screen text)
│   ├── MemoryFormat.kt          MEMORY.md / daily note formatting
│   ├── ConversationFormat.kt    Chat-log JSON encode/decode, rolling window, secret masking
│   ├── LocalGovHandoff.kt       Official city AI-search links + question copy (no API bypass)
│   ├── quick/
│   │   ├── QuickIntent.kt       Official-intent quick actions + AppCatalog (packages)
│   │   └── QuickIntentParser.kt Korean/English command → QuickIntent (alarm, timer, maps…)
│   └── coding/
│       ├── OpenCodeBridge.kt    OpenCode HTTP client (sessions, message, revert, abort)
│       └── KiroSpecTemplates.kt requirements/bugfix → design → tasks templates + hooks
├── data/                        DailyQuotaManager, SettingsStore, MemoryStore, PromptLibrary, ConversationStore
├── llm/                         LlmProvider interface, payloads, HTTP providers, LlmFallback (auto-failover), LocalModelProvider
├── quick/QuickIntentExecutor.kt Official Android intent executor (play + full)
├── service/                     OcoAccessibilityService, AccessibilityUtil
├── ui/                          AgentViewModel, OcoRoot, Dialogs, Memory/Prompts/Coding/Settings screens
└── voice/                       SpeechInput (STT), TtsEngine (TTS)
app/src/main/res/values/         English strings (default)
app/src/main/res/values-ko/      Korean strings
app/src/test/java/…              94 JVM unit tests
docs/                            privacy-policy.html · PLAY_STORE_CHECKLIST.md · PC_CODING_BRIDGE.md
```

## 7. License

MIT — see [LICENSE](LICENSE) and [NOTICE.md](NOTICE.md) for the upstream MIT projects whose code
was adapted (OpenPhoneUse, open-jarvis, MobileClaw) and the reference-only notices (OpenCode, Kiro).

---

## 한국어 요약 (Korean)

**OCO(오코)**는 휴대폰에서 화면을 읽고 탭·입력·스크롤을 대신해 주는 무료 안드로이드 AI 에이전트입니다.

- **앱 이름/패키지:** OCO · `com.wishwifi.oco` · 저장소 `wishwifi/OCO`
- **상단 고정 AdMob 배너 + 일일 토큰 한도(20,000, 기기 현지 시간 자정 리셋) + 보상형 광고(+10,000, 하루 5회, 자발적 시청 시에만 지급)**
- **안전 게이트:** 결제·송금·삭제·전송·보안 설정 변경 전 확인 팝업, 비밀번호는 사용자에게 직접 입력, 언제든 정지 버튼
- **접근성 권한 사전 고지 다이얼로그** → 동의 후에만 시스템 설정으로 이동
- **무료 API 키(BYOK):** Gemini / Groq / OpenRouter / OpenAI 호환, 온디바이스 모델(LiteRT-LM 등) 확장 지점 제공
- **코딩(PC) 탭:** PC에서 실행 중인 OpenCode 서버에 연결해 Plan(읽기 전용)/Build(승인 후 코드 수정), Kiro 스타일 스펙(requirements/bugfix → design → tasks), `/undo` 실행 취소
- **영어 기본 + 한국어 번역(`values-ko`)**, 개인정보처리방침·플레이 체크리스트·PC 연동 가이드는 `docs/` 참고
- 광고 ID는 기본적으로 **Google 테스트 ID**만 사용하며, 실제 ID는 `local.properties` 또는 GitHub Secrets로 주입합니다.
