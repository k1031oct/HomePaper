# HomePaper Prototype

HomePaper is a prototype Android app for household paper notices, such as municipal garbage-collection schedules. It lets you photograph and OCR those notices, search them, and turn confirmed rules into a schedule with notifications.

## Main features

- A fixed registration board with three entry points: take a photo (撮る), write as text (テキストで書く), and municipality data (自治体データ)
- Import of municipality data packs
- Text-based entry of collection suspensions and rescheduled collections (休止・振替)
- A "today's garbage" home-screen widget (今日のごみ)
- On-device OCR
- Backup to Google Drive appdata

## Technology

- Kotlin / Jetpack Compose
- ML Kit on-device OCR
- Room
- Jetpack Glance

## Current status

- Prototype stage
- Package: `app.homepaper.prototype`
- versionCode 12, versionName "12.0"
- Some items have not yet been verified on a physical device.
