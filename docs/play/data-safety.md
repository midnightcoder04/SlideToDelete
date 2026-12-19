# Data safety form: answer sheet (play flavor)

Basis: the app declares no `INTERNET` permission and bundles no analytics, ads, crash-reporting or account SDKs, so
no data can leave the device through the app. Play defines "collected" as transmitted off the device, so nothing is
collected or shared. Re-check this sheet if a network-capable library or permission is ever added.

| Question | Answer |
|---|---|
| Does your app collect or share any of the required user data types? | No |
| Is all of the user data collected by your app encrypted in transit? | Not applicable (no data is collected or transmitted) |
| Do you provide a way for users to request that their data is deleted? | Not applicable to collected data (none). On-device data can be cleared with Settings > "Reset all app data" or by uninstalling. |
| Data shared with third parties | None |
| Committed to Play Families Policy | Not targeting children |

## Notes for reviewers (keep consistent with the privacy policy)

- Data processed on the device only: photos and videos (index, content hashes, similarity and quality scores),
  audio files when the user grants audio access on the Audio screen (index with title, artist, album and duration
  tags, content hashes for duplicates; played back on the device only), favourite flags and the albums the user
  protected, file names and sizes in folders the user picked, installed apps with sizes and last-used dates (with usage access),
  free space, user decisions and settings.
- Android Auto Backup is enabled for preferences only (the database and the storage-map cache file are excluded). Such
  backups are handled by Android and the user's backup provider; the developer has no access, and Play does not treat
  this as collection by the app.
- Location: `ACCESS_MEDIA_LOCATION` only lets the app read original media bytes for duplicate hashing and to copy
  existing metadata into compressed copies. Location is not collected.
