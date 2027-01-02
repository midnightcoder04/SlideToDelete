# Store listing (play flavor)

## App name

SlideToDelete

## Short description (75 characters)

Swipe through photos and videos to free space. Nothing leaves your phone.

## Full description

SlideToDelete helps you free up space one swipe at a time.

SWIPE TO DECIDE
Go through your gallery one full-size card at a time: swipe left to put an item on the delete list, right to keep
it, up to decide later, down to share it. Undo any swipe. Choose what each direction does when you start: delete,
keep, later, share, add to favourites, move to an album or shrink, also the same on several sides. What you put off
waits in a "Decide later" deck. A short tutorial shows the gestures the first time.
Pinch to zoom in. If you like, sideways swipes only browse, or the deck fills the screen.
Pick a deck: everything, a folder, a month, screenshots, videos, largest first, random, or any filter you saved.

FINISH SOMETHING TODAY
Sort a quick round of 10, 25 or 50 random items, look back at photos taken on this day in earlier years, or tick off
your library month by month. Search and sort your decks, and see what you got done when one is finished.

NOTHING IS DELETED UNTIL YOU CONFIRM
Swiping only builds a list. Open Review, untick anything you changed your mind about, and confirm. Photos and videos
go to Android's trash, where you can restore them until Android empties it. Home shows how much space the trash still
takes. You can also delete permanently.

SMART CLEANUPS
- Exact duplicates, checked on the original file contents
- Similar photos and bursts, one group at a time, with the best one suggested. Compare two side by side: they zoom
  and move together
- Blurry and very dark photos
- Old screenshots and screen recordings
- Media from chat apps such as WhatsApp and Telegram
- Large and long videos
- Downloads and documents in folders you choose: APKs, duplicate copies, large and old files
- Duplicate files of any type (documents, archives, anything) in folders you choose, with a suggested copy to keep
- Photo categories sorted on your phone: photos of receipts and documents, food, pets, landscapes, vehicles and
  people, each as a list you can check, swipe or compress. The sorting is a guess made on the device; nothing is
  selected for you and no photo leaves the phone

AUDIO CLEANUP
Find the music, voice recordings, chat voice notes, podcasts and ringtones taking up space. Listen before you
decide, sort by size, date or length, spot exact duplicates, select several at once or swipe through them. Audio
access is only asked for when you open the Audio screen.

PROTECT WHAT MATTERS
Favourites are protected by default, and you can protect whole albums. Protected items are never suggested for
cleanup or compression and can't end up on the delete list by accident.

BROWSE AND FILTER
Filter by type, size, date, folder and video length, sort and multi-select. On the Swipe tab, set a filter, see how
much matches and swipe just that.

COMPRESS INSTEAD OF DELETE
Shrink videos and photos you want to keep. The original is only replaced after the smaller copy is checked.

MOVE TO AN SD CARD OR USB DRIVE
Get big files off the phone without losing them. Pick a folder on an SD card or USB drive; each file is copied,
read back and compared byte for byte, and only then removed from the phone (to the trash by default). Folders are
kept as they were, nothing at the destination is ever overwritten, and pulling the drive mid-copy loses nothing.
Cloud drives are not offered.

MORE
- Quick wins on the home screen, ranked by how much space they free
- Storage map of your folders
- Unused apps, sorted by size and last use (with usage access)
- Goals ("free 5 GB"), stats and a weekly history
- A "space freed" card you can share as an image, made on your phone
- Optional reminders: low storage, a weekly swipe, a monthly review. Off by default
- Home-screen widget with free space and your goal
- Light, dark and dynamic colour themes

PRIVATE BY DESIGN
SlideToDelete has no internet permission. No accounts, no ads, no analytics, no in-app purchases. Everything is
processed on your phone.

OPEN SOURCE
The source code is public under the Apache License 2.0.

## Other listing fields

- App category: Tools. Tags: pick from the Console's list (for example "Tools", "Photography").
- Contact email: required and shown publicly. Website and phone are optional.
- Free app, no ads, no in-app purchases.

## Graphics (`docs/play/assets/`)

| Play Console slot | File | Format |
|---|---|---|
| App icon | `icon-512.png` | 512 x 512 PNG, drawn from the launcher artwork |
| Feature graphic | `feature-graphic-1024x500.png` | 1024 x 500 PNG |
| Phone screenshots, with captions | `screenshots/phone-captioned/01..08-*.png` | 1080 x 2480 PNG, no alpha |
| Phone screenshots, plain | `screenshots/phone/01..08-*.png` | 1080 x 2392 PNG, no alpha |

Upload one screenshot set, not both. Play accepts 2 to 8 phone screenshots; the order in the file names is the
suggested order. The long side may be at most 2.3 times the short side. Google only considers an app for its larger
promoted placements with at least four 9:16 screenshots (1080 x 1920 or more), which these are not. Tablet screenshots
(7-inch and 10-inch) are optional and have not been made.

The screenshots show the `play` release code of version 2.1.0 on a phone (Android 17), in a separate user with only a
demo gallery. `01-swipe` is newer: it shows the swipe screen since 2.2.0, without buttons under the card, so
upload it together with 2.2.0 or later. The sample photos are from picsum.photos (Unsplash licence); the font in the captions and the feature
graphic is Roboto (SIL Open Font License). No personal photos appear in them.

## Privacy policy URL

https://github.com/midnightcoder04/SlideToDelete/blob/main/docs/play/privacy-policy.md

## Release notes (3.0.0)

```
Smart cleanup is several times faster with a large library. Duplicates show up first.
Each card shows what was found so far, and no longer says "Nothing found" while still checking.
Tap the top card in Smart cleanup to check your photos again.
Going back is a smooth slide that follows your finger.
Large text no longer makes cards jump while numbers count up.
```

## Release notes (2.5.0)

```
Tapping a card no longer opens another view. Pinch to zoom right on the card instead.
Full screen is now a switch in Settings, under Swipe actions. One Back leaves the deck.
New under Advanced: swipe sideways to browse, up to delete, down to share.
New filter button on the Swipe tab: pick type, size, date or folder and swipe just that.
Home tells you how much space the trash still takes.
Back always closes the filter sheet.
```

## Release notes (2.4.0)

```
Settings is now one short, simple page.
Each row shows what is set: swipe actions, protection, reminders and appearance.
Skip trash is still right there.
Everything you rarely need is under Advanced: folder access, compression, delete prompts, card buttons, audio and resets.
Nothing was removed, and your settings stay as they are.
"Add folders" on the storage map now opens the right page directly.
```

## Release notes (2.3.0, also covers 2.2.0)

```
"Decide later" now has its own deck with everything you put off.
Choose what each swipe does on one simple screen. Several directions can do the same, and favourites can replace Decide later.
No more buttons on the card, only Undo. Turn them back on in Settings.
Limit the app to some folders: tap the title of Browse.
Videos: drag the line to jump, hold the left side to rewind.
Review: delete permanently in one clean-up, if you choose to.
Fixed a crash with large libraries.
```

Use the 2.2.0 notes below only if 2.2.0 is uploaded on its own.

## Release notes (2.2.0, also covers 2.1.2)

```
Swiping: no more buttons on the card, only Undo. You can turn them back on in Settings.
Limit the app to some folders: tap the title of Browse.
Videos: drag the line to jump to any part, hold the left side to rewind.
Review: delete permanently in one clean-up, if you choose to.
More back buttons, and "Delete" and "Keep" are no longer cut off.
Fixed a crash with large libraries.
```

## Release notes (2.1.2)

```
"Free up space" is there as soon as you open Home and no longer flickers.
Jumping to a section on the Swipe tab is now one smooth movement.
New drawings for everything in Smart cleanup.
```

## Release notes (2.1.1, also covers 2.1.0)

```
Similar photos and duplicates: one group at a time, with large photos and undo.
Compare two photos side by side; they zoom and move together.
Tap a photo to open it, tap its round mark to select it.
New drawings for every deck and tool.
Home starts your last deck in one tap. Goals moved to Stats.
Hold a deck to pin it or start it over.
Tap the info line on a card for all photo details.
```

## Release notes (2.0.0)

```
Months are now a photo checklist: see what is left and tick them off.
Quick rounds: sort 10, 25 or 50 random items, or tap Surprise me.
On this day: photos and videos from earlier years.
Search and sort your decks, and hide the finished ones.
See what you sorted when a deck is done, with a little confetti.
Optional swipe sounds, off by default.
```

## Release notes (1.1.0)

```
Swipe full screen without buttons: tap a photo, double tap to go back.
Undo with a two-finger tap. Hold a video for 2x speed.
Videos start muted; press a volume key for sound.
Hold an item in Review to see it large, and restore a batch right after deleting it.
Swipe between photos in Browse, with Delete and Keep buttons.
Continue your last deck in one tap.
Shorter tutorial and clearer wording.
Fixed messages that disappeared too quickly.
```
