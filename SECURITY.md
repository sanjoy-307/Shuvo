# Security Policy

## Reporting a Vulnerability

If you discover a security or privacy issue in Shuvo AI, please report it privately to the repository maintainer before opening a public issue. Include reproduction steps, affected Android version, and expected vs actual behavior.

## Security & Privacy Architecture

- **No Covert Background Recording**: Shuvo AI strictly forbids hidden 24/7 background microphone capture in compliance with Android 14+ foreground service rules and Google Play privacy policies.
- **No Hardcoded Secrets**: AI capabilities use Firebase AI Logic with App Check attestation. No API keys, private credentials, or signing keystores are committed to source control.
- **Local-First Encrypted Storage**: User PINs are hashed with PBKDF2-SHA256 and random salts. Full backups use AES-256-GCM with canonical Base64 integrity verification.
- **Sensitive Data Redaction**: OTPs, PINs, passwords, and payment tokens are redacted before logging or screen summary display.
- **Risk-Based Execution Tiers**:
  - `LOW`: Executes safe local/system/navigation actions.
  - `MEDIUM`: Requests confirmation or drafts safely (e.g., dialer handoff, SMS draft).
  - `HIGH`: Requires explicit user confirmation and/or PIN verification (e.g., destructive operations).
  - `BLOCKED`: Never executed via voice (banking/payment/vault apps, password fields, OTP/PIN/money transfers).
- **Accessibility Safety Guard**: Strictly blocks screen reading, tapping, scrolling, and text input on password fields, financial/vault packages, and destructive or payment action labels.
- **Zero-Permission Media Selection**: Uses the Android Photo Picker instead of broad storage/media read permissions.
