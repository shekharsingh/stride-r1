# ReadShelf (Android)

Personal library and reading tracker for books, magazines and games, paired with a Rabbit R1 voice agent.

## Features
- **Library** of books, magazines and games. Each item is *physical* or *digital* and *owned* or *borrowed* (with lender), plus status, shelf/location, notes, ISBN, pages, publisher, genres.
- **Add by name only**: type a title and the app fetches cover and details (Google Books, Open Library; Wikipedia for games and magazines).
- **Scan ISBN** barcodes (EAN-13/UPC) or QR codes with the Google code scanner (no camera permission needed).
- **Filter and search** by type, format, ownership, status, genre, author; sort by recent, title, author or progress.
- **Dashboard**: hours read, pages/hour, sessions per week, streaks, minutes per day (30 days), favourite weekday and hour, time by genre, top authors, finished per month, currently-reading progress with **predicted finish date**, **read next** suggestions from your shelf and **discover** suggestions online for your top genre.
- **Reading sessions**: start with a page or percent, stop later with a page or percent. The R1 agent records the same sessions by voice.
- **Sync with Rabbit R1** through a JSON file in a private GitHub repo (`sync/reading-log.json`, default repo `shekharsingh/reading-data`), every 30 minutes and on demand.
- **Self-update**: every push to `main` builds a signed APK and publishes it as a GitHub Release; the app checks on launch and installs with one tap.

## Setup
1. Install the latest APK from Releases.
2. Create a fine-grained GitHub token with **Contents: read and write** on the data repo and **Contents: read** on this repo (for updates).
3. In the app, open Settings, enter the data repo and token, Save, then Sync now.

## Sync format
See the project's sync contract. Items and sessions are merged by id; the newer `updatedAt` wins; deletes are soft (`deleted: true`).

## Build
`./gradlew assembleDebug` (JDK 17, Android SDK 35). CI: `.github/workflows/android.yml`.
Release signing uses repo secrets `SIGNING_KEYSTORE_B64`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`.
