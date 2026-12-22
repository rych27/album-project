# Development plan

The project is organized into nine implementation stages. Each stage includes a suggested commit message, scope, and completion criteria.

Assumptions: A uses Java; B is a browser application served with Node; A owns the data; B's edits update A. Storage is in memory. Use only built-in Java/Node/browser APIs.

The interface consists of one add/edit form and a list showing titles, artists, and edit/remove buttons.

## 1. `chore: scaffold applications A and B`

Create `app-a` with a Java HTTP server and `app-a/run.sh` that compiles and starts it. Create `app-b` with a Node static server and a basic HTML page. Bind A to 127.0.0.1:8080 and B to 127.0.0.1:8081. Add startup instructions and a `.gitignore` for Java build output. Do not implement albums yet.

Done when: both start independently and B's page loads.

## 2. `feat(app-a): expose album list API`

Add an album model with a generated ID, title, and artist. Store albums in memory with three examples. Implement GET `/albums` returning JSON and GET `/health`. Allow browser requests from B's origin. Add integration checks for populated and empty lists. Document the API contract.

Done when: requesting `/albums` returns the current collection as valid JSON, including Unicode and escaped characters.

## 3. `feat(app-b): fetch and display albums`

Build a plain album list and request `/albums` from A. Display title and artist, with loading, empty, and error states. Include a manual refresh button and basic readable styling for desktop and phone widths. Insert album text using `textContent`.

Done when: B shows A's albums, and stopping A produces a useful error on refresh.

## 4. `feat: support adding albums`

Add POST `/albums`, accepting URL-encoded title and artist fields. Trim and validate both fields, assign an ID, store the album, and return 201. Add a visible form above B's list with labeled title and artist fields. Prevent duplicate submission while saving, retain input on errors, and refresh after success. Extend integration checks for valid and invalid creation.

Done when: an added album is visible in B and in a fresh API request.

## 5. `feat: support editing albums`

Add PUT `/albums/{id}` with validation and a 404 response for missing IDs. Reuse B's form: Edit prefills the fields, Save changes updates the album, and Cancel edit resets the form to adding. Extend integration checks to verify the existing album changes without getting a new ID.

Done when: a successful edit persists in A and canceled edits leave the album unchanged.

## 6. `feat: support removing albums`

Add DELETE `/albums/{id}` with 204 on success and 404 for a missing ID. Use the browser's built-in confirmation prompt before removing an album. Keep the row if deletion fails, show the error, and refresh after success. Extend checks for deletion and deleting the final album.

Done when: removed albums no longer appear in A, and B displays an empty state when appropriate.

## 7. `feat(app-a): publish album change notifications`

Add GET `/events` as an SSE subscription. Send named `albums-changed` events after successful creates, updates, and deletes. Include the action and album ID. Handle disconnected and slow subscribers, send heartbeats, and document the event contract. Extend integration checks to verify events and no event on rejected mutations.

Done when: a subscribed client receives every kind of change notification and can refetch the collection.

## 8. `feat(app-b): refresh albums on change notifications`

Create one EventSource connection in B. Refresh on change notifications and on connection/reconnection. Display connection status. Prevent older fetch responses from overwriting newer results, and keep active editor contents intact during refreshes.

Done when: two open windows stay in sync after add/edit/remove, and restarting A causes B to reconnect and reload.

## 9. `test: verify and document the complete album workflow`

Complete the isolated integration runner and cover CRUD, validation, missing IDs, method/content-type errors, JSON escaping, CORS/preflight, empty lists, and notifications. Check the shared form's add/edit/cancel behavior, retained input after errors and live updates, and removal. Run the browser checklist for two-window updates, reconnection, errors, keyboard controls, and phone-width layout. Finish README startup/API instructions and disclose the in-memory reset behavior.

Done when: automated checks pass and another person can run and demonstrate both applications using the README.
