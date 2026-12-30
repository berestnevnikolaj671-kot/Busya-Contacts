# Busya Contacts (v4.0.0)

[![Platform](https://img.shields.io/badge/Android-7.0%2B%20(API%2024--34)-3DDC84?logo=android&logoColor=white)](#build-from-source)
[![Language](https://img.shields.io/badge/Java-Native%20Zero--Bloat-orange)](#architecture)
[![Languages](https://img.shields.io/badge/i18n-34%20Offline%20Languages-blue)](#localization-34-offline-languages)
[![License](https://img.shields.io/badge/License-Unlicense%20(Public%20Domain)-lightgrey)](LICENSE)

**Busya Contacts** — приватное, быстрое и 100% автономное нативное Android-приложение для управления контактами в стиле **Material Design 3** (без рекламы, трекеров и обязательных аккаунтов).

**Busya Contacts** is a fast, private, 100% offline-first native Android contacts manager built in pure Java with **Material Design 3**, zero ads, zero telemetry, and full offline localization across 34 languages.

---

## Возможности / Key Features

- **Material Design 3 & Темы**: Dynamic Color (Material You), светлая, тёмная, авто и пользовательская цветовая схема, настройка размера шрифта, исключительно векторные Material-иконки.
- **Двусторонняя синхронизация с Android (`ContactsContract`)**: плавный импорт и экспорт системных контактов, асинхронная история звонков, выбор SIM-карты.
- **Опциональная синхронизация с облаками и сервисами** *(100% добровольно, без фонового трафика, с пошаговыми инструкциями)*:
  - **Прямой CardDAV**: Apple iCloud, Яндекс, Nextcloud, Fastmail, Posteo, Mailbox.org, Zoho, GMX, Radicale / Baïkal / Synology NAS.
  - **Гибридная (системный аккаунт Android + прямой API)**: Google / Google Контакты (People API), Microsoft / Outlook / Exchange (Graph API).
  - **Системные аккаунты Android**: DAVx⁵, Samsung Cloud, Xiaomi Cloud, Huawei Cloud.
- **Приватный сейф и защита данных**:
  - Приватные контакты изолированы от системной книги, виджетов и облаков (PIN / системная блокировка / PIN-приманка / `FLAG_SECURE`).
  - **Защита номеров банковских карт PIN-кодом** прямо при добавлении и редактировании контакта (маска `•••• •••• •••• 1234` в редакторе, просмотре и при отправке текста).
  - Шифрованные резервные копии **AES-256-GCM** (`.busyaenc`), а также экспорт/импорт vCard 3.0, JSON и CSV.
- **Родительский контроль** *(с защитой от выключения паролем)*:
  - Ограничение добавления новых неизвестных контактов.
  - Запрет удаления выбранных контактов.
  - Запрет звонков не из контактов в двух режимах: **на уровне приложения** или **на уровне системы Android** (исходящие и входящие неизвестные), при этом экстренные **101, 102, 103, 104 и 112 разрешены ВСЕГДА**.
- **Номеронабиратель, ICE, NFC и Гигиена контактов**:
  - Синяя кнопка номеронабирателя рядом с `+`, быстрый набор (2–9), поиск контакта по номеру.
  - Экстренная медкарта **ICE** + плитка быстрых настроек на экране блокировки.
  - Передача контактов по **NFC** (NDEF vCard) и **QR-кодам**.
  - **Гигиена контактов**: поиск нечётких дубликатов, объединение, форматирование номеров, список неполных карточек.
  - **Корзина** (автоочистка через 30 дней), **Хаб событий** (дни рождения, годовщины), **Виджет избранного** со звонком и SMS.
- **Полные офлайн-справочники РФ**:
  - **1 894 банка** из справочника ЦБ РФ + **442 банка СБП** с быстрым поиском.
  - **22 842 села РФ** (`с`) по официальному справочнику ОКТМО с быстрым поиском и вариантом «Своё село».

---

## Localization (34 Offline Languages)

Все **382 ключа** интерфейса полностью переведены локально и работают без интернета на всех **34 утверждённых языках Busya** (включая полноценный RTL для `ar`, `ar-EG`, `fa`):

🇷🇺 Русский · 🇬🇧 English · 🇹🇼 繁體中文 · 🇨🇳 简体中文 · 🇸🇦 العربية · 🇧🇾 Беларуская · 🇩🇪 Deutsch · 🇫🇮 Suomi · 🇵🇹 Português · 🇪🇸 Español · 🏴󠁧󠁢󠁷󠁬󠁳󠁿 Cymraeg · 🇺🇦 Українська · 🏴󠁧󠁢󠁳󠁣󠁴󠁿 Gàidhlig · 🇫🇴 Føroyskt · 🇲🇰 Македонски · 🇷🇺 Татарча · 🇷🇺 Башҡортса · 🇷🇺 Саха тыла · 🇰🇿 Қазақша · 🇦🇿 Azərbaycanca · 🇲🇳 Монгол · 🇮🇪 Gaeilge · 🇪🇬 مصري · 🇮🇹 Italiano · 🇮🇷 فارسی · 🇰🇵 조선말 · 🇰🇷 한국어 · 🇯🇵 日本語 · 🇸🇪 Svenska · 🇵🇱 Polski · 🇸🇮 Slovenščina · 🇷🇸 Српски · 🇸🇰 Slovenčina · 🇹🇷 Türkçe

---

## Architecture

```text
Busya-Contacts/
├── android/app/src/main/
│   ├── AndroidManifest.xml
│   ├── assets/
│   │   ├── i18n.json                # 34 languages x 382 keys (100% offline)
│   │   ├── reference_data.json      # 1,894 CBR banks, 442 SBP banks, countries, regions, cities
│   │   └── villages.txt             # 22,842 Russian villages (OKTMO)
│   ├── java/org/busya/contacts/
│   │   ├── model/Contact.java
│   │   ├── data/                    # Repository, SystemContacts, CloudSync, ParentalControl, CryptoBackup, CallHelper, NFC/QR
│   │   ├── i18n/I18n.java
│   │   ├── ui/                      # M3Theme, M3Views
│   │   └── *Activity.java           # Main, Detail, Editor, Settings, CloudSync, ParentalControl, Dialpad, Hygiene, ICE, NFC, Events, Trash, Group
│   └── res/                         # Material vector drawables, widget layout, shortcuts, themes
├── scripts/build-apk.sh             # Standalone aapt2 + javac + d8 + zipalign + apksigner build script
├── CHANGELOG.md
├── CONTRIBUTING.md
├── CODE_OF_CONDUCT.md
├── SECURITY.md
└── LICENSE                          # The Unlicense (Public Domain)
```

---

## Build from Source

Requires JDK 8+, Android `aapt2`, `d8`, `zipalign`, and `apksigner` in `$PATH`:

```bash
bash scripts/build-apk.sh
```

By default, the script creates a local development keystore outside the repository (`$HOME/.cache/busya-contacts-build/`). For release builds, pass `KEYSTORE`, `KEY_ALIAS`, `KEYSTORE_PASS`, and `KEY_PASS` via environment variables (or `$BUILD_DIR/keystore.env`). **Never commit signing keystores or credentials.**

Pre-built signed APKs are published in the **Releases** section.

---

## Security & Contributing

- Security & privacy architecture: [SECURITY.md](SECURITY.md)
- Contribution guidelines: [CONTRIBUTING.md](CONTRIBUTING.md)
- Code of Conduct: [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md)
- Release history: [CHANGELOG.md](CHANGELOG.md)
- License: [LICENSE](LICENSE) (Public Domain / The Unlicense)
