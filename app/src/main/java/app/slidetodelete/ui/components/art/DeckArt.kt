package app.slidetodelete.ui.components.art

import app.slidetodelete.ui.components.art.Shade.DEEP
import app.slidetodelete.ui.components.art.Shade.GOLD
import app.slidetodelete.ui.components.art.Shade.GREEN
import app.slidetodelete.ui.components.art.Shade.MAIN
import app.slidetodelete.ui.components.art.Shade.PALE
import app.slidetodelete.ui.components.art.Shade.RED
import app.slidetodelete.ui.components.art.Shade.WHITE
import app.slidetodelete.data.categories.PhotoCategory
import app.slidetodelete.ui.theme.AccentTone

/**
 * The app's own drawings for decks, tools and cleanup suggestions, on a 48 x 48 canvas (see [ArtTile] for drawing them).
 * Each uses three shades of its [tone] plus a few fixed colours, so a drawing looks nearly the same in light and dark
 * themes: only the tile behind it changes, and [DEEP] is lighter on dark. Original artwork.
 */
enum class DeckArt(val tone: AccentTone, draw: ArtBuilder.() -> Unit) {
    // Decks
    ALL(AccentTone.INDIGO, {
        turn(-15, 24, 42) { rect(DEEP, 11, 9, 24, 29, 4) }
        turn(13, 24, 42) { rect(MAIN, 13, 9, 24, 29, 4) }
        rect(WHITE, 12, 10, 24, 30, 4)
        rect(PALE, 14.5, 12.5, 19, 20, 2.5)
        circle(GOLD, 28.5, 18, 2.6)
        path(MAIN, "M14.5,29.5l6.5,-8l5,6l3,-3.5l4.5,5.5v0.5a2.5,2.5 0 0 1 -2.5,2.5h-14a2.5,2.5 0 0 1 -2.5,-2.5z")
    }),
    SCREENSHOTS(AccentTone.VIOLET, {
        rect(DEEP, 14, 4, 20, 40, 5)
        rect(PALE, 16.5, 8, 15, 32, 2)
        rect(WHITE, 19, 12, 10, 3, 1.5)
        rect(MAIN, 19, 18, 10, 10, 2)
        rect(WHITE, 19, 31, 6.5, 3, 1.5)
        line(MAIN, "M7,19v-6.5h6.5M41,19v-6.5h-6.5M7,29v6.5h6.5M41,29v6.5h-6.5", 3)
    }),
    VIDEOS(AccentTone.TEAL, {
        rect(DEEP, 5, 9, 38, 30, 5)
        rect(PALE, 8, 13, 3.5, 4.5, 1.2)
        rect(PALE, 8, 21.75, 3.5, 4.5, 1.2)
        rect(PALE, 8, 30.5, 3.5, 4.5, 1.2)
        rect(PALE, 36.5, 13, 3.5, 4.5, 1.2)
        rect(PALE, 36.5, 21.75, 3.5, 4.5, 1.2)
        rect(PALE, 36.5, 30.5, 3.5, 4.5, 1.2)
        rect(MAIN, 14, 12, 20, 24, 2.5)
        circle(WHITE, 24, 24, 7)
        path(DEEP, "M21.9,20.2v7.6l6.3,-3.8z")
    }),
    LARGEST(AccentTone.AMBER, {
        rect(MAIN, 5, 7, 21, 33, 4)
        circle(PALE, 19.5, 14, 2.6)
        path(DEEP, "M5,33l7,-9l5,6.5l3,-3.5l6,7v2a4,4 0 0 1 -4,4h-13a4,4 0 0 1 -4,-4z")
        rect(DEEP, 29, 20, 9, 20, 3)
        rect(MAIN, 40.5, 31, 4, 9, 1.8)
    }),
    RANDOM(AccentTone.ROSE, {
        turn(16, 33, 15) {
            rect(DEEP, 25, 7, 16, 16, 4.5)
            circle(PALE, 29.5, 11.5, 1.6)
            circle(PALE, 36.5, 18.5, 1.6)
        }
        turn(-12, 18, 28) {
            rect(MAIN, 6, 16.5, 24, 24, 6)
            circle(WHITE, 12, 22.5, 2.2)
            circle(WHITE, 24, 22.5, 2.2)
            circle(WHITE, 18, 28.5, 2.2)
            circle(WHITE, 12, 34.5, 2.2)
            circle(WHITE, 24, 34.5, 2.2)
        }
    }),
    LATER(AccentTone.INDIGO, {
        turn(-10, 20, 26) { rect(DEEP, 7, 8, 24, 32, 4) }
        rect(MAIN, 11, 7, 25, 32, 4)
        rect(PALE, 14, 10, 19, 17, 2.5)
        circle(WHITE, 33, 33, 10.5)
        circle(GOLD, 33, 33, 8.5)
        line(DEEP, "M33,28v5.5l3.6,2.2", 2.6)
    }),
    SAVED(AccentTone.TEAL, {
        rect(MAIN, 6, 9, 34, 32, 5)
        line(WHITE, "M13,19h10M13,26h20M13,33h13", 2.8)
        path(GOLD, "M28,5h10v18l-5,-4.2l-5,4.2z")
    }),

    // Photo categories
    DOCUMENTS(AccentTone.INDIGO, {
        turn(9, 24, 24) { rect(MAIN, 11, 6, 26, 36, 4) }
        path(WHITE, "M14,6h14l8,8v25a3,3 0 0 1 -3,3h-19a3,3 0 0 1 -3,-3v-30a3,3 0 0 1 3,-3z")
        path(DEEP, "M28,6l8,8h-6a2,2 0 0 1 -2,-2z")
        line(MAIN, "M16.5,21h14M16.5,27.5h14M16.5,34h8", 2.4)
    }),
    FOOD(AccentTone.AMBER, {
        path(MAIN, "M7,21a17,13 0 0 1 34,0z")
        circle(PALE, 17, 15, 1.2)
        circle(PALE, 24, 12.5, 1.2)
        circle(PALE, 31, 15, 1.2)
        rect(DEEP, 7, 27, 34, 6.5, 3)
        line(GREEN, "M8,24q4,4 8,0q4,4 8,0q4,4 8,0q4,4 8,0", 3.4)
        path(MAIN, "M8,35.5h32v0.5a6,6 0 0 1 -6,6h-20a6,6 0 0 1 -6,-6z")
    }),
    ANIMALS(AccentTone.SLATE, {
        path(MAIN, "M10,8a1.6,1.6 0 0 1 2.4,-1.2l7.6,5.2h8l7.6,-5.2a1.6,1.6 0 0 1 2.4,1.2l2,17a16,16 0 0 1 -32,0z")
        path(PALE, "M12.7,11.5l4.6,3.2l-5.2,4.4zM35.3,11.5l-4.6,3.2l5.2,4.4z")
        circle(WHITE, 24, 32.5, 7)
        circle(DEEP, 17, 25, 2.2)
        circle(DEEP, 31, 25, 2.2)
        path(RED, "M21.8,29h4.4l-2.2,2.6z")
        line(DEEP, "M24,31.5v1.8q-2.6,2.6 -4.4,0.4M24,33.3q2.6,2.6 4.4,0.4", 1.5)
    }),
    LANDSCAPES(AccentTone.GREEN, {
        circle(GOLD, 35, 13, 5.5)
        path(DEEP, "M4,40L17.4,14.6a1.8,1.8 0 0 1 3.2,0L34,40z")
        path(WHITE, "M14.7,19.7L17.4,14.6a1.8,1.8 0 0 1 3.2,0l2.7,5.1l-2.6,2.6l-2,-2l-1.8,2z")
        path(MAIN, "M16,40l14.6,-15.4a2,2 0 0 1 2.9,0L44.5,37.5a1.5,1.5 0 0 1 -1.2,2.5z")
    }),
    VEHICLES(AccentTone.ROSE, {
        path(
            MAIN,
            "M4.5,32v-6a4,4 0 0 1 3.3,-3.9l4.7,-1l5,-7.6a4,4 0 0 1 3.4,-1.8h8.8a4,4 0 0 1 3.5,2l4.1,7.3l3.4,0.9" +
                "a3.8,3.8 0 0 1 2.8,3.7v6.4a2,2 0 0 1 -2,2h-35a2,2 0 0 1 -2,-2z",
        )
        path(PALE, "M17,21l3.4,-5.2a1.6,1.6 0 0 1 1.4,-0.8h2.2v6zM26.8,15h2.7a1.6,1.6 0 0 1 1.4,0.8l2.9,5.2h-7z")
        circle(DEEP, 14, 34, 5.2)
        circle(WHITE, 14, 34, 2)
        circle(DEEP, 34, 34, 5.2)
        circle(WHITE, 34, 34, 2)
        rect(GOLD, 40, 25.5, 3.5, 3, 1.4)
    }),
    PEOPLE(AccentTone.VIOLET, {
        circle(MAIN, 33, 16, 6)
        path(MAIN, "M22,41a11,14 0 0 1 22,0z")
        path(DEEP, "M4,42a14,14.5 0 0 1 28,0z")
        circle(WHITE, 18, 18, 9.8)
        circle(PALE, 18, 18, 8.2)
        path(DEEP, "M9.8,17.5a8.2,8.2 0 0 1 16.4,0q-5,0 -8,-4q-3,4 -8.4,4z")
        line(DEEP, "M15,21.3q3,2.8 6,0", 1.6)
    }),

    // Tools
    SMART(AccentTone.INDIGO, {
        rect(MAIN, 5, 13, 28, 29, 5)
        path(PALE, "M9,35l6.5,-8.5l5,6l3,-3.5l5.5,6.5v0.5a2,2 0 0 1 -2,2h-16a2,2 0 0 1 -2,-2z")
        glint(33, 14.5, Glint(peak = 1.2f, turn = 20f)) {
            path(GOLD, "M33,3q1.7,9.8 11.5,11.5q-9.8,1.7 -11.5,11.5q-1.7,-9.8 -11.5,-11.5q9.8,-1.7 11.5,-11.5z")
        }
        glint(39, 34.5, Glint(peak = 1.45f, turn = -25f, delay = 0.25f)) {
            path(GOLD, "M39,29q0.8,4.7 5.5,5.5q-4.7,0.8 -5.5,5.5q-0.8,-4.7 -5.5,-5.5q4.7,-0.8 5.5,-5.5z")
        }
        // Only there while the drawing sparkles.
        glint(11, 7.5, Glint(rest = 0f, delay = 0.4f)) {
            path(GOLD, "M11,3q0.7,3.8 4.5,4.5q-3.8,0.7 -4.5,4.5q-0.7,-3.8 -4.5,-4.5q3.8,-0.7 4.5,-4.5z")
        }
    }),
    COMPRESS(AccentTone.TEAL, {
        rect(MAIN, 7, 17, 34, 14, 3.5)
        path(PALE, "M11,28l6.5,-7l4.5,4.5l3,-3l5.5,5.5z")
        circle(GOLD, 34, 22, 2.2)
        path(DEEP, "M24,14.5l-6.5,-6h4.2v-4.5h4.6v4.5h4.2zM24,33.5l-6.5,6h4.2v4.5h4.6v-4.5h4.2z")
    }),
    UNUSED_APPS(AccentTone.ROSE, {
        rect(MAIN, 6, 6, 16, 16, 5)
        circle(WHITE, 14, 14, 3.6)
        rect(DEEP, 26, 6, 16, 16, 5)
        path(WHITE, "M31.5,10.2v7.6l6.4,-3.8z")
        rect(DEEP, 6, 26, 16, 16, 5)
        line(WHITE, "M10.5,34.3l2.6,2.6l4.6,-5.6", 2.4)
        rect(MAIN, 26, 26, 16, 16, 5, 0.4)
        path(DEEP, "M35.2,29.2a5.2,5.2 0 1 0 3.9,7.3a4.6,4.6 0 0 1 -3.9,-7.3z")
    }),
    STORAGE_MAP(AccentTone.GREEN, {
        rect(MAIN, 5, 7, 21, 34, 4)
        rect(WHITE, 9, 11, 9, 3, 1.5, 0.8)
        rect(DEEP, 28.5, 7, 14.5, 17, 4)
        rect(GOLD, 28.5, 26.5, 14.5, 6.5, 2.5)
        rect(MAIN, 28.5, 35.5, 6, 5.5, 2)
        rect(DEEP, 37, 35.5, 6, 5.5, 2)
    }),
    AUDIO(AccentTone.AMBER, {
        circle(DEEP, 20, 27, 15.5)
        circle(MAIN, 20, 27, 6)
        circle(WHITE, 20, 27, 2)
        line(PALE, "M9.8,23.5a11,11 0 0 1 6,-6.8", 1.6)
        circle(MAIN, 33.5, 30.5, 5)
        line(MAIN, "M37,30.5v-23l6,4.5", 3.2)
    }),
    MOVES(AccentTone.VIOLET, {
        turn(-9, 15, 20) {
            rect(MAIN, 5, 7, 20, 25, 4)
            circle(GOLD, 19, 13, 2.2)
            path(PALE, "M7.5,26.5l5,-6.5l4,5l2,-2.5l4,4.5v0.5a2,2 0 0 1 -2,2h-11a2,2 0 0 1 -2,-2z")
        }
        path(DEEP, "M27,16h9l7,7v16a4,4 0 0 1 -4,4h-12a4,4 0 0 1 -4,-4v-19a4,4 0 0 1 4,-4z")
        line(GOLD, "M28,20v3.5M32,20v3.5M36,21.5v2", 2)
        line(WHITE, "M33,28v9M29,33.5l4,4l4,-4", 2.6)
    }),

    // Cleanups that are not a deck or a tool
    TRASH(AccentTone.ROSE, {
        rect(DEEP, 19, 6, 10, 7, 2.5)
        rect(DEEP, 9, 10, 30, 6, 2.5)
        rect(MAIN, 12, 18, 24, 24, 4)
        rect(PALE, 17, 23, 3, 14, 1.5)
        rect(PALE, 22.5, 23, 3, 14, 1.5)
        rect(PALE, 28, 23, 3, 14, 1.5)
    }),
    DUPLICATES(AccentTone.INDIGO, {
        rect(DEEP, 5, 5, 25, 27, 4)
        circle(GOLD, 11, 11, 2.4)
        rect(WHITE, 14.5, 13.5, 28, 30, 5.5)
        rect(MAIN, 16.5, 15.5, 24, 26, 4)
        circle(GOLD, 34, 21.5, 2.4)
        path(PALE, "M20,35l5.5,-7l4,5l2.5,-3l5,5.5v0.5a2,2 0 0 1 -2,2h-13a2,2 0 0 1 -2,-2z")
    }),
    SIMILAR(AccentTone.TEAL, {
        turn(-15, 22, 42) { rect(DEEP, 9, 9, 23, 28, 4) }
        rect(WHITE, 12.5, 6.5, 26, 31, 5)
        rect(MAIN, 14.5, 8.5, 22, 27, 3.5)
        circle(PALE, 25.5, 18.5, 5)
        path(PALE, "M17,33a8.5,8 0 0 1 17,0z")
        circle(WHITE, 36, 35.5, 8.5)
        circle(GREEN, 36, 35.5, 7)
        line(WHITE, "M32.6,35.7l2.5,2.5l4.4,-5", 2.4)
    }),
    CHAT(AccentTone.GREEN, {
        path(DEEP, "M24,20h15a5,5 0 0 1 5,5v10a5,5 0 0 1 -5,5v4l-5.5,-4h-9.5a5,5 0 0 1 -5,-5v-10a5,5 0 0 1 5,-5z")
        path(WHITE, "M9,3h22a7,7 0 0 1 7,7v13a7,7 0 0 1 -7,7h-13l-8.5,7v-7.2a7,7 0 0 1 -7.5,-6.8v-13a7,7 0 0 1 7,-7z")
        path(MAIN, "M9,5h22a5,5 0 0 1 5,5v13a5,5 0 0 1 -5,5h-13.7l-6.3,5.2v-5.2h-2a5,5 0 0 1 -5,-5v-13a5,5 0 0 1 5,-5z")
        circle(GOLD, 29, 11.5, 2.3)
        path(PALE, "M8,24l6.5,-9l5,6l3,-3.5l6,6.5z")
    }),
    DUPLICATE_FILES(AccentTone.SLATE, {
        path(DEEP, "M9,5h13l7,7v18a3.5,3.5 0 0 1 -3.5,3.5h-16.5a3.5,3.5 0 0 1 -3.5,-3.5v-21.5a3.5,3.5 0 0 1 3.5,-3.5z")
        path(WHITE, "M20,12h13.5l9.5,9.5v18a5,5 0 0 1 -5,5h-18a5,5 0 0 1 -5,-5v-22.5a5,5 0 0 1 5,-5z")
        path(MAIN, "M20.5,14h11.5l9,9v16a3.5,3.5 0 0 1 -3.5,3.5h-17a3.5,3.5 0 0 1 -3.5,-3.5v-21.5a3.5,3.5 0 0 1 3.5,-3.5z")
        path(PALE, "M32,14l9,9h-7a2,2 0 0 1 -2,-2z")
        line(WHITE, "M22,28.5h13M22,34.5h9", 2.4)
    }),
    BLURRY(AccentTone.AMBER, {
        rect(MAIN, 3, 9, 32, 30, 5, 0.35)
        rect(MAIN, 13, 9, 32, 30, 5, 0.35)
        rect(MAIN, 8, 9, 32, 30, 5)
        circle(PALE, 19, 20, 5, 0.45)
        circle(PALE, 29, 20, 5, 0.45)
        circle(PALE, 24, 20, 5.5)
        path(PALE, "M10,36a9,9.5 0 0 1 18,0z", 0.45)
        path(PALE, "M20,36a9,9.5 0 0 1 18,0z", 0.45)
        path(PALE, "M14.5,36a9.5,10 0 0 1 19,0z")
    }),
    DARK(AccentTone.SLATE, {
        rect(MAIN, 5, 8, 38, 32, 5)
        rect(DEEP, 8, 11, 32, 26, 3)
        path(GOLD, "M31,14a6,6 0 1 0 5.6,8.6a5,5 0 0 1 -5.6,-8.6z")
        circle(PALE, 14, 17, 1.2)
        circle(PALE, 20.5, 14.5, 0.9)
        circle(PALE, 18.5, 21.5, 0.9)
        path(MAIN, "M8,33.5l7.5,-7.5l6,6l4,-3.5l8,8.5h-22.5a3,3 0 0 1 -3,-3z")
    }),
    SCREEN_RECORDINGS(AccentTone.ROSE, {
        rect(DEEP, 9, 4, 21, 40, 5)
        rect(PALE, 11.5, 8, 16, 32, 2)
        rect(MAIN, 14, 12, 11, 8, 2)
        rect(WHITE, 14, 23, 9, 3, 1.5)
        circle(WHITE, 32, 32, 11)
        circle(MAIN, 32, 32, 9)
        circle(WHITE, 32, 32, 6.5)
        circle(RED, 32, 32, 4.8)
    }),
    LONG_VIDEOS(AccentTone.INDIGO, {
        rect(DEEP, 4, 7, 36, 28, 5)
        rect(PALE, 6.8, 11, 3.2, 4, 1.2)
        rect(PALE, 6.8, 19, 3.2, 4, 1.2)
        rect(PALE, 6.8, 27, 3.2, 4, 1.2)
        rect(MAIN, 12.5, 10, 24.5, 22, 2.5)
        path(WHITE, "M18.5,14.5v11l9,-5.5z")
        circle(WHITE, 34, 33, 11)
        circle(GOLD, 34, 33, 9)
        line(DEEP, "M34,27.5v5.5l3.8,2.4", 2.4)
    }),
    MOTION_PHOTOS(AccentTone.ROSE, {
        line(DEEP, "M4,15h6M2.5,24h7.5M4,33h6", 2.8)
        rect(MAIN, 13, 7, 31, 34, 5)
        circle(GOLD, 36.5, 14.5, 2.6)
        path(PALE, "M16,35l8,-9.5l6,6.5l3.5,-4l7.5,8.5a3,3 0 0 1 -2.5,1.5h-19.5a3,3 0 0 1 -3,-3z")
        circle(WHITE, 24, 18, 6.5)
        path(DEEP, "M22,14.4v7.2l6,-3.6z")
    }),
    DOWNLOADS(AccentTone.TEAL, {
        path(MAIN, "M5,27h9.5l3,5h13l3,-5h9.5v11a5,5 0 0 1 -5,5h-28a5,5 0 0 1 -5,-5z")
        path(DEEP, "M9.5,17h29l4.5,10h-9.5l-3,5h-13l-3,-5h-9.5z")
        path(GOLD, "M20.5,4h7v12h6.5l-10,11l-10,-11h6.5z")
    }),
    EMPTY_FOLDERS(AccentTone.AMBER, {
        path(DEEP, "M9,8h10l4.5,5h15.5a4,4 0 0 1 4,4v18a4,4 0 0 1 -4,4h-30a4,4 0 0 1 -4,-4v-23a4,4 0 0 1 4,-4z")
        rect(WHITE, 9, 17, 30, 14, 2)
        path(MAIN, "M4.5,24h39a2,2 0 0 1 2,2.4l-2.4,12.4a4,4 0 0 1 -3.9,3.2h-30.4a4,4 0 0 1 -3.9,-3.2l-2.4,-12.4a2,2 0 0 1 2,-2.4z")
        line(PALE, "M19,33h10", 2.8)
    }),
    ;

    /** Back to front. */
    internal val shapes: List<ArtShape> = ArtBuilder().apply(draw).shapes
}

fun PhotoCategory.art(): DeckArt = when (this) {
    PhotoCategory.DOCUMENTS -> DeckArt.DOCUMENTS
    PhotoCategory.FOOD -> DeckArt.FOOD
    PhotoCategory.ANIMALS -> DeckArt.ANIMALS
    PhotoCategory.LANDSCAPES -> DeckArt.LANDSCAPES
    PhotoCategory.VEHICLES -> DeckArt.VEHICLES
    PhotoCategory.PEOPLE -> DeckArt.PEOPLE
}
