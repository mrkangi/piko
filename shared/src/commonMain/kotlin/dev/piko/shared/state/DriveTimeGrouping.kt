package dev.piko.shared.state

import dev.piko.shared.i18n.tr
import dev.piko.shared.data.LocalLocation
import dev.piko.shared.data.LanLocation
import dev.piko.shared.data.JellyfinLocation
import dev.piko.shared.data.PlexLocation
import io.github.nihildigit.pikpak.FileStat
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/** 网盘列表的分组方式。作品分组是现有行为，添加时间分组按文件首次进入网盘的日期分栏。 */
enum class DriveGroupMode {
    WORK,
    ADDED_TIME,
    ;

    val label: String
        get() = when (this) {
            WORK -> tr("按作品", "By work", "作品ごと", "작품별", "依作品")
            ADDED_TIME -> tr("按添加时间", "By date added", "追加日時順", "추가한 날짜", "依新增時間")
        }

    companion object {
        fun of(name: String): DriveGroupMode = entries.firstOrNull { it.name == name } ?: WORK
    }
}

/**
 * 按天分组。只使用有文件的日期，没文件的那天不会留下空标题。
 *
 * 时间键与「创建时间」排序同源：优先 [FileStat.params] 里的 `piko_original_created_at`（归档取回保留），
 * 其次用目录索引补上的原始时间，最后回退到服务端 `created_time`。
 */
internal fun buildTimeGroupItems(
    files: List<FileStat>,
    views: Map<String, DriveFileView>,
    createdAtMillis: Map<String, Long>,
    foldersFirst: Boolean,
    ascending: Boolean,
    nowMillis: Long = Clock.System.now().toEpochMilliseconds(),
    zone: TimeZone = TimeZone.currentSystemDefault(),
    isExpanded: (blockId: String) -> Boolean,
): List<DriveListItem> {
    val folders = if (foldersFirst) files.filter(FileStat::isFolder) else emptyList()
    val rest = if (foldersFirst) files.filterNot(FileStat::isFolder) else files
    val grouped = LinkedHashMap<LocalDate?, MutableList<FileStat>>()
    for (file in rest) {
        val date = createdAtOf(file, createdAtMillis)?.let { millis ->
            Instant.fromEpochMilliseconds(millis).toLocalDateTime(zone).date
        }
        grouped.getOrPut(date) { mutableListOf() } += file
    }
    val undated = grouped.remove(null)
    val todayEpoch = Instant.fromEpochMilliseconds(nowMillis).toLocalDateTime(zone).date.toEpochDays()
    val dates = grouped.keys.filterNotNull().sortedWith(
        if (ascending) compareBy { it.toEpochDays() } else compareByDescending { it.toEpochDays() },
    )
    return buildList {
        folders.forEach { add(DriveListItem.File(it, null)) }
        for (date in dates) {
            val id = timeBlockId(date)
            val label = timeGroupLabel(date, todayEpoch)
            val expanded = isExpanded(id)
            add(DriveListItem.SectionHeader(id, id, label, label, expanded))
            if (expanded) grouped.getValue(date).forEach { add(DriveListItem.File(it, views[it.id])) }
        }
        undated?.let { undatedFiles ->
            val id = "time:undated"
            val label = tr("时间未知", "Date unknown", "日時不明", "날짜 정보 없음", "時間未知")
            val expanded = isExpanded(id)
            add(DriveListItem.SectionHeader(id, id, label, label, expanded))
            if (expanded) undatedFiles.forEach { add(DriveListItem.File(it, views[it.id])) }
        }
    }
}

private fun timeBlockId(date: LocalDate): String = "time:${date.toEpochDays()}"

private fun timeGroupLabel(date: LocalDate, todayEpoch: Long): String {
    val epoch = date.toEpochDays()
    val month = date.month.ordinal + 1
    return when (epoch) {
        todayEpoch -> tr("今天", "Today", "今日", "오늘", "今天")
        todayEpoch - 1 -> tr("昨天", "Yesterday", "昨日", "어제", "昨天")
        else -> tr(
            "${date.year}年${month}月${date.day}日",
            "$month/${date.day}/${date.year}",
            "${date.year}年${month}月${date.day}日",
            "${date.year}년 ${month}월 ${date.day}일",
            "${date.year}年${month}月${date.day}日",
        )
    }
}

private fun createdAtOf(file: FileStat, createdAtMillis: Map<String, Long>): Long? {
    val created = file.params["piko_original_created_at"]?.toLongOrNull()
        ?: createdAtMillis[file.id]
        ?: parseMillis(file.createdTime)
    // Android SAF、局域网共享与部分 WebDAV/Jellyfin/Plex 只返回修改时间，没有创建时间；挂载位置用修改时间兜底。
    // 云端仍只认创建时间，避免把改名/移动误当成新的添加日期。
    return created ?: if (usesFilesystemModifiedTime(file.id)) parseMillis(file.modifiedTime) else null
}

private fun usesFilesystemModifiedTime(id: String): Boolean =
    LocalLocation.isLocal(id) || LanLocation.isLan(id) || JellyfinLocation.isJellyfin(id) || PlexLocation.isPlex(id)

private fun parseMillis(value: String): Long? =
    runCatching { Instant.parse(value).toEpochMilliseconds() }.getOrNull()
