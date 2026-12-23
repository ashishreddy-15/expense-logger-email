# Task Board (`agy` + `codex`)

Coordination board for parallel execution.
**Rule:** Only edit files inside your task's **Exclusive Paths**. Update status here and append a note to `docs/HANDOFF.md` when done.

---

## Wave 0 — Bootstrap & Contracts

| ID | Owner | Status | Exclusive Paths | Summary & Verification Gate |
|---|---|---|---|---|
| **T00** | `agy` | `DONE` | Root Gradle files, `core/.../contracts/`, `probe/.../Main.kt`, `app/` stub, `AGENTS.md`, `docs/*`, `scripts/*` | Scaffold multi-module repo, frozen contracts, multi-agent docs, and Codex worktree helper. Gate: repo initialized & Gradle files ready (`./gradlew :core:test :probe:classes :app:assembleDebug` once JDK + Android SDK installed). |

---

## Wave 1 — Phase 0 Feasibility Probe & Core Port *(Parallel)*

| ID | Owner | Status | Exclusive Paths | Summary & Verification Gate |
|---|---|---|---|---|
| **T01** | `codex` | `DONE` | `core/src/*/kotlin/.../email/imap/**`, `probe/**` | Implement `GmailImapConnector` (`READ_ONLY`, `BODY.PEEK[]`, `X-GM-RAW`, `X-GM-MSGID`, `UIDVALIDITY` reset, standard IMAP fallback) + `:probe` CLI (`discover`, `fetch`, `anonymize`, `export-csv`). **Gate:** `./gradlew :core:test :probe:test` |
| **T02** | `agy` | `DONE` | `core/src/*/kotlin/.../ledger/**`, `core/src/*/kotlin/.../insights/**`, `core/src/*/kotlin/.../parser/**` | Port `Ledger`, `Insights`, `CategoryInsights`, `Recurring`, `Analysis`, `Marks`, `Highlights`, `TransactionParser` from `~/Projects/expense-logger` into `:core` with `String` message IDs & `PaymentSource.EMAIL`. **Gate:** `./gradlew :core:test` |

### Gate 1 — Real Gmail Feasibility Probe *(User + `agy`)* — `DONE`
- Ran `:probe discover` on personal Gmail (60 days). Confirmed RBI `.bank.in` domains are active:
  - Tier 1: `hdfcbank.bank.in` (126), `hdfc.bank.in` (4), `customer.icici.bank.in` (27), `custcomm.icici.bank.in` (23), `icici.bank.in` (12), `sbicard.com` (39), `alerts.sbi.bank.in` (7), `alerts.sbi.co.in` (1).
  - Tier 2: `amazonpay.in` (54), `info.paytm.com` (27), `cred.club` (20), `phonepe.com` (4), address-scoped `googlepay-noreply@google.com`.
  - Investments: `groww.in` (28), `reportsmailer.zerodha.net` (24), `kfintech.com` (10), `camsonline.com` (2), `update.hdfcsky.com` (34), `comm.icicipruamc.com` (1).
  - Marketing traps to auto-drop: `mailers.hdfcbank.bank.in` (90), `offers.sbicard.com` (21), `digest.groww.in` (21), `communications.sbi.*` (5), `amazon.in` (178).
- **Decision on T08:** Because SBI Savings only sent 8 emails in 60 days (`alerts.sbi.bank.in` + `alerts.sbi.co.in`), keep **T08** (opt-in UPI `NotificationListenerService` fallback) enabled in Wave 3.

---

## Wave 2 — HTML Normalizer, Bank Parsers & Android Data Layer *(Parallel)*

| ID | Owner | Status | Exclusive Paths | Summary & Verification Gate |
|---|---|---|---|---|
| **T03** | `codex` | `DONE` | `core/src/*/kotlin/.../email/sender/**`, `core/src/*/kotlin/.../email/norm/**` | Implement `EmailSender` (HDFC, ICICI, SBI, SBI Card, UPI apps, brokers/MFs, bulk/promo headers) and `EmailNormalizer` (MIME multipart + Jsoup table flattening + footer/promo stripping). **Gate:** `./gradlew :core:test --tests "*Normalizer*" --tests "*EmailSender*"` |
| **T04** | `codex` | `DONE` | `core/src/*/kotlin/.../parser/email/**`, `core/src/test/resources/fixtures/**` | Email-hardened parsing: Subject+Body fusion, Statement Guard, table key-value extractors for HDFC/ICICI/SBI/UPI fixtures, Tier-1-wins-over-Tier-2 deduplication (RRN/UTR + 5-min window). **Gate:** `./gradlew :core:test` |
| **T05** | `agy` | `DONE` | `app/src/*/java/.../data/**` (except `reminders/` & `CsvExport.kt`) | Android data layer: SQLite `LedgerStore` (`email_account`, `email_cache`, string `message_mark`), Android Keystore AES-GCM credential cipher, `EmailPipeline`, `LedgerRepository`, `WorkManager` periodic sync worker, `MboxEmlImporter`. **Gate:** `./gradlew :app:testDebugUnitTest` |

### Gate 2 — Merge & Cross-Review
- `agy` merges `T03` + `T04` + `T05` into `main` and runs `./gradlew :core:test :app:testDebugUnitTest`.
- `codex` runs security/edge-case review on `T05` (Keystore, `allowBackup="false"`, SQLite migrations, `UIDVALIDITY`, offline `reparse()`).

---

## Wave 3 — Android Compose UI, Reminders & Optional UPI Fallback *(Parallel)*

| ID | Owner | Status | Exclusive Paths | Summary & Verification Gate |
|---|---|---|---|---|
| **T06** | `codex` | `DONE` | `app/src/*/java/.../ui/**`, `app/src/main/res/**`, `app/src/main/java/.../MainActivity.kt` | Port Compose UI from `expense-logger` with plain-language wording (`Today`, `Month`, `Review`, `More`, `Accounts`, `Bills`, `NotCounted`, `ExplainSheet`, `InvestedSheet`), Email Onboarding (3 cards: Privacy → Budget → Gmail App Password/Label), "Show the email" preview, Email Accounts & Sync settings, Bank Email Senders page. **Gate:** `./gradlew :app:testDebugUnitTest` + visual check of Roborazzi PNGs. |
| **T07** | `codex` | `DONE` | `app/src/*/java/.../data/reminders/**`, `app/src/*/java/.../data/CsvExport.kt`, `app/src/test/java/.../PlainLanguageTest.kt` | Port & adapt Reminders (Evening check-in, Morning brief, Weekly recap, Missed-SIP alert, opt-in post-sync nudge), `CsvExport`, and `PlainLanguageTest` banned-word guard. Manifest, ViewModel and Settings wiring complete. **Gate:** `./gradlew :app:testDebugUnitTest --tests "*Reminder*" --tests "*PlainLanguage*"` |
| **T08** | `codex` | `DONE` | `app/src/*/java/.../data/notif/**` | User reassigned to codex for main integration. `MoneyNotificationListener` strictly permits GPay, PhonePe, Paytm, BHIM and CRED, with separate app/system opt-ins in Settings → Advanced. Bank-first RRN/UTR and amount + 5-minute deduplication. **Gate:** `./gradlew :app:testDebugUnitTest` |

### Gate 3 — Adversarial Audit & Visual QA
- `codex` audits full diff for IMAP `READ_ONLY`/`BODY.PEEK[]` compliance, no credential/body logging, and statement/footer edge cases.
- `agy` visually inspects rendered Roborazzi light/dark screenshots.

---

## Wave 4 — Live Burn-In & Desktop Readiness

| ID | Owner | Status | Exclusive Paths | Summary & Verification Gate |
|---|---|---|---|---|
| **T09** | `agy` + `codex` + User | `TODO` | Fixtures & parser tuning | Build release APK (`./gradlew :app:assembleRelease`), install over ADB, run 1–2 week Gmail burn-in, reconcile CSV vs HDFC/ICICI/SBI statements, iterate fixtures with `codex`. Verify `:core` stays 100% pure JVM for the upcoming Desktop edition. |

---

## Ready-to-Use Codex Prompts

**Setup Codex worktree for a task (example `T01`):**
```sh
./scripts/setup-codex-worktree.sh codex/t01-imap-probe
cd ../expense-logger-email-codex
codex "Read AGENTS.md, docs/ARCHITECTURE.md, and docs/TASKS.md. Implement task T01 strictly within its declared exclusive paths. Run ./gradlew :core:test :probe:test until green, append a summary to docs/HANDOFF.md, and commit on branch codex/t01-imap-probe."
```

**Cross-review an AGY branch with Codex (example `T05`):**
```sh
cd ../expense-logger-email-codex
codex "Read AGENTS.md and review git diff main..agy/t05-android-data. Focus on security/privacy (Keystore, BODY.PEEK, allowBackup, no logging), SQLite migrations, UIDVALIDITY recovery, and threading bugs. Report findings with file and line references."
```

## T10 — Signed GitHub Releases

Owner: codex. Paths: `.github/workflows/release.yml`, `app/build.gradle.kts`, `scripts/check-release-runtime.py`, release setup in `README.md`. Gate: `./gradlew :core:test :probe:test :app:testDebugUnitTest :app:assembleRelease` and verified APK on a configured version-tag run.
