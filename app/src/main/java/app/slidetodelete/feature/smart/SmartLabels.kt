package app.slidetodelete.feature.smart

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.res.stringResource
import app.slidetodelete.R
import app.slidetodelete.data.categories.CategoryKeys
import app.slidetodelete.data.smart.AgePreset
import app.slidetodelete.data.smart.ChatApp
import app.slidetodelete.data.smart.ChatMediaType
import app.slidetodelete.data.smart.SmartCard
import app.slidetodelete.ui.components.art.DeckArt
import app.slidetodelete.ui.theme.StorageCategory

/** What a cleanup holds, for its colour: the same category colours as the Home ring and the Storage map. */
fun SmartCard.category(): StorageCategory = when (this) {
    SmartCard.DUPLICATES, SmartCard.SIMILAR, SmartCard.BLURRY, SmartCard.DARK, SmartCard.SCREENSHOTS,
    SmartCard.CHAT_MEDIA, SmartCard.MOTION_PHOTOS, SmartCard.CATEGORY -> StorageCategory.PHOTOS
    SmartCard.SCREEN_RECORDINGS, SmartCard.LARGE_VIDEOS, SmartCard.LONG_VIDEOS -> StorageCategory.VIDEOS
    SmartCard.DOWNLOADS, SmartCard.DUPLICATE_FILES -> StorageCategory.DOCUMENTS
    SmartCard.EMPTY_FOLDERS -> StorageCategory.OTHER
}

fun SmartCard.art(): DeckArt = when (this) {
    SmartCard.DUPLICATES -> DeckArt.DUPLICATES
    SmartCard.SIMILAR -> DeckArt.SIMILAR
    SmartCard.BLURRY -> DeckArt.BLURRY
    SmartCard.DARK -> DeckArt.DARK
    SmartCard.SCREENSHOTS -> DeckArt.SCREENSHOTS
    SmartCard.SCREEN_RECORDINGS -> DeckArt.SCREEN_RECORDINGS
    SmartCard.CHAT_MEDIA -> DeckArt.CHAT
    SmartCard.LARGE_VIDEOS -> DeckArt.VIDEOS
    SmartCard.LONG_VIDEOS -> DeckArt.LONG_VIDEOS
    SmartCard.MOTION_PHOTOS -> DeckArt.MOTION_PHOTOS
    SmartCard.DOWNLOADS -> DeckArt.DOWNLOADS
    SmartCard.EMPTY_FOLDERS -> DeckArt.EMPTY_FOLDERS
    SmartCard.DUPLICATE_FILES -> DeckArt.DUPLICATE_FILES
    SmartCard.CATEGORY -> DeckArt.SMART
}

@StringRes
fun SmartCard.titleRes(): Int = when (this) {
    SmartCard.DUPLICATES -> R.string.smart_duplicates_title
    SmartCard.SIMILAR -> R.string.smart_similar_title
    SmartCard.BLURRY -> R.string.smart_blurry_title
    SmartCard.DARK -> R.string.smart_dark_title
    SmartCard.SCREENSHOTS -> R.string.smart_screenshots_title
    SmartCard.SCREEN_RECORDINGS -> R.string.smart_recordings_title
    SmartCard.CHAT_MEDIA -> R.string.smart_chat_title
    SmartCard.LARGE_VIDEOS -> R.string.smart_large_videos_title
    SmartCard.LONG_VIDEOS -> R.string.smart_long_videos_title
    SmartCard.MOTION_PHOTOS -> R.string.smart_motion_photos_title
    SmartCard.DOWNLOADS -> R.string.smart_downloads_title
    SmartCard.EMPTY_FOLDERS -> R.string.smart_empty_folders_title
    SmartCard.DUPLICATE_FILES -> R.string.smart_duplicate_files_title
    SmartCard.CATEGORY -> R.string.smart_category_card_title
}

@StringRes
fun SmartCard.bodyRes(): Int = when (this) {
    SmartCard.DUPLICATES -> R.string.smart_duplicates_body
    SmartCard.SIMILAR -> R.string.smart_similar_body
    SmartCard.BLURRY -> R.string.smart_blurry_body
    SmartCard.DARK -> R.string.smart_dark_body
    SmartCard.SCREENSHOTS -> R.string.smart_screenshots_body
    SmartCard.SCREEN_RECORDINGS -> R.string.smart_recordings_body
    SmartCard.CHAT_MEDIA -> R.string.smart_chat_body
    SmartCard.LARGE_VIDEOS -> R.string.smart_large_videos_body
    SmartCard.LONG_VIDEOS -> R.string.smart_long_videos_body
    SmartCard.MOTION_PHOTOS -> R.string.smart_motion_photos_body
    SmartCard.DOWNLOADS -> R.string.smart_downloads_body
    SmartCard.EMPTY_FOLDERS -> R.string.smart_empty_folders_body
    SmartCard.DUPLICATE_FILES -> R.string.smart_duplicate_files_body
    SmartCard.CATEGORY -> R.string.smart_category_card_body
}

/** Label for a Browse filter chip showing a stored smart-cleanup result. */
@Composable
@ReadOnlyComposable
fun smartSetLabel(setKey: String): String = when {
    setKey == app.slidetodelete.data.swipe.DeckId.Later.SET_KEY -> stringResource(R.string.deck_later)
    setKey.startsWith(app.slidetodelete.data.map.StorageMapRepository.SET_PREFIX) -> stringResource(R.string.feature_map_title)
    CategoryKeys.categoryOf(setKey) != null -> stringResource(CategoryKeys.categoryOf(setKey)!!.titleRes())
    else -> SmartCard.fromSetKey(setKey)?.let { stringResource(it.titleRes()) } ?: stringResource(R.string.feature_smart_title)
}

@StringRes
fun ChatApp.labelRes(): Int = when (this) {
    ChatApp.WHATSAPP -> R.string.smart_chat_app_whatsapp
    ChatApp.WHATSAPP_BUSINESS -> R.string.smart_chat_app_whatsapp_business
    ChatApp.TELEGRAM -> R.string.smart_chat_app_telegram
    ChatApp.SIGNAL -> R.string.smart_chat_app_signal
    ChatApp.VIBER -> R.string.smart_chat_app_viber
    ChatApp.MESSENGER -> R.string.smart_chat_app_messenger
    ChatApp.WECHAT -> R.string.smart_chat_app_wechat
    ChatApp.LINE -> R.string.smart_chat_app_line
    ChatApp.DISCORD -> R.string.smart_chat_app_discord
    ChatApp.SNAPCHAT -> R.string.smart_chat_app_snapchat
    ChatApp.INSTAGRAM -> R.string.smart_chat_app_instagram
}

@StringRes
fun ChatMediaType.labelRes(): Int = when (this) {
    ChatMediaType.IMAGE -> R.string.smart_chat_type_image
    ChatMediaType.VIDEO -> R.string.smart_chat_type_video
    ChatMediaType.GIF -> R.string.smart_chat_type_gif
}

@StringRes
fun AgePreset.labelRes(): Int = when (this) {
    AgePreset.DAYS_30 -> R.string.smart_age_30_days
    AgePreset.MONTHS_6 -> R.string.smart_age_6_months
    AgePreset.YEAR_1 -> R.string.smart_age_1_year
}
