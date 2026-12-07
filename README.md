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
- **Global Spotlight (`Alt+Space`):** Search Android apps, Linux desktop apps, and widgets from anywhere, or open the desktop and terminal directly. Uses a floating overlay when overlay permission is granted, falling back to `SpotlightActivity`. Powered by the single Accessibility service alongside double-tap Screen Lock (`reads no screen content`).
- **Terminal & desktop input:** Scroll wheel support, left-click drag selection, keyboard copy/paste (`Ctrl+Shift+C` / `Ctrl+Shift+V`), zoom (`Ctrl++` / `Ctrl+-` / `Ctrl+0`), `Ctrl+Alt+K` to toggle Gboard inside Linux windows/desktop, and non-US hardware keyboard mapping from upstream.
- **Gestures & UI:** Double-tap lock (via Accessibility), two-finger swipe up/down, pinch in/out, quick settings, notifications, search, pages, settings, scrollable home folders, custom icon shapes/sizes/grayscale/tint/labels, wallpaper parallax, and prompt bar search/clear actions.

## Optional KernelSU root features

When root is granted in KernelSU Manager (`Default` profile, `su --mount-master`):

- **Real root chroot (`OMALAUNCHER_ROOT=ksu`):** Runs Arch Linux directly in a root chroot instead of PRoot, with `android-su` for host commands.
- **Linux snapshots:** Root-native Arch Linux snapshots taken automatically before `pacman` updates (`snapshots.before-update`) or manually from Settings, with optional `/root` + `/home` inclusion and rollback.
- **Root gestures & window limit:** `sleep` (screen off keeping fingerprint unlock), `screenshot`, `power-menu`, and `desktop.max-tasks` override (`persist.wm.debug.desktop_max_task_limit`).
- **CLI host controls & OTA:** `omalauncher install`, `uninstall`, `forcestop`, `freeze`/`unfreeze`, `toggle`, `root diag`, plus self-update installation from Settings.

## Shortcuts

| Shortcut | Action |
| --- | --- |
| `Alt+Space` | Open or close Spotlight |
| `Ctrl+Alt+K` | Toggle on-screen keyboard in Linux desktop / windows |
| `Ctrl+Shift+C` / `Ctrl+Shift+V` | Copy / paste in terminal |
| `Ctrl++` / `Ctrl+-` / `Ctrl+0` | Terminal zoom in / out / reset |

## Build

Requires Android SDK and the Gradle toolchain:

```bash
./gradlew :owl:test :app:testKsuDebugUnitTest :app:assembleKsuRelease
```

Prebuilt APKs (`omalauncher-extended.apk`) are attached to [GitHub Releases](https://github.com/TRESPSSR/omalauncher-extended/releases).
