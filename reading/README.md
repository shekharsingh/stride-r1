# Reading Tracker for rabbit r1

A voice-first r1 **creation** that logs reading (and playing) sessions for books, magazines and
games, then tells you your pace, habits, predicted finish dates and what to pick up next. It syncs
with the companion Android app through a private GitHub repo.

![install QR](assets/install-qr.png)

## How you use it

Hold the r1 side button and talk, release when done.

| You say | What happens |
|---|---|
| “Start Dune at page 40” | Opens a session for *Dune* (creates the book if new, looks up author, pages, genre, cover) |
| “Stopped Dune at page 75” | Closes it: time spent, pages read, finish prediction |
| “Begin Wired magazine at 10 percent” / “Started playing Zelda at 35%” | Same for magazines and games, by percent |
| “Done at page 120” | No title: closes the most recent open session |
| “Dune page 90” | No start/stop word: starts if nothing is open for Dune, otherwise ends |
| “Start Sapiens page 1 of 450 pages” | Also records the page count, so pages and % mix |
| “How am I doing” / “Stats for Dune” / “When will I finish Dune” | Spoken summary |
| “Suggest a book” | Suggestions from your library; the 💡 tab can ask the r1 LLM for new titles |
| “Undo”, “Sync”, “What am I reading”, “Help” | As named |

The start and end can be hours or days apart: open sessions are stored and paired by title.
If it misses the page, it asks “Which page?” and you can just answer “forty five”.

Screens (tap the bottom bar, or scroll wheel): Talk · Reading now · Library · Insights · Suggestions · Settings.
Scroll wheel moves through the library; a side-button click opens the selected title.

## Install on the r1

1. Host the site (below), then on the r1 open the creations scanner and scan `assets/install-qr.png`.
   The QR holds `{"title","url","description","iconUrl","themeColor"}`; regenerate it for another
   URL with `python3 tools/make_qr.py https://<you>.github.io/stride-r1/reading/`.
2. Open **Settings** in the creation and enter the sync details.

### Hosting

Hosted as the `reading/` folder of the public `stride-r1` repo, served by its GitHub Pages at
https://shekharsingh.github.io/stride-r1/reading/ . The code holds no data or secrets: your reading
data lives only in the separate private data repo.

### Sync with the Android app

1. Create a private repo, e.g. `reading-data`, with a `main` branch (add a README so it is not empty).
2. Create a fine-grained token: *GitHub → Settings → Developer settings → Fine-grained tokens*,
   only that repo, *Contents: Read and write*.
3. Enter owner, repo and token in the creation’s Settings (the token goes into the r1’s encrypted
   storage), and the same in the Android app.

Each change syncs a few seconds later and when the creation is reopened. The file format and merge
rules are in [docs/SYNC_CONTRACT.md](docs/SYNC_CONTRACT.md).

## Voice input

The creations runtime exposes the side button and the microphone, but no documented
speech-to-text call, so the creation picks the first that works:

1. **Web Speech API** (`SpeechRecognition`) if the r1 WebView provides it.
2. **Whisper-compatible endpoint**: add an endpoint + key in Settings (OpenAI
   `https://api.openai.com/v1/audio/transcriptions` with `whisper-1`, or Groq
   `https://api.groq.com/openai/v1/audio/transcriptions` with `whisper-large-v3-turbo`). Audio is
   recorded while the button is held. Your recent titles are sent as a hint to improve accuracy.
3. **Typing** in the box on the Talk screen (always available).

Replies are shown on screen and spoken through the r1 voice (toggle in Settings). The r1 LLM is
also used to classify genres of games and magazines and for new-title suggestions.

## Develop

```
npm test                    # parser, agent, analytics, merge and sync tests (node:test, no deps)
npx http-server -p 8080 .   # open http://localhost:8080 in a 240x282 window
```

On a desktop browser, hold **Space** for the side button and use **↑/↓** for the scroll wheel.

| File | Role |
|---|---|
| `js/parser.js` | Speech → command (intent, title, author, kind, page/percent, total pages) |
| `js/agent.js` | Applies a command to the log, pairs start/end, builds the spoken reply |
| `js/model.js` | Data model, fuzzy title matching, merge |
| `js/analytics.js` | Rates, frequency, predictions, habits, recommendations |
| `js/sync.js` | GitHub contents API sync with conflict retry |
| `js/lookup.js` | Open Library metadata + covers, LLM genre fallback, LLM suggestions |
| `js/voice.js` | Speech capture strategies |
| `js/r1.js` | r1 runtime bridge (storage, LLM, speaker, hardware events) with browser fallbacks |
| `js/app.js` | UI |
