# Device Tiers, Linux GPU Acceleration & Browsers

## Compatibility Matrix

| Hardware / Mode | Detection Signal | Graphics Stack | Notes |
|---|---|---|---|
| **Unrooted PRoot (Any ARM64)** | `OMALAUNCHER_ROOT` unset | `llvmpipe` (`lvp_icd.json`, `LIBGL_ALWAYS_SOFTWARE=1`) | Sway uses `pixman`; Wayland GUI apps and browsers work in software mode with `--no-sandbox`. |
| **Pixel Tensor G2–G4 (Mali CSF)** | `/dev/mali0` + CSF sysfs (`csg_scheduling_period` / `firmware_config` / `mcu_shader_pwroff_timeout` / `Mali-G710`/`G715`) + PanVK ICD | PanVK (`panfrost_icd.aarch64.json`) + `MESA_VK_WSI_DEBUG=sw` + patched Zink (`mesa-zink`) | Enables `PANVK_KBASE_TILER_IR=0` and `PANVK_KBASE_HEAP_CHUNKS=10,400`. Verified on Pixel 8 Pro (Mali-G715). |
| **Pixel Tensor G1 / Other Mali (JM)** | `/dev/mali0` without CSF sysfs + PanVK ICD | PanVK (`panfrost_icd.aarch64.json`) + `MESA_VK_WSI_DEBUG=sw` + Zink | CSF-specific `PANVK_KBASE_*` variables are omitted automatically. Falls back to software if no PanVK ICD is installed. |
| **Adreno (Snapdragon)** | `/dev/kgsl-3d0`, no `/dev/mali0` | Software (`llvmpipe`) by default; optional Turnip (`freedreno_icd.aarch64.json`) or Vulkan override | Never exports Mali or `PANVK_KBASE_*` variables. Supports Adreno 6xx+ Turnip in app GPU settings or via custom ICD override. |
| **Other GPUs (PowerVR, etc.)** | Neither `/dev/mali0` nor supported KGSL | Software (`llvmpipe`) by default; supports Vulkan override | Never exports Mali/PanVK variables. |

## Boot-Time GPU Probing & Private Device Nodes

1. **Private `/dev` nodes:** In KernelSU chroot mode (`enter_chroot.sh`), Android host `/dev` is not exposed globally. Instead, a private `tmpfs` `/dev` is mounted inside the rootfs, and `ensure_gpu_dev_nodes` refreshes `/dev/mali0`, `/dev/kgsl-3d0`, and `/dev/dma_heap/*` against the live host nodes' current `major:minor` numbers on every chroot start.
   * Private `$ROOTFS/dev/mali0`, `$ROOTFS/dev/kgsl-3d0`, and `$ROOTFS/dev/dma_heap/{system,system-uncached}` receive `0666` permissions so unprivileged `oma` processes can allocate PanVK `HOST_COHERENT` buffers cleanly.
   * Host Android `/dev/dma_heap/*` nodes remain untouched at `0444`.
2. **Environment resolution (`resolve_graphics_env`):** At every chroot invocation, `enter_chroot.sh` selects the graphics environment in this order:
   1. Valid local Vulkan ICD override (`/usr/local/share/omalauncher/vulkan-override/icd.json`, unless `OMA_VK_OVERRIDE=0`).
   2. Explicit software mode (`LIBGL_ALWAYS_SOFTWARE=1` requested by app GPU settings).
   3. Mali PanVK auto-detection (`/dev/mali0` present and readable `/usr/local/share/vulkan/icd.d/panfrost_icd.aarch64.json`), adding `PANVK_KBASE_*` only when CSF sysfs/GPU info is detected.
   4. Adreno Turnip (`/dev/kgsl-3d0` present and `freedreno_icd.aarch64.json` active).
   5. Safe `llvmpipe` software fallback (`LIBGL_ALWAYS_SOFTWARE=1`, `VK_ICD_FILENAMES=/usr/share/vulkan/icd.d/lvp_icd.json`, `VK_DRIVER_FILES=/usr/share/vulkan/icd.d/lvp_icd.json`).

## Opt-In Local Vulkan ICD Override

To test a custom Vulkan driver (such as a newer Turnip or PanVK build) without rebuilding the APK:

1. Place the AArch64 shared object (`.so`) and manifest at `/usr/local/share/omalauncher/vulkan-override/icd.json`:
   ```json
   {
     "file_format_version": "1.0.0",
     "ICD": {
       "library_path": "/usr/local/share/omalauncher/vulkan-override/libvulkan_custom.so",
       "api_version": "1.4.0"
     }
   }
   ```
2. `validate_vulkan_override` verifies before applying the override:
   * `OMA_VK_OVERRIDE` is not `"0"`.
   * `/usr/local/share/omalauncher/vulkan-override/icd.json` is readable, starts/ends with balanced `{}` braces, and defines `"ICD"` with a `"library_path"` value containing no whitespace or `..` path traversal.
   * The target `.so` exists, is readable, and begins with a valid 64-bit little-endian AArch64 ELF `ET_DYN` shared object header (`7f 45 4c 46 02 01 ... 03 00 b7 00`).
3. If the override is missing, unreadable, malformed, or points to an invalid/wrong-architecture binary, `enter_chroot.sh` ignores it silently and falls back to the auto-detected driver or `llvmpipe`.

## Browsers

### Chromium-Family Wrapper (`oma-chromium`)

`/usr/local/bin/oma-chromium` wraps Chromium-family browsers (`chromium`, `ungoogled-chromium`, `brave`, `brave-beta`, `brave-nightly`, `brave-origin`, `brave-origin-nightly`, `vivaldi`, `vivaldi-snapshot`, `google-chrome`) or an explicit binary path passed as the first argument (`oma-chromium brave-origin-nightly`).

* Automatically drops root callers to `oma` (`0700 /run/user/<uid>` with Wayland/Pulse/D-Bus symlinks) under KernelSU.
* Reads `<XDG_CONFIG_HOME>/oma-chromium-flags.conf`, `<XDG_CONFIG_HOME>/<browser>-flags.conf`, and `OMA_CHROMIUM_FLAGS` / browser-specific `*_FLAGS` / `FLAG` using `shlex`.
* Preserves `--user-data-dir` and `CHROME_USER_DATA_DIR`.
* Enables SUID `chrome-sandbox` / `vivaldi-sandbox` automatically in non-root KernelSU sessions when the binary's sandbox helper is `root:root 4755` on a `suid` mount; adds `--no-sandbox` only when requested or in PRoot/`nosuid`.
* Omits `--disable-dev-shm-usage` automatically when `/dev/shm` is a writable `tmpfs` with at least 256 MiB capacity.
* Omits `--disable-gpu-sandbox` in software `--disable-gpu` mode when SUID sandboxing is active, and keeps it in `--gpu` / `--gpu-full` modes unless overridden.

| Flag / Environment Variable | Purpose |
|---|---|
| `oma-chromium <browser\|/path>` | Target a specific Chromium-family browser or binary (`--` ends wrapper switch parsing) |
| `--software` (default) | Launch with `--disable-gpu` (safe across Phone display and HDMI) |
| `--gpu` or `OMA_CHROMIUM_GPU=1` | Enable ANGLE-Vulkan (`--use-gl=angle --use-angle=vulkan --disable-gpu-compositing`) |
| `--gpu-full` | Enable full ANGLE-Vulkan GPU compositing |
| `OMA_CHROMIUM_NO_SANDBOX=1` | Force `--no-sandbox` |
| `OMA_CHROMIUM_GPU_SANDBOX=1` | Keep GPU sandbox enabled when testing `--gpu` / `--gpu-full` |
| `OMA_CHROMIUM_BIN` / `OMA_CHROMIUM_BROWSER` | Select default browser binary or name when omitted from argv |
| `OMA_CHROMIUM_NO_DROP=1` | Skip root-to-`oma` UID drop under KernelSU |

### Gecko Browsers (`firefox`, `zen`, `librewolf`)

* `MOZ_ENABLE_WAYLAND=1` is exported in [Proot.kt](file:///root/omalauncher/app/src/main/kotlin/dev/omalauncher/linux/Proot.kt), [enter_chroot.sh](file:///root/omalauncher/app/src/main/assets/enter_chroot.sh), `/usr/local/bin/oma-launch`, and Sway (`omarchy-desktop`), so Firefox, Zen Browser, and LibreWolf launch natively on Wayland without a custom wrapper.
* In default software mode (`LIBGL_ALWAYS_SOFTWARE=1`), Gecko runs with Software WebRender. When GPU acceleration is active (`panvk` or Turnip + `mesa-zink`), OpenGL/EGL routes through Zink (`GALLIUM_DRIVER=zink`).

## Contributor Bring-Up for Non-Pixel Devices

To add native GPU support for another ARM64 SoC or fork:

1. **Test quickly via override:** Drop your Vulkan ICD and manifest under `/usr/local/share/omalauncher/vulkan-override/icd.json` inside the guest rootfs and verify `vulkaninfo --summary` as both `root` and `oma`.
2. **Add device-node provisioning:** Extend `ensure_gpu_dev_nodes` in [enter_chroot.sh](file:///root/omalauncher/app/src/main/assets/enter_chroot.sh) if your kernel driver exposes additional character nodes or `dma_heap` heaps alongside `/dev/kgsl-3d0` or `/dev/mali0`.
3. **Wire Kotlin GPU download/probe (optional):** Add or update entries in [GpuDrivers.kt](file:///root/omalauncher/app/src/main/kotlin/dev/omalauncher/linux/GpuDrivers.kt) and [Gpu.kt](file:///root/omalauncher/app/src/main/kotlin/dev/omalauncher/linux/Gpu.kt), and extend unit tests in [ChrootGpuEnvTest.kt](file:///root/omalauncher/app/src/test/kotlin/dev/omalauncher/linux/ChrootGpuEnvTest.kt) and [GpuTest.kt](file:///root/omalauncher/app/src/test/kotlin/dev/omalauncher/linux/GpuTest.kt).
