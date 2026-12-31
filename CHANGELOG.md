# Changelog

All notable changes to BhopPlugin are documented here.

## [Unreleased]

### Added

- **Update notice (never a download or install).** An asynchronous check runs on enable and every 12 hours. When a newer release exists, the plugin logs one console line and sends one message on join to players with the new `bhop.update` permission (default `op`, following `bhop.use`/`bhop.reload` naming). Nothing is downloaded or installed.
- **Config `update-check: true`.** Set it to `false` to disable the check and notices completely. Old config files without the key default to `true`, so no config edit is needed. `/bhopreload` applies a changed value live (starts or cancels the tasks), and disabling the plugin cancels the scheduled tasks.
- **Main-thread safety.** The HTTP request and parsing run on the async scheduler; the console log and cached notice are updated on the main server thread, and the join message is sent during the join event. The console line is logged only when the found version differs from the last one logged, not every 12 hours.
- **Safe version selection with no new dependencies.** The update logic lives in a small `UpdateChecker` class. One HTTPS GET to the fixed GitHub releases endpoint uses Java's built-in `HttpClient` with a 5 second timeout, a 512 KiB response cap, no redirects, the generic User-Agent `BhopPlugin-update-check` and no user or machine data. Paper's bundled Gson parses the response (`JsonParseException` and wrong field types are treated as silent failures). Drafts and unparsable tags are ignored; valid releases including pre-releases are compared as semantic versions with numeric ordering (`1.10.0` > `1.9.0`, `1.2.0` > `1.2.0-beta.1`) and the highest wins, never the first API item. Pre-releases are labelled `(pre-release)`. Only the strictly validated version tag is shown, and the link is built from the fixed release-page URL plus that tag; automatic failures are silent.
- **Tests.** JUnit 5 tests (test scope only, not bundled in the plugin jar) cover the pure release-selection method with local JSON fixtures: highest version, prereleases, drafts, invalid tags and malformed or wrong-typed JSON.

### Notes

- Existing versions (1.2.0 and older) do not contain the update check and must be updated by hand once by replacing the jar in `plugins/`. After that, the notice is informational only and updating remains a manual jar replacement.
