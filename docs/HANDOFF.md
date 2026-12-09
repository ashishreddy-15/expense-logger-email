# Agent Handoff Log

Append-only log shared between `agy` (Antigravity) and `codex` (OpenAI Codex).
After finishing a task, append a brief entry below.

---

### [2026-12-09] T00 — Repo Scaffold & Multi-Agent Contracts (`agy`)
- **Branch:** `main`
- **Files created:**
  - Multi-module Gradle setup: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `.gitignore`, `gradle/wrapper/*`, `gradlew`, `gradlew.bat`, `core/build.gradle.kts`, `probe/build.gradle.kts`, `app/build.gradle.kts`
  - Frozen contracts & smoke test: `core/src/main/kotlin/dev/expenselogger/email/core/contracts/EmailContracts.kt`, `core/src/test/kotlin/dev/expenselogger/email/core/contracts/ContractSmokeTest.kt`
  - Stubs: `probe/src/main/kotlin/dev/expenselogger/email/probe/Main.kt`, `app/src/main/AndroidManifest.xml`, `app/src/main/res/values/strings.xml`, `app/src/main/java/dev/expenselogger/email/MainActivity.kt`
  - Multi-agent docs & tooling: `AGENTS.md`, `docs/ARCHITECTURE.md`, `docs/TASKS.md`, `docs/HANDOFF.md`, `scripts/setup-codex-worktree.sh`, `README.md`
- **Build note:** Local machine currently has `git`, `codex`, and `mise`, but no JDK or Android SDK installed yet. Gradle verification (`./gradlew :core:test :probe:classes :app:assembleDebug`) should be run as soon as JDK 17+ (and Android SDK API 37 for `:app`) are installed.
- **Next:** Wave 1 in parallel — `codex` on `T01` (`codex/t01-imap-probe`), `agy` on `T02` (`agy/t02-core-port`).


### [2026-12-09] T02 — Core Port (`parser`, `ledger`, `insights`) (`agy`)
- **Branch:** `agy/t02-core-port`
- **Files created:**
  - `core/src/main/kotlin/dev/expenselogger/email/core/parser/{TransactionParser,Marks,Highlights,Analysis}.kt`
  - `core/src/main/kotlin/dev/expenselogger/email/core/ledger/Ledger.kt`
  - `core/src/main/kotlin/dev/expenselogger/email/core/insights/{Insights,CategoryInsights,Recurring}.kt`
  - Unit tests: `core/src/test/kotlin/dev/expenselogger/email/core/{parser/TransactionParserTest,parser/HighlightsTest,ledger/LedgerTest,insights/InsightsTest,insights/RecurringTest}.kt`
- **Key adaptations for Email Edition:**
  - Replaced `Long` SMS IDs with cross-platform `String` message IDs across `SeenTxn`, `Analysis.pairedSelfTransfers`, `Analysis.notificationOnly`, `Duplicates.Item`, `Duplicates.find`, `EmailSpend`, and `Investment`.
  - Replaced `PaymentSource.SMS` with `PaymentSource.EMAIL` (plus `PaymentSource.CASH` and optional `PaymentSource.NOTIFICATION`).
  - Replaced SMS-specific `IgnoreReason` entries with email-ready `BULK_OR_PROMO`, `NOT_BANK_SENDER`, and `STATEMENT` (matching `docs/ARCHITECTURE.md` §5.4).
  - Updated `Duplicates.find` to accept `EmailSenderTier` (default `BANK_OR_CARD`) so Tier-1 bank alerts always beat Tier-2 UPI app alerts on matching reference/UTR even if the UPI alert arrives earlier; added `UTR` to reference regex.
  - Zero `android.*` / `androidx.*` imports verified across `:core`.
- **Verification:** `./gradlew :core:test --rerun-tasks` — GREEN (all 6 test classes passing, zero compiler warnings).
