# OCO — Google Play Store launch checklist

Everything the developer must do **outside the repository** to publish OCO (`com.wishwifi.oco`) on
Google Play. Written for a new **personal** developer account (2026 rules).

---

## 1. Accounts & one-time costs

- [ ] **Google Play Console** developer account — **US$25 one-time** registration fee
      (<https://play.google.com/console>). Use an account you can keep long-term.
- [ ] **Identity verification** (personal accounts): government ID + address. Start early; approval
      can take a few days.
- [ ] **Payments profile** for AdMob (to receive payouts). AdMob app + ad units can be created before
      the Play listing exists — see section 4.

## 2. Testing requirement for new personal accounts (critical path)

New individual developer accounts must run a **closed test with at least 12 testers for 14
consecutive days** before they can apply for production access.

- [ ] In Play Console → *Testing → Closed testing*, create a track (e.g. “Closed alpha”).
- [ ] Add **12+ real testers** (Gmail addresses) — they must **opt in via the join link and install
      the app**. Inactive testers don’t count.
- [ ] Upload a signed **AAB** to the track (build instructions in section 6).
- [ ] Collect **14 consecutive days** of tester activity, then apply for production in the
      *Publishing overview → Apply for production access* form (describe OCO: on-device AI agent,
      accessibility use, ads).
- [ ] Meanwhile keep shipping updated AABs to the closed track — testers must stay opted in.

## 3. Store listing

- [ ] App name **OCO** (30 chars max; “OCO” is taken globally — the listing name can be
      “OCO: On-device AI agent”).
- [ ] Short description (80 chars) and full description (4000 chars). English first; add Korean
      (and other languages later) under *Manage translations*.
- [ ] App icon **512×512 PNG**, feature graphic **1024×500**, at least **2 phone screenshots**
      (add a third showing the daily quota HUD + reward dialog).
- [ ] Category: *Tools* (or *Productivity*). Tags: AI assistant, automation, accessibility.
- [ ] Contact email (use a support address you control, e.g. `support@wishwifi.com`), website (`https://wishwifi.com`), and
      **Privacy policy URL**: `https://wishwifi.com/oco/privacy-policy.html`
      (publish `docs/privacy-policy.html` at that URL; the in-app Settings button opens this URL).
- [ ] **Data safety form** — declare:
  - *Collected:* Device or other IDs (advertising ID — collected by AdMob; purpose: advertising,
    fraud prevention; optional? **No**, but user-controllable via UMP in EEA), Approximate location?
    AdMob may derive it from IP — declare “collected: no / used for advertising” as Google’s AdMob
    data-safety guidance recommends.
  - *Shared:* none by the developer.
  - *Data is encrypted in transit:* yes.
  - *Users can request deletion:* yes — “users can delete all data by clearing app storage /
    uninstalling”; no account exists.
  - Include the standard **AdMob data-safety disclosure** (Google publishes the exact checklist).
- [ ] **Ads declaration:** “Yes, my app contains ads” (banner + rewarded).
- [ ] **Content rating** questionnaire (IARC): Tools/Utility, no user-generated content sharing.
- [ ] **Target audience:** 13+ (not designed for children). No Families program.
- [ ] **Government app / news / financial** declarations: No.

## 4. AdMob setup (production IDs — never committed)

- [ ] Create the AdMob **app** for `com.wishwifi.oco` (Android) → note the **App ID**
      `ca-app-pub-…~…`.
- [ ] Create two **ad units**:
  - Banner → `ca-app-pub-…/…`
  - Rewarded → `ca-app-pub-…/…`
- [ ] Put the three values into **GitHub → Settings → Secrets and variables → Actions**:
      `ADMOB_APP_ID`, `ADMOB_BANNER_ID`, `ADMOB_REWARDED_ID` (used by
      `.github/workflows/android-build.yml`), **or** into a local (git-ignored) `local.properties`:
      ```properties
      admob.app.id=ca-app-pub-xxxxxxxxxxxxxxxx~yyyyyyyyyy
      admob.banner.id=ca-app-pub-xxxxxxxxxxxxxxxx/zzzzzzzzzz
      admob.rewarded.id=ca-app-pub-xxxxxxxxxxxxxxxx/wwwwwwwwww
      ```
- [ ] Until then the app builds with **Google test IDs** only
      (`ca-app-pub-3940256099942544~3347511713`, `…/6300978111`, `…/5224354917`) — do not ship a
      production build with test IDs.
- [ ] **Do not mix** test IDs on production builds or click your own ads: this can get the AdMob
      account suspended and would put the wishwifi.com AdSense/AdMob account at risk.
- [ ] **GDPR / UMP**: AdMob → *Privacy & messaging → European regulations* → create a GDPR message
      (include “Privacy options” / “Manage options” behaviour) and publish it. OCO calls UMP at
      launch and shows *Settings → Privacy options* when the region requires it.
- [ ] Link **app-ads.txt** later if you use AdMob’s seller list (not required for launch).

## 5. Policy declarations in Play Console

### 5.1 AccessibilityService declaration

Google requires a declaration + justification for non-accessibility-tool uses of the
`AccessibilityService` API (or the app is rejected).

- [ ] Play Console → *App content → Accessibility API*:
  - Explain OCO is an **AI assistant / automation tool** that performs user-initiated tasks
    (taps, typing, scrolling) and reads screen content **only while a task runs**.
  - Features: “phone automation by voice/chat command”; “reading the current screen to execute
    the user’s request”.
  - Link the **video** (private/unlisted YouTube, ~1–2 minutes) showing:
    1. The in-app **AccessibilityDisclosureDialog** explaining what is read/performed.
    2. The user tapping *Agree & open settings* → system accessibility settings → enabling OCO.
    3. The user asking OCO to do something (e.g. “Turn on Wi-Fi”) and the screen being operated.
    4. A confirmation dialog before a risky step and the **■ Stop** button.
    5. The service being switched off in system settings.
  - Mention that the disclosure is also shown before the system settings screen opens and that
    password fields are never filled.
- [ ] Keep `android:description="@string/accessibility_description"` and the disclosure dialog text
      in both `values/strings.xml` and `values-ko/strings.xml` (already in the repo).

### 5.2 Ads & rewards policy

- Rewarded ads are **opt-in** (button inside a dialog explaining the bonus).
- Tokens have **no cash value**; no “win real money” language.
- Banner is at the top, not overlapping content/controls, no accidental-click layouts.
- No incentivised clicks on banners.

### 5.3 Other common rejection risks

- Clear purpose text for `RECORD_AUDIO` (only when tapping the mic).
- Privacy policy must be reachable (URL + in-app Settings button).
- Do not use “Google”, “Gemini”, “OpenCode” logos or imply affiliation in store assets.
- Target API level: 35 (Play requirement satisfied).

## 6. Release build & signing

The repository currently builds an **unsigned** release (`./gradlew assembleRelease`). For Play you
need a signed **AAB**:

1. Create an upload keystore (keep it safe and backed up; never commit it):
   ```bash
   keytool -genkeypair -v -keystore oco-upload.jks -alias oco -keyalg RSA -keysize 2048 -validity 10000
   ```
2. Add a `signingConfigs` block to `app/build.gradle.kts` reading from environment variables or
   `keystore.properties` (git-ignored), then:
   ```bash
   ./gradlew bundleRelease      # app/build/outputs/bundle/release/app-release.aab
   ```
   (A ready-to-use signing addition is noted in the repo issues/PR history; or use Play App
   Signing and upload the AAB.)
3. Upload the AAB to the closed test track, then promote to production after 14 days.

## 7. Version bumps

- `versionCode` / `versionName` live in `app/build.gradle.kts` (`1` / `0.1.0` now).
- Increment `versionCode` for every upload.

## 8. Post-launch checks

- [ ] AdMob → *Policy centre*: no violations.
- [ ] Play Console → *Android vitals*: crash-free users > 99%.
- [ ] Verify the daily reset uses the device’s local time zone (no hard-coded zone).
- [ ] Check the privacy policy URL is live and matches `docs/privacy-policy.html`.
