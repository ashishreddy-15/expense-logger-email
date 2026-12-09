package dev.expenselogger.email.probe

/**
 * Phase 0 CLI Probe entry point.
 *
 * Implemented in task T01 (Codex):
 *   discover    - Envelope-only sender discovery over Gmail IMAP (never downloads bodies)
 *   fetch       - Fetch allowlisted bank/UPI alert emails and print parsed summary
 *   anonymize   - Redact PII/account/ref digits and export safe unit-test fixtures
 *   export-csv  - Export parsed transactions to CSV for statement reconciliation
 */
fun main(args: Array<String>) {
    println("expense-logger-email probe (scaffold). Implement T01 to enable IMAP commands.")
    if (args.isNotEmpty()) {
        println("Received args: ${args.joinToString(" ")}")
    }
}
