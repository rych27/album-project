const API = 'http://127.0.0.1:8080';
const element = (id) => document.getElementById(id);
let albums = [];
let editingId = null;
let busy = false;
let requestNumber = 0;

function showError(id, message = '') {
  element(id).textContent = message;
  element(id).hidden = !message;
}

async function request(path, options = {}) {
  let response;
  try {
    response = await fetch(API + path, { ...options, signal: AbortSignal.timeout(8000) });
  } catch {
    throw new Error('Cannot reach Application A. Start the Java server and try again.');
  }
  if (!response.ok) {
    const body = await response.json().catch(() => ({}));
    throw new Error(body.error || 'The request failed. Please try again.');
  }
  return response.status === 204 ? null : response.json();
}

function render() {
  element('albums').replaceChildren(...albums.map((album) => {
    const row = document.createElement('li');
    const info = document.createElement('div');
    info.className = 'album-info';
    const title = document.createElement('strong');
    title.textContent = album.title;
    const artist = document.createElement('span');
    artist.textContent = album.artist;
    info.append(title, artist);
    const actions = document.createElement('div');
    actions.className = 'actions';
    for (const [label, action] of [['Edit', () => editAlbum(album)], ['Remove', () => removeAlbum(album)]]) {
      const button = document.createElement('button');
      button.type = 'button';
      button.textContent = label;
      button.disabled = busy;
      button.setAttribute('aria-label', `${label} ${album.title}`);
      button.addEventListener('click', action);
      actions.append(button);
    }
    row.append(info, actions);
    return row;
  }));
}

async function refresh() {
  const current = ++requestNumber;
  element('refresh').disabled = true;
  try {
    const result = await request('/albums');
    if (current !== requestNumber) return; // Ignore an older response if a newer refresh started.
    albums = result;
    element('empty').hidden = albums.length !== 0;
    showError('error');
    render();
  } catch (error) {
    if (current === requestNumber) showError('error', error.message);
  } finally {
    if (current === requestNumber) {
      element('loading').hidden = true;
      element('refresh').disabled = false;
    }
  }
}

function editAlbum(album = null) {
  editingId = album?.id ?? null;
  element('title').value = album?.title ?? '';
  element('artist').value = album?.artist ?? '';
  element('editor-title').textContent = album ? 'Edit album' : 'Add album';
  element('save').textContent = album ? 'Save changes' : 'Add album';
  element('cancel').hidden = !album;
  showError('form-error');
  element('title').focus();
}

function setBusy(value) {
  busy = value;
  element('editor-fields').disabled = value;
  render();
}

element('album-form').addEventListener('submit', async (event) => {
  event.preventDefault();
  if (busy) return;
  const title = element('title').value.trim();
  const artist = element('artist').value.trim();
  if (!title || !artist) {
    showError('form-error', 'Enter both a title and an artist.');
    return;
  }
  setBusy(true);
  showError('form-error');
  try {
    await request(editingId ? `/albums/${editingId}` : '/albums', {
      method: editingId ? 'PUT' : 'POST',
      body: new URLSearchParams({ title, artist }),
    });
    element('notice').textContent = editingId ? 'Album updated.' : 'Album added.';
    editAlbum();
    await refresh();
  } catch (error) {
    showError('form-error', error.message);
  } finally {
    setBusy(false);
    element('title').focus();
  }
});

async function removeAlbum(album) {
  if (busy || !confirm(`Remove "${album.title}" by ${album.artist}?`)) return;
  setBusy(true);
  try {
    await request(`/albums/${album.id}`, { method: 'DELETE' });
    if (editingId === album.id) editAlbum();
    element('notice').textContent = 'Album removed.';
    await refresh();
  } catch (error) {
    showError('error', error.message);
  } finally {
    setBusy(false);
    element('title').focus();
  }
}

element('cancel').addEventListener('click', () => editAlbum());
element('refresh').addEventListener('click', refresh);

const events = new EventSource(API + '/events');
events.addEventListener('open', () => {
  element('connection').textContent = 'Live updates connected';
  refresh(); // Fetch missed changes on reconnect without clearing the form.
});
events.addEventListener('albums-changed', refresh);
events.addEventListener('error', () => {
  element('connection').textContent = 'Live updates disconnected. Reconnecting…';
});
refresh();
