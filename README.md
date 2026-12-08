# Omalauncher Extended

Omalauncher Extended is a fork of [SimonSchubert/omalauncher](https://github.com/SimonSchubert/omalauncher), an Android home launcher with an integrated Arch Linux environment. It adds native Android home widgets, HDMI and on-phone Sway desktop mode, global Spotlight, home customization and backups, Gboard hardware-keyboard integration, safer Linux/Android file transfers, `omalauncher-mcp`, and optional KernelSU root chroot support.

> **Compatibility:** Tested only on a Google Pixel 8 Pro (Tensor G3 / Mali-G715). Intended for Pixel devices and not guaranteed to work on other phones.

## Installation & Upgrading

Prebuilt APKs (`omalauncher-extended.apk`) are published on [GitHub Releases](https://github.com/TRESPSSR/omalauncher-extended/releases).

* **Versioning:** Tags follow `<upstream>-ext.<n>` (for example, `1.17.0-ext.3` is Omalauncher `1.17.0` plus extended build `3`).
* **Package ID:** Uses upstream's `dev.omalauncher` ID so in-place upgrades keep your home layout, widgets, themes, and Arch Linux environment. Switching between forks requires either a matching signing key or a clean install.
* **Stripped permissions:** `READ_SMS`, `SEND_SMS`, `READ_CALL_LOG`, and `WRITE_CALL_LOG` are removed from both `ksu` and `foss` builds.
* **Optional root setup:** All unrooted features work in PRoot mode. To enable KernelSU features, grant root in KernelSU Manager using the **Default** profile (`su --mount-master`).

## Features (Unrooted / PRoot)

Everything in this section works on stock, unrooted Android.

### Native Android Home Widgets
* Add standard Android app widgets directly onto the home screen grid from the built-in widget picker.
* Uses an on-demand `AppWidgetHost` on unrooted Android (standard Android bind prompt); when KernelSU root is active, binds widgets silently without prompting.
* Preserves Android widget placements across backup export/import and rebinds them on restore.

### Universal Search & Global Spotlight
* **Universal drawer (`drawer.owl`) & search-first bar:** Searches Android and Linux apps, open Linux windows (`android.windows`), Android Settings screens, contacts, calendar, calculator, URLs, packages, files, web search, and coding agents; pressing Enter opens the top match. Empty prompt bars show quick Google Search and Voice Search buttons (`bar.search-actions`).
* **Global `Alt+Space` Spotlight:** Press `Alt+Space` from any app to open a floating overlay (`SpotlightOverlay`), falling back to `SpotlightActivity`. Shares one Accessibility service with double-tap screen lock and does not read screen content.
* **Unified app launching (`/usr/local/bin/oma-launch`):** Shared by Spotlight and Sway's `fuzzel` menu so apps launch consistently in both modes (direct pass-through under PRoot; under KernelSU, drops GUI apps to `oma`, routes plain `foot` to `oma-term`, and keeps `Terminal=true` TUI apps on `root`).

### Home Screen Customization, Gestures, Backups & Quick Settings
* **Backup & restore:** Export and import `.zip` archives from Settings covering styles, widgets, widget state, themes, backgrounds, home layout, preferences, and Android widget bindings.
* **Multi-finger & expanded gestures (`gestures.*`):** Adds two-finger swipe up/down and pinch in/out, and expands swipe-down and double-tap with search, quick settings, notifications, pages, settings, or custom `.owl` panels (plus KernelSU-only sleep, screenshot, and power menu).
* **Extended icon styling (`icons.*`):** Per-drawer icon mode, icon shapes, home icon scale, adaptive icon backdrop toggle, grayscale, color tint, and home/drawer label visibility.
* **Prompt bar, recents & folders (`bar.*`, `recents.*`, `drawer.keyboard`):** Move and resize the search bar and recents strip, toggle automatic drawer keyboard opening, pin or hide apps on home and recents, and scroll open folders clear of the bar and recents strip.
* **Quick Settings tiles & `.owl` sources:** Adds **Linux**, **Terminal**, and **Spotlight** tiles to Android's Quick Settings shade, plus `android.steps` (daily step log) and `android.windows` (active Linux/terminal windows) data sources.

### Desktop Mode (HDMI & On-Phone)
* Launch a full Sway + Waybar tiling desktop with live Omarchy theme sync, or open individual resizable Linux GUI windows on an external monitor or the phone screen.
* Selects the highest supported external monitor refresh rate automatically, hides duplicate Android pointer cursors, and supports auto or custom fractional scaling (`desktop.scale`).
* Display-aware app routing keeps HDMI launches on HDMI and phone launches on the phone.
* Supports automatic launch on HDMI connect (`desktop.auto-start`), CLI control via `omalauncher desktop`, and `/usr/local/share/applications` `.desktop` scanning with `TryExec` filtering.

### Hardware Keyboard, Gboard IME & Terminal Input
* **Quiet Gboard attach (`Ctrl+Alt+K`):** Attaches Gboard without raising the on-screen keyboard so hardware shortcuts (`Alt+V`, `Alt+T`, `Alt+.`, `Alt+W`) and voice dictation work inside Linux windows and Sway (`omarchy-desktop-bridge`).
* **Direct image import (`Ctrl+Alt+I`):** Inserts images via the Android photo picker.
* **Shortcut discovery (`Super+/`):** Registers Omalauncher bindings in Android's Keyboard Shortcuts sheet under **App shortcuts**.
* **Terminal & clipboard:** Bidirectional Android ↔ Sway clipboard sync (`zwlr_data_control_manager_v1`), scroll wheel, left-click drag selection, keyboard copy/paste (`Ctrl+Shift+C` / `Ctrl+Shift+V`), and zoom (`Ctrl++` / `Ctrl+-` / `Ctrl+0`).

### Files Manager (Android ↔ Linux)
* Copy, cut, and paste between Android Phone Storage (SAF) and Linux directories.
* Uses atomic temporary writes (`.copy-*.part`), rolls back if post-copy cut deletion fails, uses SAF `moveDocument` when possible, locks against duplicate paste taps, and keeps clipboard state on error.

### Coding Agents & Launcher MCP (`omalauncher-mcp`)
* Built-in `omalauncher-mcp` server pre-registered globally for Antigravity (`agy`), Claude Code, Codex, and OpenCode, exposing 14 tools for widgets, home layout, pages, themes, style, apps, and notifications.
* Android notifications for active coding agent sessions with Allow/Deny permission actions (`agents.status-notifications`).

## Optional KernelSU Root Features

Enabled automatically when root is granted via KernelSU Manager (`Default` profile, `su --mount-master`):

### Real Arch Linux Chroot & Hardware Access
* Runs Arch Linux directly in a root chroot (`OMALAUNCHER_ROOT=ksu`) instead of PRoot, with `/usr/local/bin/android-su` for host commands, physical signal/thermal telemetry, in-place Linux restarts from Settings, and reliable AUR/`yay` builds.
* Exposes `/dev/kvm`, `/dev/vhost-vsock`, `/dev/fuse`, `/dev/tun` (`/dev/net/tun`), loop devices, and live `/dev/bus` USB OTG inside the chroot.

### User Separation, Browser Sandboxing & GPU Acceleration
* **Privilege separation:** GUI apps run as unprivileged user `oma` (`HOME=/root`) with `0700 /run/user/<uid>` runtime directories and POSIX default ACLs on shared caches and `Downloads`.
* **Browser sandboxing:** Self-binds and remounts the chroot rootfs `suid,dev` and mounts `/dev/shm` as `tmpfs`, enabling SUID `chrome-sandbox` (`4755`) and Seccomp-BPF without `--no-sandbox`. A `Type = Path` Pacman hook (`/etc/pacman.d/hooks/90-oma-chrome-sandbox.hook`) restores sandbox permissions after Brave or Chromium upgrades.
* **Mali / PanVK GPU provisioning:** Refreshes private `/dev/mali0`, `/dev/kgsl-3d0`, and `/dev/dma_heap/*` character nodes on every chroot start (`0666` on private `system` and `system-uncached`, leaving host `/dev/dma_heap/*` untouched at `0444`).
* **Brave launcher (`oma-brave-origin-nightly`):** Defaults to `--disable-gpu` and applies `--no-sandbox`, `--disable-gpu-sandbox`, and `--disable-dev-shm-usage` conditionally (omitting `--disable-dev-shm-usage` when writable `tmpfs` `/dev/shm` is at least 256 MiB):

| Flag / Env Var | Effect |
|---|---|
| `--software` (default) | Software rendering (`--disable-gpu`) |
| `--gpu` / `OMA_BRAVE_GPU=1` | ANGLE-Vulkan with `--disable-gpu-compositing` |
| `--gpu-full` | Full ANGLE-Vulkan GPU compositing |
| `OMA_BRAVE_NO_SANDBOX=1` | Force `--no-sandbox` (also applied automatically in PRoot / `nosuid`) |
| `OMA_BRAVE_GPU_SANDBOX=1` | Keep GPU sandbox enabled when testing `--gpu` modes |

### User-Mode Interactive Terminals
* Toggleable in **Settings › Linux › KernelSU** (`terminal.user-mode`, or `[terminal] user-mode = true` in `style.toml`).
* Opens interactive phone and Sway terminals (`Super+Return` / `Alt+Return`) as unprivileged user `alarm`, with passwordless `sudo`, `android-su`, and `yay` bridged through `oma-elevated` (`/run/oma-elevate/sock`).
* Reserves `Super+Shift+Return` / `Alt+Shift+Return` for root `foot`, keeps `Terminal=true` TUI apps and coding agents (`agy`, `claude`, `codex`, `opencode`) on root, and isolates `/root/.ssh`, `/root/.gemini`, and launcher control sockets.

### Snapshots, Root Gestures & Host CLI
* **Snapshots (`snapshots.*`):** Root-native Arch Linux snapshots triggered automatically before `pacman` updates or manually from Settings, with configurable retention, optional `/root` and `/home` inclusion, and rollback.
* **Root gestures, window limit & app controls:** Screen-off `sleep` (preserving fingerprint unlock), `screenshot`, `power-menu`, `desktop.max-tasks` override (`persist.wm.debug.desktop_max_task_limit`), silent Android widget binding, and drawer/recents long-press `force stop` / `freeze` actions.
* **Host CLI & OTA:** `omalauncher` root subcommands (`install`, `uninstall`, `forcestop`, `freeze`, `unfreeze`, `toggle`, `root`) and in-app self-update installation from Settings.

## Keyboard Shortcuts

| Shortcut | Action |
|---|---|
| `Alt+Space` | Open or close Spotlight / Sway app launcher |
| `Ctrl+Alt+K` | Quietly attach or hide Gboard (`Alt+V`, `Alt+T`, `Alt+.`, `Alt+W`, dictation) |
| `Ctrl+Alt+I` | Import image via Android photo picker |
| `Super+Return` / `Alt+Return` | Open terminal (`alarm` when KernelSU user mode is enabled) |
| `Super+Shift+Return` / `Alt+Shift+Return` | Open root terminal |
| `Ctrl+Shift+C` / `Ctrl+Shift+V` | Copy / paste in terminal |
| `Ctrl++` / `Ctrl+-` / `Ctrl+0` | Terminal zoom in / out / reset |
| `Super+/` | Open Android Keyboard Shortcuts sheet (entries under **App shortcuts**) |

## Building from Source

Requires the Android SDK and Gradle toolchain:

```bash
./gradlew :owl:test :app:testKsuDebugUnitTest :app:assembleKsuRelease
```

## License & Upstream

Forked from [SimonSchubert/omalauncher](https://github.com/SimonSchubert/omalauncher). See [LICENSE](LICENSE), [THIRD_PARTY.md](THIRD_PARTY.md), and [CHANGELOG.md](CHANGELOG.md) for licensing, third-party components, and release history.
