# Rikkahub-M

**An open-source AI workspace for Android.**

Connect your preferred models, build personal assistants, and bring conversations, memory and files together in one app.

[简体中文](README.md) · English · [繁體中文](README_ZH_TW.md)

[Download](https://github.com/cs9527h/Rikkahub-M/releases) · [Changelog](CHANGELOG_MATE.md) · [User guide](docs/MATE_USER_GUIDE.md) · [Issues](https://github.com/cs9527h/Rikkahub-M/issues)

<!-- RELEASE-BLOCK:BEGIN -->
> **Latest stable release: v2.2.2** (2026-12-06, commit `320c4b23`)
>
> APK: [Rikkahub-M-2.2.2.apk](https://github.com/cs9527h/Rikkahub-M/releases/download/v2.2.2/Rikkahub-M-2.2.2.apk) · 18.7 MB · universal (arm64-v8a + x86_64)
>
> SHA-256: `163fe5c9eb9ea1d4a11104d77dd391332d1bcfdfeacdcd7d60ebd70ceb0202a2`
>
> Summary: Conversation titles are left-aligned and vertically centered in the selected capsule; the daily quote refreshes at 12:00 and 00:00; the message menu is now a 2×3 grid; presets keep only WeRead and Data Analysis.
>
> Details: [v2.2.2 release notes](docs/releases/2.2.2.md).
<!-- RELEASE-BLOCK:END -->

## Getting started

1. Download and install the APK from Releases.
2. Configure a model provider, endpoint and credentials in Settings.
3. Create an assistant and start chatting. See the [user guide](docs/MATE_USER_GUIDE.md).

## Core capabilities

| Area | Capabilities |
| --- | --- |
| Models | Direct OpenAI-, Gemini- and Claude-compatible APIs, DeepSeek, NewAPI and custom endpoints; no extra gateway required |
| Assistants | Custom models, avatars, personas and prompts; Markdown, TXT and JSON rule imports with configurable injection order |
| Chat | Conversation search, message branching, favorites, translation, text-to-speech, speech recognition and custom backgrounds |
| Memory | Local long-term memory extraction, organization, editing and recall; independent assistant memory settings |
| Files | Assistant-based attachment organization, search, filters, previews, export and reference-aware cleanup; separate avatar storage |
| Documents | Image zoom, PDF pages, text and Markdown previews, and text previews for DOCX, PPTX and EPUB |
| Migration | Local, WebDAV, S3 and automatic backups; imports from upstream RikkaHub, Chatbox, DeepSeek and Cherry Studio |
| Updates | Multiple download sources with fallback; SHA-256, package name, version code and signature verification |

## Data and migration

Full backups include settings, chats, attachments and API credentials in an ordinary ZIP archive. No passphrase or recovery key is required. Backups are not encrypted: store them securely and never share them publicly. Legacy encrypted backups are no longer supported. Full backups are not guaranteed to restore into upstream RikkaHub.

## Product and releases

- Built with Kotlin, Jetpack Compose and Material 3 Expressive, with ongoing work on usability, performance and reliability.
- Independent package name `com.rikkahub.mate`, signing and release pipeline; one universal arm64-v8a + x86_64 APK.
- Releases undergo automated tests, Lint, signature and upgrade checks. See release notes for physical-device testing and performance limitations.

## Development priorities

Ongoing work focuses on chat, memory, files, data safety and engineering quality. See the [roadmap](docs/OPTIMIZATION_PLAN.md) for planned work and acceptance criteria, not a list of shipped features.

[Development](docs/DEVELOPMENT.md) · [Contributing](CONTRIBUTING.md) · [Security](SECURITY.md)

## Documentation

[Memory](docs/HISTORY_MEMORY.md) · [Release notes](docs/releases/) · [Quality ledger](docs/QUALITY_LEDGER.md) · [Backup architecture](docs/STANDALONE_BACKUP_ONLY.md)


[Documentation hub](docs/README.md) · [Product roadmap](docs/ROADMAP.md) · [Release policy](docs/RELEASE_POLICY.md) · [Brand guidelines](docs/BRAND.md)

## License

This project is a modified, independently maintained derivative of [RikkaHub](https://github.com/rikkahub/rikkahub); original copyright and attribution are retained.

[AGPL-3.0](LICENSE), retaining upstream RikkaHub copyright and attribution. Modifications and distributions must comply with the license.
