# Omalauncher Desktop Bridge (KSU + LSPosed/Vector)

Optional KernelSU + LSPosed/Vector companion bridge built alongside Omalauncher in the same repository. Everything core (Sway, Hybrid mode, proot, KSU chroot) works without it; installing the bridge adds deep Android 17 Pixel ROM integration that unprivileged apps cannot control.

## Release Artifacts

- `omalauncher-ksu.apk` — Main launcher (works standalone rooted or unrooted)
- `omalauncher-bridge-ksu.zip` — KernelSU module (`omalauncher_bridge`) setting `persist.wm.debug.desktop_max_task_limit`, `/data/adb/omalauncher-bridge/config.properties`, and OOM protection (`oom_score_adj=-900`)
- `omalauncher-bridge-lsposed.apk` — LSPosed / Vector module (`dev.omalauncher.bridge`) scoped to `android`, `com.android.systemui`, and `com.google.android.apps.nexuslauncher`

## Verified Android 17 Pixel ROM Hooks

| Hook | Scope | What it fixes |
|---|---|---|
| `ExternalTaskbarHook` | `com.google.android.apps.nexuslauncher` | Suppresses or auto-stashes the Nexus connected-display Taskbar when fullscreen Sway is active (`hide_external_taskbar=sway`, `always`, or `never`). |
| `SecondaryHomePriorityHook` | `android` | Routes `CATEGORY_SECONDARY_HOME` intents to `dev.omalauncher/.SecondaryHomeActivity` instead of Nexus Launcher. |
| `DesktopFirstPolicyHook` | `com.android.systemui` | Forces `windowed-sway` into freeform Desk bounds, keeps fullscreen Sway out of Desk when launching apps while Sway is in foreground, and forces Hybrid Linux windows into Desk. |
| `DesktopTaskLimitHook` | `com.android.systemui` | Overrides Android 17's stock 5-window cap (`DesktopConfigImpl.maxTaskLimit` & `DesktopTasksLimiter`) to `max_tasks` (default `12`). |
| `DesktopKeyPassthroughHook` | `android` | Passes `Meta` and `Alt+Tab` combos straight through `PhoneWindowManager` to focused `dev.omalauncher` windows. |
| `CaptionThemeHook` | `com.android.systemui` | Tints WMShell freeform window captions to match `caption_bg_hex`. |
| `DisplayInsetsHook` | `android` | Optional top HUD inset reservation on external displays (`reserve_hud_insets=true`). |

## Installation Order

1. Install or update `omalauncher-ksu.apk`.
2. Flash `omalauncher-bridge-ksu.zip` in KernelSU Manager (or use standalone).
3. Install `omalauncher-bridge-lsposed.apk`, enable **Omalauncher Desktop Bridge** in Vector / LSPosed, check **System Framework** (`android`), **System UI** (`com.android.systemui`), and **Pixel Launcher** (`com.google.android.apps.nexuslauncher`), then reboot.
