# Suggestions for 2.0

Suggestions from a friend of the project, and what became of them in the Android app.

| # | Suggestion | Status in Android 2.0.0 |
|---|---|---|
| 1 | Improve the app icon | Done. Master in `docs/icon/icon-master.svg` (layers as named groups), previews next to it. |
| 2 | Option to delete photos that look similar | Existed in Smart cleanup. Now also a card on Home, and one tap adds all but the best shot of a group (or of every group) to the delete list. |
| 3 | Keep as a tick in the middle of the five swipe buttons | Done. With fewer directions it stays in the centre of the card; without a Keep direction there is no Keep button. |
| 4 | Rounded rectangles instead of circles for the bottom buttons | Done, also for the album chip, the sound button and Undo in full screen. |
| 5 | Satisfying animations without losing frames | Done, drawn without recomposition or layout, and off when system animations are off. On a Nothing Phone (3a) with 33,000 items, 1.4 to 1.6 % of frames were late, against 2.2 to 2.5 % before. |

Swipe directions did not change.
