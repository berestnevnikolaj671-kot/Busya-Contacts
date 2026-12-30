# Security Policy

## Supported Versions

| Version | Supported |
|---|---|
| 4.0.x | Yes |
| < 4.0 | Please upgrade to the latest release |

## Privacy & Security Architecture

- **100% Local & Offline-First**: Contacts, groups, Private Vault, and settings are stored strictly on-device. No telemetry, no analytics, no ads.
- **Private Vault & Decoy PIN**: Private contacts are isolated from Android's `ContactsContract`, widgets, and optional cloud sync. PINs and Parental Control passwords are stored as SHA-256 hashes.
- **Bank Card PIN Protection**: Optional per-contact PIN lock hides bank card numbers behind masks (`•••• •••• •••• 1234`) in the editor, detail view, and shared text.
- **Encrypted Backups**: `.busyaenc` backups use AES-256-GCM with PBKDF2-HMAC-SHA256 key derivation.
- **Optional Cloud Sync**: Zero network requests are made unless explicitly triggered by the user in Settings → Cloud & Account Sync.

## Reporting a Vulnerability

If you discover a security vulnerability, please open a private security advisory on the repository host or report it responsibly to the maintainer before public disclosure. Include:
- Affected version and Android API level
- Steps to reproduce
- Potential impact
