package com.vasmarfas.networkhelm.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb

// Kotlin/JS 2.5.0 moves the loop exit in the HCT solver past the array lookup
fun materialPalette(accent: Color, dark: Boolean): Palette = when (accent.toArgb().toUInt()) {
    0xFF14202Bu -> if (dark) {
        tones(
            true,
            0xFF161A1F, 0xFF0C0E12, 0xFF101418, 0xFF43484F, 0xFFE0E6EE,
            0xFFA6ABB4, 0xFF70767D, 0xFFABCAE9, 0xFF24435D, 0xFF2E3D4B,
            0xFF20262D, 0xFFFF9993, 0xFF1B2025, 0xFFF8F9FE, 0xFF535559,
        )
    } else {
        tones(
            false,
            0xFFEAEEF5, 0xFFF8F9FE, 0xFFF1F4F9, 0xFFADB2BB, 0xFF2D333A,
            0xFF5A6067, 0xFF757B83, 0xFF386386, 0xFFF6F9FF, 0xFFD5E4F6,
            0xFFDDE3EB, 0xFFA83836, 0xFFE4E8F0, 0xFF0C0E12, 0xFF9B9DA1,
        )
    }
    0xFF006A6Au -> if (dark) {
        tones(
            true,
            0xFF131B1B, 0xFF0A0F0F, 0xFF0E1514, 0xFF3F4A4A, 0xFFDCE8E7,
            0xFFA2ADAD, 0xFF6D7877, 0xFF9BD0CF, 0xFF0C4848, 0xFF27403F,
            0xFF1D2827, 0xFFFF9993, 0xFF192121, 0xFFF6FAF9, 0xFF515656,
        )
    } else {
        tones(
            false,
            0xFFE7F0EF, 0xFFF6FAF9, 0xFFEEF5F4, 0xFFA9B4B3, 0xFF2A3434,
            0xFF566161, 0xFF727D7C, 0xFF1B6969, 0xFFE0FFFE, 0xFFCCE8E7,
            0xFFD9E5E4, 0xFFA83836, 0xFFE1EAE9, 0xFF0A0F0F, 0xFF999E9D,
        )
    }
    0xFF386A20u -> if (dark) {
        tones(
            true,
            0xFF171B14, 0xFF0C0F0A, 0xFF11140E, 0xFF444A3F, 0xFFE2E7D9,
            0xFFA7ADA0, 0xFF72776B, 0xFFB3CFA1, 0xFF304624, 0xFF333F2B,
            0xFF22271E, 0xFFFF9B82, 0xFF1C2119, 0xFFF9FAF1, 0xFF53564F,
        )
    } else {
        tones(
            false,
            0xFFECEFE3, 0xFFF9FAF1, 0xFFF2F5EA, 0xFFAEB4A6, 0xFF2F342A,
            0xFF5B6155, 0xFF777D70, 0xFF486738, 0xFFECFFDC, 0xFFD8E7CB,
            0xFFDFE4D6, 0xFFA73B21, 0xFFE6EADD, 0xFF0C0F0A, 0xFF9C9E96,
        )
    }
    0xFF6D5E00u -> if (dark) {
        tones(
            true,
            0xFF1C1A10, 0xFF100E08, 0xFF15130B, 0xFF4C4839, 0xFFECE5D1,
            0xFFB1AB99, 0xFF7A7565, 0xFFD5C789, 0xFF494010, 0xFF413B20,
            0xFF292619, 0xFFFF9B82, 0xFF222015, 0xFFFFF9ED, 0xFF58554C,
        )
    } else {
        tones(
            false,
            0xFFF4EDDD, 0xFFFFF9ED, 0xFFFAF3E4, 0xFFB8B29F, 0xFF363225,
            0xFF635F50, 0xFF807B6A, 0xFF6C5F1D, 0xFFFFF8EA, 0xFFEDE2BC,
            0xFFE9E2CE, 0xFFA73B21, 0xFFEFE8D6, 0xFF100E08, 0xFFA19C92,
        )
    }
    0xFF8B5000u -> if (dark) {
        tones(
            true,
            0xFF201811, 0xFF130D08, 0xFF19120C, 0xFF52463A, 0xFFF6E2D2,
            0xFFBAA89A, 0xFF827366, 0xFFF0BD8D, 0xFF5A3914, 0xFF4D3722,
            0xFF2E241A, 0xFFFF9B82, 0xFF271E16, 0xFFFFF8F5, 0xFF5C534D,
        )
    } else {
        tones(
            false,
            0xFFFCEBDE, 0xFFFFF8F5, 0xFFFFF1E7, 0xFFC1AFA0, 0xFF3C3026,
            0xFF6B5C50, 0xFF87786B, 0xFF835523, 0xFFFFF7F4, 0xFFFFDCBE,
            0xFFF3DFD0, 0xFFA73B21, 0xFFF7E5D7, 0xFF130D08, 0xFFA69B93,
        )
    }
    0xFFB3261Eu -> if (dark) {
        tones(
            true,
            0xFF221716, 0xFF130D0C, 0xFF1A1110, 0xFF554442, 0xFFF9E0DC,
            0xFFBCA6A3, 0xFF84716E, 0xFFF9B6AD, 0xFF61332E, 0xFF513430,
            0xFF302220, 0xFFFF97A3, 0xFF291D1B, 0xFFFFF8F7, 0xFF5D5351,
        )
    } else {
        tones(
            false,
            0xFFFEE9E6, 0xFFFFF8F7, 0xFFFFF0EE, 0xFFC3ADAA, 0xFF3E2F2D,
            0xFF6D5B58, 0xFF8A7673, 0xFF8C4E46, 0xFFFFF7F6, 0xFFFFDAD5,
            0xFFF6DDDA, 0xFFA8364B, 0xFFFAE3E0, 0xFF130D0C, 0xFFA79A98,
        )
    }
    0xFF7B4E7Fu -> if (dark) {
        tones(
            true,
            0xFF1E181D, 0xFF110D11, 0xFF171217, 0xFF4E454D, 0xFFF0E1EC,
            0xFFB4A7B1, 0xFF7D727B, 0xFFE1BAE0, 0xFF533655, 0xFF473647,
            0xFF2B232B, 0xFFFF97A3, 0xFF241D24, 0xFFFFF7FA, 0xFF595358,
        )
    } else {
        tones(
            false,
            0xFFF7EAF3, 0xFFFFF7FA, 0xFFFCF0F8, 0xFFBBAEB8, 0xFF383038,
            0xFF665C65, 0xFF837781, 0xFF79517C, 0xFFFFF7FA, 0xFFF4DBF1,
            0xFFEDDEE9, 0xFFA8364B, 0xFFF2E4EE, 0xFF110D11, 0xFFA39BA0,
        )
    }
    0xFF6750A4u -> if (dark) {
        tones(
            true,
            0xFF1B181F, 0xFF0F0D12, 0xFF141218, 0xFF4A4650, 0xFFEAE3EF,
            0xFFAEA9B4, 0xFF78737E, 0xFFCDC0EC, 0xFF443A5F, 0xFF3E384C,
            0xFF27242D, 0xFFFF97A3, 0xFF211E26, 0xFFFDF7FE, 0xFF575459,
        )
    } else {
        tones(
            false,
            0xFFF2ECF5, 0xFFFDF7FE, 0xFFF8F1FA, 0xFFB5B0BB, 0xFF34313A,
            0xFF615D68, 0xFF7D7983, 0xFF655789, 0xFFFDF7FF, 0xFFE8DEF8,
            0xFFE7E0EC, 0xFFA8364B, 0xFFECE6F0, 0xFF0F0D12, 0xFFA09BA1,
        )
    }
    else -> tonalPalette(accent, dark)
}

private fun tones(
    dark: Boolean,
    workspace: Long, surface: Long, raised: Long, line: Long, text: Long,
    muted: Long, faint: Long, accent: Long, onAccent: Long, selection: Long,
    badge: Long, danger: Long, inactiveTitle: Long, inverse: Long, onInverse: Long,
) = Palette(
    workspace = Color(workspace),
    surface = Color(surface),
    raised = Color(raised),
    line = Color(line),
    text = Color(text),
    muted = Color(muted),
    faint = Color(faint),
    accent = Color(accent),
    onAccent = Color(onAccent),
    selection = Color(selection),
    badge = Color(badge),
    danger = Color(danger),
    success = if (dark) Color(0xFF9CD67D) else Color(0xFF386A20),
    warning = if (dark) Color(0xFFF8BD49) else Color(0xFF7D5700),
    title = Color(selection),
    grid = Color(badge),
    inactiveTitle = Color(inactiveTitle),
    container = Color(workspace),
    inverse = Color(inverse),
    onInverse = Color(onInverse),
)
