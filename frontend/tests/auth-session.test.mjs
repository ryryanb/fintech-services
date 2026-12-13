import assert from 'node:assert/strict';
import { after, beforeEach, test } from 'node:test';
import { createServer } from 'vite';

const vite = await createServer({ server: { middlewareMode: true }, appType: 'custom' });
after(async () => vite.close());

const session = await vite.ssrLoadModule('/src/authSession.ts');
const { setAccessToken, getAccessToken, clearAccessToken, authenticatedFetch,
  SESSION_EXPIRED_EVENT, SESSION_EXPIRED_MESSAGE } = session;
const realFetch = globalThis.fetch;
const realWindow = globalThis.window;
const makeToken = exp => 'header.' + Buffer.from(JSON.stringify({ exp })).toString('base64url') + '.signature';
const future = () => makeToken(Math.floor(Date.now() / 1000) + 3600);

beforeEach(() => {
  clearAccessToken();
  globalThis.window = new EventTarget();
});
after(() => {
  clearAccessToken();
  globalThis.fetch = realFetch;
  globalThis.window = realWindow;
});

test('an expired JWT signs out on access, without exposing or persisting the token', () => {
  const token = makeToken(Math.floor(Date.now() / 1000) - 10);
  let events = 0;
  window.addEventListener(SESSION_EXPIRED_EVENT, () => { events++; });
  setAccessToken(token, 3600);
  assert.equal(getAccessToken(), null);
  assert.equal(events, 1);
  assert.equal(getAccessToken(), null);
  assert.equal(events, 1);
});

test('401 invalidates the token, notifies once and prevents further requests', async () => {
  const token = future();
  setAccessToken(token, 3600);
  let events = 0;
  window.addEventListener(SESSION_EXPIRED_EVENT, () => { events++; });
  let calls = 0;
  globalThis.fetch = async (_url, init) => {
    calls++;
    assert.equal(new Headers(init.headers).get('Authorization'), 'Bearer ' + token);
    return new Response('', { status: 401 });
  };
  await assert.rejects(authenticatedFetch('/api/accounts'), { message: SESSION_EXPIRED_MESSAGE });
  assert.equal(getAccessToken(), null);
  assert.equal(events, 1);
  await assert.rejects(authenticatedFetch('/api/accounts'), { message: SESSION_EXPIRED_MESSAGE });
  assert.equal(calls, 1);
});

test('403 is not treated as expired authentication', async () => {
  const token = future();
  setAccessToken(token, 3600);
  let events = 0;
  window.addEventListener(SESSION_EXPIRED_EVENT, () => { events++; });
  globalThis.fetch = async () => new Response('', { status: 403 });
  const response = await authenticatedFetch('/api/accounts');
  assert.equal(response.status, 403);
  assert.equal(getAccessToken(), token);
  assert.equal(events, 0);
});

test('stale 401 response cannot end a more recent signed-in session', async () => {
  const previous = future();
  setAccessToken(previous, 3600);
  let complete;
  globalThis.fetch = () => new Promise(resolve => { complete = resolve; });
  const pending = authenticatedFetch('/api/accounts');
  const current = makeToken(Math.floor(Date.now() / 1000) + 7200);
  setAccessToken(current, 7200);
  complete(new Response('', { status: 401 }));
  await assert.rejects(pending, { message: SESSION_EXPIRED_MESSAGE });
  assert.equal(getAccessToken(), current);
});

test('signing out clears token and does not show the expired-session notice', () => {
  setAccessToken(future(), 3600);
  let events = 0;
  window.addEventListener(SESSION_EXPIRED_EVENT, () => { events++; });
  clearAccessToken();
  assert.equal(getAccessToken(), null);
  assert.equal(events, 0);
});
