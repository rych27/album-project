# Album Manager

Application A is a **Java** HTTP service that owns the album collection and notifies subscribers when it changes. Application B is a browser interface served by a small Node server. It requests albums from A, displays them, and supports adding, editing, and removing them. Server-sent events (SSE) keep multiple open windows in sync.

The interface uses one form and a plain album list. Add an album using the form, select **Edit** to load an existing album into it, or select **Remove** and confirm. **Cancel edit** returns the form to adding a new album.

## Requirements

| Requirement | Implementation |
| --- | --- |
| A provides album titles and artists on request | Java server's GET `/albums` endpoint |
| A notifies other applications when albums change | `/events` sends server-sent change events |
| B requests albums from A | Browser client fetches `/albums` |
| B displays albums in a list | Each list entry shows title and artist |
| B lets users add, remove, and modify albums | Shared add/edit form and per-album controls update A |
| At least one application uses Java | Application A is written in Java |

## Run

Requires **JDK 21 or later** and **Node.js 20 or later**. No package installation is needed. Open two terminals in this project's directory.

Terminal 1 — Application A:

```sh
sh app-a/run.sh
```

Terminal 2 — Application B:

```sh
node app-b/server.mjs
```

Open **http://127.0.0.1:8081** in a browser. Stop either application with Ctrl+C in its terminal. Ports 8080 and 8081 must be free.

Three example albums are loaded on startup. **Data is in memory: restarting Application A resets the collection.** B's edits are saved in A for the lifetime of that process. Database persistence, accounts, and deployment are not included. Both servers bind to the local machine.

## Verify

```sh
node tests/integration.mjs
node tests/frontend.mjs
```

This compiles Java in a temporary directory and starts an isolated API on port 18080. It checks listing, creation, editing, deletion, validation, Unicode and JSON escaping, empty collections, CORS, and SSE notifications, then stops the test server and removes its build files.

The frontend checks run the browser script with a small DOM and HTTP test double. They cover the shared form, canceling an edit, retaining input after failed saves and live updates, removal, and empty states. They do not check browser rendering; use the manual checklist below for that.

Manual browser check:

1. Open B in two windows and confirm both show the three initial albums and “Live updates connected”.
2. Add an album in one window. Confirm it appears in both without refreshing.
3. Edit the album's title and artist. Confirm both windows update.
4. Remove the album. Confirm it disappears from both.
5. Try a blank title or artist. Confirm saving is blocked and an error is shown.
6. Stop A. Confirm B shows that live updates are disconnected and reconnecting, and a manual refresh explains the connection failure.
7. Restart A. Confirm B reconnects and reloads the initial collection.
8. Remove all albums to check the empty state, then add one again.
9. Check the page at a narrow phone width and navigate the editor using the keyboard.

## API contract

Base URL: `http://127.0.0.1:8080`. Responses are JSON except SSE and empty 204 responses. Albums have `id`, `title`, and `artist` fields. IDs are assigned by A. Titles and artists are trimmed, required, and limited to 200 UTF-16 code units (matching browser input limits).

| Method | Path | Behavior |
| --- | --- | --- |
| GET | `/health` | Service status |
| GET | `/albums` | Return all albums in insertion order |
| POST | `/albums` | Create album; return 201 and the album |
| PUT | `/albums/{id}` | Replace title and artist; return updated album |
| DELETE | `/albums/{id}` | Remove album; return 204 |
| GET | `/events` | Subscribe to live changes |

POST and PUT accept **`application/x-www-form-urlencoded`**, with `title` and `artist` fields. Example:

```sh
curl http://127.0.0.1:8080/albums \
  --data-urlencode 'title=In Rainbows' \
  --data-urlencode 'artist=Radiohead'
```

Errors return `{ "error": "A readable explanation" }`: 400 for invalid fields/body, 404 for missing albums/routes, 405 for unsupported album methods, 415 for unsupported write content types, and 403 for disallowed browser origins. Browser access is allowed from `http://127.0.0.1:8081` and `http://localhost:8081`.

The SSE stream emits `connected`, then `albums-changed` events with `{"action":"created|updated|deleted","id":"..."}`. Clients should refetch `/albums` after a change and on connection/reconnection. A sends heartbeat comments every 15 seconds and a 2-second retry hint. Change events invalidate the list; they are not a durable audit log. Slow subscribers may receive only the latest pending invalidation. Concurrent edits use last-write-wins semantics.

## Project files

- `app-a/src/AlbumServer.java`: Java server, validation, in-memory storage, notifications.
- `app-b/server.mjs`: static server for Application B.
- `app-b/public/`: browser interface, styles, API client, and SSE subscription.
- `tests/integration.mjs`: automated API and event checks.
- `tests/frontend.mjs`: automated form and list behavior checks.
- `COMMIT_PLAN.md`: nine-stage development plan.
