# Changelog

All notable changes to this project are documented here. Format follows Keep a Changelog; versions follow Semantic Versioning.

## [v1.0.2] - 2027-01-01
### Changed
- Automatic Release publishing on every push to `main`.
- Single version source (`update/update.json`) synced across gradle, native bridge, UI and docs.

## [v1.0.1] - 2026-12-13
### Added
- Update pipeline test build: verifies version comparison, mirror failover and download/install.
- CI publishes a Release automatically on a `v*` tag and notifies the Cloudflare mirror.
- Official Cloudflare Pages project layout with `wrangler.jsonc`, `public/`, `functions/` and a Cron Worker.

### Fixed
- Device info reading and text encoding issues on the WebView bridge.

## [v1.0.0] - 2026-12-11
### Added
- Native Android security shell with 12 screens, 30 Java classes and 48 capability bridges.
- Virus/SH script scan, downloadable clean rules, Safe House, anti-ransomware, read-only snapshots, private vault.
- GitHub update source with full CN mirror probing, SHA-256 verification and system install confirmation.
