# Changelog

All notable changes to BhopPlugin are documented here.

## [1.3.0] - 2026-12-31

### Added

- **Optional update notice (never a download or install).** An async check runs on enable and every 12 hours, logs one console line per distinct newer version, and tells players with the new `bhop.update` permission (default `op`) once on join. Failed checks are silent and keep an existing notice.
- **`update-check: true` in `config.yml`.** Old configs without the key default to `true`; set it to `false` and run `/bhopreload` to disable the check, and disabling the plugin cancels it.
- **Safe version selection.** The highest strict semantic version wins (pre-releases included and labelled "pre-release"; drafts and unparsable tags ignored), using a bounded, no-redirect HTTPS request and Paper's bundled Gson. Only the validated tag is shown and linked.

### Notes

- Existing versions up to 1.2.0 have no update check and must be replaced by hand once.
