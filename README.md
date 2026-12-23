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
- **Android SDK (API 37.1)** + `ANDROID_HOME` (or `local.properties` `sdk.dir=...`) — required for `:app`.

## Common Commands

```sh
./gradlew :core:test                  # Pure-JVM core unit tests
./gradlew :probe:test                 # CLI probe tests
./gradlew :app:testDebugUnitTest      # Android unit + Roborazzi screenshot tests
./gradlew :app:assembleRelease        # Unsigned optimized APK
python3 scripts/check-release-runtime.py  # Required reflective constructors in the optimized APK
```

After changes to dependencies or R8 rules, also launch the optimized APK on an
authorized device. Unit tests use the debug variant and cannot detect release-only
reflection failures during AndroidX Startup.
The runtime artifact check also verifies the TLS mail-provider and MIME-handler
constructors that Jakarta Mail loads through metadata. It requires SDK cmdline-tools
(`apkanalyzer`) and uses no device, network or credentials.

```sh
adb install -r /path/to/downloaded/expense-logger-VERSION.apk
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

## Signed GitHub Releases

Create one release key locally and keep an offline backup of the keystore and its passwords. For example, run `keytool -genkeypair -keystore ~/expense-logger-release.p12 -storetype PKCS12 -alias release -keyalg RSA -keysize 3072 -validity 10000`. Enter the password at the prompt. For this PKCS12 example use the same store and key password.

In the repository's Actions settings, add secrets named `ANDROID_KEYSTORE_BASE64` (the base64-encoded keystore), `ANDROID_KEY_ALIAS` (e.g. `release`), `ANDROID_STORE_PASSWORD`, and `ANDROID_KEY_PASSWORD`. With GitHub CLI on Linux, `base64 -w0 ~/expense-logger-release.p12 | gh secret set ANDROID_KEYSTORE_BASE64` uploads the encoded file directly. Set the Actions **variable** `ANDROID_CERT_SHA256` to the SHA256 certificate fingerprint reported by `keytool -list -v -keystore ~/expense-logger-release.p12 -alias release`. Colons are accepted.

Restrict creation, updates and deletion of `v*` tags to trusted release maintainers using a repository tag ruleset. From the commit to release, push an increasing version, for example `git tag v1.2.3` followed by `git push origin v1.2.3`. Use three numeric components without leading zeros. Minor and patch must each be below 1000. The Android version code is major × 1,000,000 + minor × 1,000 + patch + 1, capped at 2,100,000,000.

Actions tests the tagged commit, signs and verifies the APK, uploads it to a draft, then publishes the release. Rerun a failed publishing job to resume the draft. The first release needs a fresh install if your existing copy uses the debug key. Uninstalling it erases local data. Subsequent releases use the same release key and install as updates.
