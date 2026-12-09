# AGENTS.md — Shared Contract for `agy` (Antigravity) & `codex` (OpenAI Codex)

This repository is built collaboratively by **Antigravity (`agy`)** and **OpenAI Codex (`codex`)**.
Both agents MUST follow the rules in this file, `docs/ARCHITECTURE.md`, and `docs/TASKS.md`.

## 1. Project Overview
- **Goal:** Personal-use **Expense Logger (Email Edition)** — Android app first, with a pure-Kotlin `:core` module designed to power a future **Desktop edition** (Compose Desktop / Linux).
- **Reference App:** `~/Projects/expense-logger` (SMS edition). Reuse its calm Linear-style UX, plain-language rules, ledger/insights math, and parser logic.
- **Primary Targets:** Personal **Gmail** (IMAP over TLS + App Password, read-only), **HDFC Bank**, **ICICI Bank**, **SBI / SBI Card**, plus **UPI apps** (GPay, PhonePe, Paytm, CRED, Amazon Pay) as deduplicated Tier-2 gap fillers.

## 2. Module Boundaries (Hard Invariants)
- **`:core` (Pure Kotlin JVM)**:
  - **ZERO `android.*` or `androidx.*` imports.** Ever. This guarantees `:probe` and the future Desktop edition share 100% of the email, parsing, ledger, and insights logic.
  - Target JVM 17 bytecode.
- **`:probe` (JVM CLI)**:
  - Lightweight Phase 0 command-line coverage tool depending only on `:core`.
- **`:app` (Android Jetpack Compose)**:
  - `minSdk = 31`, `targetSdk = 37`, Kotlin + Compose.
  - Depends on `:core`. Holds Android SQLite (`LedgerStore`), Keystore cipher, `WorkManager`, notifications, and Compose screens.

## 3. Privacy & Security Invariants (Non-Negotiable)
1. **Strictly Read-Only IMAP:**
   - Always open IMAP folders with `Folder.READ_ONLY` (`EXAMINE`, never `SELECT`).
   - Always fetch message content with `BODY.PEEK[]` / `peek = true` so `\Seen` (unread) flags are **never** altered.
   - Never send, delete, move, flag, or archive emails.
2. **Envelope-First Discovery:**
   - Stage 1 sender discovery fetches `ENVELOPE` + minimal bulk headers (`List-Unsubscribe`, `Precedence`) only. Never download personal email bodies during discovery.
3. **No Secrets or PII in Logs / Git:**
   - Never log passwords, App Passwords, raw email bodies, account numbers, or UPI IDs.
   - Never commit `.eml`, `.mbox`, `.env`, `secrets.properties`, or un-anonymized emails. All test fixtures in `core/src/test/resources/fixtures/` MUST have names, account digits, reference numbers, and addresses replaced with synthetic values.
4. **Android Storage:**
   - Keep `android:allowBackup="false"` in `AndroidManifest.xml`.
   - Encrypt email credentials using Android Keystore (`AES/GCM/NoPadding`, `KeyGenParameterSpec`, zero deprecated `security-crypto` deps).
   - Cap locally cached email text (<= 16 KB per alert email); never cache binary/PDF attachments.

## 4. Plain-Language UI Invariants (Inherited from `expense-logger`)
User-facing strings in `:app` screens, sheets, and notifications MUST avoid finance jargon. Banned user-facing words (enforced by `PlainLanguageTest`):
- `"pace"`, `"share"`, `"flexible"`, `"commitment"`, `"scan"`, `"tick"` (alone), `"Day-to-day"`.
Use plain terms instead: *"Everyday spending"*, *"Fixed bills"*, *"kept for bills"*, *"Not counted as spending"*, *"How far back to look"*.

## 5. Multi-Agent Workflow Rules
1. **Isolated Worktrees & Branches:**
   - Never run `agy` and `codex` concurrently on the same working tree.
   - `agy` works in `/home/ashish/Projects/expense-logger-email` on `main` or `agy/tXX-*`.
   - `codex` works in sibling worktree `../expense-logger-email-codex` on `codex/tXX-*`.
2. **Exclusive File Ownership:**
   - Before editing, check `docs/TASKS.md` for your assigned task's **Exclusive Paths**. Do not modify files owned by another active task.
   - Do not alter frozen interfaces in `core/.../contracts/EmailContracts.kt` without noting the requested change in `docs/HANDOFF.md`.
3. **Verification & Handoff:**
   - Run the task's Verification Gate command before committing.
   - Append a concise entry to `docs/HANDOFF.md` with: task ID, agent (`agy` or `codex`), branch, commit hash, files touched, tests run, and any edge cases discovered.

## 6. Build & Test Commands
Requires **JDK 17+** (e.g. `mise use -g java@temurin-21` or `jdk21-openjdk`) and for `:app` an **Android SDK (API 37)**.
```sh
./gradlew :core:test                  # Fast pure-JVM unit tests (~2s)
./gradlew :probe:test                 # CLI probe tests
./gradlew :probe:run --args="help"    # Run Phase 0 CLI probe
./gradlew :app:testDebugUnitTest      # Android unit + Roborazzi screenshot tests
./gradlew :app:assembleRelease        # Optimised personal APK
```
