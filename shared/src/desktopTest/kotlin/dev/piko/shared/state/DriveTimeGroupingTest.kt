package dev.piko.shared.state

import io.github.nihildigit.pikpak.FileStat
import io.github.nihildigit.pikpak.FileKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

class DriveTimeGroupingTest {
    private val now = Instant.parse("2026-12-03T12:00:00Z").toEpochMilliseconds()

    private fun file(id: String, created: String, folder: Boolean = false) = FileStat(
        kind = if (folder) FileKind.FOLDER else FileKind.FILE,
        id = id,
        name = "$id.mp4",
        createdTime = created,
    )

    private fun items(
        files: List<FileStat>,
        foldersFirst: Boolean = true,
        ascending: Boolean = false,
        expanded: (String) -> Boolean = { true },
    ) = buildTimeGroupItems(
        files = files,
        views = emptyMap(),
        createdAtMillis = emptyMap(),
        foldersFirst = foldersFirst,
        ascending = ascending,
        nowMillis = now,
        zone = TimeZone.UTC,
        isExpanded = expanded,
    )

    @Test
    fun groupsByDayAndSkipsDaysWithoutFiles() {
        val listed = items(
            listOf(
                file("a", "2026-12-03T08:00:00Z"),
                file("b", "2026-12-01T08:00:00Z"),
                file("c", "2026-12-03T09:00:00Z"),
            ),
        )
        val headers = listed.filterIsInstance<DriveListItem.SectionHeader>()
        assertEquals(
            listOf(dayId(2026, 12, 3), dayId(2026, 12, 1)),
            headers.map { it.blockId },
        )
        assertEquals(
            listOf("a", "c", "b"),
            listed.filterIsInstance<DriveListItem.File>().map { it.file.id },
        )
    }

    @Test
    fun ascendingReversesGroupOrderNotOrderInsideDay() {
        val listed = items(
            listOf(
                file("a", "2026-12-03T09:00:00Z"),
                file("b", "2026-12-01T08:00:00Z"),
                file("c", "2026-12-03T08:00:00Z"),
            ),
            ascending = true,
        )
        assertEquals(
            listOf(dayId(2026, 12, 1), dayId(2026, 12, 3)),
            listed.filterIsInstance<DriveListItem.SectionHeader>().map { it.blockId },
        )
        assertEquals(
            listOf("b", "a", "c"),
            listed.filterIsInstance<DriveListItem.File>().map { it.file.id },
        )
    }

    @Test
    fun collapsedDayKeepsHeaderButNoRows() {
        val listed = items(
            listOf(file("a", "2026-12-03T08:00:00Z")),
            expanded = { false },
        )
        assertEquals(1, listed.count { it is DriveListItem.SectionHeader })
        assertTrue(listed.none { it is DriveListItem.File })
    }

    @Test
    fun foldersStayAboveDaysWhenFoldersFirst() {
        val listed = items(
            listOf(
                file("folder", "2026-12-03T08:00:00Z", folder = true),
                file("a", "2026-12-03T08:00:00Z"),
            ),
        )
        assertEquals("folder", (listed.first() as DriveListItem.File).file.id)
        assertEquals(1, listed.count { it is DriveListItem.SectionHeader })
    }

    @Test
    fun filesWithoutTimestampGoToUnknownAtTheEnd() {
        val listed = items(
            listOf(
                file("dated", "2026-12-03T08:00:00Z"),
                file("unknown", ""),
            ),
        )
        val headers = listed.filterIsInstance<DriveListItem.SectionHeader>()
        assertEquals(listOf(dayId(2026, 12, 3), "time:undated"), headers.map { it.blockId })
    }

    @Test
    fun localMountWithoutCreatedTimeFallsBackToModifiedTime() {
        val listed = items(
            listOf(
                FileStat(
                    kind = FileKind.FILE,
                    id = "piko-local-file:mount/abc",
                    name = "from-mount.mp4",
                    createdTime = "",
                    modifiedTime = "2026-12-02T08:00:00Z",
                ),
            ),
        )
        assertEquals(
            listOf(dayId(2026, 12, 2)),
            listed.filterIsInstance<DriveListItem.SectionHeader>().map { it.blockId },
        )
    }

    @Test
    fun lanShareWithoutCreatedTimeFallsBackToModifiedTime() {
        val listed = items(
            listOf(
                FileStat(
                    kind = FileKind.FILE,
                    id = "piko-lan-file:peer/share/abc",
                    name = "from-lan.mp4",
                    createdTime = "",
                    modifiedTime = "2026-12-02T08:00:00Z",
                ),
            ),
        )
        assertEquals(
            listOf(dayId(2026, 12, 2)),
            listed.filterIsInstance<DriveListItem.SectionHeader>().map { it.blockId },
        )
    }

    @Test
    fun cloudFileWithoutCreatedTimeStaysUnknownEvenWithModifiedTime() {
        val listed = items(
            listOf(
                file("cloud", "").copy(modifiedTime = "2026-12-02T08:00:00Z"),
            ),
        )
        assertEquals(
            listOf("time:undated"),
            listed.filterIsInstance<DriveListItem.SectionHeader>().map { it.blockId },
        )
    }

    private fun dayId(year: Int, month: Int, day: Int) = "time:${LocalDate(year, month, day).toEpochDays()}"
}
