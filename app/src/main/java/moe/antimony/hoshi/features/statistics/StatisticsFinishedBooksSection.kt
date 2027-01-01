package moe.antimony.hoshi.features.statistics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import moe.antimony.hoshi.R
import moe.antimony.hoshi.features.settings.SettingsActionRow
import moe.antimony.hoshi.features.settings.SettingsGroup
import moe.antimony.hoshi.features.settings.SettingsItem
import moe.antimony.hoshi.features.settings.SettingsNavigationIcon
import moe.antimony.hoshi.ui.theme.hoshiContainerBorder
import moe.antimony.hoshi.ui.theme.hoshiSurfaces

private const val FinishedBooksPageSize = 5

@Composable
internal fun StatisticsFinishedBooksSection(
    finishedBooks: StatisticsFinishedBooksUi,
    onOpenBook: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    StatisticsSection(stringResource(R.string.statistics_books_finished), modifier) {
        if (finishedBooks.allTimeCount == 0) {
            Text(
                stringResource(R.string.statistics_books_finished_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = hoshiSurfaces.muted,
            )
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FinishedCountTile(
                    modifier = Modifier.weight(1f),
                    label = stringResource(R.string.statistics_this_week),
                    value = pluralStringResource(
                        R.plurals.statistics_books_finished_count,
                        finishedBooks.thisWeekCount,
                        finishedBooks.thisWeekCount,
                    ),
                )
                FinishedCountTile(
                    modifier = Modifier.weight(1f),
                    label = stringResource(R.string.statistics_range_all_time),
                    value = pluralStringResource(
                        R.plurals.statistics_books_finished_count,
                        finishedBooks.allTimeCount,
                        finishedBooks.allTimeCount,
                    ),
                )
            }
            var visibleCount by rememberSaveable(finishedBooks.allTimeCount) { mutableIntStateOf(FinishedBooksPageSize) }
            SettingsGroup {
                finishedBooks.rows.take(visibleCount).forEach { row ->
                    FinishedBookRow(row = row, onClick = { onOpenBook(row.folder) })
                }
                if (visibleCount < finishedBooks.rows.size) {
                    SettingsActionRow(
                        label = stringResource(R.string.statistics_show_more_books),
                        trailingIcon = Icons.Rounded.ExpandMore,
                        onClick = { visibleCount += FinishedBooksPageSize },
                    )
                }
            }
        }
    }
}

@Composable
private fun FinishedCountTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        color = hoshiSurfaces.group,
        border = hoshiContainerBorder(),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = hoshiSurfaces.muted)
            Text(
                value,
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                autoSize = TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = 22.sp),
            )
        }
    }
}

@Composable
private fun FinishedBookRow(row: StatisticsFinishedBookRow, onClick: () -> Unit) {
    SettingsItem(
        onClick = onClick,
        leadingContent = { StatisticsBookCover(title = row.title, coverPath = row.coverPath) },
        trailingContent = { SettingsNavigationIcon() },
        headlineContent = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (row.isArchived) {
                    Icon(
                        Icons.Outlined.Delete,
                        contentDescription = stringResource(R.string.bookshelf_archive_icon),
                        tint = hoshiSurfaces.muted,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(row.title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        supportingContent = {
            Text(
                row.finishedDate?.let { date ->
                    stringResource(R.string.statistics_finished_on_format, formatStatisticsDate(date))
                } ?: stringResource(R.string.statistics_finished_date_unknown),
                style = MaterialTheme.typography.bodySmall,
            )
        },
    )
}
