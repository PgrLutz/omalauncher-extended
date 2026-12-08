# KernelSU Root Chroot Architecture

Omalauncher Extended runs on unrooted Android under PRoot by default. When KernelSU root is granted in KernelSU Manager using the **Default** profile (`su --mount-master`), Linux runs inside a real chroot (`OMALAUNCHER_ROOT=ksu`) managed by [enter_chroot.sh](file:///root/omalauncher/app/src/main/assets/enter_chroot.sh) and [Proot.kt](file:///root/omalauncher/app/src/main/kotlin/dev/omalauncher/linux/Proot.kt).

## Activation & Mount Lifecycle

* **Rootfs self-bind & SUID/dev:** `enter_chroot.sh` canonicalizes `$ROOTFS`, ensures it is self-bind-mounted idempotently (checking `/proc/self/mountinfo` to avoid stacking duplicate mounts), and remounts it `bind,suid,dev` without mutating host `/proc`.
* **Core pseudofilesystems:** Mounts private `procfs` at `$ROOTFS/proc`, `sysfs` at `$ROOTFS/sys`, a private `mode=755,nosuid` `tmpfs` at `$ROOTFS/dev` (isolating guest `/dev` from Android host device permissions), `/dev/pts`, and a writable `1777` `512m` `tmpfs` at `$ROOTFS/dev/shm`.
* **Teardown order (`ksuUnmountAll`):** Stopping Linux sends `SIGTERM`/`SIGKILL` to processes whose `/proc/<pid>/root` matches the rootfs, syncs filesystems, unmounts all nested submounts strictly deepest-path-first using `/proc/self/mountinfo`, and finally unmounts the self-bind `$ROOTFS` mount.
* **SELinux MCS & Wayland policy:** On Android versions enforcing `app_data_file` MCS categories, `enter_chroot.sh` aligns root-owned chroot files to the app's SELinux context once per boot and applies live KernelSU/Magisk Wayland FIFO/tmpfs rules so `untrusted_app` and root chroot processes can share sockets cleanly.

## Exposed Hardware Nodes

Inside the private chroot `/dev` `tmpfs`, `enter_chroot.sh` exposes:
* Virtualization and networking: `/dev/kvm`, `/dev/vhost-vsock`, `/dev/fuse`, `/dev/tun` (`/dev/net/tun` symlinked to `../tun`), loop devices (`/dev/loop[0-9]*`, `/dev/loop-control`).
* USB OTG: `/dev/bus` bind-mounted from the host so live hotplug USB devices appear inside the chroot.
* GPU & DMA-BUF nodes: private `/dev/mali0`, `/dev/kgsl-3d0`, and `/dev/dma_heap/*` character nodes (see [devices-and-gpu.md](devices-and-gpu.md)).
* Host telemetry & commands: `/usr/local/bin/android-su` enters Android host root (`/proc/1/root`) for diagnostics (`pm`, `cmd`, `dumpsys`, `logcat`, `dmesg`) and physical signal/thermal telemetry.

## Privilege Separation (`root` vs. `oma` vs. `alarm`)

Three Unix identities are used inside the KernelSU chroot:

1. **`root` (`uid=0`):** Runs Linux initialization, `pacman` updates, snapshots, TUI apps (`Terminal=true`), coding agents (`agy`, `claude`, `codex`, `opencode`), and root terminals (`Super+Shift+Return` / `Alt+Shift+Return`).
2. **`oma` (app UID `Process.myUid()`, `HOME=/root`):** Unprivileged user for Linux GUI apps launched via `/usr/local/bin/oma-launch` or `/usr/local/bin/oma-chromium`.
   * Uses a private `0700 /run/user/<uid>` `XDG_RUNTIME_DIR` with per-session symlinks and narrow POSIX ACLs on `/run/user/0/{wayland-*,pipewire-*,pulse/native,bus,sway-ipc.*.sock}`.
   * `enter_chroot.sh` applies recursive and default POSIX ACLs (`u:<gid>:rwX,g:<gid>:rwX`) and `setgid` permissions on shared directories (`/root/.cache` and `/root/Downloads`) once per boot (stamped at `/dev/.omalauncher-uid-fixed-v5`), leaving `/root/.ssh`, `/root/.gemini`, and root-only control sockets isolated.
3. **`alarm` (`uid=961`, `/home/alarm`, `terminal.user-mode = true`):** Optional unprivileged interactive user for phone and Sway terminals (`Super+Return` / `Alt+Return`) opened via `/usr/local/bin/oma-term`.
   * `uid=961` avoids collision with Android `AID_SYSTEM` (`uid=1000`).
   * Because Android `/data` is mounted `nosuid`, `/usr/bin/sudo` cannot elevate directly. Instead, `/usr/local/lib/oma-user/oma-elevated` listens on `/run/oma-elevate/sock` (`0660 root:wheel`, `SO_PEERCRED`-verified for `root`, `alarm`, and `builder`), relaying passwordless PTY and `SCM_RIGHTS` commands for `/usr/local/bin/sudo` (`oma-sudo`) and `android-su` (`yay` AUR builds run cleanly through it).

## Browser Sandboxing & Pacman Hook

* Because `$ROOTFS` is remounted `suid,dev` and `/dev/shm` is a `512m` `tmpfs` (at least 256 MiB), Chromium-family browsers running as non-root `oma` can use their SUID sandbox (`chrome-sandbox` / `vivaldi-sandbox`, `root:root 4755`) and Seccomp-BPF without passing `--no-sandbox` or `--disable-dev-shm-usage`.
* `enter_chroot.sh` ensures `4755 root:root` permissions across `/usr/lib/chromium/chrome-sandbox`, `/usr/lib/ungoogled-chromium/chrome-sandbox`, `/opt/brave.com/*/chrome-sandbox`, `/usr/lib/brave*/chrome-sandbox`, `/opt/vivaldi*/vivaldi-sandbox`, `/usr/lib/vivaldi*/vivaldi-sandbox`, and `/opt/google/chrome*/chrome-sandbox`.
* `/etc/pacman.d/hooks/90-oma-chrome-sandbox.hook` (`Type = Path`) automatically restores `root:root 4755` permissions whenever a Chromium-family package is installed or upgraded.

## Snapshots, Root Gestures & Host CLI

* **Linux Snapshots (`snapshots.*`):** Root-native snapshots stored by the launcher, triggered manually in **Settings › Linux** or automatically before `pacman` system updates (`snapshots.before-update`, pruned to `snapshots.keep`), with optional `/root` and `/home` backup (`snapshots.include-home`) and rollback.
* **Root Gestures & Window Limit:** KernelSU enables `sleep` (screen off while preserving fingerprint unlock), `screenshot`, `power-menu`, silent Android widget binding (`ACTION_APPWIDGET_BIND` without system confirmation prompts), drawer/recents long-press `force stop` and `freeze`, and `desktop.max-tasks` (`persist.wm.debug.desktop_max_task_limit`).
* **Host CLI (`omalauncher`):** Available in both modes for launcher state, notifications, files, and connected devices, plus KernelSU-only subcommands:
  * `omalauncher root [diag]` — report KernelSU root/chroot status and run chroot mount diagnostics.
  * `omalauncher install <apk>` / `omalauncher uninstall <pkg>` — install an APK or uninstall an Android package.
  * `omalauncher forcestop <pkg>` / `freeze <pkg>` / `unfreeze <pkg>` — stop, disable, or re-enable an Android package.
  * `omalauncher toggle <wifi|bluetooth|data|airplane|saver|nfc> [on|off]` — toggle device radios or battery saver.
  * `omalauncher desktop [start|stop|spotlight|status|scale <val>|max-tasks <n>|launch <pkg>]` — control desktop mode.

> **Safe self-update rule:** Never run `pm install -r` or `omalauncher forcestop` directly on `dev.omalauncher` from inside an active launcher terminal, and never pass `-g` to `pm install -r`. Use in-app **Settings › System updates** or a detached `nohup` host shell via `android-su`.
