# Stride for rabbit r1 (Vrishali Labs)

A Stride creation for the r1 (240×282 screen). It uses the same backup JSON as the Android and iOS apps.

## Files
- index.html: the whole app
- icon.png: app icon
- qr.html: makes the install QR code
- stride-backup.json: put your phone export here, with this exact name, to import it

## Install
1. Host this folder on any HTTPS static host, e.g. GitHub Pages (a repo with Pages turned on) or Netlify (drag and drop the folder).
2. Open https://<your-host>/qr.html on your PC and scan the QR with the r1.

## Controls
- Tap a habit or to-do: mark it done or not done
- Long-press a habit: month calendar, where you can fill in past days
- Long-press a to-do: edit it
- Scroll wheel: move the highlight
- Side button: select the highlighted item (or Save in a dialog)
- Long-press the side button: next tab (or close a dialog)

## Import your phone data
1. Phone: Stride, then Settings, then Export, which saves stride-backup-YYYY-MM-DD.json.
2. Rename the file to stride-backup.json, put it in this folder and re-upload it to your host.
3. r1: More, then Import phone backup. This replaces the data on the r1.
   You can also use More, then Import from link, with any https link to a Stride .json file.

Data is stored on the r1 (creationStorage, with localStorage as the fallback).
