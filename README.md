# Omalauncher Extended

Fork of [SimonSchubert/omalauncher](https://github.com/SimonSchubert/omalauncher) with HDMI/on-phone desktop mode, global Spotlight, expanded gestures, terminal/mouse fixes, and optional KernelSU root integration.

> **Device compatibility:** Tested only on a **Google Pixel 8 Pro**. Intended for Pixel devices and **not guaranteed to work on other phones**.

## Versioning and packages

- Version tags follow `<upstream>-ext.<n>` (for example, `1.17.0-ext.1` is built on Omalauncher `1.17.0` + upstream `main` fixes, extended build 1).
- Uses the same `dev.omalauncher` package ID as upstream so upgrades keep your home layout, widgets, themes, and Arch Linux environment intact (requires matching signing key or clean install when switching forks).
- SMS and call-log permissions (`READ_SMS`, `SEND_SMS`, `READ_CALL_LOG`, `WRITE_CALL_LOG`) are removed from both `ksu` and `foss` builds.

## Features without root

All of these work in standard PRoot mode on unrooted Android:

- **Desktop mode (HDMI & on-phone):** Launch the full Sway tiling desktop or individual resizable Linux GUI windows on an external monitor or directly on the phone screen. Supports auto/custom fractional scaling (`desktop.scale`), display-aware app routing (apps launched on HDMI open on HDMI; apps launched on the phone stay on the phone), and optional auto-start on HDMI plug-in (`desktop.auto-start`).
- **Global Spotlight (`Alt+Space`):** Search Android apps, Linux desktop apps, and widgets from anywhere, or open the desktop and terminal directly. Uses a floating overlay when overlay permission is granted, falling back to `SpotlightActivity`. Powered by the single Accessibility service alongside double-tap Screen Lock (`reads no screen content`). `Alt+Space` automatically dismisses active IME input and consumes key-up so it never triggers floating toolbar buttons.
- **Terminal, Gboard IME & desktop clipboard:** Scroll wheel support, left-click drag selection, keyboard copy/paste (`Ctrl+Shift+C` / `Ctrl+Shift+V`), zoom (`Ctrl++` / `Ctrl+-` / `Ctrl+0`), quiet Gboard attach (`Ctrl+Alt+K`) so hardware-keyboard Gboard shortcuts (`Alt+V` clipboard, `Alt+T` translate, `Alt+.` emoji) and dictation work natively over `zwp_text_input_v3`, direct photo-picker attachment (`Ctrl+Alt+I`), native Android ↔ Sway clipboard sync & IME forwarding (`omarchy-desktop-bridge` via `zwlr_data_control_manager_v1`, `zwp_input_method_v2`, and `zwp_virtual_keyboard_v1`), `Meta+/` system shortcut help metadata, and non-US hardware keyboard mapping.
- **Gestures & UI:** Double-tap lock (via Accessibility), two-finger swipe up/down, pinch in/out, quick settings, notifications, search, pages, settings, scrollable home folders, custom icon shapes/sizes/grayscale/tint/labels, wallpaper parallax, and prompt bar search/clear actions.

## Optional KernelSU root features

When root is granted in KernelSU Manager (`Default` profile, `su --mount-master`):

- **Real root chroot (`OMALAUNCHER_ROOT=ksu`):** Runs Arch Linux directly in a root chroot instead of PRoot, with `android-su` for host commands.
- **Optional user-mode terminals (`terminal.user-mode`):** Toggleable in Settings > Linux > KernelSU (`style.toml` `[terminal] user-mode = true`). Opens interactive phone terminals and Sway terminals (`Super+Return` / `Alt+Return` via `oma-term`) as unprivileged user `alarm` (`uid=961`, `/home/alarm`), keeping `Super+Shift+Return` / `Alt+Shift+Return` for root `foot` and leaving coding agents (`agy`, `claude`, `codex`, `opencode`) and explicit commands on `root`. Uses `oma-elevated` (`SO_PEERCRED`-verified `root:wheel` daemon with PTY/`SIGWINCH` and `SCM_RIGHTS` piped modes) for passwordless `sudo` and `android-su` across Android's `nosuid` `/data` mount, while narrow POSIX ACLs isolate `/root/.ssh`, `/root/.gemini`, and launcher control sockets. Under PRoot / unrooted Android, `user mode` stays inactive and `sudo` / `oma-term` pass straight through.
- **Linux snapshots:** Root-native Arch Linux snapshots taken automatically before `pacman` updates (`snapshots.before-update`) or manually from Settings, with optional `/root` + `/home` inclusion and rollback.
- **Root gestures & window limit:** `sleep` (screen off keeping fingerprint unlock), `screenshot`, `power-menu`, and `desktop.max-tasks` override (`persist.wm.debug.desktop_max_task_limit`).
- **CLI host controls & OTA:** `omalauncher install`, `uninstall`, `forcestop`, `freeze`/`unfreeze`, `toggle`, `root diag`, plus self-update installation from Settings.

## Shortcuts

| Shortcut | Action |
| --- | --- |
| `Alt+Space` | Open or close Spotlight / Sway app launcher |
| `Ctrl+Alt+K` | Attach/hide Gboard quietly for `Alt+V` / `Alt+T` / `Alt+.` / dictation |
| `Ctrl+Alt+I` | Import image directly via Android photo picker |
| `Super+Return` / `Super+Shift+Return` | Open terminal (`oma-term`) / root terminal (when KernelSU user mode is on) |
| `Ctrl+Shift+C` / `Ctrl+Shift+V` | Copy / paste in terminal |
| `Ctrl++` / `Ctrl+-` / `Ctrl+0` | Terminal zoom in / out / reset |
| `Super+/` | Show Omalauncher keyboard shortcut cheatsheet |

## Build

Requires Android SDK and the Gradle toolchain:

```bash
./gradlew :owl:test :app:testKsuDebugUnitTest :app:assembleKsuRelease
```

Prebuilt APKs (`omalauncher-extended.apk`) are attached to [GitHub Releases](https://github.com/TRESPSSR/omalauncher-extended/releases).
