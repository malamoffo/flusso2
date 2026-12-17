package com.flusso.app.ui.theme

import androidx.compose.ui.graphics.Color

object FlussoColors {
    // Base Surfaces & Section-Tinted Glass
    val PureBlack = Color(0xFF000000)
    val DeepNight = Color(0xFF0A0A10)
    val SavedBg = Color(0xFF140F06)
    val InboxBg = Color(0xFF081122)
    val RedditBg = Color(0xFF150A22)

    val CardGlass = Color(0x730F1B33)         // rgba(15, 27, 51, 0.45)
    val SavedCardGlass = Color(0x8C1F1709)    // warm amber card surface
    val InboxCardGlass = Color(0x8C101E3B)    // sapphire blue card surface
    val CardGlassBorder = Color(0x26FFFFFF)   // rgba(255, 255, 255, 0.15)

    val BarGlass = Color(0xEB0B162C)          // opaque sapphire-tinted glass fallback
    val BarGlassBorder = Color(0x29FFFFFF)    // crisp hairline border
    val SavedBarGlass = Color(0xEB201607)
    val SavedBarGlassScrolled = Color(0xF5191205)
    val SavedDrawerGlass = Color(0xF2181106)
    val SavedBarBorder = Color(0x40FBBF24)    // amber-400/25

    val InboxBarGlass = Color(0xEB0B162C)
    val InboxBarGlassScrolled = Color(0xF5091224)
    val InboxDrawerGlass = Color(0xF2091224)
    val InboxBarBorder = Color(0x4060A5FA)    // blue-400/25

    val RedditBarGlass = Color(0xEB1B0C2B)
    val RedditBarGlassScrolled = Color(0xF5140920)
    val RedditDrawerGlass = Color(0xF2150922)
    val RedditBarBorder = Color(0x40C084FC)   // purple-400/25

    val SettingsBarGlass = Color(0xF2111532)
    val SettingsBarBorder = Color(0x40818CF8) // indigo-400/25

    val DialogGlass = Color(0xE60B1324)
    val PillSurface = Color(0x1AFFFFFF)       // bg-white/10

    // Text
    val TextPrimary = Color(0xFFF3F4F6)       // gray-100
    val TextSecondary = Color(0xFF9CA3AF)     // gray-400
    val TextMuted = Color(0xFF6B7280)         // gray-500

    // Section Accents
    val SavedAmber = Color(0xFFEAB308)        // yellow-500
    val SavedAmberWarm = Color(0xFFF59E0B)    // amber-500
    val SavedAmberDeep = Color(0xFFD97706)    // amber-600
    val SavedOrange = Color(0xFFF97316)       // orange-500

    val InboxBlue = Color(0xFF3B82F6)         // blue-500
    val InboxBlueLight = Color(0xFF60A5FA)    // blue-400
    val InboxBlueDeep = Color(0xFF2563EB)     // blue-600
    val InboxIndigo = Color(0xFF4F46E5)       // indigo-600
    val InboxIndigoLight = Color(0xFF818CF8)  // indigo-400
    val InboxCyan = Color(0xFF22D3EE)         // cyan-400

    val RedditPurple = Color(0xFFA855F7)      // purple-500
    val RedditPurpleLight = Color(0xFFC084FC) // purple-400
    val RedditPurpleDeep = Color(0xFF9333EA)  // purple-600
    val RedditFuchsia = Color(0xFFC026D3)     // fuchsia-600
    val RedditFlame = Color(0xFFF97316)       // orange-500

    // States
    val ErrorRed = Color(0xFFF87171)          // red-400
    val ErrorRedBg = Color(0xE6450A0A)        // red-950/90
    val ErrorRedBorder = Color(0x99EF4444)    // red-500/60
    val FabDark = Color(0xFF1F2937)           // gray-800
}
