package moe.antimony.hoshi.features.statistics

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import moe.antimony.hoshi.R
import moe.antimony.hoshi.features.settings.SettingsGroup
import moe.antimony.hoshi.ui.theme.hoshiSurfaces

@Composable
internal fun StatisticsWordsLookedUpSection(
    summary: StatisticsCountSummary,
    modifier: Modifier = Modifier,
) {
    StatisticsCountSection(
        title = stringResource(R.string.statistics_words_looked_up),
        caption = stringResource(R.string.statistics_words_caption),
        summary = summary,
        emptyText = stringResource(R.string.statistics_words_empty),
        modifier = modifier,
    )
}

@Composable
internal fun StatisticsCardsMadeSection(
    summary: StatisticsCountSummary,
    modifier: Modifier = Modifier,
) {
    StatisticsCountSection(
        title = stringResource(R.string.statistics_cards_made),
        caption = stringResource(R.string.statistics_cards_caption),
        summary = summary,
        emptyText = stringResource(R.string.statistics_cards_empty),
        modifier = modifier,
    )
}

@Composable
private fun StatisticsCountSection(
    title: String,
    caption: String,
    summary: StatisticsCountSummary,
    emptyText: String,
    modifier: Modifier = Modifier,
) {
    StatisticsSection(title, modifier) {
        if (summary.hasAny) {
            Text(
                caption,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SettingsGroup {
                StatisticsSummaryRow(null, stringResource(R.string.statistics_today), formatStatisticsGroupedCount(summary.today))
                StatisticsSummaryRow(null, stringResource(R.string.statistics_this_week), formatStatisticsGroupedCount(summary.thisWeek))
                StatisticsSummaryRow(
                    null,
                    stringResource(R.string.statistics_range_all_time),
                    if (summary.allTimeIsLowerBound) {
                        stringResource(
                            R.string.statistics_count_at_least_format,
                            formatStatisticsGroupedCount(summary.allTime),
                        )
                    } else {
                        formatStatisticsGroupedCount(summary.allTime)
                    },
                )
            }
        } else {
            Text(
                emptyText,
                style = MaterialTheme.typography.bodyMedium,
                color = hoshiSurfaces.muted,
            )
        }
    }
}
