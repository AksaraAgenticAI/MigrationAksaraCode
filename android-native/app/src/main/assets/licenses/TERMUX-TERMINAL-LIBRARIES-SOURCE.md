# Termux terminal libraries license attribution

Resolved dependencies:

- `com.termux.termux-app:terminal-emulator:0.118.0`
- `com.termux.termux-app:terminal-view:0.118.0`

The Termux upstream license notice identifies the terminal emulator and terminal view libraries as an Apache-2.0 exception to the Termux application's GPLv3-only license. The resolved library components are therefore attributed to Apache-2.0, not to the Termux app's GPLv3-only license.

- Upstream license notice: https://github.com/termux/termux-app/blob/v0.118.0/LICENSE.md
- Full Apache-2.0 text: assets/licenses/Apache-2.0.txt

The Maven metadata labels these two libraries as "Other"; the SBOM license bundler applies this explicit, version-pinned upstream exception. Qualified legal review remains a distribution gate.
