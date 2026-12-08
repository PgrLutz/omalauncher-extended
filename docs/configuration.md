# Configuration Reference

Omalauncher configuration lives inside Linux at `~/.config/omalauncher/style/style.toml` (with every available key and default documented beside it in `defaults.toml`). Changes reload within a second.

## Extended `style.toml` Settings

All upstream settings in `theme`, `background`, `font`, `home.*`, `widgets.*`, `screens.*`, `keybar.*`, `corners.scale`, `status-bar.*`, and `navigation-bar.*` work as documented in `defaults.toml`. Below are the keys added in Omalauncher Extended (`Style.kt`):

### `icons.*`
* `icons.monochrome` (`false`) — render app icons as monochrome accent silhouettes.
* `icons.drawer` (`"follow"`) — drawer icon mode: `"follow"`, `"monochrome"`, or `"colored"`.
* `icons.pack` (unset) — installed Android icon pack package name.
* `icons.shape` (`"system"`) — colored icon mask shape: `"system"`, `"circle"`, `"squircle"`, or `"square"`.
* `icons.size` (`1.0`, `0.7..1.3`) — home app icon scale factor.
* `icons.backdrop` (`true`) — keep adaptive icon background plate; `false` draws foreground only.
* `icons.grayscale` (`false`) — desaturate colored app icons.
* `icons.tint` (`"none"`) — tint colored app icons with a theme color name or `"#rrggbb"`, or `"none"`.
* `icons.home-labels` (`"auto"`) — home icon label visibility: `"auto"`, `"show"`, or `"hide"`.
* `icons.drawer-labels` (`true`) — show app labels in the drawer.

### `bar.*`, `recents.*`, `drawer.*`
* `bar.search-actions` (`true`) — show quick Google Search and Voice Search buttons when the prompt bar is empty.
* `bar.position` (`"bottom"`) — anchor prompt bar and recents at `"bottom"` or `"top"`.
* `bar.order` (`"recents-above"`) — stack order: `"recents-above"` or `"bar-above"`.
* `bar.height` (`48.0`, `36.0..72.0`) — prompt bar height in dp.
* `bar.width` (`1.0`, `0.5..1.0`) — prompt bar width fraction.
* `recents.size` (`1.0`, `0.7..1.4`) — recents strip icon and height scale.
* `recents.width` (`1.0`, `0.5..1.0`) — recents strip width fraction.
* `drawer.keyboard` (`true`) — open keyboard automatically on swipe-up to the drawer.

### `gestures.*`
* `gestures.swipe-up` (`"drawer.owl"`) — action or `.owl` panel opened by swiping up.
* `gestures.swipe-down` (`"none"`) — `"none"`, `"quick-settings"`, `"notifications"`, `"search"`, `"sleep"` (KSU), `"screenshot"` (KSU), `"power-menu"` (KSU), or a panel `.owl` file name.
* `gestures.double-tap` (`"none"`) — `"none"`, `"lock"` (Accessibility), `"sleep"` (KSU), `"quick-settings"`, `"notifications"`, `"search"`, `"screenshot"` (KSU), `"power-menu"` (KSU), `"pages"`, `"settings"`, or a panel `.owl` file name.
* `gestures.two-finger-up` (`"none"`), `gestures.two-finger-down` (`"none"`), `gestures.pinch-in` (`"none"`), `gestures.pinch-out` (`"none"`) — same action set as `gestures.double-tap` (minus `"lock"`).

### `desktop.*`, `terminal.*`, `snapshots.*`, `agents.*`
* `desktop.auto-start` (`false`) — automatically launch Omarchy Desktop (Sway) when an external HDMI display connects.
* `desktop.scale` (`0.0`, `0.0..3.0`) — `0` auto-selects scale from display resolution/density, or set fractional `1.0..3.0` (`0.5..3.0` accepted internally; Settings UI presets cover `0` and `1.0..3.0`).
* `desktop.max-tasks` (`0`, `0..20`) — under KernelSU root, `1..20` overrides Android's `persist.wm.debug.desktop_max_task_limit`; `0` keeps Android's default.
* `terminal.user-mode` (`false`) — under KernelSU root, run interactive phone and Sway terminals as `alarm` (`uid=961`) instead of `root` (`Super+Shift+Return` / `Alt+Shift+Return` stays root).
* `snapshots.before-update` (`true`) — automatically take a Linux snapshot before `pacman` system updates.
* `snapshots.keep` (`3`, `1..10`) — number of automatic pre-update snapshots to retain.
* `snapshots.include-home` (`false`) — include `/root` and `/home` inside snapshots.
* `agents.status-notifications` (`true`) — post Android notifications for active coding agent sessions with Allow/Deny permission actions.

## Desktop CLI (`omalauncher desktop`)

Run from Linux or scripts to control Sway and Linux windows:

* `omalauncher desktop start` — start Omarchy Desktop on the active external display (or phone screen if none).
* `omalauncher desktop stop` — stop the running Sway desktop session cleanly.
* `omalauncher desktop spotlight` — open Spotlight search on the active display.
* `omalauncher desktop status` — print running state, active display, scale, and connected external monitors as JSON.
* `omalauncher desktop scale <val>` — apply fractional scaling (`desktop.scale`) live.
* `omalauncher desktop max-tasks <n>` — set `desktop.max-tasks` (`0..20`).
* `omalauncher desktop launch <pkg>` — launch an Android app on the active desktop display.

## Launcher MCP Server (`omalauncher-mcp`)

`omalauncher-mcp` is built into the launcher and pre-registered globally for Claude Code (`~/.claude.json`), Codex (`~/.codex/config.toml`), OpenCode, and Antigravity (`~/.gemini/config/mcp_config.json`). It exposes 14 tools:

* **Widgets & layout:** `list_widgets`, `read_widget`, `write_widget`, `check_owl`, `get_home_layout`, `set_home_layout`, `list_pages`
* **Theming & style:** `get_style`, `set_style`, `list_themes`, `set_theme`
* **Apps & notifications:** `list_apps` (capped at 200 entries), `launch_app`, `notify`
