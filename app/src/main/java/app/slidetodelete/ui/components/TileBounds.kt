package app.slidetodelete.ui.components

import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.toSize

/**
 * Where the tiles of a grid are, so the full-screen viewer can grow a photo out of its tile and shrink it back. Tiles
 * only leave their coordinates here; the position is worked out when a photo opens or closes, so scrolling costs nothing.
 */
@Stable
class TileBounds {
    private val tiles = HashMap<Long, LayoutCoordinates>()

    /** The tile of [id] on the screen, or null while it is not laid out (scrolled away). */
    fun onScreen(id: Long): Rect? = tiles[id]?.takeIf { it.isAttached }?.let { Rect(it.positionOnScreen(), it.size.toSize()) }

    internal fun put(id: Long, coordinates: LayoutCoordinates) {
        tiles[id] = coordinates
    }

    internal fun remove(id: Long, coordinates: LayoutCoordinates?) {
        if (tiles[id] === coordinates) tiles.remove(id)
    }
}

/** Reports this tile to [bounds] as the place of item [id]. */
fun Modifier.tileBounds(bounds: TileBounds?, id: Long): Modifier = if (bounds == null) this else this then TileBoundsElement(bounds, id)

private data class TileBoundsElement(val bounds: TileBounds, val id: Long) : ModifierNodeElement<TileBoundsNode>() {
    override fun create() = TileBoundsNode(bounds, id)

    override fun update(node: TileBoundsNode) = node.update(bounds, id)

    override fun InspectorInfo.inspectableProperties() {
        name = "tileBounds"
    }
}

private class TileBoundsNode(private var bounds: TileBounds, private var id: Long) : Modifier.Node(), LayoutAwareModifierNode {
    private var coordinates: LayoutCoordinates? = null

    override fun onPlaced(coordinates: LayoutCoordinates) {
        this.coordinates = coordinates
        bounds.put(id, coordinates)
    }

    fun update(bounds: TileBounds, id: Long) {
        if (bounds === this.bounds && id == this.id) return
        this.bounds.remove(this.id, coordinates)
        this.bounds = bounds
        this.id = id
        coordinates?.let { bounds.put(id, it) }
    }

    override fun onDetach() {
        bounds.remove(id, coordinates)
        coordinates = null
    }
}
