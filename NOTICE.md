# NOTICE — Third-party components and references

**OCO** (`com.wishwifi.oco`, repository `wishwifi/OCO`)
Copyright (c) 2026 wishwifi — licensed under the MIT License (see [LICENSE](LICENSE)).

OCO stands on the shoulders of MIT-licensed open-source Android agents. This file lists every
project whose design or code was adapted, the exact files in OCO that derive from it, and the
license notices that must be preserved.

---

## 1. Open source projects OCO adapts (source code reused / adapted)

### 1.1 OpenPhoneUse — https://github.com/joungminsung/OpenPhoneUse

- **License:** MIT — Copyright (c) 2026 joungminsung
- **Reference commit:** `1230431d35a8e2b63a3bb60618a4a6cf1b08c4ba` (default branch `main`)
- **What OCO adapted:**
  - `app/src/main/java/com/wishwifi/oco/service/OcoAccessibilityService.kt` — accessibility
    window → node-tree snapshot, re-resolving a live node by `(windowId, child path)` right before
    acting, and the gesture-tap fallback (`AccessibilityTreeReader` / `PhoneUseAccessibilityService`
    / `AccessibilityDeviceController` in OpenPhoneUse).
  - `app/src/main/java/com/wishwifi/oco/core/ScreenCore.kt` — `ScreenNode` / `ScreenSummary`,
    a simplified form of OpenPhoneUse's `UiNode` snapshot model.
  - `app/src/main/java/com/wishwifi/oco/core/SafetyCore.kt` — `RiskCategory`
    (`MONEY, SECURITY, DELETE, SEND, CHANGE`), the "the user is the gate" confirmation policy and
    password hand-off rule (adapted from `risk/RiskCategory.kt`, `agent/ConfirmPolicyGate.kt`,
    `overlay/OverlayUserGate.kt`).
  - `app/src/main/java/com/wishwifi/oco/data/DailyQuotaManager.kt` — the idea of persisting daily
    request usage on-device (OpenPhoneUse `usage/UsageStore.kt`), extended with OCO's token quota
    and rewarded-ad top-ups.

### 1.2 open-jarvis — https://github.com/tokenarc/open-jarvis

- **License:** MIT — Copyright (c) 2024 TokenArc
- **Reference commit:** `04873998933830ce582018fe4664ebce5ec64d2f` (default branch `main`)
- **What OCO adapted:**
  - `app/src/main/java/com/wishwifi/oco/llm/LlmProvider.kt` and `LlmProviders.kt` — the
    `LlmProvider` adapter interface and the Gemini / Groq / OpenRouter / OpenAI-compatible
    provider shapes (`llm/LLMProvider.kt`, `llm/providers/*.kt`), rewritten with OkHttp + Kotlin
    serialization payloads (`LlmPayloads.kt`) and token-usage reporting.
  - `app/src/main/java/com/wishwifi/oco/voice/SpeechInput.kt` — SpeechRecognizer wrapper
    (`voice/STTEngine.kt`, `voice/AndroidSTTEngine.kt`).
  - `app/src/main/java/com/wishwifi/oco/voice/TtsEngine.kt` —
    `voice/AndroidTTSEngine.kt`.
  - `app/src/main/java/com/wishwifi/oco/data/PromptLibrary.kt` — prompt library structure
    (`ui/prompts/PromptLibrary.kt`), rewritten for on-phone tasks.

### 1.3 MobileClaw — https://github.com/ChenKuanSun/MobileClaw

- **License:** MIT — Copyright (c) 2026 CK Sun
- **Reference commit:** `83c66b046fde0a0ffd3ead1514e82c8e8afd41cf` (default branch `main`)
- **What OCO adapted:**
  - `app/src/main/java/com/wishwifi/oco/data/MemoryStore.kt` and
    `app/src/main/java/com/wishwifi/oco/core/MemoryFormat.kt` — the local memory layout
    `files/memory/MEMORY.md` + `files/memory/daily/YYYY-MM-DD.md` and its prompt-context builder
    (adapted from `agent/MemoryStore.kt`, without Hilt/Room).
  - `app/src/main/java/com/wishwifi/oco/llm/LlmProviders.kt` (`LocalInference` /
    `LocalModelProvider`) — the on-device local-model extension point, modelled on MobileClaw's
    `agent/LocalModelManager.kt` idea of downloadable local models.

### MIT License text for the three projects above

The following notice applies to OpenPhoneUse (Copyright (c) 2026 joungminsung), open-jarvis
(Copyright (c) 2024 TokenArc) and MobileClaw (Copyright (c) 2026 CK Sun):

```
MIT License

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

---

## 2. Referenced projects (design reference only — no source code bundled)

### 2.1 OpenCode — https://github.com/anomalyco/opencode (MIT)

- OCO includes a **lightweight HTTP client** (`app/src/main/java/com/wishwifi/oco/core/coding/OpenCodeBridge.kt`)
  that talks to an OpenCode server the user runs on their own PC. No OpenCode source code is
  copied or bundled.
- **OCO is an independent project. It is not affiliated with, sponsored by, or endorsed by the
  OpenCode team or its contributors.** "OpenCode" is used only to describe interoperability.
- OpenCode's own MIT license: Copyright (c) the OpenCode contributors (see the upstream repository).

### 2.2 Kiro-style spec-driven workflow

- The three-document workflow (`requirements.md` / `bugfix.md` → `design.md` → `tasks.md`) and
  the event-hook ideas (`PreToolUse`, run lint/tests on save, verify before completion) documented
  in `app/src/main/java/com/wishwifi/oco/core/coding/KiroSpecTemplates.kt` and
  `docs/PC_CODING_BRIDGE.md` are generic Markdown templates inspired by publicly described
  spec-driven development practices (Kiro).
- **OCO is not affiliated with Kiro or Amazon Web Services.** No Kiro code, assets or trademarks
  are included.

---

## 3. SDKs and libraries (fetched from Maven Central / Google Maven at build time)

| Component | License / terms |
| --- | --- |
| AndroidX / Jetpack Compose (Material 3, Lifecycle, Activity) | Apache License 2.0 |
| Kotlin stdlib, kotlinx-coroutines, kotlinx-serialization | Apache License 2.0 |
| OkHttp (Square) | Apache License 2.0 |
| Google Mobile Ads SDK (play-services-ads) | Google APIs Terms of Service |
| Google User Messaging Platform (UMP) SDK | Google APIs Terms of Service |
| JUnit 4 | Eclipse Public License 1.0 |

Each library's full license text is available in its published artifact.

---

## 4. Non-affiliation statement

OCO is an independent project by wishwifi. It is not affiliated with, sponsored by, or endorsed by
Google (AdMob, Play, Gemini are trademarks of Google LLC), OpenCode, Kiro / AWS, OpenPhoneUse,
open-jarvis, MobileClaw or any other project named in this repository.
