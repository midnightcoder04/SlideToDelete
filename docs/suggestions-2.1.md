# Suggestions for 2.1

What was asked for, by a friend of the project and by its owner, and what became of it in the Android app.

| # | Suggestion | Status in Android 2.1.0 |
|---|---|---|
| 1 | All photos, Screenshots, Videos and Largest first share one grey icon: use our own art | Done, also for categories, Tools and the Home list. Drawn in code (`ui/components/art/DeckArt.kt`), so it follows the theme and needs no image files. |
| 2 | Move "Set a goal" off Home | Done. It is in Stats; Home has a thin line while a goal is set. |
| 3 | Comparing duplicates and similar photos is hard in small tiles, and tapping only selects | Done. One group at a time, side by side and full screen comparing with a shared zoom; tapping opens, the round mark selects. |
| 4 | Let Smart cleanup stand out a little | Done. Its drawing sparkles every few seconds. |
| 5 | More intuitive and comfortable overall | Start in one tap, deck tiles with clearer progress, jump buttons, a menu on decks, a tidier Review, photo details on the card, photos that open from their place. |

Asked about and left out: a similar-shots button while swiping, swipe sensitivity, another finish screen, simpler Settings.
