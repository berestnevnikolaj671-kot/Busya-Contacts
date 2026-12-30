# Contributing to Busya Contacts

Thank you for your interest in contributing to **Busya Contacts**!

## How to Contribute

1. **Fork & Branch**: Fork the repository and create a descriptive feature or bugfix branch from `main`.
2. **Follow Core Principles**:
   - **Offline-first & zero telemetry**: Never add trackers, analytics, ads, or silent background network calls. Any network feature (such as optional CardDAV/Cloud Sync) must be strictly user-initiated.
   - **Zero external runtime bloat**: Pure native Android Java (`--release 8`, minSdk 24, targetSdk 34) with Material Design 3 vector icons only (`res/drawable/ic_*.xml`).
   - **34-Language Parity**: Any new UI string key added to `android/app/src/main/assets/i18n.json` must be translated into all **34 Busya languages** with proper RTL support for `ar`, `ar-EG`, and `fa`.
   - **Security**: Never commit signing keystores (`.keystore`, `.jks`), credentials, or personal contact data.
3. **Build & Test**:
   ```bash
   bash scripts/build-apk.sh
   ```
   Verify that compilation, DEX packaging, and APK signing complete cleanly with zero errors.
4. **Update Documentation**: Keep `README.md` and `CHANGELOG.md` updated with your changes.
5. **Open a Pull Request**: Describe what changed, why, and how it was tested.
