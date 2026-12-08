package dev.omalauncher.theme

import java.io.File

object DesktopTheme {
    fun write(
        themeDir: File,
        colors: Map<String, String>,
    ) {
        File(themeDir, "sway.colors").writeText(swayColors(colors))
        File(themeDir, "waybar.css").writeText(waybarCss(colors))
        File(themeDir, "fuzzel.ini").writeText(fuzzelIni(colors))
        File(themeDir, "mako.ini").writeText(makoIni(colors))
    }

    fun swayColors(colors: Map<String, String>): String {
        val bg = pick(colors, "background", "#111c18")
        val bgDark = pick(colors, "darker_background", pick(colors, "dark_background", bg))
        val bgLight = pick(colors, "lighter_background", pick(colors, "selection", bg))
        val fg = pick(colors, "foreground", "#d6d5bc")
        val fgMuted = pick(colors, "dark_foreground", pick(colors, "muted", fg))
        val muted = pick(colors, "muted", "#53685b")
        val accent = pick(colors, "accent", pick(colors, "blue", "#509475"))
        val red = pick(colors, "red", "#ff5345")
        return """
            output * bg $bg solid_color
            client.focused          $accent $bg $fg $accent $accent
            client.focused_inactive $muted $bg $fgMuted $muted $muted
            client.unfocused        $bgLight $bgDark $muted $bgLight $bgLight
            client.urgent           $red $bg $fg $red $red
        """.trimIndent() + "\n"
    }

    fun waybarCss(colors: Map<String, String>): String {
        val bg = pick(colors, "background", "#111c18")
        val bgLight = pick(colors, "lighter_background", pick(colors, "selection", "#23372b"))
        val fg = pick(colors, "foreground", "#d6d5bc")
        val muted = pick(colors, "muted", "#53685b")
        val accent = pick(colors, "accent", pick(colors, "blue", "#509475"))
        val red = pick(colors, "red", "#ff5345")
        val green = pick(colors, "green", "#549e6a")
        return """
            @define-color bg $bg;
            @define-color bg_alt $bgLight;
            @define-color fg $fg;
            @define-color muted $muted;
            @define-color accent $accent;
            @define-color red $red;
            @define-color green $green;

            * {
              border: none;
              border-radius: 0;
              font-family: "JetBrainsMono Nerd Font", "JetBrains Mono", monospace;
              font-size: 13px;
              min-height: 0;
            }

            window#waybar {
              background-color: @bg;
              color: @fg;
              border-bottom: 1px solid @bg_alt;
            }

            #custom-omarchy {
              color: @accent;
              padding: 0 12px;
              font-size: 15px;
            }

            #workspaces button {
              padding: 0 9px;
              color: @muted;
              background: transparent;
            }

            #workspaces button.focused {
              color: @bg;
              background-color: @accent;
              font-weight: bold;
            }

            #workspaces button.urgent {
              color: @bg;
              background-color: @red;
            }

            #mode {
              color: @bg;
              background-color: @accent;
              padding: 0 8px;
              margin-left: 6px;
            }

            #clock {
              color: @fg;
              font-weight: bold;
              padding: 0 10px;
            }

            #cpu, #memory, #battery {
              color: @fg;
              padding: 0 8px;
            }

            #battery.charging {
              color: @green;
            }

            #battery.critical:not(.charging) {
              color: @red;
            }

            #custom-exit {
              color: @muted;
              padding: 0 12px;
            }

            #custom-exit:hover {
              color: @red;
            }
        """.trimIndent() + "\n"
    }

    fun fuzzelIni(colors: Map<String, String>): String {
        val bg = bare(pick(colors, "background", "#111c18"))
        val sel = bare(pick(colors, "selection", pick(colors, "lighter_background", "#23372b")))
        val fg = bare(pick(colors, "foreground", "#d6d5bc"))
        val bright = bare(pick(colors, "bright_foreground", fg))
        val accent = bare(pick(colors, "accent", pick(colors, "blue", "#509475")))
        return """
            [main]
            terminal=foot -e
            launch-prefix=/usr/local/bin/oma-launch
            font=JetBrainsMono Nerd Font:size=13
            prompt="❯ "
            width=44
            lines=12
            horizontal-pad=16
            vertical-pad=12
            inner-pad=8
            icons-enabled=yes

            [colors]
            background=${bg}f2
            text=${fg}ff
            match=${accent}ff
            selection=${sel}ff
            selection-text=${bright}ff
            selection-match=${accent}ff
            border=${accent}ff

            [border]
            width=2
            radius=0
        """.trimIndent() + "\n"
    }

    fun makoIni(colors: Map<String, String>): String {
        val bg = pick(colors, "background", "#111c18")
        val fg = pick(colors, "foreground", "#d6d5bc")
        val accent = pick(colors, "accent", pick(colors, "blue", "#509475"))
        return """
            font=JetBrainsMono Nerd Font 11
            background-color=${bg}ee
            text-color=$fg
            border-color=$accent
            border-size=2
            border-radius=0
            padding=10
            margin=12
            default-timeout=5000
        """.trimIndent() + "\n"
    }

    private fun pick(
        colors: Map<String, String>,
        key: String,
        fallback: String,
    ): String {
        val raw = colors[key]?.trim()?.takeIf { it.isNotEmpty() } ?: return fallback
        return if (raw.startsWith("#")) raw else "#$raw"
    }

    private fun bare(hex: String): String = hex.removePrefix("#").take(6).padEnd(6, '0')
}
