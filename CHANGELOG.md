# Changelog

All notable changes to SlideToDelete. Versions follow `versionName` in `app/build.gradle.kts`.

## Unreleased (1.0.0)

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
