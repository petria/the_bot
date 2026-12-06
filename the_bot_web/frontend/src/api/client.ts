import { handleAuthenticationRequired } from '../auth/session';

export async function getJson<T>(path: string): Promise<T> {
  const response = await fetch(path, {
    headers: {
      Accept: 'application/json',
    },
    credentials: 'same-origin',
  });

  assertAuthenticatedResponse(response);

  if (!response.ok) {
    throw await apiErrorFromResponse(response);
  }

  return jsonResponse<T>(response);
}

export async function putJson<T>(path: string, body: unknown): Promise<T> {
  const request = async (refreshCsrf: boolean) => fetch(path, {
    method: 'PUT',
    headers: {
      'Content-Type': 'application/json',
      ...(await csrfHeader(refreshCsrf)),
    },
    body: JSON.stringify(body),
    credentials: 'same-origin',
  });

  let response = await request(false);
  if (response.status === 403) {
    response = await request(true);
  }

  assertAuthenticatedResponse(response);

  if (!response.ok) {
    throw await apiErrorFromResponse(response);
  }

  if (response.status === 204) {
    return undefined as T;
  }

  return jsonResponse<T>(response);
}

export async function postJson<T>(path: string, body: unknown): Promise<T> {
  return postJsonResponse<T>(path, JSON.stringify(body), { 'Content-Type': 'application/json' });
}

export async function postMultipart<T>(path: string, body: FormData): Promise<T> {
  return postJsonResponse<T>(path, body, {});
}

async function postJsonResponse<T>(path: string, body: BodyInit, contentHeaders: Record<string, string>): Promise<T> {
  const request = async (refreshCsrf: boolean) => fetch(path, {
    method: 'POST',
    headers: {
      ...contentHeaders,
      Accept: 'application/json',
      ...(await csrfHeader(refreshCsrf)),
    },
    body,
    credentials: 'same-origin',
  });

  let response = await request(false);
  if (response.status === 403) {
    response = await request(true);
  }

  assertAuthenticatedResponse(response);

  if (!response.ok) {
    throw await apiErrorFromResponse(response);
  }

  return jsonResponse<T>(response);
}

export async function deleteJson<T>(path: string): Promise<T> {
  const request = async (refreshCsrf: boolean) => fetch(path, {
    method: 'DELETE',
    headers: {
      Accept: 'application/json',
      ...(await csrfHeader(refreshCsrf)),
    },
    credentials: 'same-origin',
  });

  let response = await request(false);
  if (response.status === 403) {
    response = await request(true);
  }

  assertAuthenticatedResponse(response);

  if (!response.ok) {
    throw await apiErrorFromResponse(response);
  }

  return jsonResponse<T>(response);
}

export async function postForm(path: string, form: URLSearchParams = new URLSearchParams()): Promise<Response> {
  const request = async (refreshCsrf: boolean) => fetch(path, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/x-www-form-urlencoded',
      ...(await csrfHeader(refreshCsrf)),
    },
    body: form,
    credentials: 'same-origin',
    redirect: 'manual',
  });

  let response = await request(false);
  if (response.status === 403) {
    response = await request(true);
  }

  assertAuthenticatedResponse(response);

  if (!response.ok && response.status !== 0 && response.status !== 302) {
    throw await apiErrorFromResponse(response);
  }

  return response;
}

function assertAuthenticatedResponse(response: Response) {
  if (response.status === 401 || response.redirected || response.url.includes('/login')) {
    handleAuthenticationRequired();
    throw new ApiError('Authentication required', response.status, true);
  }
}

async function jsonResponse<T>(response: Response): Promise<T> {
  const contentType = response.headers.get('content-type') || '';
  if (!contentType.includes('application/json')) {
    if (contentType.includes('text/html')) {
      handleAuthenticationRequired();
      throw new ApiError('Authentication required', response.status, true);
    }
    throw new ApiError('Expected JSON response', response.status);
  }

  return response.json() as Promise<T>;
}

async function csrfHeader(refresh = false): Promise<Record<string, string>> {
  const token = readCookie('XSRF-TOKEN');
  if (token && !refresh) {
    return { 'X-XSRF-TOKEN': token };
  }

  const response = await fetch('/api/web/csrf', {
    credentials: 'same-origin',
  });
  if (!response.ok) {
    return {};
  }

  const csrf = await response.json() as { headerName: string; token: string };
  return csrf.token ? { [csrf.headerName]: csrf.token } : {};
}

function readCookie(name: string): string | null {
  const prefix = `${name}=`;
  return document.cookie
      .split(';')
      .map((cookie) => cookie.trim())
      .find((cookie) => cookie.startsWith(prefix))
      ?.slice(prefix.length) ?? null;
}

async function apiErrorFromResponse(response: Response): Promise<ApiError> {
  if (response.status === 401) {
    handleAuthenticationRequired();
  }

  const contentType = response.headers.get('content-type') || '';
  if (contentType.includes('application/json')) {
    try {
      const body = await response.json() as {
        message?: string;
        detail?: string;
        botIoBaseUrl?: string;
      };
      return new ApiError(
          body.message || `${response.status} ${response.statusText}`,
          response.status,
          response.status === 401,
          body.detail,
          body.botIoBaseUrl,
      );
    } catch {
      // Fall through to the generic status error.
    }
  }

  return new ApiError(`${response.status} ${response.statusText}`, response.status, response.status === 401);
}

export class ApiError extends Error {
  constructor(
    message: string,
    public readonly status: number,
    public readonly authenticationRequired = false,
    public readonly detail?: string,
    public readonly backendUrl?: string,
  ) {
    super(message);
  }
}
