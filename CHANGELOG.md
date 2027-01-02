# Changelog

All notable changes to SlideToDelete. Android versions follow `versionName` in `app/build.gradle.kts`, iOS versions
`MARKETING_VERSION` in `ios/Config/App.xcconfig`.

## iOS, next version (not uploaded)

- "Decide later" has a deck of its own on the Swipe tab with everything you put off, in any deck. It stays out of the deck
  you put it off in, still shows in others, and leaves the pile once you decide. Earlier skips are on it too.
- The swipes are chosen on a card with a label on every side, in the welcome screens and in Tools. Several sides can do the
  same.
- "Favourites instead of Decide later" in Tools, Swipe actions, turns every Decide later swipe into a favourite.

## 3.0.0

- Going back slides the screen off to the side, also with the back gesture, where it follows your finger. It no longer
  shrinks first.
- Large text: sizes that count up stay on one line, and progress texts keep their height, so cards no longer jump.
- Smart cleanup: "Check again" on the top card looks for new and missed photos, or starts over.
- Smart cleanup no longer says "Nothing found" or "up to date" while the library is still being read or checked. Duplicates
  are checked first, photos that could not be opened are tried again, and it says how many photos are left out.
- Smart cleanup is much faster with a large library, and similar, blurry and dark photos no longer wait for the sorting into
  categories. Each card shows what was found so far; progress is on the top card only.

## 2.5.0

- Tapping a photo or video on the swipe card no longer opens another view. Pinch to zoom right on the card; the picture
  goes back when you lift your fingers.
- "Full screen" in Settings, Swipe actions, fills the whole screen while you swipe (off at first). Back, Undo, the delete
  list and the menu stay visible, and Back leaves the deck directly.
- "Swipe sideways to browse" in Settings, Advanced (off at first): left and right move through a deck like a gallery, up
  puts on the delete list and down shares. Photos you pass are not marked, and each deck opens where you stopped.
- Home says how much space the trash still takes, from 100 MB, with a button that opens the trash and asks whether to
  empty it.
- A filter button on the Swipe tab: choose type, size, date, folder, video length, resolution or category, see how much
  matches, and swipe just that. Save it to keep it as a deck.

## 2.4.0

- Settings is a short page now: swipe actions, protection, reminders and appearance as one row each with the current
  value, and "Skip trash". Delete prompts, folder access, compression, auto-shrink, buttons on the card, audio and the
  resets are under Advanced. Nothing was removed and no default changed.
- "Add folders" on the storage map opens Folder access directly.

## 2.3.0

- "Decide later" has a deck of its own on the Swipe tab with everything you put off, in any deck. It stays out of the deck
  you put it off in, still shows in others, and leaves the pile once you decide. Earlier skips are on it too. Hold the deck
  to see them all in Browse.
- The swipes are chosen on a card with a label on every side, as a page of the introduction and in Settings. Several sides
  can do the same; choosing an action no longer swaps two sides.
- "Favourites instead of Decide later" in Settings, Swipe actions, turns every Decide later swipe into a favourite.

## iOS 1.0.0 (not released yet)

The first version for iPhone and iPad (iOS 27 and later), written in Swift.

- Swipe decks with all seven actions, unlimited undo, full screen without buttons, quick rounds, a month checklist and
  "On this day". The card has no buttons under it unless you turn them on in Tools; Undo is at the top. The word for the
  action stays in place while you swipe, and full screen has a back button.
- Review before anything is deleted; iOS asks once more and keeps items in Recently Deleted.
- Browse with filters, saved filters, a viewer, and protected favourites and albums.
- Smart cleanup: duplicates, similar photos with a side-by-side view, blurry and dark photos, old screenshots, recordings
  and large videos. Similar photos are also on Home, with "Keep best".
- Of nearly equally sharp similar photos, the one with the most pixels is suggested, not a smaller copy.
- Only on iOS: the "Biggest on this device" deck, and copying text from a screenshot before deleting it.
- Smaller copies of photos and videos, trimming, and stills from Live Photos.
- Limit the app to some albums: tap the title of Browse, or "Choose albums instead" on the last welcome page. All photos
  is the default.
- Videos have a line at the bottom to jump to any part. Hold the right side to play at double speed, the left to rewind.
- Swiping from the left edge goes back in decks, full screen, the side-by-side view and trimming.
- Copies to a USB drive with a byte check, and duplicate and large files in a folder.
- Widgets, a Control Center button, Siri and Shortcuts, reminders, goals and stats with a card to share.

## 2.2.0

- Swiping: the card no longer has action buttons, only Undo, and its info line is just size and date (tap it for the rest).
  The buttons can be turned back on in Settings, Swipe actions.
- Swiping: the word for the action (delete, keep) stays in place at the top and is no longer cut off at the edge.
- Full screen has a back button.
- Limit the app to some folders: tap the title of Browse, or "Choose folders instead" on the access screen. All folders is
  the default. Other folders are left alone and leave the delete list; what you kept there is remembered.
- Videos have a line at the bottom to jump to any part, on the card, in full screen and in the viewer. Holding the right
  side plays at double speed as before, holding the left side now rewinds.
- The introduction and the access screen have a back button, and the back gesture goes one page back.
- Review: "Skip the trash and delete permanently" does that for one clean-up, without changing the setting. It asks first.
- Folders with the same name show their path in the folder choice.
- Fixed a crash with large libraries: when items were removed while a long list was being read, the app could close.

## 2.1.2

- Home: "Free up space" is there as soon as Home opens, and no longer disappears for a moment when you come back from
  another tab. It shows the last known sizes until they are counted again.
- Swipe tab: Quick, Categories, Folders and Months scroll there in one smooth movement. Tapping an open tab again to go
  to the top does the same.
- Smart cleanup: every cleanup and photo category has its own drawing.

## 2.1.1

- Home: the "Show me" card for new users no longer appears just above the visible part of the screen.

## 2.1.0

### Own drawings
- Every deck, category and tool has its own colour drawing instead of a grey icon. The one for Smart cleanup sparkles
  now and then (not when the phone's animations are off).

### Home and Stats
- "Start swiping" opens the cards directly, in the deck swiped last. "Choose a deck" sits below it.
- The storage card is shorter. Tapping it shows what uses the space, and it stays the way you left it.
- One "Free up space" list, the biggest saving first, with similar photos in it.
- The goal moved to Stats. Home shows one thin line for it, and only while a goal is set.

### Swipe tab
- Decks are tiles, two side by side (one with very large text). Progress reads "7 of 14,232 sorted", and there is no bar
  before a deck is started.
- Buttons at the top jump to Quick, Categories, Folders and Months.
- Hold a deck to pin it to the top, view it in Browse or start it over. Starting over only brings back skipped cards.

### Duplicates and similar photos
- One group at a time with large photos: delete the others, keep all, or skip, and undo any step. All groups at once is
  still there, behind the button at the top.
- Compare two photos that zoom and move together, or flip between them full screen at the same spot. The one you keep
  meets the next.
- Of nearly equally sharp photos, the one with the most pixels is now suggested, not a smaller copy.
- One identical copy always stays, and kept or protected photos never go on the delete list from here.

### Photos everywhere
- In Smart cleanup and Review, tapping a photo opens it. The round mark, or holding the photo, selects it.
- A photo grows out of its place in the grid and shrinks back into it.
- Tap the line with size and date on a swipe card for all details of the file.

### Review
- One large button with the space it frees. "Keep all" and "Move these instead" are in the menu.
- Sort by size or by what was added last.

## 2.0.0

### Swipe tab
- Months are a photo grid grouped by year. Each month shows how far it is sorted and gets a tick when it is finished.
- Quick rounds of 10, 25 or 50 random items, and "Surprise me" for a random unfinished deck.
- "On this day": photos and videos taken on today's date in earlier years, also on Home.
- Search decks, sort folders and months, and hide finished decks.

### Swiping
- A finished deck shows what was sorted, kept and put on the delete list, with a short burst of confetti.
- Optional swipe sounds, off by default (Settings, Swipe actions).
- Keep is now the large green tick in the middle of the buttons, and all buttons are rounded rectangles.
- Small reactions: buttons give when pressed, an icon pops when its action runs, the stamp pops when a swipe will count,
  and the delete list in the top bar swells when something lands on it. Off when the phone's animations are off.

### Similar photos
- Home has a Similar photos card with what clearing them would free. It starts the search if it has not run yet.
- "Add all but the best to the delete list", for one group or all of them. As before, nothing is deleted until Review.

### App icon
- New icon: a photo card swiped off a red and a green card. Also as a themed icon.

### Smoothness
- Videos no longer ask the screen to slow down to the video's own frame rate, so swiping over them stays smooth.
- Dragging a card does less work per frame, and the main screens are precompiled at install.

## 1.1.0

### Swiping
- Tap a photo or video to swipe full screen with no buttons: double tap to leave, tap with two fingers to undo. An Undo
  button also shows for a few seconds after each swipe, and an undone card returns from the side it left.
- Videos are muted until a volume key or the speaker button turns the sound on. Hold a video for 2x speed.
- Continue the last deck from the Swipe tab or the app icon's menu, and go straight to another deck when one is done.
- The swipe tutorial has 3 steps instead of 4.

### Review and Browse
- Items can be kept from Review even when only one is left. Hold a photo or video to see it large.
- "Restore these" takes a batch back right after moving it to the trash.
- The Browse viewer swipes between items, closes when pulled down and has Delete and Keep buttons. Pinching the grid
  changes its layout.

### Other
- App icon shortcuts for Continue swiping, Review and Trash. Tapping the current tab again scrolls to the top.
- Plainer wording: "on the delete list" instead of "staged".
- Fixed: short messages in Review, Trash and Moves disappeared before they could be read.
- Edge-to-edge display no longer uses system bar calls deprecated in Android 15.

## 1.0.0

First release.

### Cleaning
- Swipe decks with configurable actions per direction: delete, keep, decide later, share, add to favourites, move
  to an album, shrink. Undo for every action.
- Review step before anything is removed; system trash for media, a 30-day in-app trash for other files.
- Browse with filters, sort, multi-select and saved filters.
- Smart cleanup: exact duplicates, similar photos and bursts, blurry and dark photos, old screenshots and
  recordings, chat media, large videos, duplicate files of any type, on-device photo categories.
- Quick first win: largest videos and exact duplicates offered to a new user from Home.

### Saving space without deleting
- "Looks identical" photo compression: each copy is compared with its original and kept only if it matches.
- Video compression and trim, motion photo to still, optional auto-shrink of old media.
- Move to SD card or USB with a verified copy.

### Other
- Audio cleanup, unused apps, storage map, goals, stats and a shareable "space freed" card.
- Protected favourites and albums.
- Home-screen widget, optional reminders, light and dark themes, system colours with fixed accent colours.
- No network permission in any build.
