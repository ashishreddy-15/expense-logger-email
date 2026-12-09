# Phase 0 email probe

Run `./gradlew :probe:run --args='help'` for options. Network access requires
an App Password through `EXPENSE_IMAP_PASSWORD` or an interactive hidden console
prompt (Gradle may not provide a console). Never put credentials in arguments,
checked-in files, or shell history. For example, in Bash:

```bash
read -rs -p 'App Password: ' EXPENSE_IMAP_PASSWORD
export EXPENSE_IMAP_PASSWORD
./gradlew :probe:run --args='discover --username synthetic@example.test --days 60'
unset EXPENSE_IMAP_PASSWORD
```

`discover` fetches envelopes and two bulk headers, and prints sender-domain
counts only. `fetch --domains hdfcbank.net,icicibank.com` fetches bodies only
after matching an exact sender domain; it prints only the count. An empty
allowlist requires an explicit folder other than INBOX. Use a dedicated alerts
folder in that case. Connections use verified TLS and open folders read-only.
Gmail extensions are detected, with standard IMAP search on other servers or
when Gmail search is rejected. `--gmail false` disables both Gmail extensions.

`export-csv` accepts the same options as `fetch` plus `--output FILE.csv`.
It writes IDs, dates, sender domains and PDF-presence flags for email coverage
reconciliation. It does not export parsed transactions: those depend on the
later parser tasks. Treat exported IDs and domains as private local data.
Output files must not already exist.

`anonymize --input FILE.txt --output FILE.txt` processes a locally extracted
text alert. It replaces addresses, URLs, unknown words, Unicode identifiers,
and numbers conservatively, retaining only a fixed financial vocabulary and
punctuation. It intentionally loses names, merchant labels, dates and amounts;
replace zeroed fields with suitable synthetic examples and review the complete
result before committing a fixture. It is not an EML or MBOX importer and does
not preserve HTML structure. No original text is printed.

The core connector accepts and returns `SyncCursor`; callers must persist the
returned cursor per account/folder only after successfully storing results.
A changed UIDVALIDITY resets the UID threshold. Gmail IDs remain stable across
folder changes; generic IMAP IDs include UIDVALIDITY. The probe currently runs
a fresh date-window fetch each time and does not persist a cursor or raw bodies.
