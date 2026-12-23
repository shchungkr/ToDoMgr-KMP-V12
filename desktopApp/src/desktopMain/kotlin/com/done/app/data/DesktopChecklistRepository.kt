package com.done.app.data

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import com.done.app.db.AppDatabase
import com.done.app.model.ChecklistItemModel
import com.done.app.model.ChecklistModel
import com.done.app.model.RepeatType
import com.done.app.repository.ChecklistRepository
import com.done.app.util.DateUtil
import com.done.app.util.RepeatSettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class DesktopChecklistRepository(
    private val db: AppDatabase,
    private val repeatSettings: RepeatSettingsStore? = null
) : ChecklistRepository {

    // ── 매핑 헬퍼
    private fun mapCl(id: Long, title: String, note: String, dueDate: String?, category: String?,
                      repeat: String, isDone: Long, createdAt: Long, repeatGroupId: Long?,
                      updatedAt: Long = 0L, completedAt: Long? = null, startDate: String? = null,
                      isLocked: Long = 0L, repeatNextWeek: Long = 0L, dueTime: String? = null, showInCalendar: Long = 0L) =
        ChecklistModel(id = id, title = title, note = note, dueDate = dueDate, category = category,
            repeat = runCatching { RepeatType.valueOf(repeat) }.getOrDefault(RepeatType.NONE),
            isDone = isDone != 0L, createdAt = createdAt, repeatGroupId = repeatGroupId,
            updatedAt = updatedAt, completedAt = completedAt, startDate = startDate,
            isLocked = isLocked != 0L, repeatNextWeek = repeatNextWeek != 0L, dueTime = dueTime,
            showInCalendar = showInCalendar != 0L)

    private fun mapItem(id: Long, checklistId: Long, title: String, isDone: Long, itemOrder: Long, memo: String?) =
        ChecklistItemModel(id = id, checklistId = checklistId, title = title,
            isDone = isDone != 0L, order = itemOrder.toInt(), memo = memo)

    // ── 기본 CRUD
    override fun getAllFlow(): Flow<List<ChecklistModel>> =
        db.checklistQueries.selectAllChecklists().asFlow().mapToList(Dispatchers.IO).map { rows ->
            rows.map { mapCl(it.id, it.title, it.note, it.dueDate, it.category,
                it.repeat, it.isDone, it.createdAt, it.repeatGroupId, it.updatedAt, it.completedAt, it.startDate, it.isLocked, it.repeatNextWeek, it.dueTime, it.showInCalendar) }
        }

    override suspend fun getById(id: Long): ChecklistModel? = withContext(Dispatchers.IO) {
        db.checklistQueries.selectChecklistById(id).executeAsOneOrNull()
            ?.let { mapCl(it.id, it.title, it.note, it.dueDate, it.category,
                it.repeat, it.isDone, it.createdAt, it.repeatGroupId, it.updatedAt, it.completedAt, it.startDate, it.isLocked, it.repeatNextWeek, it.dueTime, it.showInCalendar) }
    }

    override suspend fun getByGroupId(groupId: Long, excludeId: Long): List<ChecklistModel> =
        withContext(Dispatchers.IO) {
            db.checklistQueries.selectByGroupId(groupId, excludeId).executeAsList()
                .map { mapCl(it.id, it.title, it.note, it.dueDate, it.category,
                    it.repeat, it.isDone, it.createdAt, it.repeatGroupId, it.updatedAt, it.completedAt, it.startDate, it.isLocked, it.repeatNextWeek, it.dueTime, it.showInCalendar) }
        }

    override suspend fun insert(cl: ChecklistModel) = withContext(Dispatchers.IO) {
        db.checklistQueries.insertChecklist(
            cl.id, cl.title, cl.note, cl.dueDate, cl.category, cl.repeat.name,
            if (cl.isDone) 1L else 0L, cl.createdAt, cl.repeatGroupId, cl.updatedAt, cl.completedAt, cl.startDate,
            if (cl.isLocked) 1L else 0L, if (cl.repeatNextWeek) 1L else 0L, cl.dueTime)
        db.checklistQueries.setShowInCalendar(if (cl.showInCalendar) 1L else 0L, cl.id)
    }

    override suspend fun update(cl: ChecklistModel) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        db.checklistQueries.updateChecklist(
            cl.title, cl.note, cl.dueDate, cl.category, cl.repeat.name,
            if (cl.isDone) 1L else 0L, cl.repeatGroupId, now, cl.completedAt, cl.startDate,
            if (cl.isLocked) 1L else 0L, if (cl.repeatNextWeek) 1L else 0L, cl.dueTime, cl.id)
        db.checklistQueries.setShowInCalendar(if (cl.showInCalendar) 1L else 0L, cl.id)
    }

    override suspend fun updateRaw(cl: ChecklistModel) = withContext(Dispatchers.IO) {
        db.checklistQueries.updateChecklist(
            cl.title, cl.note, cl.dueDate, cl.category, cl.repeat.name,
            if (cl.isDone) 1L else 0L, cl.repeatGroupId, cl.updatedAt, cl.completedAt, cl.startDate,
            if (cl.isLocked) 1L else 0L, if (cl.repeatNextWeek) 1L else 0L, cl.dueTime, cl.id)
        db.checklistQueries.setShowInCalendar(if (cl.showInCalendar) 1L else 0L, cl.id)
    }

    override suspend fun delete(cl: ChecklistModel) = withContext(Dispatchers.IO) {
        db.checklistQueries.deleteChecklist(cl.id)
        db.deletedLogQueries.insertLog(cl.id, "checklist", System.currentTimeMillis())
    }

    suspend fun deleteById(id: Long) = withContext(Dispatchers.IO) {
        db.checklistQueries.deleteChecklistById(id)
    }

    override suspend fun toggleDone(cl: ChecklistModel) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val newDone = !cl.isDone
        update(cl.copy(isDone = newDone, updatedAt = now,
            completedAt = if (newDone) now else null))
        if (newDone && cl.repeatNextWeek) createNextWeek(cl)
    }

    /**
     * 주간운동 차주반복: 완료된 체크리스트의 바로 다음 주(월~일) 체크리스트를 빈 항목 3개로 생성.
     * 이미 같은 제목·같은 시작일의 체크리스트가 있으면 만들지 않는다(완료 해제 후 재완료 시 중복 방지).
     */
    private suspend fun createNextWeek(cl: ChecklistModel) {
        val fmt = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd")
        val start = cl.startDate?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
        val due   = cl.dueDate?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
        val nextStart = (start ?: due?.minusDays(6))?.plusDays(7) ?: return
        val nextDue   = (due ?: start?.plusDays(6))?.plusDays(7) ?: return
        val nextStartS = nextStart.format(fmt)
        // 같은 제목의 체크리스트가 다음 주(월~일)에 이미 있으면 만들지 않음 (시작일이 조금 달라도 같은 주면 중복)
        val nextMon = nextStart.minusDays((nextStart.dayOfWeek.value - 1).toLong())
        val nextSun = nextMon.plusDays(6)
        if (getAll().any { other ->
                (other.title == cl.title || (com.done.app.util.WeeklyExerciseCalc.isWeeklyExercise(other.title) &&
                    com.done.app.util.WeeklyExerciseCalc.isWeeklyExercise(cl.title))) &&
                (other.startDate ?: other.dueDate)
                    ?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
                    ?.let { d -> !d.isBefore(nextMon) && !d.isAfter(nextSun) } == true
            }) return
        val nextTitle = if (com.done.app.util.WeeklyExerciseCalc.isWeeklyExercise(cl.title)) com.done.app.util.WeeklyExerciseCalc.exerciseTitle(nextMon) else cl.title
        var newId = System.currentTimeMillis()
        while (getById(newId) != null) newId++
        insert(cl.copy(id = newId, title = nextTitle, startDate = nextStartS, dueDate = nextDue.format(fmt),
            isDone = false, completedAt = null, createdAt = newId, updatedAt = newId,
            repeatGroupId = null, isLocked = false, repeatNextWeek = true))
        listOf("1", "2", "3").forEachIndexed { idx, t ->
            insertItem(ChecklistItemModel(checklistId = newId, title = t, memo = null, order = idx))
        }
    }

    // ── 반복 그룹 전체 삭제
    override suspend fun deleteGroup(cl: ChecklistModel) {
        val groupId = cl.repeatGroupId
        if (groupId != null) {
            getByGroupId(groupId, cl.id).forEach { delete(it) }
        }
        delete(cl)
    }

    // ── 신규 저장 (반복 시 그룹 ID 부여 + count개 사전 생성)
    suspend fun saveNew(cl: ChecklistModel, items: List<String>,
                        itemMemos: List<String?> = emptyList()) {
        val rs = repeatSettings
        if (rs != null && cl.repeat != RepeatType.NONE) {
            val weeklyDay  = rs.getWeeklyDay()
            val monthlyDay = rs.getMonthlyDay()
            val groupId    = cl.id
            val firstDate  = DateUtil.firstRepeatDate(cl.repeat, weeklyDay, monthlyDay)
            val first      = cl.copy(dueDate = firstDate, repeatGroupId = groupId)
            insert(first)
            items.forEachIndexed { idx, title ->
                insertItem(ChecklistItemModel(checklistId = first.id, title = title,
                    memo = itemMemos.getOrNull(idx), order = idx))
            }
            val count = when (cl.repeat) {
                RepeatType.DAILY   -> rs.getDailyCount()
                RepeatType.WEEKLY  -> rs.getWeeklyCount()
                RepeatType.MONTHLY -> rs.getMonthlyCount()
                else -> 1
            }
            var prevDate = firstDate
            repeat(count - 1) { i ->
                val next = DateUtil.nextRepeatDate(prevDate, cl.repeat,
                    weeklyDay = weeklyDay, monthlyDay = monthlyDay)
                val newId = System.currentTimeMillis() + i + 1
                insert(first.copy(id = newId, dueDate = next, isDone = false, createdAt = newId))
                items.forEachIndexed { idx, title ->
                    insertItem(ChecklistItemModel(checklistId = newId, title = title,
                        memo = itemMemos.getOrNull(idx), order = idx))
                }
                prevDate = next
            }
        } else {
            insert(cl)
            items.forEachIndexed { idx, title ->
                insertItem(ChecklistItemModel(checklistId = cl.id, title = title, order = idx))
            }
        }
    }

    // ── 편집 저장 (안드로이드 saveEdit과 동일한 4가지 케이스)
    override suspend fun saveEdit(orig: ChecklistModel, updated: ChecklistModel,
                                   addedItems: List<String>, deletedItemIds: List<Long>,
                                   detachOnly: Boolean) {
        val wasRepeat    = orig.repeat != RepeatType.NONE
        val nowRepeat    = updated.repeat != RepeatType.NONE
        val repeatChanged = orig.repeat != updated.repeat

        when {
            // ① 반복 → 일반: 이 항목은 제자리에서 일반으로 전환 (id 유지 → 첨부/메모/완료상태 보존)
            //    detachOnly = true  → 이 항목만 분리, 나머지 회차 유지
            //    detachOnly = false → 그룹 정리, 나머지 회차 삭제
            wasRepeat && !nowRepeat -> {
                if (!detachOnly) {
                    orig.repeatGroupId?.let { gid ->
                        getByGroupId(gid, orig.id).forEach { delete(it) }
                    }
                }
                updateWithItems(
                    updated.copy(repeatGroupId = null, updatedAt = System.currentTimeMillis()),
                    addedItems, deletedItemIds)
            }
            // ② 반복 주기 변경 또는 일반→반복: 그룹 전체 삭제 후 새 반복 생성 (항목 메모 보존)
            repeatChanged -> {
                val kept = getItems(orig.id).filter { it.id !in deletedItemIds }
                if (wasRepeat) deleteGroup(orig) else delete(orig)
                val allTitles = kept.map { it.title } + addedItems
                val allMemos  = kept.map { it.memo } + addedItems.map { null }
                val newId = System.currentTimeMillis()
                saveNew(updated.copy(id = newId, repeatGroupId = null,
                    isDone = false, createdAt = newId), allTitles, allMemos)
            }
            // ③ 반복 유지 + 내용 변경: 그룹 전체 제목/카테고리 업데이트 + 항목 동기화
            wasRepeat && !repeatChanged -> {
                val now = System.currentTimeMillis()
                updateWithItems(updated.copy(updatedAt = now), addedItems, deletedItemIds)
                val groupId = orig.repeatGroupId
                if (groupId != null) {
                    getByGroupId(groupId, orig.id).forEach { sibling ->
                        update(sibling.copy(title = updated.title, note = updated.note, showInCalendar = updated.showInCalendar,
                            category = updated.category, updatedAt = now))
                    }
                }
            }
            // ④ 일반 → 일반: 항목 포함 단순 업데이트
            else -> updateWithItems(
                updated.copy(updatedAt = System.currentTimeMillis()), addedItems, deletedItemIds)
        }
    }

    // ── 항목 포함 업데이트 (삭제/추가 동기화)
    private suspend fun updateWithItems(cl: ChecklistModel,
                                         addedItems: List<String>,
                                         deletedItemIds: List<Long>) {
        update(cl)
        deletedItemIds.forEach { deleteItem(it) }
        val existing = getItems(cl.id)
        addedItems.forEachIndexed { idx, title ->
            addItemToGroup(ChecklistItemModel(
                checklistId = cl.id, title = title, order = existing.size + idx))
        }
    }

    // ── 항목 추가 (그룹 전체 동기화)
    override suspend fun addItemToGroup(item: ChecklistItemModel) {
        insertItem(item)
        val now = System.currentTimeMillis()
        val cl = getById(item.checklistId) ?: return
        update(cl.copy(updatedAt = now))
        val groupId = cl.repeatGroupId ?: return
        getByGroupId(groupId, item.checklistId).forEach { sibling ->
            insertItem(item.copy(id = 0, checklistId = sibling.id))
            update(sibling.copy(updatedAt = now))
        }
    }

    // ── 항목 삭제 (그룹 전체 동기화)
    override suspend fun deleteItem(itemId: Long) = withContext(Dispatchers.IO) {
        val itemRow = db.checklistQueries.selectItemById(itemId).executeAsOneOrNull()
        if (itemRow == null) { db.checklistQueries.deleteItem(itemId); return@withContext }
        val cl = getById(itemRow.checklistId)
        val now = System.currentTimeMillis()
        db.checklistQueries.deleteItem(itemId)
        if (cl != null) update(cl.copy(updatedAt = now))
        val groupId = cl?.repeatGroupId ?: return@withContext
        getByGroupId(groupId, itemRow.checklistId).forEach { sibling ->
            val siblingItems = getItems(sibling.id)
            siblingItems.find { it.order == itemRow.itemOrder.toInt() }
                ?.let { db.checklistQueries.deleteItem(it.id) }
            update(sibling.copy(updatedAt = now))
        }
    }

    // ── 항목 CRUD
    // 전체 하위항목 변경 감지용 (itemCounts 실시간 갱신)
    override fun getAllItemsFlow(): Flow<List<ChecklistItemModel>> =
        db.checklistQueries.selectAllItems().asFlow().mapToList(Dispatchers.IO).map { rows ->
            rows.map { mapItem(it.id, it.checklistId, it.title, it.isDone, it.itemOrder, it.memo) }
        }

    override fun getItemsFlow(id: Long): Flow<List<ChecklistItemModel>> =
        db.checklistQueries.selectItems(id).asFlow().mapToList(Dispatchers.IO).map { rows ->
            rows.map { mapItem(it.id, it.checklistId, it.title, it.isDone, it.itemOrder, it.memo) }
        }

    override suspend fun getItems(id: Long): List<ChecklistItemModel> = withContext(Dispatchers.IO) {
        db.checklistQueries.selectItems(id).executeAsList()
            .map { mapItem(it.id, it.checklistId, it.title, it.isDone, it.itemOrder, it.memo) }
    }

    override suspend fun insertItem(item: ChecklistItemModel) = withContext(Dispatchers.IO) {
        db.checklistQueries.insertItem(
            item.checklistId, item.title,
            if (item.isDone) 1L else 0L, item.order.toLong(), item.memo)
    }

    override suspend fun updateItem(item: ChecklistItemModel) = withContext(Dispatchers.IO) {
        val titleChanged = db.checklistQueries.selectItemById(item.id)
            .executeAsOneOrNull()?.title != item.title
        db.checklistQueries.updateItem(item.title, if (item.isDone) 1L else 0L, item.memo, item.id)
        // 하위항목 변경 시 부모 체크리스트 updatedAt 갱신 (동기화 감지용)
        val now = System.currentTimeMillis()
        val cl = getById(item.checklistId)
        if (cl != null) {
            db.checklistQueries.updateChecklist(
                cl.title, cl.note, cl.dueDate, cl.category, cl.repeat.name,
                if (cl.isDone) 1L else 0L, cl.repeatGroupId, now, cl.completedAt, cl.startDate,
                if (cl.isLocked) 1L else 0L, if (cl.repeatNextWeek) 1L else 0L, cl.dueTime, cl.id)
        }
        // 같은 그룹의 다른 회차에서 같은 순서(order)의 항목 "제목" 동기화
        // (제목이 실제로 바뀐 경우에만 — 완료 토글/메모 갱신은 회차별 상태라 전파하지 않음)
        if (!titleChanged) return@withContext
        val groupId = cl?.repeatGroupId ?: return@withContext
        getByGroupId(groupId, item.checklistId).forEach { sibling ->
            getItems(sibling.id).find { it.order == item.order }
                ?.let { db.checklistQueries.updateItem(item.title,
                    if (it.isDone) 1L else 0L, it.memo, it.id) }
            update(sibling.copy(updatedAt = now))
        }
    }

    override suspend fun deleteAllItems(checklistId: Long) = withContext(Dispatchers.IO) {
        db.checklistQueries.deleteAllItems(checklistId)
    }

    // ── Sync용
    suspend fun getAll(): List<ChecklistModel> = withContext(Dispatchers.IO) {
        db.checklistQueries.selectAllChecklists().executeAsList()
            .map { mapCl(it.id, it.title, it.note, it.dueDate, it.category,
                it.repeat, it.isDone, it.createdAt, it.repeatGroupId, it.updatedAt, it.completedAt, it.startDate, it.isLocked, it.repeatNextWeek, it.dueTime, it.showInCalendar) }
    }

    suspend fun upsert(cl: ChecklistModel) = insert(cl)

    suspend fun upsertItem(item: ChecklistItemModel) = withContext(Dispatchers.IO) {
        db.checklistQueries.insertItem(
            item.checklistId, item.title,
            if (item.isDone) 1L else 0L, item.order.toLong(), item.memo)
    }
    suspend fun clearCategory(cat: String) = withContext(Dispatchers.IO) {
        db.checklistQueries.clearCategory(cat)
    }

}
