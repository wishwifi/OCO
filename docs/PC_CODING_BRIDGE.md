# OCO ↔ PC coding bridge (OpenCode + Kiro-style spec workflow)

OCO can act as a **remote control for a coding agent on your PC**: describe a change (or run a
spec workflow) on your phone, and OCO sends the request to an **OpenCode server running on your
own machine**, then shows the reply. It is built around the same principle as the rest of OCO:
**no OCO server, no subscription, your PC does the work.**

> **Non-affiliation:** OCO is an independent project by wishwifi and is **not affiliated with,
> sponsored by, or endorsed by the OpenCode team** (https://github.com/anomalyco/opencode, MIT) or
> by Kiro / AWS. No OpenCode or Kiro source code is bundled — OCO only talks to a server you run.

---

## 1. How it is put together

| Part | File |
| --- | --- |
| HTTP client (sessions, message, revert/`undo`, abort) | `app/src/main/java/com/wishwifi/oco/core/coding/OpenCodeBridge.kt` |
| Spec templates + hooks + prompts | `app/src/main/java/com/wishwifi/oco/core/coding/KiroSpecTemplates.kt` |
| Phone UI (**Coding (PC)** tab) | `app/src/main/java/com/wishwifi/oco/ui/CodingScreen.kt` |
| Approval gate + session state | `app/src/main/java/com/wishwifi/oco/ui/AgentViewModel.kt` (`requestCodingChange`, `approveCoding`, `undoCoding`) |
| Settings persistence | `app/src/main/java/com/wishwifi/oco/data/SettingsStore.kt` (`coding()`, `saveCoding()`) |

### Safety gate for code changes

- **Plan mode** — OpenCode’s read-only agent (`"agent": "plan"`). Requests are sent immediately;
  nothing on the PC is edited.
- **Build mode** — OpenCode’s full-access agent (`"agent": "build"`). **Nothing is sent until you
  approve**: OCO shows an approval dialog (`CodingApprovalDialog`) with the request and mode. Tap
  *Approve & send* to send, or *Reject* to discard.
- **Undo** — *Undo (/undo)* calls the session’s revert endpoint to undo the last change set.
- **Abort** — stops a running session (`/abort`).
- **Secrets** — the generated build prompt tells the agent not to touch `.env`, credentials or
  secrets; set up the PreToolUse hook below for a hard block.

---

## 2. Run OpenCode on your PC

Install OpenCode from its official site/repository (follow the upstream instructions at
<https://opencode.ai> — OCO does not redistribute OpenCode):

```bash
# Example: start a local OpenCode server on your PC (see OpenCode docs for current flags)
opencode serve --hostname 0.0.0.0 --port 4096
```

> Flags and default port can change between OpenCode releases — check the version you install.
> If your server enforces a token, configure it in OpenCode and paste the same value into OCO’s
> **Bearer token** field.

### Network options (free, no public exposure)

| Option | When | Notes |
| --- | --- | --- |
| **Same Wi-Fi (LAN)** | Phone and PC on the same home network | Use the PC’s LAN IP, e.g. `http://192.168.0.10:4096`. Some home Wi-Fi networks block device-to-device traffic (“AP isolation”) — then use Tailscale. |
| **Tailscale (recommended)** | Anywhere (mobile data too) | Free personal plan. Install Tailscale on PC + phone, sign in to the same tailnet, use the PC’s `100.x.y.z` or MagicDNS name, e.g. `http://my-pc.tailnet-xxxx.ts.net:4096`. No port-forwarding, no public IP. |
| Public internet | Avoid | If you must, bind behind a reverse proxy with HTTPS and a strong token. Never expose an unauthenticated OpenCode server to the internet. |

OCO speaks plain HTTP for LAN/Tailscale addresses (add `http://` automatically if you omit it) and
HTTPS if you put a TLS proxy in front.

---

## 3. Connect from OCO

1. Open the **Coding (PC)** tab in OCO.
2. Enter **OpenCode server URL** (e.g. `http://100.64.0.12:4096` or `192.168.0.10:4096`).
3. Enter the **Bearer token** if your server uses one (optional).
4. Choose **Plan · read-only** or **Build · edits code**, then tap **Save**.
5. Tap **Test connection** — OCO calls `GET /session` and shows
   *“Connected · N sessions”* or the error message.

### What each button does

| Button | Request | Notes |
| --- | --- | --- |
| Test connection | `GET {base}/session` | Lists sessions; `Authorization: Bearer <token>` if set |
| Send / Generate spec (Plan) | `POST {base}/session` then `POST {base}/session/{id}/message` with `"agent":"plan"` | Sent immediately |
| Send / Generate spec (Build) | Same, with `"agent":"build"` | **Approval dialog first** |
| Undo (/undo) | `POST {base}/session/{id}/revert` | Reverts the last change |
| Abort | `POST {base}/session/{id}/abort` | Stops a running turn |
| New session | local reset | Next request creates a fresh session |

Message body example (OpenCode’s session prompt shape):

```json
{
  "agent": "build",
  "parts": [{ "type": "text", "text": "…prompt…" }]
}
```

If your OpenCode version exposes different paths (it is an actively developed project), update the
four URL builders at the top of `OpenCodeCore` in `OpenCodeBridge.kt` — everything else stays the
same.

---

## 4. Kiro-style spec workflow

OCO can ask the PC agent to write a three-document specification before coding, following the
spec-driven workflow popularised by Kiro:

| Kind | Document 1 | → | Document 2 | → | Document 3 |
| --- | --- | --- | --- | --- | --- |
| **Feature** | `requirements.md` | → | `design.md` | → | `tasks.md` |
| **Bugfix** | `bugfix.md` | → | `design.md` | → | `tasks.md` |

Files are created under `.kiro/specs/<slug>/` in your repository. Templates live in
`KiroSpecTemplates.documents(kind, title, details)`:

- **requirements.md** — Introduction, User Stories, Acceptance Criteria in EARS style
  (`WHEN <trigger> THE SYSTEM SHALL <behaviour>`), non-functional requirements, out of scope.
- **bugfix.md** — Bug Description, Steps to Reproduce, Expected vs Actual, regression Acceptance
  Criteria, Root cause (filled in during analysis), Constraints.
- **design.md** — Overview, Architecture (components, data flow, storage), Error handling,
  Testing strategy, Risks & rollback.
- **tasks.md** — Numbered checkboxes in three phases (Analysis → Implementation → Verification),
  each referencing requirement numbers.

### Using it from OCO

1. In **Coding (PC)** → *Kiro-style spec workflow*, pick **Feature spec** or **Bugfix spec**.
2. Type a title (e.g. “Add dark mode to the settings screen”) and tap **Generate spec**.
3. In Build mode, approve the request. OCO sends a prompt that instructs the agent to:
   - work in **Plan mode first** and show the outline for approval,
   - then write `requirements.md`/`bugfix.md` → `design.md` → `tasks.md`,
   - implement tasks in order, running lint and tests after each phase,
   - never touch secrets or `.env` files.
4. Use **Undo (/undo)** to revert the last change set if the result isn’t right.

### Recommended event hooks (Kiro-style)

Configure these in your PC project/OpenCode setup (see `KiroSpecTemplates.HOOK_EXAMPLES`):

| Hook | Event | Suggested action |
| --- | --- | --- |
| Block dangerous commands | `PreToolUse` (shell) | Deny `rm -rf`, `git push --force`, `git reset --hard`, `DROP TABLE`, `chmod 777` |
| Lint & format after edits | File save / `PostToolUse` (write/edit) | `npm run lint -- --fix`, `./gradlew ktlintFormat`, `ruff format`, `cargo fmt` |
| Run tests before completion | Before task complete | `npm test`, `./gradlew test`, `pytest`, `cargo test` |

---

## 5. Troubleshooting

| Symptom | Fix |
| --- | --- |
| *Connection failed: … timeout* | Same Wi-Fi? Try Tailscale. Check the PC firewall allows the port (e.g. TCP 4096). Confirm the server is bound to `0.0.0.0`, not only `127.0.0.1`. |
| *HTTP 401 / 403* | Paste the same Bearer token as the server config. |
| *HTTP 404* on message | Your OpenCode version uses different routes — adjust `OpenCodeCore` URL builders. |
| *Connection refused* from another device | Server bound to localhost only, or router AP isolation. |
| Reply is empty | The agent may still be working; wait and send `/status`-style follow-up, or check the PC terminal. |

## 6. Cost & privacy

- OCO adds $0: the bridge is just an HTTP client. OpenCode and the model you configure there are
  under your own accounts and terms.
- The token and server URL are stored in app-private storage on your phone. Requests go directly
  from your phone to your PC on your LAN/Tailscale network; they never pass through wishwifi.
