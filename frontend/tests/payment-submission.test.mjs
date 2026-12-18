import assert from 'node:assert/strict';
import { after, beforeEach, test } from 'node:test';
import { createServer } from 'vite';

const vite = await createServer({ server: { middlewareMode: true }, appType: 'custom' });
after(async () => vite.close());
const { validatePayment, submitPayment, idempotencyKeyFor, clearPaymentAttempt } =
  await vite.ssrLoadModule('/src/paymentSubmission.ts');
const session = await vite.ssrLoadModule('/src/authSession.ts');
const originalFetch = globalThis.fetch;
const originalWindow = globalThis.window;
const details = () => ({ amount: '50.00', currency: 'PHP', description: 'Test payment', provider: 'STRIPE' });
const payment = () => validatePayment(details());
const uuid = 'c3e3a9ca-3a77-48d2-8e92-e442ccae9e31';
const checkout = (overrides = {}) => ({
  paymentId: uuid, amount: 50, currency: 'PHP', description: 'Test payment',
  provider: 'STRIPE', status: 'PENDING',
  checkoutUrl: 'https://checkout.stripe.com/c/pay/cs_test_example',
  ...overrides,
});
const storage = () => {
  const data = new Map();
  return {
    getItem: key => data.get(key) ?? null,
    setItem: (key, value) => data.set(key, value),
    removeItem: key => data.delete(key),
  };
};
beforeEach(() => {
  session.clearAccessToken();
  globalThis.window = new EventTarget();
  session.setAccessToken('test.jwt.signature');
});
after(() => {
  session.clearAccessToken();
  globalThis.fetch = originalFetch;
  globalThis.window = originalWindow;
});

test('validates required payment fields and amount precision/bounds before requesting checkout', () => {
  assert.deepEqual(payment(), { amount: 50, currency: 'PHP', description: 'Test payment', provider: 'STRIPE' });
  for (const amount of ['', '-1', '0.49', '1.234', '1e3', 'Infinity', '10000000000', '0']) {
    assert.throws(() => validatePayment({ ...details(), amount }));
  }
  assert.throws(() => validatePayment({ ...details(), currency: 'XXX' }));
  assert.throws(() => validatePayment({ ...details(), provider: 'UNKNOWN' }));
  assert.throws(() => validatePayment({ ...details(), description: '  ' }));
  assert.equal(validatePayment({ ...details(), description: '  A bill  ' }).description, 'A bill');
});

test('idempotency key is stable for same details and changes with details', () => {
  const store = storage();
  const first = idempotencyKeyFor(payment(), store);
  assert.equal(idempotencyKeyFor(payment(), store), first);
  assert.notEqual(idempotencyKeyFor({ ...payment(), amount: 51 }, store), first);
  store.setItem('paymentCheckoutIdempotencyKey', 'old-unsafe-key');
  clearPaymentAttempt(store);
  assert.equal(store.getItem('paymentCheckoutIdempotencyKey'), null);
  assert.equal(store.getItem('paymentCheckoutAttempt'), null);
});

test('submits authenticated payment with its idempotency key and returns trusted provider checkout', async () => {
  let calls = 0;
  globalThis.fetch = async (url, options) => {
    calls++;
    assert.equal(url, '/api/payments/checkout');
    assert.equal(options.method, 'POST');
    assert.equal(new Headers(options.headers).get('Idempotency-Key'), uuid);
    assert.equal(new Headers(options.headers).get('Authorization'), 'Bearer test.jwt.signature');
    assert.deepEqual(JSON.parse(options.body), payment());
    return Response.json(checkout(), { status: 201 });
  };
  assert.match(await submitPayment(payment(), uuid), /^https:\/\/checkout\.stripe\.com\//);
  assert.equal(calls, 1);
});

test('rejects mismatched, completed and untrusted checkout responses without redirecting', async () => {
  for (const bad of [
    { paymentId: 'invalid' }, { amount: 51 }, { currency: 'USD' },
    { description: 'Different' }, { provider: 'PAYPAL' }, { status: 'SUCCEEDED' },
    { checkoutUrl: 'http://checkout.stripe.com/c' },
    { checkoutUrl: 'https://checkout.stripe.com.evil.example/' },
    { checkoutUrl: 'https://user:password@checkout.stripe.com/' },
    { checkoutUrl: 'https://sandbox.paypal.com/checkoutnow?token=x' },
  ]) {
    globalThis.fetch = async () => Response.json(checkout(bad), { status: 201 });
    await assert.rejects(submitPayment(payment(), uuid));
  }
});

test('accepts an authentic Stripe Checkout URL with an opaque fragment', async () => {
  const url = 'https://checkout.stripe.com/c/pay/cs_test_sample#fidkdWxOYHwnPyd1blpx';
  globalThis.fetch = async () => Response.json(checkout({ checkoutUrl: url }), { status: 201 });
  assert.equal(await submitPayment(payment(), uuid), url);
});

test('Stripe fragments do not relax protocol, host, or credential restrictions', async () => {
  const urls = [
    'https://checkout.stripe.com.evil.example/c/pay/cs_test#fidkdWx',
    'http://checkout.stripe.com/c/pay/cs_test#fidkdWx',
    'https://user:secret@checkout.stripe.com/c/pay/cs_test#fidkdWx',
    'https://checkout.stripe.com:8443/c/pay/cs_test#fidkdWx',
  ];
  for (const url of urls) {
    globalThis.fetch = async () => Response.json(checkout({ checkoutUrl: url }), { status: 201 });
    await assert.rejects(submitPayment(payment(), uuid), /untrusted checkout URL/);
  }
});

test('PayPal approval URLs continue to reject fragments', async () => {
  const paypal = { ...payment(), provider: 'PAYPAL' };
  globalThis.fetch = async () => Response.json(checkout({
    provider: 'PAYPAL',
    checkoutUrl: 'https://www.sandbox.paypal.com/checkoutnow?token=test#fragment',
  }), { status: 201 });
  await assert.rejects(submitPayment(paypal, uuid), /untrusted checkout URL/);
});

test('accepts the HTTPS PayPal sandbox only for PayPal submissions', async () => {
  const paypal = { ...payment(), provider: 'PAYPAL' };
  globalThis.fetch = async () => Response.json(checkout({
    provider: 'PAYPAL', checkoutUrl: 'https://www.sandbox.paypal.com/checkoutnow?token=test',
  }), { status: 201 });
  assert.match(await submitPayment(paypal, uuid), /^https:\/\/www\.sandbox\.paypal\.com\//);
});

test('409 and 502 are recoverable errors; no automatic duplicate submission is attempted', async () => {
  for (const status of [409, 502]) {
    let calls = 0;
    globalThis.fetch = async () => { calls++; return Response.json({ detail: 'Provider unavailable' }, { status }); };
    await assert.rejects(submitPayment(payment(), uuid), /payment attempt|temporarily unavailable/i);
    assert.equal(calls, 1);
  }
});
