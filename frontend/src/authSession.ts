/**
 * FE-009: short-lived access token stays in memory only (no browser storage).
 * Session expiry is detected from the signed-in token metadata, its JWT exp
 * claim (decoded for UX only; the server remains the authority), and HTTP 401s.
 */
let accessToken: string | null = null;
let expiresAt = 0;
let expiryTimer: ReturnType<typeof setTimeout> | undefined;
export const SESSION_EXPIRED_EVENT = 'fintech:session-expired';
export const SESSION_EXPIRED_MESSAGE = 'Your session has expired. Please sign in again.';

function tokenExpiration(token: string): number | null {
  try {
    const part = token.split('.')[1];
    if (!part) return null;
    const json = atob(part.replace(/-/g, '+').replace(/_/g, '/'));
    const claims: unknown = JSON.parse(json);
    if (claims && typeof claims === 'object' && 'exp' in claims &&
        typeof claims.exp === 'number' && Number.isFinite(claims.exp)) {
      return claims.exp * 1000;
    }
  } catch { /* Let the API enforce token validity. */ }
  return null;
}

function stopTimer(): void {
  if (expiryTimer !== undefined) clearTimeout(expiryTimer);
  expiryTimer = undefined;
}

export function clearAccessToken(): void {
  stopTimer();
  accessToken = null;
  expiresAt = 0;
}

export function expireSession(expectedToken?: string): void {
  if (!accessToken || (expectedToken && accessToken !== expectedToken)) return;
  clearAccessToken();
  window.dispatchEvent(new Event(SESSION_EXPIRED_EVENT));
}

/** expiresIn is the Auth Service lifetime in seconds, not a refresh token. */
export function setAccessToken(token: string, expiresIn?: number): void {
  clearAccessToken();
  if (!token) return;
  accessToken = token;
  const jwtExpiry = tokenExpiration(token);
  const responseExpiry = typeof expiresIn === 'number' && Number.isFinite(expiresIn)
    && expiresIn > 0 ? Date.now() + expiresIn * 1000 : null;
  expiresAt = Math.min(jwtExpiry ?? Infinity, responseExpiry ?? Infinity);
  if (expiresAt !== Infinity) {
    const delay = Math.max(0, expiresAt - Date.now());
    // Browser timers have a 32-bit delay limit; recheck when this slice ends.
    const schedule = () => {
      if (accessToken !== token) return;
      const remaining = expiresAt - Date.now();
      if (remaining <= 0) {
        expireSession(token);
      } else {
        expiryTimer = setTimeout(schedule, Math.min(remaining, 2_147_483_647));
      }
    };
    expiryTimer = setTimeout(schedule, Math.min(delay, 2_147_483_647));
  }
}

export function getAccessToken(): string | null {
  if (accessToken && Date.now() >= expiresAt) {
    expireSession(accessToken);
  }
  return accessToken;
}

/**
 * Centralized protected request. Only HTTP 401 means authentication expired;
 * 403 is an authorization error, not a reason to log the customer out.
 * In-flight 401s from an older token cannot invalidate a newer login.
 */
export async function authenticatedFetch(input: RequestInfo | URL, init?: RequestInit): Promise<Response> {
  const current = getAccessToken();
  if (!current) throw new Error(SESSION_EXPIRED_MESSAGE);
  const headers = new Headers(init?.headers);
  headers.set('Authorization', `Bearer ${current}`);
  const response = await fetch(input, { ...init, headers });
  if (response.status === 401) {
    expireSession(current);
    throw new Error(SESSION_EXPIRED_MESSAGE);
  }
  return response;
}
