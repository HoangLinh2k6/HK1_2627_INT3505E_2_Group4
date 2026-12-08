// Cloudflare Pages Function reverse proxy for /api/v1/* -> backend origin.
// Keeps browser API traffic same-origin so HttpOnly SameSite=Strict refresh cookies
// work without cross-site CORS issues while preserving CSRF origin enforcement.
// Configure BACKEND_ORIGIN in Cloudflare Pages Environment Variables / Secrets.

const COOKIE_AUTH_PATHS = new Set([
  '/api/v1/auth/login',
  '/api/v1/auth/refresh',
  '/api/v1/auth/logout',
]);

const STRIPPED_REQUEST_HEADERS = new Set([
  'host',
  'origin',
  'referer',
  'sec-fetch-site',
  'sec-fetch-mode',
  'sec-fetch-dest',
  'connection',
  'keep-alive',
  'transfer-encoding',
  'upgrade',
  'content-length',
  'cf-connecting-ip',
  'cf-ipcountry',
  'cf-ray',
  'cf-visitor',
  'x-forwarded-for',
  'x-forwarded-host',
  'x-forwarded-proto',
]);

function problemResponse(status, code, detail, instance) {
  const title =
    status === 403 ? 'Forbidden' : status === 500 ? 'Internal Server Error' : 'Bad Gateway';
  return new Response(
    JSON.stringify({
      type: `urn:keosan:problem:${code.toLowerCase().replaceAll('_', '-')}`,
      title,
      status,
      detail,
      instance,
      code,
    }),
    {
      status,
      headers: {
        'Content-Type': 'application/problem+json; charset=utf-8',
        'Cache-Control': 'no-store',
      },
    },
  );
}

export async function onRequest(context) {
  const { request, env } = context;
  const incomingUrl = new URL(request.url);

  // Enforce same-origin policy at the edge for cookie-authenticated endpoints.
  if (COOKIE_AUTH_PATHS.has(incomingUrl.pathname)) {
    const fetchSite = request.headers.get('sec-fetch-site');
    const origin = request.headers.get('origin');
    if (
      (fetchSite && fetchSite.toLowerCase() === 'cross-site') ||
      (origin && origin !== incomingUrl.origin)
    ) {
      return problemResponse(
        403,
        'ORIGIN_NOT_ALLOWED',
        'Request origin is not allowed for cookie-based authentication endpoints.',
        incomingUrl.pathname,
      );
    }
  }

  const backendOrigin = String(env?.BACKEND_ORIGIN || '').trim().replace(/\/$/, '');
  if (!backendOrigin) {
    return problemResponse(
      500,
      'BACKEND_ORIGIN_NOT_CONFIGURED',
      'BACKEND_ORIGIN environment variable is not configured on Cloudflare Pages.',
      incomingUrl.pathname,
    );
  }
  const targetUrl = `${backendOrigin}${incomingUrl.pathname}${incomingUrl.search}`;

  const forwardedHeaders = new Headers();
  for (const [key, value] of request.headers.entries()) {
    if (!STRIPPED_REQUEST_HEADERS.has(key.toLowerCase())) {
      forwardedHeaders.set(key, value);
    }
  }

  const method = request.method.toUpperCase();
  const hasBody = method !== 'GET' && method !== 'HEAD';

  let upstream;
  try {
    upstream = await fetch(targetUrl, {
      method,
      headers: forwardedHeaders,
      ...(hasBody ? { body: request.body, duplex: 'half' } : {}),
      redirect: 'manual',
    });
  } catch (error) {
    return problemResponse(
      502,
      'UPSTREAM_UNREACHABLE',
      `Could not reach backend server: ${error?.message || 'network error'}`,
      incomingUrl.pathname,
    );
  }

  const responseHeaders = new Headers(upstream.headers);
  responseHeaders.delete('transfer-encoding');
  return new Response(upstream.body, {
    status: upstream.status,
    statusText: upstream.statusText,
    headers: responseHeaders,
  });
}
