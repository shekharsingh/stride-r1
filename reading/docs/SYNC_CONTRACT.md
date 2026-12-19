# Sync contract: R1 creation ⇄ Android app (v1)

Both apps keep a full local copy and sync through one JSON file in a **private** GitHub repo
(default `shekharsingh/reading-data`, branch `main`). No server.

## Transport

GitHub REST contents API with a fine-grained personal access token scoped to that one repo
(Repository permissions → Contents: Read and write).

| Step | Call |
|---|---|
| Read | `GET /repos/{owner}/{repo}/contents/sync/reading-log.json?ref=main` → base64 `content` + `sha` (404 = empty log) |
| Write | `PUT /repos/{owner}/{repo}/contents/sync/reading-log.json` with `{message, content: base64(json), sha, branch}` |
| Conflict | 409 or 422 on a stale `sha` → re-read, merge, retry (max 3) |

## Files

| Path | Writer | Purpose |
|---|---|---|
| `sync/reading-log.json` | both | Source of truth. Schema: [`schema/reading-log.schema.json`](../schema/reading-log.schema.json) |
| `sync/stats.json` | R1 (Android may too) | Derived, read-only snapshot of `overallStats()` for dashboards. Always regenerated, never merged. |

## Records

`items[]`: `id, title, author, kind (BOOK|MAGAZINE|GAME), totalPages, updatedAt` (core, from the
Android proposal) plus optional library fields `genre, subjects[], format (DIGITAL|PHYSICAL),
ownership (OWNED|BORROWED), isbn, coverUrl, publisher, publishedYear,
status (WANT|READING|FINISHED|ABANDONED), createdAt, deleted`.

`sessions[]`: `id, itemId, itemTitle, startedAt, endedAt, startPage, endPage, startPercent,
endPercent, source (r1|android), updatedAt, deleted`.

- `endedAt == null` → session is **open** (start spoken, end not yet).
- Position is page **or** percent (either may be null). With `totalPages` known they convert.
- Deletes are soft (`deleted: true` + new `updatedAt`) so they survive merges.
- Unknown fields must be preserved by both apps.

## Merge rules (reference: `js/model.js → mergeLogs`)

1. Union items and sessions by `id`; for the same id the greater `updatedAt` wins.
2. Two non-deleted items with different ids but the same normalized title + kind are collapsed
   onto the one created first; missing fields are filled from the other; sessions are re-pointed.
   Normalized title = lowercase, punctuation removed, articles (the/a/an) removed.
3. Top-level `updatedAt` = max of both.

## Analytics (reference: `js/analytics.js`)

Per item: sessions, total minutes, pages/hour, %/hour, current page/%, sessions per week, average
days between reading days, days since last read, hours left, days to finish, predicted finish date,
stalled flag (no session for 14 days). Sessions are capped at `maxSessionHours` (default 6) and
sessions under 2 minutes are left out of speed calculations.

Prediction = remaining % ÷ %/hour → hours left; ÷ average reading minutes per calendar day since
first start → days to finish. Falls back to calendar pace if no timed percent data.

Overall: totals, last 30 days, streak, time by kind / genre / time of day / weekday / author.
