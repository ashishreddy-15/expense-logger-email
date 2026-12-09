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

### [2026-12-09] T01 — Read-only IMAP & Phase 0 probe (`codex`)
- **Branch:** `codex/t01-imap-probe`
- **Implementation commit:** `c1281d2` (this handoff is recorded in a following documentation commit).
- **Files touched:** `core/src/main/kotlin/dev/expenselogger/email/core/email/imap/GmailImapConnector.kt`, matching `core/src/test/kotlin/.../email/imap/GmailImapConnectorTest.kt`, `probe/src/main/kotlin/dev/expenselogger/email/probe/Main.kt`, `probe/src/test/kotlin/dev/expenselogger/email/probe/ProbeTest.kt`, `probe/README.md`, and this log. Frozen contracts and other tasks' implementation paths unchanged. Task board left unchanged to honor strict exclusive-path instruction.
- **Implementation:** verified TLS, READ_ONLY folder access, PEEK body reads, envelope-only discovery with bulk headers, Gmail capability detection / X-GM-RAW search / account-scoped X-GM-MSGID IDs, standard IMAP search fallback, UIDVALIDITY cursor reset, exact local sender-domain enforcement, attachment skipping and bounded text extraction. CLI provides discover/fetch/anonymize/export-csv, hidden/environment credentials, sanitized diagnostics and no body/credential output.
- **Verification:** `./gradlew :core:test :probe:test` — PASS after fixes, final run BUILD SUCCESSFUL. Tests cover stable IDs, sender display-name/suffix/multiple-address spoof rejection, anonymization, argument-error secrecy and CSV escaping/formula protection. No real mailbox or protocol integration test was run; Gate 1 still requires user Gmail access.
- **Limits / edge cases:** CSV is email coverage metadata, not parsed transactions (T02/T04 dependencies). Probe does not persist cursors or raw bodies; core returns cursors for caller persistence. Empty allowlist requires an explicit non-INBOX CLI folder. Anonymization is intentionally conservative plain-text redaction: amounts/dates become zeros, unknown words become REDACTED; fixtures require review and synthetic replacement before commit. Text extraction is limited to 16K characters per text representation; downstream normalized-cache byte limits remain T03/T05 responsibility. Missing advertised Gmail IDs fail rather than silently changing ID scheme. Gmail search rejection falls back to standard date search with the same local sender check.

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
- **Merge note (`agy`):** Merged `agy/t02-core-port` and `codex/t01-imap-probe` into `main` with zero code conflicts. Follow-up perf note for `GmailImapConnector`: if `discover` on large 60-day inboxes is slow due to per-message `UID FETCH <uid> (X-GM-MSGID)` round trips, batch `X-GM-MSGID` fetching across UID ranges.

### [2026-12-09] Gate 1 — Live Gmail Discovery & Domain Lock (`agy` + User)
- **Branch:** `main`
- **Fixes landed before Gate 1:** `fbfb991` (switched `GmailImapConnector` to Angus `gimap:2.0.3` for batched `X-GM-MSGID` + `GmailRawSearchTerm` + merged `META-INF/javamail.providers` in `:app`; safe probe error categories), `276dab6` (`:probe:run` repo-root workingDir + auto-create parent dirs + fail-fast on existing output).
- **Verified real 60-day Gmail coverage:** Strong HDFC (`hdfcbank.bank.in`: 126), ICICI (`customer.icici.bank.in`: 27, `custcomm.icici.bank.in`: 23, `icici.bank.in`: 12), SBI Card (`sbicard.com`: 39), Amazon Pay (`amazonpay.in`: 54), Paytm (`info.paytm.com`: 27), CRED (`cred.club`: 20). Low SBI Savings email volume (`alerts.sbi.bank.in`: 7, `alerts.sbi.co.in`: 1) -> **T08** (opt-in UPI `NotificationListenerService`) promoted from `CONDITIONAL` to `TODO`.
- **Critical marketing-subdomain traps recorded in `docs/ARCHITECTURE.md` §5:** `mailers.hdfcbank.bank.in` (90), `offers.sbicard.com` (21), `digest.groww.in` (21), `communications.sbi.*` (5), plus address-scoping `google.com` to Google Pay addresses only.
- **Ready for Wave 2:** `codex` on `T03` (`codex/t03-email-normalizer`) + `agy` on `T05` (`agy/t05-android-data`) in parallel.

### [2026-12-09] T03 — Sender classification & email normalization (`codex`)
- **Branch:** `codex/t03-email-normalizer`
- **Implementation commit:** `848626a` (this handoff is recorded in a following documentation commit).
- **Files touched:** `core/src/main/kotlin/dev/expenselogger/email/core/email/sender/EmailSender.kt`, `core/src/main/kotlin/dev/expenselogger/email/core/email/norm/EmailNormalizer.kt`, matching `core/src/test/kotlin/.../email/{sender/EmailSenderTest,norm/EmailNormalizerTest}.kt`, and this log. Task board left unchanged to honor the strict exclusive-path instruction; T03 is complete. Frozen contracts unchanged.
- **Implementation:** Gate 1 exact bank/legacy, UPI, and investment domain rules; Google Pay limited to the two specified addresses; promo subdomain/merchant-receipt denylist and List-Unsubscribe / bulk-list-junk precedence override tiers. Strict single-mailbox parsing rejects ambiguous/group/forged-display-name senders. Root-domain grouping is display-only and never grants trust.
- **Normalizer API:** `EmailNormalizer.normalize(RawEmail)` uses the frozen DTOs; overload `normalize(EmailEnvelope, Part)` and `decode(EmailEnvelope, Part)` support local MIME imports. Plain alternative preferred, with HTML fallback; Jsoup removes scripts/styles/hidden content/promo elements and preserves table rows as key-value text. Conservative standalone security/legal footer and promo stripping; clean body capped at 16,384 UTF-8 bytes and snippet at 240 bytes without splitting code points. MIME decoding supports charset/transfer encoding, bounds text/depth/part traversal, skips forwarded messages and named/text/binary attachments, and records PDF presence without reading PDF streams.
- **Verification:** `./gradlew :core:test --tests '*Normalizer*' --tests '*EmailSender*'` and `./gradlew :core:test` — PASS; `git diff --check` clean. New code stays pure JVM. Synthetic in-code MIME fixtures only; no real mailbox content or secrets used.
- **Integration / limits:** T05 must use `EmailSenderInfo.isBulkOrPromo` / tier to drop ineligible senders; normalization itself retains metadata and does not filter messages. T04 owns investment-confirmation ignoring, Statement Guard, transaction parsing and deduplication. Sender classification is not authentication; no blanket subdomain inheritance or blanket google.com trust. Footer heuristics deliberately preserve introductions such as "This email is to inform you"; future template tuning may be needed. MIME entry points expect local content; network callers must establish READ_ONLY / PEEK themselves. The existing T01 connector is unchanged, so its upstream text extraction limits still apply before normalization.

### [2026-12-09] T05 — Android Data Layer (`agy`)
- **Branch:** `agy/t05-android-data`
- **Files created (strictly within T05 exclusive paths):**
  - `app/src/main/java/dev/expenselogger/email/data/Prefs.kt` — On-device settings with Gate-1 verified Tier-1 `.bank.in` + legacy bank domains, opt-in Tier-2 UPI domains + address-scoped Google Pay (`googlepay-noreply@google.com`, `payments-noreply@google.com`), `String` message IDs, lookback days, and sync schedule preferences.
  - `app/src/main/java/dev/expenselogger/email/data/CredentialCipher.kt` — `SecretCipher`, `AndroidKeystoreCipher` (256-bit `AES/GCM/NoPadding` in `AndroidKeyStore`, `setRandomizedEncryptionRequired(true)`, zero deprecated `security-crypto` deps), JVM test `InMemoryAesGcmCipher`, and isolated `CredentialStore`.
  - `app/src/main/java/dev/expenselogger/email/data/LedgerStore.kt` — SQLite v1 schema (`email_account`, `email_cache`, string `message_mark`, `category`, `assignment`, `payee_rule`, `cash`, `reviewed_day`, `commitment`, `ignore_pattern`), transactional `upsertCachedEmails` enforcing the 16 KB UTF-8 body cap, cursor persistence & folder-change cursor reset.
  - `app/src/main/java/dev/expenselogger/email/data/EmailPipeline.kt` — `EmailRow`, `EmailNormalizationBridge` (ready to swap to T03's `:core` `EmailSender`/`EmailNormalizer` at Gate 2 merge), Statement Guard, promo-subdomain denylist, address-scoped Google Pay, Tier-1-over-Tier-2 deduplication (RRN/UTR + 5-min cross-tier window with counterparty enrichment), self-transfer pairing, and user marks.
  - `app/src/main/java/dev/expenselogger/email/data/Accounts.kt` — Email-adapted account summaries, domain-based bank guesses, and debit-card balance-chain link suggestions.
  - `app/src/main/java/dev/expenselogger/email/data/MboxEmlImporter.kt` — Streaming pure-JVM/Android `.eml` and `.mbox` importer with RFC 2047/QP/Base64 decoding, `>From ` unescaping, binary/PDF attachment skipping, and deterministic idempotent `"import:<sha256>"` IDs.
  - `app/src/main/java/dev/expenselogger/email/data/LedgerRepository.kt` — `Snapshot`, pure offline `build()` and `reparse()` from `email_cache`, Stage-1 `discoverSenders()`, Stage-2 `syncAll()` with `UIDVALIDITY` reset handling and sanitized `SyncErrorKind`.
  - `app/src/main/java/dev/expenselogger/email/data/EmailSyncWorker.kt` — `WorkManager` `CoroutineWorker` for periodic & on-demand sync with exponential backoff and non-sensitive numeric output data.
  - Unit & Robolectric tests: `app/src/test/java/dev/expenselogger/email/data/{CredentialCipherTest,LedgerStoreTest,EmailPipelineTest,MboxEmlImporterTest,LedgerRepositoryTest}.kt`.
- **Verification:** `./gradlew :app:testDebugUnitTest` — GREEN (all 5 test classes passing).
- **Gate 2 integration note:** `EmailNormalizationBridge` is intentionally isolated so Gate 2 merge can delegate directly to T03's `:core` `EmailSender` & `EmailNormalizer` and T04's email parser with a 2-line swap.

### [2026-12-09] T04 — Email parsers & bank-first deduplication (`codex`)
- **Branch:** `codex/t04-bank-parsers`
- **Implementation commit:** `0864412` (this handoff is recorded in a following documentation commit).
- **Files touched:** `core/src/main/kotlin/dev/expenselogger/email/core/parser/email/{EmailTransactionParser,EmailDeduplicator}.kt`, corresponding tests under `core/src/test/kotlin/.../parser/email/`, and `core/src/test/resources/fixtures/email/` (nine synthetic provider HTML tables, a statement fixture and provenance README), plus this log. No other implementation paths or frozen contracts changed; task board left unchanged to respect strict exclusive paths. T04 complete.
- **Implementation:** Subject+Body fusion; Statement Guard; strict T03 sender classification and opt-in UPI routing; exact table-label extraction for transaction amount, account/card, merchant/payee, balance, available limit and numeric/alphanumeric RRN/UTR/reference fields. Covers HDFC/ICICI `.bank.in` and legacy domains, SBI/SBI Card, Amazon Pay, Paytm, CRED, PhonePe and address-scoped Google Pay. Shared TransactionParser retains account restrictions, self-transfer, savings/investment, refund and card-bill semantics. Failed/pending/request/OTP alerts are rejected; a bare Debit/Credit table value requires a completed success status before supplying a direction.
- **Deduplication:** `ParsedEmail` + `EmailDeduplicator.deduplicate()` retain input order and mark suppressed rows DUPLICATE with `duplicateOf`. Stable ID / optional RFC Message-ID first, then matching reference+amount+outflow without a time limit, normalized text within three minutes, and cross-tier amount+outflow within an inclusive five-minute window. Banks always win regardless of input/arrival order. Time-only matches pair one bank with one app; explicit conflicting references are retained as separate purchases. Missing references do not compare equal. Optional merchant enrichment is not implemented.
- **Verification:** `./gradlew :core:test` — PASS, 129 tests, zero failures/errors/skips, including 14 new tests. Provider fixtures pass through the actual EmailNormalizer HTML flattener. Coverage includes statement/future-debit language, PDF statements, sender spoof/promo/opt-in filtering, account/payee rules, exact five-/three-minute boundaries, reference matching outside the window, equal-amount repeated purchases, opposite directions, stable/RFC identity and idempotence. Staged `git diff --check` clean; new code is pure JVM.
- **Gate 2 integration:** Call `EmailTransactionParser.parse(normalizedEmail, parserConfig, includeUpiApps)` and wrap results in `ParsedEmail` before `EmailDeduplicator.deduplicate()`. `ParsedEmail.messageIdHeader` is optional and must be supplied from EmailEnvelope if available: frozen NormalizedEmail does not retain that header. T05's Android bridge/pipeline remains unchanged because it is outside T04 ownership; replace its temporary parsing/dedupe implementation at Gate 2. Existing user marks / self-transfer pairing remain the caller's responsibility.
- **Limits / edge cases:** Fixtures were authored from scratch with invented names, account suffixes and references; they are representative table shapes, not verified captures of live bank templates. Exact labelled colon/pipe rows are supported after normalization; unsupported layouts fall back to shared prose parsing. Sender classification does not authenticate senders. Cached emails lack Precedence metadata, so the caller must retain T03's envelope-stage bulk filtering. No real mailbox content or secrets used.
