import test from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import { once } from 'node:events';
import { createServer } from 'vite';
import configureVite from '../apps/web/vite.config.js';
import { onRequest as cloudflareProxy } from '../functions/api/v1/[[path]].js';

test('development proxy preserves the v1 prefix for API and documentation requests', async (t) => {
  const backend = http.createServer((request, response) => {
    response.setHeader('Content-Type', 'application/json');
    response.end(JSON.stringify({ method: request.method, path: request.url }));
  });
  backend.listen(0, '127.0.0.1');
  await once(backend, 'listening');
  t.after(() => new Promise((resolve) => backend.close(resolve)));

  const configuration = configureVite({ mode: 'test' });
  const vite = await createServer({
    ...configuration,
    configFile: false,
    appType: 'custom',
    server: {
      middlewareMode: true,
      hmr: false,
      watch: null,
      proxy: {
        '/api/v1': {
          ...configuration.server.proxy['/api/v1'],
          target: `http://127.0.0.1:${backend.address().port}`,
        },
      },
    },
  });
  t.after(() => vite.close());
  const frontend = http.createServer(vite.middlewares);
  frontend.listen(0, '127.0.0.1');
  await once(frontend, 'listening');
  t.after(() => new Promise((resolve) => frontend.close(resolve)));
  const origin = `http://127.0.0.1:${frontend.address().port}`;

  const login = await fetch(`${origin}/api/v1/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ email: 'proxy@example.test', password: 'Example123' }),
  });
  assert.equal(login.status, 200);
  assert.deepEqual(await login.json(), { method: 'POST', path: '/api/v1/auth/login' });

  const specification = await fetch(`${origin}/api/v1/openapi.yaml`);
  assert.equal(specification.status, 200);
  assert.deepEqual(await specification.json(), { method: 'GET', path: '/api/v1/openapi.yaml' });
});

test('Cloudflare Pages proxy forwards /api/v1/* with cookies and blocks cross-site auth', async (t) => {
  const backend = http.createServer((request, response) => {
    const chunks = [];
    request.on('data', (c) => chunks.push(c));
    request.on('end', () => {
      response.setHeader('Content-Type', 'application/json');
      response.setHeader('Set-Cookie', 'keosan_refresh=tok123; Path=/; HttpOnly; SameSite=Strict');
      response.end(
        JSON.stringify({
          method: request.method,
          url: request.url,
          originHeader: request.headers.origin || null,
          fetchSite: request.headers['sec-fetch-site'] || null,
          authHeader: request.headers.authorization || null,
          cookieHeader: request.headers.cookie || null,
          body: Buffer.concat(chunks).toString('utf8'),
        }),
      );
    });
  });
  backend.listen(0, '127.0.0.1');
  await once(backend, 'listening');
  t.after(() => new Promise((resolve) => backend.close(resolve)));

  const env = { BACKEND_ORIGIN: `http://127.0.0.1:${backend.address().port}` };

  // Fail clearly when BACKEND_ORIGIN is not configured
  const unconfigured = await cloudflareProxy({
    request: new Request('https://datsan-group4.pages.dev/api/v1/health'),
    env: {},
  });
  assert.equal(unconfigured.status, 500);
  assert.equal((await unconfigured.json()).code, 'BACKEND_ORIGIN_NOT_CONFIGURED');

  // Reject cross-site cookie auth attempts at the edge
  const crossSite = await cloudflareProxy({
    request: new Request('https://datsan-group4.pages.dev/api/v1/auth/login', {
      method: 'POST',
      headers: {
        Origin: 'https://evil.example',
        'Sec-Fetch-Site': 'cross-site',
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({ email: 'a@b.c', password: 'Password123' }),
    }),
    env,
  });
  assert.equal(crossSite.status, 403);
  assert.equal((await crossSite.json()).code, 'ORIGIN_NOT_ALLOWED');

  // Allow same-origin auth, strip browser origin/sec-fetch headers upstream, preserve Set-Cookie
  const sameOrigin = await cloudflareProxy({
    request: new Request('https://datsan-group4.pages.dev/api/v1/auth/login?mode=web', {
      method: 'POST',
      headers: {
        Origin: 'https://datsan-group4.pages.dev',
        'Sec-Fetch-Site': 'same-origin',
        Authorization: 'Bearer demo-token',
        Cookie: 'keosan_refresh=old',
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({ email: 'a@b.c', password: 'Password123' }),
    }),
    env,
  });
  assert.equal(sameOrigin.status, 200);
  assert.ok(sameOrigin.headers.get('set-cookie')?.includes('keosan_refresh=tok123'));
  const echoed = await sameOrigin.json();
  assert.equal(echoed.url, '/api/v1/auth/login?mode=web');
  assert.equal(echoed.originHeader, null);
  assert.equal(echoed.fetchSite, null);
  assert.equal(echoed.authHeader, 'Bearer demo-token');
  assert.equal(echoed.cookieHeader, 'keosan_refresh=old');
});
