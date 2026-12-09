# Expense Logger (Email Edition)

Personal-use, 100% on-device expense logger that reads **bank & card alert emails** directly over read-only IMAP (starting with **Gmail + HDFC, ICICI, SBI, and UPI apps**), modeled on [expense-logger](../expense-logger).

- **Android first, Desktop next:** All email sync, HTML normalization, parsing, ledger, and insights logic lives in pure-Kotlin `:core` (zero Android dependencies) so a Desktop edition can plug right in.
- **Strictly read-only & local:** Direct TLS connection to `imap.gmail.com:993` using an App Password (`Folder.READ_ONLY` + `BODY.PEEK[]`). Never marks emails as read, sends, deletes, or uploads anything to a third-party server.

## Modules

- `:core` — Pure Kotlin JVM library (IMAP connector, sender classifier, HTML normalizer, parser, ledger, insights).
- `:probe` — Lightweight Phase 0 CLI tool to measure real Gmail coverage and export anonymized test fixtures.
- `:app` — Android Jetpack Compose app (SQLite `email_cache` + `ledger.db`, Keystore credentials, `WorkManager` sync, reminders, UI).

## Prerequisites

- **JDK 17+** (e.g. `mise use -g java@temurin-21` or `sudo pacman -S jdk21-openjdk`) — sufficient for `:core` and `:probe`.
- **Android SDK (API 37)** + `ANDROID_HOME` (or `local.properties` `sdk.dir=...`) — required for `:app`.

## Common Commands

```sh
./gradlew :core:test                  # Pure-JVM core unit tests
./gradlew :probe:test                 # CLI probe tests
./gradlew :app:testDebugUnitTest      # Android unit + Roborazzi screenshot tests
./gradlew :app:assembleRelease        # Personal release APK
python3 scripts/check-release-runtime.py  # Required reflective constructors in the optimized APK
```

After changes to dependencies or R8 rules, also launch the optimized APK on an
authorized device. Unit tests use the debug variant and cannot detect release-only
reflection failures during AndroidX Startup.
The runtime artifact check also verifies the TLS mail-provider and MIME-handler
constructors that Jakarta Mail loads through metadata. It requires SDK cmdline-tools
(`apkanalyzer`) and uses no device, network or credentials.

```sh
adb install -r app/build/outputs/apk/release/app-release.apk
adb shell am start -W -n dev.expenselogger.email/.MainActivity
adb shell pidof dev.expenselogger.email
```

Confirm the screen opens and the process remains alive. Installing with `-r`
updates the app while keeping its local data; do not uninstall or clear data for
this check.
Use this manual update/launch sequence for a personal phone: Gradle's connected-test
cleanup can uninstall the target app and reset local setup.

## Multi-Agent Workflow (`agy` + `codex`)

See [AGENTS.md](AGENTS.md), [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), and [docs/TASKS.md](docs/TASKS.md).

```sh
./scripts/setup-codex-worktree.sh codex/t01-imap-probe
```
