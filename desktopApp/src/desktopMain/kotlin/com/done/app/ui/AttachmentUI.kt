package com.done.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.done.app.data.DesktopAttachmentRepository
import com.done.app.model.AttachmentModel
import com.done.app.model.MAX_ATTACHMENT_BYTES
import kotlinx.coroutines.launch
import java.awt.Desktop
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetAdapter
import java.awt.dnd.DropTargetDragEvent
import java.awt.dnd.DropTargetDropEvent
import java.io.File
import javax.swing.JFileChooser
import javax.swing.SwingUtilities

// ── 파일 첨부 섹션 (입력/편집 패널 하단에 사용)
@Composable
fun AttachmentSection(
    ownerType: String,
    ownerId: Long,
    attachmentRepo: DesktopAttachmentRepository,
    maxBytes: Long = MAX_ATTACHMENT_BYTES,
    dropbox: com.done.app.data.DesktopDropboxService? = null,
    enabled: Boolean = true,               // false이면 추가/삭제 불가
    onAttachmentChanged: (() -> Unit)? = null, // 첨부 추가/삭제 시 호출
    onCommitDeletesRef: ((suspend () -> Unit) -> Unit)? = null,
    onDiscardAddsRef: ((suspend () -> Unit) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var attachments       by remember { mutableStateOf<List<AttachmentModel>>(emptyList()) }
    var errorMsg          by remember { mutableStateOf("") }
    val pendingDeleteIds  = remember { mutableStateOf<Set<String>>(emptySet()) }
    // 아직 DB에 등록되지 않은 추가 항목 (저장 시 confirm, 취소 시 discard)
    val pendingAdds       = remember { mutableStateOf<List<AttachmentModel>>(emptyList()) }
    val scope = rememberCoroutineScope()

    // 저장 콜백 등록 - 외부에서 save 시 이 람다 호출
    LaunchedEffect(Unit) {
        onCommitDeletesRef?.invoke {
            pendingDeleteIds.value.forEach { id ->
                attachmentRepo.delete(id, dropbox)
            }
            pendingDeleteIds.value = emptySet()
            // 추가 예정 항목을 실제 DB에 등록
            pendingAdds.value.forEach { model ->
                attachmentRepo.confirmPendingAdd(model)
            }
            pendingAdds.value = emptyList()
        }
        onDiscardAddsRef?.invoke {
            // 취소 시 추가 예정 항목을 디스크에서 제거 (DB에는 들어간 적 없음)
            pendingAdds.value.forEach { model ->
                attachmentRepo.discardPendingAdd(model)
            }
            pendingAdds.value = emptyList()
        }
    }

    LaunchedEffect(ownerType, ownerId) {
        attachments = attachmentRepo.getByOwner(ownerType, ownerId)
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // 섹션 헤더
        val selectedForDownload = remember(ownerType, ownerId) { mutableStateListOf<String>() }
        var dlStatus by remember(ownerType, ownerId) { mutableStateOf("") }
        val displayList = attachments.filter { it.id !in pendingDeleteIds.value } + pendingAdds.value

        // 공통 파일 추가 처리
        suspend fun addFiles(files: List<File>) {
            val newlyAdded = mutableListOf<AttachmentModel>()
            files.forEach { f ->
                if (f.length() > maxBytes) {
                    errorMsg = "${f.name}: ${formatFileSize(maxBytes)} 초과 (업로드 불가)"
                } else {
                    val added = attachmentRepo.addAttachment(ownerType, ownerId, f, maxBytes)
                    if (added != null) newlyAdded.add(added)
                }
            }
            if (newlyAdded.isNotEmpty()) {
                pendingAdds.value = pendingAdds.value + newlyAdded
                onAttachmentChanged?.invoke()
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Default.AttachFile, null,
                modifier = Modifier.size(14.dp), tint = AppColors.textSecondary)
            Text("첨부파일", style = AppType.label, color = AppColors.textSecondary,
                modifier = Modifier.weight(1f))
            // 파일 추가 버튼 (enabled일 때만 표시)
            if (enabled) TextButton(
                onClick = {
                    errorMsg = ""
                    SwingUtilities.invokeLater {
                        val chooser = JFileChooser()
                        chooser.dialogTitle = "첨부할 파일 선택"
                        chooser.isMultiSelectionEnabled = true
                        val result = chooser.showOpenDialog(null)
                        if (result == JFileChooser.APPROVE_OPTION) {
                            scope.launch { addFiles(chooser.selectedFiles.toList()) }
                        }
                    }
                },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Icon(Icons.Default.Add, null, modifier = Modifier.size(12.dp))
                Spacer(Modifier.width(4.dp))
                Text("추가", style = AppType.caption, color = AppColors.primary)
            }
        }

        // 드롭존 (enabled일 때만 표시)
        if (enabled) {
            var isDragOver by remember { mutableStateOf(false) }

            // AWT DropTarget을 Compose와 연결
            val dropTarget = remember {
                object : DropTargetAdapter() {
                    override fun dragEnter(e: DropTargetDragEvent) {
                        if (e.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                            e.acceptDrag(DnDConstants.ACTION_COPY)
                            isDragOver = true
                        } else e.rejectDrag()
                    }
                    override fun dragExit(e: java.awt.dnd.DropTargetEvent) { isDragOver = false }
                    override fun drop(e: DropTargetDropEvent) {
                        isDragOver = false
                        try {
                            e.acceptDrop(DnDConstants.ACTION_COPY)
                            @Suppress("UNCHECKED_CAST")
                            val files = e.transferable
                                .getTransferData(DataFlavor.javaFileListFlavor) as List<File>
                            e.dropComplete(true)
                            scope.launch { addFiles(files) }
                        } catch (ex: Exception) {
                            e.dropComplete(false)
                            errorMsg = "파일 드롭 실패: ${ex.message}"
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (isDragOver) AppColors.primary.copy(alpha = 0.12f)
                        else AppColors.surfaceElevated
                    ),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(vertical = 10.dp)
                ) {
                    Icon(
                        Icons.Default.AttachFile, null,
                        modifier = Modifier.size(16.dp),
                        tint = if (isDragOver) AppColors.primary else AppColors.textHint
                    )
                    Text(
                        if (isDragOver) "여기에 놓으세요" else "파일을 여기에 드래그하세요",
                        style = AppType.caption,
                        color = if (isDragOver) AppColors.primary else AppColors.textHint
                    )
                }

                // AWT DropTarget 등록
                DisposableEffect(Unit) {
                    var target: DropTarget? = null
                    // 포커스된 Window를 찾아 DropTarget 등록
                    SwingUtilities.invokeLater {
                        val focusOwner = java.awt.KeyboardFocusManager
                            .getCurrentKeyboardFocusManager().focusOwner
                        val window = if (focusOwner != null)
                            SwingUtilities.getWindowAncestor(focusOwner)
                        else
                            java.awt.Window.getWindows().firstOrNull { it.isActive }
                        if (window != null) {
                            target = DropTarget(window, dropTarget)
                        }
                    }
                    onDispose {
                        target?.removeDropTargetListener(dropTarget)
                        target?.isActive = false
                    }
                }
            }
        }

        // 동기화 안내 메시지
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth()
                .background(AppColors.accentLight, RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp)) {
            Icon(Icons.Default.Info, null,
                modifier = Modifier.size(11.dp), tint = AppColors.accent)
            Text("파일 업로드·동기화 시간소요 유의",
                style = AppType.caption.copy(fontSize = 10.sp), color = AppColors.accent)
        }

        // 에러 메시지
        if (errorMsg.isNotEmpty()) {
            Text(errorMsg, style = AppType.caption, color = AppColors.danger)
        }

        // 다운로드 상태
        if (dlStatus.isNotEmpty()) Text(dlStatus, style = AppType.caption, color = AppColors.accent)

        // 전체선택 + 다운로드 버튼 행 (항목이 있으면 항상 표시)
        if (displayList.isNotEmpty()) {
            val allSelected = displayList.all { selectedForDownload.contains(it.id) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                // 전체선택 토글
                Text(
                    if (allSelected) "✓전체해제" else "전체선택",
                    style = AppType.caption, color = AppColors.textSecondary,
                    modifier = Modifier.clickable {
                        if (allSelected) selectedForDownload.clear()
                        else displayList.forEach { if (!selectedForDownload.contains(it.id)) selectedForDownload.add(it.id) }
                    }
                )
                if (selectedForDownload.isNotEmpty()) {
                    Text("│", style = AppType.caption, color = AppColors.divider)
                    // 다운로드
                    Text("⬇ 다운로드 (${selectedForDownload.size})", style = AppType.caption,
                        color = AppColors.primary,
                        modifier = Modifier.clickable {
                            val toDownload = displayList.filter { selectedForDownload.contains(it.id) }
                            selectedForDownload.clear()
                            scope.launch {
                                for (att in toDownload) {
                                    val src = File(att.localPath)
                                    if (!src.exists() && !att.dropboxPath.isNullOrBlank() && dropbox != null) {
                                        dropbox.downloadFile(att.dropboxPath!!, src)
                                    }
                                }
                                if (toDownload.size == 1) {
                                    val att = toDownload.first()
                                    val dest = java.awt.FileDialog(null as java.awt.Frame?, "저장 - ${att.fileName}", java.awt.FileDialog.SAVE)
                                        .also { it.file = att.fileName; it.isVisible = true }
                                    val dir = dest.directory; val name = dest.file
                                    if (dir != null && name != null) {
                                        val src = File(att.localPath)
                                        val ok = if (src.exists()) runCatching { src.copyTo(File(dir, name), true); true }.getOrDefault(false) else false
                                        dlStatus = if (ok) "${att.fileName} 저장 완료" else "저장 실패"
                                    }
                                } else {
                                    val zipName = "attachments_${java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.getDefault()).format(java.util.Date())}.zip"
                                    val dest = java.awt.FileDialog(null as java.awt.Frame?, "ZIP 저장 위치", java.awt.FileDialog.SAVE)
                                        .also { it.file = zipName; it.isVisible = true }
                                    val dir = dest.directory; val name = dest.file
                                    if (dir != null && name != null) {
                                        val ok = runCatching {
                                            java.util.zip.ZipOutputStream(File(dir, name).outputStream().buffered()).use { zos ->
                                                toDownload.forEach { att ->
                                                    val src = File(att.localPath)
                                                    if (src.exists()) {
                                                        zos.putNextEntry(java.util.zip.ZipEntry(att.fileName))
                                                        src.inputStream().use { it.copyTo(zos) }
                                                        zos.closeEntry()
                                                    }
                                                }
                                            }; true
                                        }.getOrDefault(false)
                                        dlStatus = if (ok) "$name 저장 완료 (${toDownload.size}개)" else "ZIP 저장 실패"
                                    }
                                }
                            }
                        })
                    Text("취소", style = AppType.caption, color = AppColors.textHint,
                        modifier = Modifier.clickable { selectedForDownload.clear() })
                }
            }
        }

        // 이미지 갤러리
        val allItems = attachments.filter { it.id !in pendingDeleteIds.value } + pendingAdds.value
        val imgItems = allItems.filter { it.mimeType.startsWith("image/") }
        if (imgItems.isNotEmpty()) {
            ImageGallery(images = imgItems, dropbox = dropbox)
            if (allItems.any { !it.mimeType.startsWith("image/") }) {
                HorizontalDivider(color = AppColors.divider, modifier = Modifier.padding(vertical = 6.dp))
            }
        }

        // 첨부파일 없을 때
        if (attachments.isEmpty() && pendingAdds.value.isEmpty()) {
            Text("첨부파일이 없어요", style = AppType.caption, color = AppColors.textHint,
                modifier = Modifier.padding(start = 4.dp))
        }

        // 첨부파일 목록 (이미지 제외) - 삭제 예정 제외한 DB 목록 + 아직 미확정인 추가 목록
        displayList.filter { !it.mimeType.startsWith("image/") }.forEach { att ->
            key(att.id) {
                val isPendingAdd = pendingAdds.value.any { it.id == att.id }
                val isSelectedForDl = selectedForDownload.contains(att.id)
                AttachmentRow(
                    attachment = att,
                    isPending = isPendingAdd,
                    isHighlighted = isSelectedForDl,
                    onOpen = {
                        if (selectedForDownload.isNotEmpty()) {
                            if (isSelectedForDl) selectedForDownload.remove(att.id) else selectedForDownload.add(att.id)
                        } else {
                            scope.launch {
                                val f = File(att.localPath)
                                if (f.exists()) runCatching { Desktop.getDesktop().open(f) }
                                else if (!att.dropboxPath.isNullOrBlank() && dropbox != null) {
                                    val ok = dropbox.downloadFile(att.dropboxPath!!, f)
                                    if (ok) runCatching { Desktop.getDesktop().open(f) }
                                }
                            }
                        }
                    },
                    onLongClick = {
                        if (isSelectedForDl) selectedForDownload.remove(att.id) else selectedForDownload.add(att.id)
                    },
                    onDelete = if (enabled) ({
                        if (isPendingAdd) {
                            pendingAdds.value = pendingAdds.value.filter { it.id != att.id }
                            scope.launch { attachmentRepo.discardPendingAdd(att) }
                        } else {
                            pendingDeleteIds.value = pendingDeleteIds.value + att.id
                        }
                        onAttachmentChanged?.invoke()
                    }) else ({})
                )
            }
        }
    }
}

// ── 첨부파일 한 행
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AttachmentRow(
    attachment: AttachmentModel,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    isPending: Boolean = false,
    isHighlighted: Boolean = false,
    onLongClick: () -> Unit = {}
) {
    val icon = when {
        attachment.mimeType.startsWith("image/") -> Icons.Default.Image
        attachment.mimeType == "application/pdf" -> Icons.Default.PictureAsPdf
        else -> Icons.Default.InsertDriveFile
    }
    val stateColor = when {
        isPending -> AppColors.primary
        attachment.uploadState == "done"      -> AppColors.accent
        attachment.uploadState == "pending"   -> AppColors.textHint
        attachment.uploadState == "uploading" -> AppColors.primary
        else -> AppColors.danger
    }
    val stateLabel = when {
        isPending -> "추가 예정"
        attachment.uploadState == "done"      -> "↑완료"
        attachment.uploadState == "pending"   -> "대기"
        attachment.uploadState == "uploading" -> "업로드중"
        else -> "오류"
    }

    Row(
        modifier = Modifier.fillMaxWidth()
            .background(
                if (isHighlighted) AppColors.primaryLight else AppColors.surfaceElevated,
                RoundedCornerShape(6.dp))
            .combinedClickable(onClick = onOpen, onLongClick = onLongClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(icon, null, modifier = Modifier.size(16.dp), tint = AppColors.textSecondary)
        Column(modifier = Modifier.weight(1f)) {
            Text(attachment.fileName, style = AppType.body,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${formatFileSize(attachment.fileSize)}  ·  $stateLabel",
                style = AppType.caption, color = stateColor)
        }
        IconButton(onClick = onDelete, modifier = Modifier.size(24.dp)) {
            Icon(Icons.Default.Close, "삭제", modifier = Modifier.size(12.dp),
                tint = AppColors.textHint)
        }
    }
}

// ── 읽기 전용 첨부파일 목록 (바텀시트, expand 하위 영역)
@Composable
@OptIn(ExperimentalFoundationApi::class)
fun AttachmentReadOnlySection(
    ownerType: String,
    ownerId: Long,
    attachmentRepo: DesktopAttachmentRepository,
    dropbox: com.done.app.data.DesktopDropboxService? = null,
    showImageGallery: Boolean = true,
    modifier: Modifier = Modifier
) {
    var attachments by remember(ownerType, ownerId) { mutableStateOf<List<AttachmentModel>>(emptyList()) }
    val scope = rememberCoroutineScope()
    val selectedIds = remember(ownerType, ownerId) { mutableStateListOf<String>() }
    var downloadStatus by remember(ownerType, ownerId) { mutableStateOf("") }

    LaunchedEffect(ownerType, ownerId) {
        attachments = attachmentRepo.getByOwner(ownerType, ownerId)
    }

    if (attachments.isEmpty()) return

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.AttachFile, null,
                modifier = Modifier.size(13.dp), tint = AppColors.textSecondary)
            Text("첨부파일 ${attachments.size}개", style = AppType.label,
                color = AppColors.textSecondary)
            Spacer(Modifier.weight(1f))
            val allSelected = attachments.isNotEmpty() && attachments.all { selectedIds.contains(it.id) }
            Text(
                if (allSelected) "✓전체해제" else "전체선택",
                style = AppType.caption, color = AppColors.textSecondary,
                modifier = Modifier.clickable {
                    if (allSelected) selectedIds.clear()
                    else attachments.forEach { if (!selectedIds.contains(it.id)) selectedIds.add(it.id) }
                }
            )
            if (selectedIds.isNotEmpty()) {
                Text("│", style = AppType.caption, color = AppColors.divider)
                Text("⬇ 선택 다운로드 (${selectedIds.size})", style = AppType.caption,
                    color = AppColors.primary,
                    modifier = Modifier.clickable {
                        val toDownload = attachments.filter { selectedIds.contains(it.id) }
                        selectedIds.clear()

                        scope.launch {
                            for (att in toDownload) {
                                val src = File(att.localPath)
                                if (!src.exists() && !att.dropboxPath.isNullOrBlank() && dropbox != null) {
                                    dropbox.downloadFile(att.dropboxPath!!, src)
                                }
                            }
                            if (toDownload.size == 1) {
                                val att = toDownload.first()
                                val dest = java.awt.FileDialog(null as java.awt.Frame?, "저장 - ${att.fileName}", java.awt.FileDialog.SAVE)
                                    .also { it.file = att.fileName; it.isVisible = true }
                                val dir = dest.directory; val name = dest.file
                                if (dir != null && name != null) {
                                    val src = File(att.localPath)
                                    val ok = if (src.exists()) runCatching { src.copyTo(File(dir, name), true); true }.getOrDefault(false) else false
                                    downloadStatus = if (ok) "${att.fileName} 저장 완료" else "저장 실패"
                                }
                            } else {
                                val zipName = "attachments_${java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.getDefault()).format(java.util.Date())}.zip"
                                val dest = java.awt.FileDialog(null as java.awt.Frame?, "ZIP 저장 위치", java.awt.FileDialog.SAVE)
                                    .also { it.file = zipName; it.isVisible = true }
                                val dir = dest.directory; val name = dest.file
                                if (dir != null && name != null) {
                                    val ok = runCatching {
                                        java.util.zip.ZipOutputStream(File(dir, name).outputStream().buffered()).use { zos ->
                                            toDownload.forEach { att ->
                                                val src = File(att.localPath)
                                                if (src.exists()) {
                                                    zos.putNextEntry(java.util.zip.ZipEntry(att.fileName))
                                                    src.inputStream().use { it.copyTo(zos) }
                                                    zos.closeEntry()
                                                }
                                            }
                                        }; true
                                    }.getOrDefault(false)
                                    downloadStatus = if (ok) "$name 저장 완료 (${toDownload.size}개)" else "ZIP 저장 실패"
                                }
                            }
                        }
                    })
                Text("취소", style = AppType.caption, color = AppColors.textHint,
                    modifier = Modifier.clickable { selectedIds.clear() })
            }
        }
        if (downloadStatus.isNotEmpty()) {
            Text(downloadStatus, style = AppType.caption, color = AppColors.accent)
        }
        // 이미지 갤러리
        val imgAtts = attachments.filter { it.mimeType.startsWith("image/") }
        if (imgAtts.isNotEmpty() && showImageGallery) {
            ImageGallery(images = imgAtts, dropbox = dropbox)
            if (attachments.any { !it.mimeType.startsWith("image/") }) {
                HorizontalDivider(color = AppColors.divider, modifier = Modifier.padding(vertical = 6.dp))
            }
        }
        // 일반 파일 목록 (이미지 제외, 단 showImageGallery=false면 이미지도 포함)
        attachments.filter { !showImageGallery || !it.mimeType.startsWith("image/") }.forEach { att ->
            val isSelected = selectedIds.contains(att.id)
            Row(
                modifier = Modifier.fillMaxWidth()
                    .background(
                        if (isSelected) AppColors.primaryLight else AppColors.surfaceElevated,
                        RoundedCornerShape(6.dp))
                    .combinedClickable(
                        onClick = {
                            if (selectedIds.isNotEmpty()) {
                                if (isSelected) selectedIds.remove(att.id) else selectedIds.add(att.id)
                            } else {
                                scope.launch {
                                    val f = File(att.localPath)
                                    if (f.exists()) runCatching { Desktop.getDesktop().open(f) }
                                    else if (!att.dropboxPath.isNullOrBlank() && dropbox != null) {
                                        val ok = dropbox.downloadFile(att.dropboxPath!!, f)
                                        if (ok) runCatching { Desktop.getDesktop().open(f) }
                                    }
                                }
                            }
                        },
                        onLongClick = {
                            if (isSelected) selectedIds.remove(att.id) else selectedIds.add(att.id)
                        }
                    )
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val icon = when {
                    att.mimeType.startsWith("image/") -> Icons.Default.Image
                    att.mimeType == "application/pdf" -> Icons.Default.PictureAsPdf
                    else -> Icons.Default.InsertDriveFile
                }
                Icon(icon, null, modifier = Modifier.size(14.dp), tint = AppColors.textSecondary)
                Text(att.fileName, style = AppType.caption,
                    modifier = Modifier.weight(1f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = AppColors.textPrimary)
                Text(formatFileSize(att.fileSize), style = AppType.caption,
                    color = AppColors.textHint)
            }
        }
    }
}

private fun formatFileSize(bytes: Long): String = when {
    bytes < 1024        -> "${bytes}B"
    bytes < 1024 * 1024 -> "${"%.1f".format(bytes / 1024.0)}KB"
    else                -> "${"%.1f".format(bytes / (1024.0 * 1024))}MB"
}

// ── 이미지 갤러리 (2열 그리드)
@Composable
fun ImageGallery(
    images: List<AttachmentModel>,
    dropbox: com.done.app.data.DesktopDropboxService? = null
) {
    if (images.isEmpty()) return
    val scope = rememberCoroutineScope()
    var expandedImg by remember { mutableStateOf<ImageBitmap?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        images.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEach { att ->
                    var bmp by remember(att.id) { mutableStateOf<ImageBitmap?>(null) }
                    LaunchedEffect(att.id) {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            val f = File(att.localPath)
                            if (!f.exists() && !att.dropboxPath.isNullOrBlank() && dropbox != null) {
                                dropbox.downloadFile(att.dropboxPath!!, f)
                            }
                            if (f.exists()) {
                                runCatching {
                                    val img = javax.imageio.ImageIO.read(f)
                                    if (img != null) bmp = img.toComposeImageBitmap()
                                }
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f).aspectRatio(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(AppColors.surfaceElevated)
                            .clickable { bmp?.let { expandedImg = it } },
                        contentAlignment = Alignment.Center
                    ) {
                        if (bmp != null) {
                            androidx.compose.foundation.Image(
                                bitmap = bmp!!,
                                contentDescription = att.fileName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(Icons.Default.Image, null,
                                modifier = Modifier.size(28.dp), tint = AppColors.textHint)
                        }
                        // 파일명 오버레이 (하단)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.BottomCenter)
                                .background(Color.Black.copy(alpha = 0.45f))
                                .padding(horizontal = 4.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = att.fileName,
                                style = AppType.caption.copy(fontSize = 9.sp),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                // 홀수개 빈칸
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }

    // 확대 팝업
    if (expandedImg != null) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { expandedImg = null }) {
            androidx.compose.material3.Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color.Black.copy(alpha = 0.9f)
            ) {
                Box(modifier = Modifier.clickable { expandedImg = null }.padding(8.dp)) {
                    androidx.compose.foundation.Image(
                        bitmap = expandedImg!!,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}
