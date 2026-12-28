# Releasing the iOS app

Texts and screenshots: `listing.md`. Privacy policy: `privacy-policy.md`.

## 0. Before you submit: run it on a real iPhone

The app was built and tested in simulators only. These things cannot be checked there:

- Smoothness on a real screen, the taps you feel, and the sounds with the silent switch
- Photos that are only in iCloud, and the "On this device" marks
- Categories (Apple's image recognition does not run in the simulator)
- Two-finger tap, pinch, holding a video, dragging to select
- Making smaller copies in the background, with progress on the Lock Screen
- A real USB drive
- Reminders, Siri, the Control Center button
- A library with thousands of photos

A borrowed iPhone with iOS 27, or a TestFlight tester, is enough. Try it with a few photos you can lose.

## 1. Signing (once)

1. Find your Team ID at developer.apple.com, Account, Membership details.
2. Create `ios/Config/Local.xcconfig` with one line: `DEVELOPMENT_TEAM = ABCDE12345`. Git ignores this file.
3. Open `ios/SlideToDelete.xcodeproj` in Xcode, sign in under Settings, Accounts, and pick your iPhone as the destination.
   Xcode registers the app, the widget and their shared App Group by itself.

| | Test build | App Store build |
|---|---|---|
| App | `com.madorithm.slidetodelete.debug` | `com.madorithm.slidetodelete` |
| Widgets | `….debug.widgets` | `….widgets` |
| App Group | `group.com.madorithm.slidetodelete.debug` | `group.com.madorithm.slidetodelete` |

The two install side by side.

## 2. Create the app in App Store Connect

1. appstoreconnect.apple.com, Apps, plus button, New App.
2. Platform iOS. Name `SlideToDelete`. Primary language English. Bundle ID `com.madorithm.slidetodelete`. SKU: anything, for
   example `slidetodelete-ios`.
3. If the name is taken, this is where you find out. Do this step early, it reserves the name.
4. Accept any open agreement under Business. For sales in the EU, also fill in the trader status there.

## 3. Upload a build

1. In Xcode choose "Any iOS Device" as the destination, then Product, Archive.
2. In the window that opens: Distribute App, App Store Connect, Upload.
3. The build shows up in TestFlight after some minutes. Install it from there and try it before you submit.
   Texts for testers: `testflight.md`.

For every later upload raise `CURRENT_PROJECT_VERSION` in `ios/Config/App.xcconfig`. `MARKETING_VERSION` is what people see.

## 4. Fill in the version page

1. Screenshots: `assets/iphone` and `assets/ipad`.
   In the "Header and Search Results" tab: `assets/header-3840x1646.png` under Header, `assets/search-3840x2560.png` under
   Search Results. Look at both in the preview before you save.
2. Texts, categories, age rating and notes for the reviewer from `listing.md`.
3. App Privacy: "No, we do not collect data from this app", and the address of the privacy policy. The policy has to be
   reachable first, so the `docs/appstore` folder must be on GitHub's `main` branch.
4. Price: free. Pick the countries.
5. Export compliance is answered in the app already (no encryption of its own).
6. Choose the build, "Manually release this version", then Add for Review and Submit.

## 5. If Apple says no

**2.1, Information Needed** (first submission, December 2026): reply with a screen recording from a real device and the seven
answers in `listing.md`, and put the answers in the Notes field too.

**4.3(b), too similar to other apps:** answer in App Store Connect with the 4.3 paragraph in `listing.md`. Do not submit again without a change or an answer.

## Tests

```sh
cd ios/Packages/SlideCore && swift test          # rules, database, photo and video work
cd ios && xcodebuild test -project SlideToDelete.xcodeproj -scheme SlideToDelete -destination 'platform=iOS Simulator,name=iPhone 18 Pro'
```

The second one needs a simulator with photos in it, and **deletes and adds items there**. Never point it at a real iPhone.
