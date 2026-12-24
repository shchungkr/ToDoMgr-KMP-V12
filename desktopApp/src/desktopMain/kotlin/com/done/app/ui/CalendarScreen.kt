package com.done.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import com.done.app.viewmodel.HomeViewModel
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

@Composable
fun CalendarScreen(vm: HomeViewModel, onDateSelected: (String) -> Unit) {
    val tasks      by vm.tasks.collectAsState()
    val checklists by vm.checklists.collectAsState()
    val ddays      by vm.ddays.collectAsState()
    var currentMonth by remember { mutableStateOf(YearMonth.now()) }
    val filterDate by vm.filterDate.collectAsState()

    val countMap = remember(tasks, checklists, ddays, currentMonth) {
        val map = mutableMapOf<LocalDate, Int>()
        val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        tasks.forEach { t ->
            t.dueDate?.let { d -> runCatching { LocalDate.parse(d, fmt) }.getOrNull()
                ?.let { map[it] = (map[it] ?: 0) + 1 } }
            // startDate가 dueDate와 다르면 시작일에도 카운트
            t.startDate?.let { s -> if (s != t.dueDate) runCatching { LocalDate.parse(s, fmt) }.getOrNull()
                ?.let { map[it] = (map[it] ?: 0) + 1 } }
        }
        checklists.forEach { c ->
            c.dueDate?.let { d -> runCatching { LocalDate.parse(d, fmt) }.getOrNull()
                ?.let { map[it] = (map[it] ?: 0) + 1 } }
            c.startDate?.let { s -> if (s != c.dueDate) runCatching { LocalDate.parse(s, fmt) }.getOrNull()
                ?.let { map[it] = (map[it] ?: 0) + 1 } }
        }
        // D-Day도 해당 날짜 카운트에 포함
        ddays.forEach { d ->
            runCatching { LocalDate.parse(if (d.isEvent) d.dispStart else d.dday, fmt) }.getOrNull()
                ?.let { map[it] = (map[it] ?: 0) + 1 }
        }
        map
    }

    val selectedDate = filterDate?.let {
        runCatching { LocalDate.parse(it, DateTimeFormatter.ofPattern("yyyy-MM-dd")) }.getOrNull()
    }

    Column(modifier = Modifier.fillMaxSize().background(AppColors.bg)
        .verticalScroll(rememberScrollState()).padding(20.dp)) {

        // 월 네비게이션
        Row(verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
            IconButton(onClick = { currentMonth = currentMonth.minusMonths(1) }, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.ChevronLeft, "이전", tint = AppColors.primary)
            }
            Text(currentMonth.format(DateTimeFormatter.ofPattern("yyyy년 M월")),
                style = AppType.title, color = AppColors.textPrimary,
                modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
            IconButton(onClick = { currentMonth = currentMonth.plusMonths(1) }, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.ChevronRight, "다음", tint = AppColors.primary)
            }
        }

        // 선택 필터 상태 배너
        if (selectedDate != null) {
            Row(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                .background(AppColors.primaryLight, RoundedCornerShape(6.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("${selectedDate.monthValue}월 ${selectedDate.dayOfMonth}일(${com.done.app.util.DateUtil.koDow(selectedDate)}) 필터 중",
                    style = AppType.caption, color = AppColors.primary, modifier = Modifier.weight(1f))
                TextButton(onClick = { vm.clearFilterDate() },
                    contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text("해제", style = AppType.caption, color = AppColors.primary)
                }
            }
        }

        // 요일 헤더
        Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
            listOf("일","월","화","수","목","금","토").forEachIndexed { idx, day ->
                val color = when(idx) { 0 -> AppColors.danger; 6 -> AppColors.primary; else -> AppColors.textSecondary }
                Text(day, modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center, style = AppType.label, color = color)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(AppColors.divider))
        Spacer(Modifier.height(4.dp))

        val today = LocalDate.now()
        val firstDay = currentMonth.atDay(1)
        val startOffset = firstDay.dayOfWeek.value % 7
        val cells = mutableListOf<LocalDate?>()
        repeat(startOffset) { cells.add(null) }
        for (d in 1..currentMonth.lengthOfMonth()) cells.add(currentMonth.atDay(d))
        while (cells.size % 7 != 0) cells.add(null)

        cells.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                week.forEachIndexed { idx, date ->
                    Box(modifier = Modifier.weight(1f).aspectRatio(1.4f),
                        contentAlignment = Alignment.TopCenter) {
                        if (date != null) {
                            val count = countMap[date] ?: 0
                            val isToday = date == today
                            val isSelected = date == selectedDate
                            val hasItems = count > 0
                            val dayColor = when {
                                isToday || isSelected -> Color.White
                                idx == 0 -> AppColors.danger
                                idx == 6 -> AppColors.primary
                                else -> AppColors.textPrimary
                            }
                            val bgColor = when {
                                isSelected -> AppColors.accent
                                isToday    -> AppColors.primary
                                hasItems   -> AppColors.primaryLight
                                else       -> Color.Transparent
                            }

                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.fillMaxWidth()
                                    .background(bgColor, RoundedCornerShape(6.dp))
                                    .clickable(enabled = hasItems) {
                                        val dateStr = date.format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))
                                        if (isSelected) vm.clearFilterDate()
                                        else {
                                            vm.deactivateMemoMenu()
                                            vm.deactivateCategoryUnassigned()
                                            vm.setCategory(null)
                                            vm.setTab(com.done.app.viewmodel.HomeTab.ALL)
                                            vm.setTodayMenu(false)
                                            vm.setFilterDate(dateStr)
                                            onDateSelected(dateStr)
                                        }
                                    }
                                    .padding(vertical = 4.dp)
                            ) {
                                Text(date.dayOfMonth.toString(), style = AppType.body, color = dayColor,
                                    fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Normal)
                                if (count > 0) {
                                    Text(count.toString(), style = AppType.badge,
                                        color = if (isToday || isSelected) Color.White else AppColors.primary)
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Text("※ 할일/체크리스트가 있는 날짜를 클릭하면 목록을 필터링합니다",
            style = AppType.caption, color = AppColors.textHint)
    }
}
