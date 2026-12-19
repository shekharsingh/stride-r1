# TimeDeck for rabbit r1

An r1 **creation** (a 240×282 web app) with three parts on its front page:

- **📝 Post-it**: sticky notes in categories and sub-categories, with priorities and five views.
- **⏱ Timers**: seven timer types and a dashboard that scores how effective your time was.
- **🔔 Reminders**: every post-it that has a reminder, sorted into overdue, today, upcoming and done.

![install QR](assets/install-qr.png)

## Post-it

- **Categories** (🏷 button): each gets its own colour automatically, and you can tap its swatch to pick another.
  Each category is set to show its notes **all together**, **month-wise** or **week-wise** in the List view.
- **Sub-categories** also get their own colour (tap one to cycle its colour). **Priorities** are colour-coded:
  High red, Medium amber, Low green, None grey.
- **Views** (top bar): ▭ Cards (one big note at a time; the scroll wheel flips through them, the side button
  opens the current one) · ☰ List (by category, then by month or week) · ▦ Board (sticky notes, coloured by
  category, or by the colour you pick for that note) · ⚑ Priority · 7 Week · 31 Month calendar.
- A post-it is either a **simple note** or a **reminder**: turn on 🔔 in the editor and pick a date and time.
  Only reminders appear in the Reminders tab. Reminders ring, flash and show a banner when due; 💤 snoozes 10 minutes.

## Themes

⚙ Settings → Theme: Rabbit (orange on black, default), Ocean, Forest, Sakura, Violet, Mono and Paper (light).
All colours come from CSS variables in `css/app.css`, so a new theme is one line there plus an entry in `THEMES` in `js/app.js`.

## Voice dictation

Tap **🎤** on the Post-it or Reminders screen (or in the editor), or **hold the side button** on those screens
and release when you're done. What you say is turned into fields:

| You say | Result |
|---|---|
| "Remind me to call mom tomorrow at 5 pm" | *Call mom*, reminder tomorrow 17:00 |
| "Urgent buy milk in 30 minutes" | *Buy milk*, High priority, reminder in 30 min |
| "Dentist on Monday at 10:30" | *Dentist*, reminder next Monday 10:30 |
| "Team sync for Work at 9" | *Team sync* in the Work category, 9:00 |
| "Pay rent tonight" / "… this evening" | reminder today 20:00 / 18:00 |
| "Ideas for the blog" | a simple note (no time said, no reminder) |

"At 1"–"at 7" without am/pm means afternoon or evening. You can still edit everything before saving.

The r1 creations runtime has no documented speech-to-text, so TimeDeck uses the browser's speech recognition if
the r1 provides it, otherwise a Whisper-compatible API you set in **⚙ Settings → Voice** (endpoint, model, key;
the key goes into the r1's encrypted storage). Groq has a free tier:
`https://api.groq.com/openai/v1/audio/transcriptions`, model `whisper-large-v3-turbo`.

## Timers

| Timer | What it does |
|---|---|
| ⏲ Timer | Countdown with presets and ±10s / ±1m / +5m adjust |
| ⏱ Lap counter | Stopwatch with laps and splits; fastest split green, slowest red |
| 🍅 Pomodoro | Focus / short break / long break cycle, adjustable lengths and rounds |
| ◔ Visual timer | For time blindness: a shrinking disc that turns green → amber → red, minutes left in large type, the end time on the clock, and blocks you can count at a glance; soft cues at halfway and one minute left |
| 🔗 Routines | Chained steps that run into each other ("Shower 10", "Get dressed 5"…), with a heads-up before each transition. Comes with Morning, Leave the house and Wind-down routines; edit them or add your own |
| 🧘 Micro-break | Every N minutes, a short ergonomic break with a rotating tip (20-20-20 eyes, posture, stretches, water, breathing) |
| 📅 Countdowns | Time left until as many dates as you like |

### Effectiveness

After a session ends (a timer finishes or is stopped, a focus block completes, a routine finishes…) a slider asks
**how effective was it, 0–10**. For a countdown date, ★ asks how ready you feel. You can skip, and re-rate later
under *History*.

The Timers dashboard shows:

- **Usage effectiveness**: your average score, weighted by minutes used, as a percentage.
- Each timer's average score, sessions, time used and "effective time" (minutes × score / 10).
- The last 7 days of use (bar colour = that day's average score), your day streak, and a one-line insight
  (most and least effective timer, and which one to use more).

## r1 controls

| Control | Action |
|---|---|
| Scroll wheel | Move through lists and the front page; set minutes on timers; move the rating slider |
| Side button (click) | Open the selected item; start or pause a timer; save a rating; new post-it or reminder |
| Side button (hold) | Lap or reset (lap counter), skip a phase (pomodoro, micro-break), next step (routines), switch view (post-it) |

On a laptop: arrow keys = wheel, Enter = click, Space = hold.

Timers are stored as timestamps, so they keep correct time when the creation is closed; alerts ring only while it
is open. Data is kept on the r1 in `creationStorage` (in the browser: `localStorage`).

## Install on the r1

1. Host the folder over HTTPS. It is currently served from the `timedeck/` folder of the public `stride-r1`
   repo: https://shekharsingh.github.io/stride-r1/timedeck/. In a repo of its own, the included workflow runs the
   tests and publishes to GitHub Pages on every push to `main` (*Settings → Pages → Source: GitHub Actions*).
2. On the r1, open the creations scanner and scan `assets/install-qr.png`. For another URL, regenerate it with
   `python3 tools/make_qr.py https://<you>.github.io/timedeck-r1/` (needs `pip install qrcode pillow`).

## Develop

No build step. Serve the folder (`python3 -m http.server`) and open it in a 240×282 window.
`npm test` runs the logic tests (`js/engine.js` for timers and scores, `js/notes.js` for post-its, reminders and dictation parsing).
