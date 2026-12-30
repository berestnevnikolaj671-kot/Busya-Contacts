# Changelog

All notable changes to **Busya Contacts** are documented in this file.
The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to [Semantic Versioning](https://semver.org/).

## [4.0.0] - 2026-12-30

### Added
- **Optional Cloud & Account Sync** (`CloudSyncActivity`, `CloudSyncManager`):
  - Direct **CardDAV** support with auto-discovery, connection test, import, export, and two-way sync: Apple iCloud, Yandex, Nextcloud, Fastmail, Posteo, Mailbox.org, Zoho, GMX, and Radicale / Baïkal / Synology NAS.
  - Hybrid **Android System Account + Direct API** support for Google (People API) and Microsoft / Outlook / Exchange (Graph API).
  - Android System Account detection & setup for DAVx⁵, Samsung Cloud, Xiaomi Cloud, and Huawei Cloud.
  - Step-by-step connection guides for every provider; zero background traffic; Private Vault and "Me" card are never uploaded.
- **Parental Control** (`ParentalControlActivity`, `ParentalControlManager`):
  - Password protection (SHA-256) preventing unauthorized changes or disabling.
  - Restrict adding new/unknown contacts.
  - Protect selected contacts from deletion (single, bulk, and wipe protection).
  - Block calls to numbers not in contacts at **App level** (Busya Dialpad) or **Android System level** (`OutgoingCallBlockerReceiver` + `PrivateCallerIdService` Call Screening), with emergency numbers **101, 102, 103, 104, and 112 ALWAYS allowed**.
- **Optional Bank Card PIN Protection**:
  - Per-contact PIN lock for bank card numbers directly inside the contact editor (`Contact.bankCardsProtected` / `bankCardsPinHash`), masking numbers (`•••• •••• •••• 1234`) in editor, detail view, and shared text until unlocked.
- **Dialpad & Blue Dialpad FAB** (`DialpadActivity`):
  - Quick blue dialpad button next to `+` on the main screen, contact matching, and speed dial (long-press 2–9).
- **Contact Hygiene Hub** (`ContactHygieneActivity`): fuzzy duplicate finder + one-tap merge, phone formatter, incomplete contacts overview.
- **ICE Emergency Medical Card & Quick Settings Tile** (`IceMedicalActivity`, `IceQuickTileService`).
- **NFC Business Card** (`NfcCardActivity`): write/read vCard over NDEF.
- **Full Russian Reference Datasets (Offline)**:
  - **1,894 banks** from the Central Bank of Russia directory + 442 SBP banks, searchable via recycled `ListView` picker.
  - **22,842 Russian villages** (`с`) from the official OKTMO dataset (`assets/villages.txt`) with fast search and custom entry.
- **Complete 34-Language Offline Localization**: all 382 UI strings translated locally across all 34 approved Busya languages with RTL support for `ar`, `ar-EG`, and `fa`.

## [3.2.0] - 2026-12-28

### Fixed
- 32 stability, UI, RTL, backup, and two-way `ContactsContract` sync fixes.
- Material Design 3 vector-icon-only UI with Dynamic Color, Light, Dark, Auto, and Custom themes.
- AES-256-GCM encrypted backups (`.busyaenc`), vCard 3.0, JSON, QR code sharing, Private Vault, Trash (30-day auto-purge), Events Hub, and Favorites Widget.
