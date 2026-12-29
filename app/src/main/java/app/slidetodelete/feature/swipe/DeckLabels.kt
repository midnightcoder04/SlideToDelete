package app.slidetodelete.feature.swipe

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import app.slidetodelete.R
import app.slidetodelete.data.categories.PhotoCategory
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.feature.smart.titleRes
import app.slidetodelete.ui.components.art.DeckArt
import app.slidetodelete.ui.components.art.art
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/** See the overload below. */
@Composable
@ReadOnlyComposable
fun deckTitle(deckId: DeckId, label: String? = null): String = deckTitle(LocalResources.current, deckId, label)

/** Display name of a deck. [label] is the folder name for folder decks and the saved name for saved filters. */
fun deckTitle(resources: Resources, deckId: DeckId, label: String? = null): String = when (deckId) {
    DeckId.All -> resources.getString(R.string.deck_all)
    DeckId.Screenshots -> resources.getString(R.string.deck_screenshots)
    DeckId.Videos -> resources.getString(R.string.deck_videos)
    DeckId.Largest -> resources.getString(R.string.deck_largest)
    DeckId.Random -> resources.getString(R.string.deck_random)
    DeckId.Audio -> resources.getString(R.string.deck_audio)
    DeckId.Round -> resources.getString(R.string.deck_round)
    DeckId.Later -> resources.getString(R.string.deck_later)
    DeckId.OnThisDay -> resources.getString(R.string.deck_on_this_day)
    is DeckId.Folder -> label?.takeIf { it.isNotBlank() } ?: resources.getString(R.string.home_folder_unknown)
    is DeckId.Month -> formatMonth(YearMonth.of(deckId.year, deckId.month))
    is DeckId.Category -> PhotoCategory.fromKey(deckId.categoryKey)?.let { resources.getString(it.titleRes()) } ?: resources.getString(R.string.deck_custom_unsaved)
    // Unsaved "swipe this filter" decks have no name of their own.
    is DeckId.Custom -> label?.takeIf { it.isNotBlank() } ?: resources.getString(R.string.deck_custom_unsaved)
}

/** One-line explanation of a built-in deck for the picker. */
@Composable
@ReadOnlyComposable
fun deckDescription(deckId: DeckId): String? = when (deckId) {
    DeckId.All -> stringResource(R.string.deck_all_body)
    DeckId.Screenshots -> stringResource(R.string.deck_screenshots_body)
    DeckId.Videos -> stringResource(R.string.deck_videos_body)
    DeckId.Largest -> stringResource(R.string.deck_largest_body)
    DeckId.Random -> stringResource(R.string.deck_random_body)
    DeckId.Audio -> stringResource(R.string.deck_audio_body)
    DeckId.Later -> stringResource(R.string.deck_later_body)
    is DeckId.Category -> stringResource(R.string.deck_category_body)
    else -> null
}

/** The drawing of a deck; folders and months normally show a photo of their own instead. */
fun DeckId.art(): DeckArt = when (this) {
    DeckId.Screenshots -> DeckArt.SCREENSHOTS
    DeckId.Videos -> DeckArt.VIDEOS
    DeckId.Largest -> DeckArt.LARGEST
    DeckId.Random, DeckId.Round -> DeckArt.RANDOM
    DeckId.Audio -> DeckArt.AUDIO
    DeckId.Later -> DeckArt.LATER
    is DeckId.Custom -> DeckArt.SAVED
    is DeckId.Category -> PhotoCategory.fromKey(categoryKey)?.art() ?: DeckArt.ALL
    DeckId.All, DeckId.OnThisDay, is DeckId.Folder, is DeckId.Month -> DeckArt.ALL
}

/** "May" in the device locale, for a tile under its year. */
fun formatMonthName(month: Int, locale: Locale = Locale.getDefault()): String =
    YearMonth.of(2000, month).format(DateTimeFormatter.ofPattern("LLLL", locale))

/** "May 2024" in the device locale (standalone month name). */
fun formatMonth(month: YearMonth, locale: Locale = Locale.getDefault()): String =
    month.format(DateTimeFormatter.ofPattern("LLLL yyyy", locale))
