package com.done.app.ui

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import java.util.prefs.Preferences

object ThemeState {
    private val prefs = Preferences.userRoot().node("com/done/todomgr/theme")
    var isDark by mutableStateOf(prefs.getBoolean("is_dark", true))
        private set

    fun set(dark: Boolean) {
        isDark = dark
        prefs.putBoolean("is_dark", dark)
    }
}

object AppColors {
    private val d get() = ThemeState.isDark

    // ── 배경 계층
    val bg              get() = if (d) Color(0xFF1C1C28) else Color(0xFFF2F2F7)
    val surface         get() = if (d) Color(0xFF252535) else Color(0xFFFFFFFF)
    val surfaceHover    get() = if (d) Color(0xFF2E2E42) else Color(0xFFE8E8EE)
    val surfaceElevated get() = if (d) Color(0xFF2A2A3D) else Color(0xFFF0F0F8)

    // ── 사이드바
    val sidebarBg  get() = if (d) Color(0xFF16161F) else Color(0xFFE4E4EC)
    val selectedBg get() = if (d) Color(0xFF2D2D4A) else Color(0xFFDDE5F5)

    // ── 구분선
    val border  get() = if (d) Color(0xFF2E2E42) else Color(0xFFDDDDE8)
    val divider get() = if (d) Color(0xFF252535) else Color(0xFFEEEEF5)

    // ── 브랜드
    val primary      get() = Color(0xFF4A90E2)
    val primaryLight get() = if (d) Color(0xFF1E2D45) else Color(0xFFE8F0FB)
    val primaryMid   get() = if (d) Color(0xFF2A3D5A) else Color(0xFFCFDFF8)

    // ── 카테고리 컬러 도트 팔레트
    val catColors = listOf(
        Color(0xFF4A90E2), Color(0xFF7B68EE), Color(0xFF2ECC71),
        Color(0xFFE67E22), Color(0xFFE74C3C), Color(0xFF1ABC9C),
        Color(0xFFF39C12), Color(0xFF9B59B6),
    )

    // ── 시맨틱
    val accent       get() = Color(0xFF2ECC71)
    val accentLight  get() = if (d) Color(0xFF1A2E22) else Color(0xFFDFFAEB)
    val danger       get() = Color(0xFFE74C3C)
    val scrollbarThumb get() = if (d) Color(0xFF5A5A7A) else Color(0xFFB0B0C0)
    val dangerLight  get() = if (d) Color(0xFF2E1A1A) else Color(0xFFFFE0E0)
    val warning      get() = Color(0xFFF39C12)
    val warningLight get() = if (d) Color(0xFF2E2210) else Color(0xFFFFF3E0)

    // ── 텍스트
    val textPrimary   get() = if (d) Color(0xFFEEEEF5) else Color(0xFF1C1C28)
    val textSecondary get() = if (d) Color(0xFFAAAACC) else Color(0xFF666688)
    val textHint      get() = if (d) Color(0xFF7777AA) else Color(0xFF9999BB)
    val textDone      get() = if (d) Color(0xFF666680) else Color(0xFFAAAAAA)

    // ── 마감일 태그
    val dueBg        get() = if (d) Color(0xFF1E3A5F) else Color(0xFFE8F0FB)
    val dueText      get() = if (d) Color(0xFF6AADFF) else Color(0xFF4A90E2)
    val dueTodayBg   get() = if (d) Color(0xFF1E3A5F) else Color(0xFFE8F0FB)
    val dueTodayText get() = if (d) Color(0xFF4A90E2) else Color(0xFF4A90E2)
    val overdueBg    get() = if (d) Color(0xFF3A1A1A) else Color(0xFFFFE8E8)
    val overdueText  get() = if (d) Color(0xFFFF6B6B) else Color(0xFFCC3333)

    // ── 별표
    val star get() = Color(0xFFF5A623)
}

object AppType {
    val title   get() = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp, color = AppColors.textPrimary)
    val body    get() = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Normal,
        color = AppColors.textPrimary, letterSpacing = (-0.1).sp)
    val caption get() = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Normal,
        color = AppColors.textSecondary)
    val label   get() = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp, color = AppColors.textHint)
    val badge   get() = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Medium,
        color = AppColors.textSecondary)
    val heading get() = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold,
        color = AppColors.textPrimary, letterSpacing = (-0.5).sp)
}

val AppColorScheme get() = if (ThemeState.isDark)
    darkColorScheme(
        primary        = AppColors.primary,
        secondary      = AppColors.accent,
        background     = AppColors.bg,
        surface        = AppColors.surface,
        onBackground   = AppColors.textPrimary,
        onSurface      = AppColors.textPrimary,
        outline        = AppColors.border,
        surfaceVariant = AppColors.surfaceElevated,
    )
else
    lightColorScheme(
        primary        = AppColors.primary,
        secondary      = AppColors.accent,
        background     = AppColors.bg,
        surface        = AppColors.surface,
        onBackground   = AppColors.textPrimary,
        onSurface      = AppColors.textPrimary,
        outline        = AppColors.border,
        surfaceVariant = AppColors.surfaceElevated,
    )
