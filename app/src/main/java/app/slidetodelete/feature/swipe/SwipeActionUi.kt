package app.slidetodelete.feature.swipe

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import app.slidetodelete.R
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.move.AlbumTarget
import app.slidetodelete.data.swipe.ActionBlock
import app.slidetodelete.data.swipe.SwipeAction
import app.slidetodelete.data.swipe.SwipeDirection
import app.slidetodelete.ui.theme.SwipeAlbumColor
import app.slidetodelete.ui.theme.SwipeDeleteColor
import app.slidetodelete.ui.theme.SwipeFavoriteColor
import app.slidetodelete.ui.theme.SwipeKeepColor
import app.slidetodelete.ui.theme.SwipeLaterColor
import app.slidetodelete.ui.theme.SwipeShareColor
import app.slidetodelete.ui.theme.SwipeShrinkColor

/** Fixed colour of an action, used over photos (stamps), on the round buttons and in the hint. */
val SwipeAction.color: Color
    get() = when (this) {
        SwipeAction.DELETE -> SwipeDeleteColor
        SwipeAction.KEEP -> SwipeKeepColor
        SwipeAction.LATER -> SwipeLaterColor
        SwipeAction.SHARE -> SwipeShareColor
        SwipeAction.FAVORITE -> SwipeFavoriteColor
        SwipeAction.MOVE_TO_ALBUM -> SwipeAlbumColor
        SwipeAction.SHRINK -> SwipeShrinkColor
    }

@get:DrawableRes
val SwipeAction.icon: Int
    get() = when (this) {
        SwipeAction.DELETE -> R.drawable.ic_delete
        SwipeAction.KEEP -> R.drawable.ic_check
        SwipeAction.LATER -> R.drawable.ic_schedule
        SwipeAction.SHARE -> R.drawable.ic_share
        SwipeAction.FAVORITE -> R.drawable.ic_star
        SwipeAction.MOVE_TO_ALBUM -> R.drawable.ic_drive_file_move
        SwipeAction.SHRINK -> R.drawable.ic_compress
    }

/** Full name, as in Settings and the accessibility actions. */
@get:StringRes
val SwipeAction.label: Int
    get() = when (this) {
        SwipeAction.DELETE -> R.string.swipe_action_delete
        SwipeAction.KEEP -> R.string.swipe_action_keep
        SwipeAction.LATER -> R.string.swipe_action_later
        SwipeAction.SHARE -> R.string.swipe_action_share
        SwipeAction.FAVORITE -> R.string.swipe_action_favorite
        SwipeAction.MOVE_TO_ALBUM -> R.string.swipe_action_album
        SwipeAction.SHRINK -> R.string.swipe_action_shrink
    }

/** Short label under the round button. */
@get:StringRes
val SwipeAction.buttonLabel: Int
    get() = when (this) {
        SwipeAction.DELETE -> R.string.swipe_action_delete
        SwipeAction.KEEP -> R.string.swipe_action_keep
        SwipeAction.LATER -> R.string.swipe_button_later
        SwipeAction.SHARE -> R.string.swipe_button_share
        SwipeAction.FAVORITE -> R.string.swipe_button_favorite
        SwipeAction.MOVE_TO_ALBUM -> R.string.swipe_button_album
        SwipeAction.SHRINK -> R.string.swipe_button_shrink
    }

@get:StringRes
val SwipeAction.stampLabel: Int
    get() = when (this) {
        SwipeAction.DELETE -> R.string.swipe_stamp_delete
        SwipeAction.KEEP -> R.string.swipe_stamp_keep
        SwipeAction.LATER -> R.string.swipe_stamp_later
        SwipeAction.SHARE -> R.string.swipe_stamp_share
        SwipeAction.FAVORITE -> R.string.swipe_stamp_favorite
        SwipeAction.MOVE_TO_ALBUM -> R.string.swipe_stamp_album
        SwipeAction.SHRINK -> R.string.swipe_stamp_shrink
    }

/** Lower-case description used in "Left: put on the delete list". */
@get:StringRes
val SwipeAction.hint: Int
    get() = when (this) {
        SwipeAction.DELETE -> R.string.swipe_hint_delete
        SwipeAction.KEEP -> R.string.swipe_hint_keep
        SwipeAction.LATER -> R.string.swipe_hint_later
        SwipeAction.SHARE -> R.string.swipe_hint_share
        SwipeAction.FAVORITE -> R.string.swipe_hint_favorite
        SwipeAction.MOVE_TO_ALBUM -> R.string.swipe_hint_album
        SwipeAction.SHRINK -> R.string.swipe_hint_shrink
    }

@get:StringRes
val SwipeDirection.label: Int
    get() = when (this) {
        SwipeDirection.LEFT -> R.string.swipe_direction_left
        SwipeDirection.RIGHT -> R.string.swipe_direction_right
        SwipeDirection.UP -> R.string.swipe_direction_up
        SwipeDirection.DOWN -> R.string.swipe_direction_down
    }

/** Rotation of ic_arrow_upward that points this way. */
val SwipeDirection.arrowRotation: Float
    get() = when (this) {
        SwipeDirection.LEFT -> -90f
        SwipeDirection.RIGHT -> 90f
        SwipeDirection.UP -> 0f
        SwipeDirection.DOWN -> 180f
    }

@get:StringRes
val ActionBlock.shortLabel: Int
    get() = when (this) {
        ActionBlock.NOT_FOR_AUDIO -> R.string.swipe_blocked_audio
        ActionBlock.ALBUM_REFUSES_TYPE -> R.string.swipe_blocked_album_type
    }

/** The accessible name of an action, naming the album for "Move to an album" once one is chosen. */
@Composable
fun actionName(action: SwipeAction, album: AlbumTarget?): String =
    if (action == SwipeAction.MOVE_TO_ALBUM && album != null) stringResource(R.string.swipe_action_album_named, album.name) else stringResource(action.label)

/** Hint description, naming the album when one is chosen. */
@Composable
fun actionHint(action: SwipeAction, album: AlbumTarget?): String =
    if (action == SwipeAction.MOVE_TO_ALBUM && album != null) stringResource(R.string.swipe_hint_album_named, album.name) else stringResource(action.hint)

/** Why [action] cannot be used on [item] right now, or null. */
fun blockOf(action: SwipeAction, item: MediaItem, album: AlbumTarget?): ActionBlock? =
    action.blockFor(item.type, album?.accepts(item.type))

/**
 * Whether [action] on [item] sends the card away. Share, blocked actions and "Move to an album" before an album is
 * chosen leave the card where it is (it springs back); the screen then shares, explains or opens the album picker.
 */
fun advancesCard(action: SwipeAction, item: MediaItem, album: AlbumTarget?): Boolean =
    action.advances && blockOf(action, item, album) == null && !(action == SwipeAction.MOVE_TO_ALBUM && album == null)
