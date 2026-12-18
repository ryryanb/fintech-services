import { authenticatedFetch } from './authSession';

export type PaymentProvider = 'STRIPE' | 'PAYPAL';
export type PaymentDetails = {
  amount: string;
  currency: string;
  description: string;
  provider: PaymentProvider;
};

export type ValidPayment = {
  amount: number;
  currency: string;
  description: string;
  provider: PaymentProvider;
};

export class PaymentSubmissionError extends Error {}

const ATTEMPT_KEY = 'paymentCheckoutAttempt';
const ALLOWED_CURRENCIES = new Set(['PHP', 'USD', 'EUR', 'GBP', 'SGD', 'AUD', 'CAD']);
const CHECKOUT_HOSTS: Record<PaymentProvider, ReadonlySet<string>> = {
  STRIPE: new Set(['checkout.stripe.com']),
  PAYPAL: new Set(['sandbox.paypal.com', 'www.sandbox.paypal.com']),
};

export function validatePayment(details: PaymentDetails): ValidPayment {
  const amount = details.amount.trim();
  if (!/^\d+(?:\.\d{1,2})?$/.test(amount)) {
    throw new PaymentSubmissionError('Enter a valid amount with no more than two decimal places.');
  }
  const numericAmount = Number(amount);
  if (!Number.isFinite(numericAmount) || numericAmount < 0.5 || numericAmount > 9999999999.99) {
    throw new PaymentSubmissionError('Enter an amount between 0.50 and 9,999,999,999.99.');
  }
  if (!ALLOWED_CURRENCIES.has(details.currency)) {
    throw new PaymentSubmissionError('Select a supported currency.');
  }
  if (details.provider !== 'STRIPE' && details.provider !== 'PAYPAL') {
    throw new PaymentSubmissionError('Select a supported payment provider.');
  }
  const description = details.description.trim();
  if (!description || description.length > 120) {
    throw new PaymentSubmissionError('Enter a description of up to 120 characters.');
  }
  return { amount: numericAmount, currency: details.currency, description, provider: details.provider };
}

function fingerprint(details: ValidPayment): string {
  // This binds the attempt key to the exact customer-facing payment details.
  return JSON.stringify(details);
}

export function idempotencyKeyFor(details: ValidPayment, storage: Storage = sessionStorage): string {
  const current = fingerprint(details);
  try {
    const saved: unknown = JSON.parse(storage.getItem(ATTEMPT_KEY) ?? 'null');
    if (saved && typeof saved === 'object' && 'fingerprint' in saved &&
        'key' in saved && saved.fingerprint === current &&
        typeof saved.key === 'string' &&
        /^[0-9a-f-]{36}$/i.test(saved.key)) {
      return saved.key;
    }
  } catch { /* Replace invalid stored data with a fresh attempt. */ }
  const key = crypto.randomUUID();
  storage.setItem(ATTEMPT_KEY, JSON.stringify({ fingerprint: current, key }));
  return key;
}

export function clearPaymentAttempt(storage: Storage = sessionStorage): void {
  storage.removeItem(ATTEMPT_KEY);
  // Older versions stored a bare key; never reuse it for different details.
  storage.removeItem('paymentCheckoutIdempotencyKey');
}

function failureMessage(status: number, payload: unknown): string {
  if (status === 409) return 'This payment attempt conflicts with an earlier request. Check your payment status before starting a new payment.';
  if (status === 400) return 'The payment details were rejected. Review the amount, currency, and description.';
  if (status === 403) return 'You do not have permission to submit this payment.';
  if (status >= 500) return 'The payment service or provider is temporarily unavailable. Retry using the same payment details to avoid duplicate checkout requests.';
  if (payload && typeof payload === 'object' && 'detail' in payload &&
      typeof payload.detail === 'string' && payload.detail.length < 240) {
    return payload.detail;
  }
  return 'The payment could not be submitted. Please try again.';
}

function checkoutDestination(payload: unknown, expected: ValidPayment): string {
  if (!payload || typeof payload !== 'object') {
    throw new PaymentSubmissionError('The payment service returned an invalid checkout response.');
  }
  const data = payload as Record<string, unknown>;
  if (typeof data.paymentId !== 'string' ||
      !/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(data.paymentId) ||
      data.status !== 'PENDING' ||
      data.provider !== expected.provider ||
      data.currency !== expected.currency ||
      data.description !== expected.description ||
      (typeof data.amount !== 'number' && typeof data.amount !== 'string') ||
      Number(data.amount) !== expected.amount ||
      typeof data.checkoutUrl !== 'string') {
    throw new PaymentSubmissionError('Checkout details did not match your payment. No redirect was performed; check payment status before retrying.');
  }

  let checkout: URL;
  try {
    checkout = new URL(data.checkoutUrl);
  } catch {
    throw new PaymentSubmissionError('The payment service returned an invalid checkout URL.');
  }
  if (checkout.protocol !== 'https:' || checkout.username || checkout.password ||
      checkout.port || !CHECKOUT_HOSTS[expected.provider].has(checkout.hostname) ||
      // Stripe Checkout commonly supplies an opaque fragment (#fidkdWx...).
      // Preserve that fragment; only PayPal links must have no fragment.
      (expected.provider !== 'STRIPE' && checkout.hash)) {
    throw new PaymentSubmissionError('The payment service returned an untrusted checkout URL.');
  }
  return checkout.toString();
}

/** Create a PENDING checkout, never treat this as confirmed payment capture. */
export async function submitPayment(details: ValidPayment, key: string): Promise<string> {
  const response = await authenticatedFetch('/api/payments/checkout', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Accept: 'application/json', 'Idempotency-Key': key },
    body: JSON.stringify(details),
  });
  const payload: unknown = await response.json().catch(() => null);
  if (!response.ok) throw new PaymentSubmissionError(failureMessage(response.status, payload));
  return checkoutDestination(payload, details);
}
