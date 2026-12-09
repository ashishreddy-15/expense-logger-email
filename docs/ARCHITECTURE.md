# Architecture & Frozen Contracts

## 1. Module Graph
- **`:core`** (`dev.expenselogger.email.core.*`): Pure Kotlin JVM library (zero Android dependencies).
  - `contracts/` — Frozen cross-module interfaces & DTOs (`EmailContracts.kt`).
  - `email/imap/` — Read-only IMAP connector (`GmailImapConnector` with `X-GM-RAW` / `X-GM-MSGID` + standard IMAP fallback).
  - `email/sender/` — Domain/address classifier (`EmailSender`) for HDFC, ICICI, SBI, SBI Card, UPI apps, brokers/MFs, and bulk/promo header filtering.
  - `email/norm/` — MIME multipart decoder + Jsoup HTML table flattener + security-footer & promo-banner stripper (`EmailNormalizer`).
  - `parser/` — Transaction parser, Statement Guard, Tier-1-over-Tier-2 deduplication, self-transfer pairing, balance-gap analysis, highlights, and fingerprints.
  - `ledger/` — Categories, payments (`PaymentSource.EMAIL`, `PaymentSource.CASH`, optional `PaymentSource.NOTIFICATION`), investments, cash entries.
  - `insights/` — Daily limit, flexible vs. fixed bills budget math, streaks, recurring bill/SIP suggestions.
- **`:probe`** (`dev.expenselogger.email.probe.*`): JVM CLI tool for Phase 0 inbox discovery, anonymized fixture extraction, and CSV reconciliation.
- **`:app`** (`dev.expenselogger.email.*`): Android Jetpack Compose app (SQLite `LedgerStore` + `email_cache`, Android Keystore credential cipher, `WorkManager` sync, reminders, Compose screens, optional UPI `NotificationListenerService`).
- **`:desktop`** *(planned next)*: Compose Desktop UI + Linux `libsecret` keyring adapter consuming `:core` directly.

## 2. Frozen Core Contracts (`EmailContracts.kt`)
All cross-module data structures live in `core/src/main/kotlin/dev/expenselogger/email/core/contracts/EmailContracts.kt`:
- `EmailAccountConfig` — IMAP host/port/username/folder/Gmail extension toggle (never stores password).
- `SyncCursor` — `(uidValidity, lastUid, lastSyncMillis)` persisted locally per account.
- `EmailEnvelope` — Header-only discovery record (`id`, `accountId`, `uid`, `gmailMsgId`, `messageIdHeader`, `timeMillis`, `fromRaw`, `subject`, `hasListUnsubscribe`, `precedence`).
- `RawEmail` — `(envelope, plainBody, htmlBody, hasPdfAttachment)`.
- `EmailSenderTier` — `BANK_OR_CARD`, `INVESTMENT`, `UPI_APP`, `UNKNOWN`.
- `EmailSenderInfo` — Parsed `From` header + tier + bulk/promo flag.
- `NormalizedEmail` — Sanitized, HTML-flattened alert cached in SQLite `email_cache` and passed to the parser.
- `FetchResult` — `(emails, nextCursor, uidValidityReset)`.
- `EmailConnector` — `testConnection`, `listFolders`, `discoverEnvelopes`, `fetchAlerts`.

## 3. Stable Message ID Scheme
Unlike `expense-logger` (which used Android's `Long` SMS row ID), emails use cross-platform `String` IDs:
- Gmail IMAP (with `X-GM-MSGID`): `"gmail:<accountId>:<x-gm-msgid>"`
- Generic IMAP fallback: `"imap:<accountId>:<uidValidity>:<uid>"`
- Local cash expense: `"cash:<rowId>"`
- Optional UPI notification fallback: `"notif:<rowId>"`

## 4. Two-Stage Privacy-Preserving Sync
1. **Stage 1 (`discoverEnvelopes`):** Opens folder `READ_ONLY`. Fetches `ENVELOPE` + `BODY.PEEK[HEADER.FIELDS (LIST-UNSUBSCRIBE PRECEDENCE)]` within `sinceMillis`. Never downloads email bodies. Groups senders by domain and highlights likely financial senders for the user's allowlist.
2. **Stage 2 (`fetchAlerts`):**
   - On Gmail (`useGmailExtensions = true`), issues server-side `SEARCH X-GM-RAW` combining date window + allowlisted domains (e.g. `newer_than:90d (from:hdfcbank.net OR from:icicibank.com OR from:sbi.co.in OR from:sbicard.com)`).
   - Tracks `UIDVALIDITY` and `lastUid` for incremental fetches; if `UIDVALIDITY` changes, resets cursor cleanly and relies on `email_cache` primary key (`id`) to avoid duplicates.
   - Fetches MIME bodies using `BODY.PEEK[]` (never sets `\Seen`).

## 5. Bank-First Precedence & Cross-Source Deduplication (Gate 1 Verified)
1. **Tier 1 (`BANK_OR_CARD` — Authoritative):**
   - **HDFC Bank:** `hdfcbank.bank.in`, `hdfc.bank.in`, legacy `hdfcbank.net`, `hdfcbank.com`
   - **ICICI Bank:** `icici.bank.in`, `customer.icici.bank.in`, `custcomm.icici.bank.in`, legacy `icicibank.com`
   - **SBI / SBI Card:** `sbicard.com`, `alerts.sbi.bank.in`, `alerts.sbi.co.in`, legacy `sbi.co.in`
2. **Tier 2 (`UPI_APP` — Opt-in Gap-Filler):**
   - `amazonpay.in`, `info.paytm.com`, `paytm.com`, `cred.club`, `phonepe.com`
   - **Google Pay (address-scoped, NOT blanket `google.com`):** `googlepay-noreply@google.com`, `payments-noreply@google.com` (never match `accounts.google.com` or generic `google.com`)
3. **Investment / Broker / MF Registrar (`INVESTMENT`):**
   - `groww.in`, `reportsmailer.zerodha.net`, `mailer.zerodha.com`, `zerodha.com`, `kfintech.com`, `camsonline.com`, `comm.icicipruamc.com`, `update.hdfcsky.com`, `update.hdfcsky.in`
   - *Rule:* Bank debit alerts count SIP/investment outflows; registrar "units allotted" and contract-note summaries must be ignored as `INVESTMENT_CONFIRMATION` to prevent double counting.
4. **Marketing / Promo Subdomain Denylist (`BULK_OR_PROMO` — Always Auto-Drop):**
   - Subdomain prefixes: `mailers.*`, `offers.*`, `communications.*`, `digest.*`, `promo.*`, `newsletter.*`, `marketing.*`
   - Observed real traps from Gate 1: `mailers.hdfcbank.bank.in`, `mailers.hdfcbank.net`, `offers.sbicard.com`, `communications.sbi.bank.in`, `communications.sbi.co.in`, `digest.groww.in`, `mycardshdfcbank.co`, plus merchant-receipt domains like `amazon.in` / `amazonmusic.com` (ignored by default so they never double-count bank debits).
5. **Deduplication rules (in order):**
   - Identical `id` or RFC `Message-ID`.
   - Identical `(reference/UTR, amount, outflow)` — Tier 1 always wins over Tier 2.
   - Cross-tier match within **5 minutes** with identical `(amount, outflow)` — Tier 1 wins (optionally enriching a missing/raw-VPA payee with Tier 2's merchant label).
   - Identical normalized text within 3 minutes (re-delivered/forwarded alert).
6. **Statement Guard:** Monthly credit card & bank statements (`Total Amount Due`, `Minimum Amount Due`, `Statement for the period`, `e-statement`) without a completed transaction debit verb are explicitly ignored as `IgnoreReason.STATEMENT`.

## 6. Local Storage (`:app` SQLite + Keystore)
- `email_account(id TEXT PK, label, host, port, username, folder, use_gmail_ext, uid_validity, last_uid, last_sync)`
- `email_cache(msg_id TEXT PK, account_id, time, from_raw, from_address, from_domain, subject, clean_body, snippet, has_list_unsubscribe, has_pdf)`
- `message_mark(msg_id TEXT PK, reason, time)` (replaces `sms_mark`)
- Schema version 2 adds `payment_payee(payment_id TEXT PK, name TEXT NOT NULL)` for user-entered names on unnamed payments. Offline ledger builds apply these overrides by stable payment ID without changing cached email text. Today and Month expose naming beside the monthly-bill control; bill grouping uses the same normalized payee key as named bank alerts. Future unnamed payments require the same user-entered name; no recurring identity is guessed. Deleting cash or purging an email account removes its name overrides. The additive upgrade preserves existing ledger data.
- Existing tables ported from `expense-logger`: `category`, `assignment`, `payee_rule`, `cash`, `reviewed_day`, `commitment`, `ignore_pattern`.
- Credentials stored separately in SharedPreferences encrypted via Android Keystore (`AES/GCM/NoPadding`, 256-bit key in `AndroidKeyStore`, `allowBackup="false"`).
- Account spending, account-name suggestions and card-link suggestions are prepared in `LedgerRepository` with each offline snapshot. The ViewModel publishes that report with the matching payments; Compose screens consume it directly, without parsing email text on grouping or drilldown taps. Month caches period filtering/savings totals and uses a keyed lazy payment list in category/account sheets.

## 7. Wave 3 — Local Reminders, Export & UPI Notifications
- Inexact local alarms deliver evening check-in, morning brief and Sunday recap; the private receiver reschedules after reboot, app replacement and clock/time-zone changes. Notification content is private on the lock screen and opens Today, Review or Month. Missed-SIP checks run after reminder alarms and successful syncs, once per payee/budget month, with a separate switch.
- Opt-in post-sync nudges use before/after counted ledger snapshots in the shared `syncAll()` entry point (manual and WorkManager). Initial history downloads, old spending, refunds, duplicate alerts and bank replacements of already-counted UPI notifications stay quiet.
- Settings → Advanced exports counted payments/refunds/cash to a UTF-8 CSV in Downloads through scoped storage, including source and category/note metadata. Formula-like labels are escaped; alert bodies and credentials are excluded. A failed write removes the pending Downloads entry.
- Notification fallback has its own default-off preference, independent of UPI email inclusion, and also requires Android notification-listener access. Package identity is checked before extras: only `com.google.android.apps.nbu.paisa.user`, `com.phonepe.app`, `net.one97.paytm`, `in.org.npci.upiapp`, and `com.dreamplug.androidapp` are accepted. Group summaries, unfinished payments, promos and unrelated apps are not cached. The listener never dismisses, replies to or changes notifications.
- `upi_notifications.db` stores bounded title/text (combined ≤16 KB UTF-8), stable `notif:<rowId>` IDs and SHA-256 replay keys. Alerts older than one year are pruned on capture; reads respect the report lookback. Turning fallback off purges this cache; revoked system access immediately excludes it from reparsing.
- Android supplies the allowlisted package's explicit Tier-2 classification to the shared deduplicator without pretending it is an email sender. Notifications pass through the same user marks, own-transfer/savings rules, ledger and insights. Bank emails remain authoritative on reference + amount + direction or a non-conflicting amount/direction match within five minutes. `PaymentSource.NOTIFICATION` survives into the ledger and export. Frozen email contracts are unchanged; core remains pure JVM.
