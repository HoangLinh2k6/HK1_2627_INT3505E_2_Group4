import test from 'node:test';
import assert from 'node:assert/strict';
import { createBackendTransport } from '../apps/web/src/api/backendAdapter.js';
import { localDate, addDays, slotStart } from '../packages/shared/time.js';
import { maskSensitiveLast3 } from '../packages/shared/mask.js';

const NOW = Date.parse('2026-11-09T09:00:00+07:00');
const TIME_ZONE = 'Asia/Ho_Chi_Minh';

function toLocalIso(ms) {
  const parts = new Intl.DateTimeFormat('en-CA', {
    timeZone: TIME_ZONE,
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
    hour12: false,
  }).formatToParts(new Date(ms));
  const get = (t) => parts.find((p) => p.type === t)?.value || '00';
  const hour = get('hour') === '24' ? '00' : get('hour');
  return `${get('year')}-${get('month')}-${get('day')}T${hour}:${get('minute')}:${get('second')}`;
}

function parseLocalMs(value) {
  const s = String(value || '').trim();
  if (/(Z|[+-]\d{2}:\d{2})$/.test(s)) return Date.parse(s);
  return Date.parse(`${s}+07:00`);
}

function createMockSpringBackend() {
  const calls = [];
  let tokenSeq = 1;
  let refreshCookie = null;
  const sessions = new Map();

  const state = {
    users: [
      {
        id: 1,
        email: 'player@keosan.demo',
        password: 'Demo@12345',
        fullName: 'Minh Anh',
        phone: '0900000000',
        role: 'CUSTOMER',
      },
      {
        id: 2,
        email: 'owner@keosan.demo',
        password: 'Demo@12345',
        fullName: 'Quản lý sân',
        phone: '0900000001',
        role: 'OWNER',
      },
      {
        id: 3,
        email: 'admin@keosan.demo',
        password: 'Demo@12345',
        fullName: 'Quản trị viên',
        phone: '0900000002',
        role: 'ADMIN',
      },
    ],
    ownerRequests: [],
    sports: [{ id: 1, name: 'Bóng đá' }],
    venues: [
      {
        id: 1,
        owner: { id: 2 },
        name: 'Sân bóng Mỹ Đình',
        address: 'Lê Đức Thọ, Nam Từ Liêm, Hà Nội',
        district: 'Nam Từ Liêm',
        city: 'Hà Nội',
        description: 'Mặt cỏ nhân tạo đạt chuẩn.',
        openTime: '06:00:00',
        closeTime: '23:00:00',
        status: 'ACTIVE',
      },
    ],
    courts: [
      {
        id: 10,
        venue: { id: 1 },
        sportType: { id: 1, name: 'Bóng đá' },
        name: 'Sân số 1 (7 người)',
        basePricePerHour: 300000,
        status: 'AVAILABLE',
      },
      {
        id: 11,
        venue: { id: 1 },
        sportType: { id: 1, name: 'Bóng đá' },
        name: 'Sân số 2 (Chưa có giá)',
        basePricePerHour: null,
        status: 'AVAILABLE',
      },
    ],
    bookings: [],
    payments: [],
    reviews: [],
    services: [],
    assets: [],
    orders: [],
    rentals: [],
    photos: [],
  };

  let nextUserId = 3;
  let nextCourtId = 12;
  let nextBookingId = 50;
  let nextPaymentId = 70;
  let nextReviewId = 90;
  let nextServiceId = 100;
  let nextAssetId = 200;
  let nextOrderId = 300;
  let nextRentalId = 400;
  let nextPhotoId = 500;

  const json = (data, status = 200) =>
    new Response(status === 204 ? null : JSON.stringify(data), {
      status,
      headers: { 'Content-Type': 'application/json' },
    });

  const problem = (status, detail) =>
    new Response(JSON.stringify({ status, detail }), {
      status,
      headers: { 'Content-Type': 'application/problem+json' },
    });

  const notFound = (msg) =>
    new Response(JSON.stringify({ status: 404, error: 'Not Found', message: msg }), {
      status: 404,
      headers: { 'Content-Type': 'application/json' },
    });

  function priceInterval(court, startMs, endMs) {
    let total = 0;
    const lines = [];
    for (let t = startMs; t < endMs; t += 1800000) {
      const hour = Number(toLocalIso(t).slice(11, 13));
      const peak = hour >= 17 && hour < 22;
      const amount = Math.round((Number(court.basePricePerHour) + (peak ? 100000 : 0)) / 2);
      total += amount;
      lines.push({
        startTime: new Date(t).toISOString(),
        endTime: new Date(t + 1800000).toISOString(),
        amount,
      });
    }
    return { total, lines };
  }

  function hasOverlap(courtId, startMs, endMs) {
    return state.bookings.some(
      (b) =>
        b.court.id === courtId &&
        ['PENDING', 'CONFIRMED'].includes(b.status) &&
        parseLocalMs(b.startTime) < endMs &&
        parseLocalMs(b.endTime) > startMs,
    );
  }

  async function fetchImpl(urlString, options = {}) {
    const url = new URL(urlString, 'http://127.0.0.1:8080');
    const path = url.pathname.replace(/^\/api\/v1/, '');
    const method = (options.method || 'GET').toUpperCase();
    const isFormData = typeof FormData !== 'undefined' && options.body instanceof FormData;
    const body = isFormData ? options.body : options.body ? JSON.parse(options.body) : null;
    const reqHeaders = new Headers(options.headers || {});
    const authHeader = reqHeaders.get('Authorization') || '';
    const bearer = authHeader.startsWith('Bearer ') ? authHeader.slice(7) : null;
    const principal = bearer ? sessions.get(bearer) || null : null;

    calls.push({
      method,
      path,
      search: url.search,
      headers: Object.fromEntries(reqHeaders.entries()),
      credentials: options.credentials,
      body,
    });

    // Closed or legacy endpoints must never be called by the updated adapter.
    if (
      (path === '/users/me' && method === 'POST') ||
      (path === '/users/me' && url.searchParams.has('id')) ||
      path === '/bookings' && method === 'GET' ||
      path === '/payments' && method === 'GET' ||
      /^\/owner\/venues\/\d+$/.test(path)
    ) {
      return problem(403, `Closed legacy endpoint called: ${method} ${path}${url.search}`);
    }

    // AuthController
    if (path === '/auth/register' && method === 'POST') {
      if (state.users.some((u) => u.email === body.email.toLowerCase())) {
        return problem(409, 'Email already exists');
      }
      const user = {
        id: nextUserId++,
        email: body.email.toLowerCase(),
        password: body.password,
        fullName: body.fullName,
        phone: body.phone,
        role: 'CUSTOMER',
      };
      state.users.push(user);
      return json(
        { data: { id: user.id, email: user.email, fullName: user.fullName, phone: user.phone, role: user.role } },
        201,
      );
    }

    if (path === '/auth/login' && method === 'POST') {
      const user = state.users.find(
        (u) => u.email === body.email.toLowerCase() && u.password === body.password,
      );
      if (!user) return problem(401, 'Invalid email or password');
      const accessToken = `access-${user.id}-${tokenSeq++}`;
      const refresh = `refresh-${user.id}-${tokenSeq++}`;
      sessions.set(accessToken, { userId: user.id, role: user.role });
      refreshCookie = { token: refresh, userId: user.id, role: user.role };
      return json({
        data: {
          accessToken,
          tokenType: 'Bearer',
          expiresIn: 900,
          user: { id: user.id, email: user.email, fullName: user.fullName, phone: user.phone, role: user.role },
        },
      });
    }

    if (path === '/auth/refresh' && method === 'POST') {
      if (options.credentials !== 'include' || !refreshCookie) {
        return problem(401, 'Refresh session is invalid or expired');
      }
      const user = state.users.find((u) => u.id === refreshCookie.userId);
      const accessToken = `access-${user.id}-${tokenSeq++}`;
      const refresh = `refresh-${user.id}-${tokenSeq++}`;
      sessions.set(accessToken, { userId: user.id, role: user.role });
      refreshCookie = { token: refresh, userId: user.id, role: user.role };
      return json({
        data: {
          accessToken,
          tokenType: 'Bearer',
          expiresIn: 900,
          user: { id: user.id, email: user.email, fullName: user.fullName, phone: user.phone, role: user.role },
        },
      });
    }

    if (path === '/auth/logout' && method === 'POST') {
      if (bearer) sessions.delete(bearer);
      refreshCookie = null;
      return json(null, 204);
    }

    // UserController
    if (path === '/users/me') {
      if (!principal) return problem(401, 'Authentication required');
      const user = state.users.find((u) => u.id === principal.userId);
      if (!user) return notFound('User not found');
      if (method === 'PUT') {
        user.fullName = body.fullName;
        user.phone = body.phone;
      }
      return json({
        data: { id: user.id, email: user.email, fullName: user.fullName, phone: user.phone, role: user.role },
      });
    }

    if (path === '/sport-types' && method === 'GET') {
      return state.sports.length ? json(state.sports) : notFound('No sport types found');
    }

    if (path === '/venues' && method === 'GET') {
      const q = (url.searchParams.get('q') || '').trim().toLowerCase();
      const district = (url.searchParams.get('district') || '').trim().toLowerCase();
      const city = (url.searchParams.get('city') || '').trim().toLowerCase();
      const sportTypeId = url.searchParams.get('sportTypeId');
      const maxPrice = url.searchParams.get('maxPrice');
      const date = url.searchParams.get('date');
      const from = url.searchParams.get('from');
      const to = url.searchParams.get('to');
      const exactStart = url.searchParams.get('start');
      const exactEnd = url.searchParams.get('end');

      const matched = state.venues.filter((v) => {
        if (v.status !== 'ACTIVE') return false;
        if (city && v.city.toLowerCase() !== city) return false;
        if (district && v.district.toLowerCase() !== district) return false;
        const venueCourts = state.courts.filter((c) => c.venue.id === v.id && c.status === 'AVAILABLE');
        const matchesKeyword =
          !q ||
          `${v.name} ${v.address} ${v.district} ${v.city}`.toLowerCase().includes(q) ||
          venueCourts.some((c) => c.name.toLowerCase().includes(q));
        if (!matchesKeyword) return false;
        if (!sportTypeId && !maxPrice && !date && !exactStart) return true;
        return venueCourts.some((c) => {
          if (c.basePricePerHour == null || c.basePricePerHour <= 0) return false;
          if (sportTypeId && String(c.sportType.id) !== sportTypeId) return false;
          if (exactStart && exactEnd) {
            const sMs = parseLocalMs(exactStart);
            const eMs = parseLocalMs(exactEnd);
            if (hasOverlap(c.id, sMs, eMs)) return false;
            for (let t = sMs; t < eMs; t += 1800000) {
              const hour = Number(toLocalIso(t).slice(11, 13));
              const eff = c.basePricePerHour + (hour >= 17 && hour < 22 ? 100000 : 0);
              if (maxPrice && eff > Number(maxPrice)) return false;
            }
            return true;
          }
          if (!date) {
            return !maxPrice || c.basePricePerHour <= Number(maxPrice);
          }
          const startStr = `${date}T${from || '06:00'}:00+07:00`;
          const endStr = `${date}T${to || '23:00'}:00+07:00`;
          const sMs = Date.parse(startStr);
          const eMs = Date.parse(endStr);
          for (let t = sMs; t + 1800000 <= eMs; t += 1800000) {
            const hour = Number(toLocalIso(t).slice(11, 13));
            const eff = c.basePricePerHour + (hour >= 17 && hour < 22 ? 100000 : 0);
            if ((!maxPrice || eff <= Number(maxPrice)) && !hasOverlap(c.id, t, t + 1800000)) {
              return true;
            }
          }
          return false;
        });
      });

      return json({
        content: matched,
        totalElements: matched.length,
        totalPages: 1,
        number: 0,
        size: 100,
      });
    }

    if (path === '/owner/venues' && method === 'GET') {
      if (!principal) return problem(401, 'Authentication required');
      if (principal.role !== 'OWNER') return problem(403, 'Access denied');
      return json(state.venues.filter((v) => v.owner.id === principal.userId));
    }

    if (path === '/venues' && method === 'POST') {
      if (!principal || principal.role !== 'OWNER') return problem(403, 'Access denied');
      const created = {
        id: state.venues.length + 10,
        owner: { id: principal.userId },
        name: body.name,
        address: body.address,
        district: body.district,
        city: body.city,
        description: body.description,
        openTime: body.openTime || '06:00:00',
        closeTime: body.closeTime || '23:00:00',
        status: body.status || 'ACTIVE',
        amenities: body.amenities || null,
        imageKey: body.imageKey || null,
        latitude: body.latitude ?? null,
        longitude: body.longitude ?? null,
        depositPercent: body.depositPercent ?? 0,
        cancellationPolicy: body.cancellationPolicy ?? null,
      };
      state.venues.push(created);
      return json(created, 201);
    }

    if (/^\/venues\/\d+$/.test(path)) {
      const id = Number(path.split('/')[2]);
      const v = state.venues.find((x) => x.id === id);
      if (method === 'GET') return v ? json(v) : notFound('Venue not found');
      if (method === 'PUT') {
        if (!principal || principal.role !== 'OWNER') return problem(403, 'Access denied');
        if (!v) return notFound('Venue not found');
        Object.assign(v, {
          name: body.name,
          address: body.address,
          district: body.district,
          city: body.city,
          description: body.description,
          openTime: body.openTime,
          closeTime: body.closeTime,
          status: body.status,
          ...(body.amenities !== undefined ? { amenities: body.amenities } : {}),
          ...(body.imageKey !== undefined ? { imageKey: body.imageKey } : {}),
          ...(body.latitude !== undefined ? { latitude: body.latitude } : {}),
          ...(body.longitude !== undefined ? { longitude: body.longitude } : {}),
          ...(body.depositPercent !== undefined ? { depositPercent: body.depositPercent } : {}),
          ...(body.cancellationPolicy !== undefined
            ? { cancellationPolicy: body.cancellationPolicy || null }
            : {}),
        });
        return json(v);
      }
    }

    if (/^\/venues\/\d+\/courts$/.test(path)) {
      const vid = Number(path.split('/')[2]);
      if (method === 'GET') {
        const list = state.courts.filter((c) => c.venue.id === vid);
        return list.length ? json(list) : notFound('No courts found');
      }
      if (method === 'POST') {
        if (!principal) return problem(401, 'Authentication required');
        if (principal.role !== 'OWNER') return problem(403, 'Access denied');
        const created = {
          id: nextCourtId++,
          venue: { id: vid },
          sportType: state.sports.find((s) => s.id === body.sportType?.id) || state.sports[0],
          name: body.name,
          basePricePerHour: body.basePricePerHour ?? null,
          teamSize: body.teamSize ?? null,
          description: body.description ?? null,
          imageKey: body.imageKey ?? null,
          status: body.status || 'AVAILABLE',
        };
        state.courts.push(created);
        return json(created, 201);
      }
    }

    if (path === '/courts' && method === 'GET') {
      const vid = url.searchParams.get('venueId');
      const rows = vid ? state.courts.filter((c) => c.venue.id === Number(vid)) : state.courts;
      return json(rows);
    }

    if (/^\/courts\/\d+$/.test(path)) {
      const cid = Number(path.split('/')[2]);
      const c = state.courts.find((x) => x.id === cid);
      if (!c) return notFound('Court not found');
      if (method === 'GET') return json(c);
      if (method === 'PUT') {
        if (!principal) return problem(401, 'Authentication required');
        if (principal.role !== 'OWNER') return problem(403, 'Access denied');
        if (body.name !== undefined) c.name = body.name;
        if (body.status !== undefined) c.status = body.status;
        if (body.basePricePerHour !== undefined) c.basePricePerHour = body.basePricePerHour;
        if ('teamSize' in body) c.teamSize = body.teamSize;
        if (body.description !== undefined) c.description = body.description;
        if (body.imageKey !== undefined) c.imageKey = body.imageKey;
        return json(c);
      }
    }

    if (/^\/courts\/\d+\/availability$/.test(path) && method === 'GET') {
      const cid = Number(path.split('/')[2]);
      const c = state.courts.find((x) => x.id === cid);
      if (!c) return notFound('Court not found');
      const date = url.searchParams.get('date');
      const openMs = Date.parse(`${date}T06:00:00+07:00`);
      const closeMs = Date.parse(`${date}T23:00:00+07:00`);
      const slots = [];
      for (let t = openMs; t < closeMs; t += 1800000) {
        const priced = c.basePricePerHour != null && c.basePricePerHour > 0;
        slots.push({
          startTime: new Date(t).toISOString(),
          endTime: new Date(t + 1800000).toISOString(),
          available: priced && t > NOW && !hasOverlap(cid, t, t + 1800000),
        });
      }
      return json({
        courtId: String(cid),
        date,
        timezone: TIME_ZONE,
        slotMinutes: 30,
        slots,
      });
    }

    if (/^\/courts\/\d+\/quote$/.test(path) && method === 'GET') {
      const cid = Number(path.split('/')[2]);
      const c = state.courts.find((x) => x.id === cid);
      if (!c) return notFound('Court not found');
      const startMs = parseLocalMs(url.searchParams.get('start'));
      const endMs = parseLocalMs(url.searchParams.get('end'));
      const priced = c.basePricePerHour != null && c.basePricePerHour > 0;
      const pricing = priced ? priceInterval(c, startMs, endMs) : { total: null, lines: [] };
      return json({
        courtId: String(cid),
        startTime: new Date(startMs).toISOString(),
        endTime: new Date(endMs).toISOString(),
        durationMinutes: (endMs - startMs) / 60000,
        currency: 'VND',
        totalPrice: pricing.total,
        available: priced && startMs > NOW && !hasOverlap(cid, startMs, endMs),
        lines: pricing.lines,
      });
    }

    if (path === '/users/me/bookings' && method === 'GET') {
      if (!principal) return problem(401, 'Authentication required');
      if (principal.role !== 'CUSTOMER') return problem(403, 'Access denied');
      const rows = state.bookings.filter((b) => b.user.id === principal.userId);
      return rows.length
        ? json({ content: rows, totalElements: rows.length, totalPages: 1 })
        : notFound('Booking not found');
    }

    if (/^\/venues\/\d+\/bookings$/.test(path) && method === 'GET') {
      if (!principal) return problem(401, 'Authentication required');
      if (principal.role !== 'OWNER') return problem(403, 'Access denied');
      const vid = Number(path.split('/')[2]);
      const rows = state.bookings.filter((b) => b.court.venue.id === vid);
      return rows.length
        ? json({ content: rows, totalElements: rows.length, totalPages: 1 })
        : notFound('Booking not found');
    }

    if (path === '/bookings' && method === 'POST') {
      if (!principal) return problem(401, 'Authentication required');
      if (principal.role !== 'CUSTOMER') return problem(403, 'Access denied');
      assert.equal(body.user, undefined, 'POST /bookings must not send user');
      assert.equal(body.totalPrice, undefined, 'POST /bookings must not send totalPrice');
      const requestKey = reqHeaders.get('Idempotency-Key') || null;
      if (requestKey) {
        const existing = state.bookings.find(
          (b) => b.user.id === principal.userId && b.requestKey === requestKey,
        );
        if (existing) {
          if (
            existing.court.id !== body.court.id ||
            existing.startTime !== body.startTime ||
            existing.endTime !== body.endTime
          ) {
            return problem(409, 'Idempotency-Key is already used for another booking');
          }
          return json(existing, 201);
        }
      }
      const court = state.courts.find((c) => c.id === body.court.id);
      if (!court) return notFound('Court not found');
      if (court.basePricePerHour == null || court.basePricePerHour <= 0) {
        return problem(409, 'Court has no configured price');
      }
      const startMs = parseLocalMs(body.startTime);
      const endMs = parseLocalMs(body.endTime);
      if (hasOverlap(court.id, startMs, endMs)) {
        return problem(409, 'Booking time overlaps with an existing booking');
      }
      const { total } = priceInterval(court, startMs, endMs);
      const created = {
        id: nextBookingId++,
        user: state.users.find((u) => u.id === principal.userId),
        court,
        startTime: body.startTime,
        endTime: body.endTime,
        totalPrice: total,
        status: 'PENDING',
        expiresAt: toLocalIso(Math.min(NOW + 30 * 60000, startMs)),
        checkedInAt: null,
        checkedOutAt: null,
        note: body.note || null,
        cancelReason: null,
        requestKey,
      };
      state.bookings.push(created);
      return json(created, 201);
    }

    if (/^\/bookings\/\d+$/.test(path) && method === 'GET') {
      if (!principal) return problem(401, 'Authentication required');
      const bid = Number(path.split('/')[2]);
      const b = state.bookings.find((x) => x.id === bid);
      return b ? json(b) : notFound('Booking not found');
    }

    if (/^\/bookings\/\d+\/(confirm|complete|cancel)$/.test(path) && method === 'PATCH') {
      if (!principal) return problem(401, 'Authentication required');
      const [, , bidStr, action] = path.split('/');
      if (action !== 'cancel' && principal.role !== 'OWNER') return problem(403, 'Access denied');
      const b = state.bookings.find((x) => x.id === Number(bidStr));
      if (!b) return notFound('Booking not found');
      b.status =
        action === 'confirm' ? 'CONFIRMED' : action === 'complete' ? 'COMPLETED' : 'CANCELLED';
      if (action === 'cancel' && body?.reason) b.cancelReason = body.reason;
      return new Response(null, { status: 200 });
    }

    if (/^\/bookings\/\d+\/payments$/.test(path)) {
      if (!principal) return problem(401, 'Authentication required');
      const bid = Number(path.split('/')[2]);
      if (method === 'GET') {
        const list = state.payments.filter((p) => p.booking.id === bid);
        return list.length ? json(list) : notFound('Payment not found');
      }
      if (method === 'POST') {
        if (principal.role !== 'CUSTOMER') return problem(403, 'Access denied');
        const b = state.bookings.find((x) => x.id === bid);
        if (!b) return notFound('Booking not found');
        if (b.status !== 'CONFIRMED') return problem(409, 'Only confirmed bookings can be paid');
        const created = {
          id: nextPaymentId++,
          booking: { id: bid },
          amount: b.totalPrice,
          method: body.method,
          transactionRef: `TXN-${nextPaymentId}`,
          paidAt: toLocalIso(NOW),
        };
        state.payments.push(created);
        return json(created, 201);
      }
    }

    if (/^\/payments\/\d+$/.test(path) && method === 'GET') {
      if (!principal) return problem(401, 'Authentication required');
      const pid = Number(path.split('/')[2]);
      const p = state.payments.find((x) => x.id === pid);
      return p ? json(p) : notFound('Payment not found');
    }

    if (/^\/payments\/\d+\/(confirm|cancel)$/.test(path) && method === 'POST') {
      if (!principal) return problem(401, 'Authentication required');
      const [, , pidStr, action] = path.split('/');
      const p = state.payments.find((x) => x.id === Number(pidStr));
      if (!p) return notFound('Payment not found');
      if (action === 'confirm') {
        if (principal.role !== 'OWNER') return problem(403, 'Access denied');
        p.status = 'SUCCEEDED';
        p.paidAt = toLocalIso(NOW);
        p.transactionRef = body?.transactionRef || `PAID-${p.id}`;
        return json(p);
      }
      p.status = 'FAILED';
      return json(p);
    }

    if (/^\/venues\/\d+\/reviews$/.test(path)) {
      const vid = Number(path.split('/')[2]);
      if (method === 'GET') {
        const rows = state.reviews.filter((r) => r.venue.id === vid);
        const page = Number(url.searchParams.get('page') || 0);
        const size = Number(url.searchParams.get('size') || 10);
        const slice = rows.slice(page * size, (page + 1) * size);
        return json({
          content: slice,
          totalElements: rows.length,
          totalPages: Math.max(1, Math.ceil(rows.length / size)),
          number: page,
          size,
        });
      }
      if (method === 'POST') {
        if (!principal) return problem(401, 'Authentication required');
        if (principal.role !== 'CUSTOMER') return problem(403, 'Access denied');
        assert.equal(body.venue, undefined, 'POST review must send flat bookingId');
        const user = state.users.find((u) => u.id === principal.userId);
        const created = {
          id: nextReviewId++,
          venue: { id: vid },
          user: { id: user.id, fullName: user.fullName },
          booking: { id: body.bookingId },
          rating: body.rating,
          comment: body.comment,
          createdAt: '2026-11-10T21:00:00',
        };
        state.reviews.push(created);
        return json(created, 201);
      }
    }

    if (path === '/reviews' && method === 'GET') {
      return json(state.reviews);
    }

    if (/^\/reviews\/\d+$/.test(path) && method === 'PUT') {
      if (!principal) return problem(401, 'Authentication required');
      const rid = Number(path.split('/')[2]);
      const r = state.reviews.find((x) => x.id === rid);
      if (!r) return notFound('Review not found');
      r.rating = body.rating;
      r.comment = body.comment;
      return json({
        id: r.id,
        venue: r.venue,
        booking: r.booking,
        user: r.user,
        rating: r.rating,
        comment: r.comment,
        createdAt: r.createdAt,
      });
    }

    // Venue services & assets
    if (/^\/venues\/\d+\/services$/.test(path)) {
      const vid = Number(path.split('/')[2]);
      if (method === 'GET') {
        const isOwner = principal?.role === 'OWNER';
        const rows = state.services
          .filter((s) => s.venueId === vid && (isOwner || s.active))
          .map((s) => ({
            id: s.id,
            name: s.name,
            kind: s.kind,
            unitPrice: s.unitPrice,
            active: s.active,
            stockOnHand: isOwner ? s.stockOnHand : null,
            availableStock: s.stockOnHand,
          }));
        return json(rows);
      }
      if (method === 'POST') {
        if (!principal || principal.role !== 'OWNER') return problem(403, 'Access denied');
        if (body.kind === 'RENTAL' && body.stockOnHand !== undefined) {
          return problem(400, 'stockOnHand must be omitted for rentals');
        }
        const svc = {
          id: nextServiceId++,
          venueId: vid,
          name: body.name,
          kind: body.kind,
          unitPrice: body.unitPrice,
          active: true,
          stockOnHand: body.kind === 'CONSUMABLE' ? body.stockOnHand : null,
        };
        state.services.push(svc);
        return json({ ...svc, availableStock: svc.stockOnHand }, 201);
      }
    }

    if (/^\/venues\/\d+\/services\/\d+$/.test(path) && method === 'PUT') {
      if (!principal || principal.role !== 'OWNER') return problem(403, 'Access denied');
      const sid = Number(path.split('/')[4]);
      const svc = state.services.find((s) => s.id === sid);
      if (!svc) return notFound('Service not found');
      if (svc.kind === 'RENTAL' && body.stockOnHand !== undefined) {
        return problem(400, 'stockOnHand must be omitted for rentals');
      }
      svc.name = body.name;
      svc.unitPrice = body.unitPrice;
      svc.active = body.active;
      if (svc.kind === 'CONSUMABLE') svc.stockOnHand = body.stockOnHand;
      return json({ ...svc, availableStock: svc.stockOnHand });
    }

    if (/^\/venues\/\d+\/services\/\d+\/assets$/.test(path)) {
      if (!principal || principal.role !== 'OWNER') return problem(403, 'Access denied');
      const sid = Number(path.split('/')[4]);
      if (method === 'GET') return json(state.assets.filter((a) => a.serviceId === sid));
      if (method === 'POST') {
        const asset = {
          id: nextAssetId++,
          serviceId: sid,
          code: body.code.toUpperCase(),
          state: 'AVAILABLE',
        };
        state.assets.push(asset);
        return json(asset, 201);
      }
    }

    if (/^\/venues\/\d+\/services\/\d+\/assets\/\d+$/.test(path) && method === 'PUT') {
      if (!principal || principal.role !== 'OWNER') return problem(403, 'Access denied');
      const aid = Number(path.split('/')[6]);
      const asset = state.assets.find((a) => a.id === aid);
      if (!asset) return notFound('Asset not found');
      asset.state = body.state;
      return json(asset);
    }

    function bookingServicesPayload(b) {
      const orders = state.orders
        .filter((o) => o.bookingId === b.id)
        .map((o) => ({
          ...o,
          rentals: state.rentals.filter((r) => r.orderId === o.id),
        }));
      const deliveredServicesTotal = orders
        .filter((o) => o.deliveredAt)
        .reduce((sum, o) => sum + o.total, 0);
      return {
        bookingId: b.id,
        checkedInAt: b.checkedInAt,
        checkedOutAt: b.checkedOutAt,
        courtTotal: b.totalPrice,
        deliveredServicesTotal,
        total: b.totalPrice + deliveredServicesTotal,
        orders,
      };
    }

    if (/^\/bookings\/\d+\/services$/.test(path)) {
      if (!principal) return problem(401, 'Authentication required');
      const bid = Number(path.split('/')[2]);
      const b = state.bookings.find((x) => x.id === bid);
      if (!b) return notFound('Booking not found');
      if (method === 'GET') return json(bookingServicesPayload(b));
      if (method === 'POST') {
        if (principal.role !== 'CUSTOMER') return problem(403, 'Access denied');
        const key = reqHeaders.get('Idempotency-Key');
        if (!key) return problem(400, 'Idempotency-Key required');
        const svc = state.services.find((s) => s.id === body.serviceId);
        if (!svc) return notFound('Service not found');
        const ord = {
          id: nextOrderId++,
          bookingId: bid,
          serviceId: svc.id,
          itemName: svc.name,
          kind: svc.kind,
          quantity: body.quantity,
          unitPrice: svc.unitPrice,
          total: svc.unitPrice * body.quantity,
          status: 'RESERVED',
          orderedAt: toLocalIso(NOW),
          deliveredAt: null,
          deliveredBy: null,
          cancelledAt: null,
        };
        state.orders.push(ord);
        let rentals = [];
        if (svc.kind === 'RENTAL') {
          const availAssets = state.assets.filter(
            (a) => a.serviceId === svc.id && a.state === 'AVAILABLE',
          );
          rentals = availAssets.slice(0, body.quantity).map((a) => {
            const rental = {
              id: nextRentalId++,
              orderId: ord.id,
              assetId: a.id,
              assetCode: a.code,
              handedOutAt: null,
              returnedAt: null,
              returnedBy: null,
            };
            state.rentals.push(rental);
            return rental;
          });
        }
        return json({ ...ord, rentals }, 201);
      }
    }

    if (/^\/bookings\/\d+\/services\/\d+$/.test(path) && method === 'DELETE') {
      if (!principal) return problem(401, 'Authentication required');
      const oid = Number(path.split('/')[4]);
      const ord = state.orders.find((o) => o.id === oid);
      if (!ord) return notFound('Order not found');
      ord.status = 'RELEASED';
      ord.cancelledAt = toLocalIso(NOW);
      return json(null, 204);
    }

    if (/^\/bookings\/\d+\/services\/\d+\/deliver$/.test(path) && method === 'POST') {
      if (!principal || principal.role !== 'OWNER') return problem(403, 'Access denied');
      const oid = Number(path.split('/')[4]);
      const ord = state.orders.find((o) => o.id === oid);
      if (!ord) return notFound('Order not found');
      ord.status = 'DELIVERED';
      ord.deliveredAt = toLocalIso(NOW);
      ord.deliveredBy = principal.userId;
      const rentals = state.rentals.filter((r) => r.orderId === ord.id);
      if (ord.kind === 'RENTAL') {
        assert.deepEqual(
          body.assetIds,
          rentals.map((r) => r.assetId),
        );
        rentals.forEach((r) => (r.handedOutAt = toLocalIso(NOW)));
      }
      return json({ ...ord, rentals });
    }

    if (/^\/bookings\/\d+\/check-in$/.test(path) && method === 'POST') {
      if (!principal || principal.role !== 'OWNER') return problem(403, 'Access denied');
      const bid = Number(path.split('/')[2]);
      const b = state.bookings.find((x) => x.id === bid);
      if (!b) return notFound('Booking not found');
      b.checkedInAt = toLocalIso(NOW);
      return json(bookingServicesPayload(b));
    }

    if (/^\/bookings\/\d+\/check-out$/.test(path) && method === 'POST') {
      if (!principal) return problem(401, 'Authentication required');
      const bid = Number(path.split('/')[2]);
      const b = state.bookings.find((x) => x.id === bid);
      if (!b) return notFound('Booking not found');
      b.checkedOutAt = toLocalIso(NOW);
      b.status = 'COMPLETED';
      return json(bookingServicesPayload(b));
    }

    if (/^\/rentals\/\d+\/photos$/.test(path)) {
      if (!principal) return problem(401, 'Authentication required');
      const rid = Number(path.split('/')[2]);
      if (method === 'GET') return json(state.photos.filter((p) => p.rentalId === rid));
      if (method === 'POST') {
        assert.equal(isFormData, true, 'Upload must send multipart FormData');
        assert.equal(reqHeaders.get('Content-Type'), null, 'Must not force JSON Content-Type');
        const file = body.get('file');
        const bytes = new Uint8Array(await file.arrayBuffer());
        const ph = {
          id: nextPhotoId++,
          rentalId: rid,
          phase: body.get('phase'),
          angle: body.get('angle'),
          uploadedAt: toLocalIso(NOW),
          bytes,
          contentType: file.type || 'image/png',
        };
        state.photos.push(ph);
        return json({ id: ph.id, phase: ph.phase, angle: ph.angle, uploadedAt: ph.uploadedAt });
      }
    }

    if (/^\/rentals\/\d+\/photos\/\d+\/link$/.test(path) && method === 'GET') {
      if (!principal) return problem(401, 'Authentication required');
      const pid = Number(path.split('/')[4]);
      const ph = state.photos.find((p) => p.id === pid);
      if (!ph) return notFound('Photo not found');
      return json({
        url: `https://res.cloudinary.com/demo/image/authenticated/${pid}.png`,
        expiresAt: '2026-11-09T09:05:00Z',
      });
    }

    if (/^\/rentals\/\d+\/photos\/\d+$/.test(path) && method === 'GET') {
      if (!principal) return problem(401, 'Authentication required');
      const pid = Number(path.split('/')[4]);
      const ph = state.photos.find((p) => p.id === pid);
      if (!ph) return notFound('Photo not found');
      return new Response(ph.bytes, { status: 200, headers: { 'Content-Type': ph.contentType } });
    }

    if (path === '/ai/voice-search' && method === 'POST') {
      assert.equal(isFormData, true, 'Voice search must send multipart FormData');
      assert.equal(reqHeaders.get('Content-Type'), null, 'Must not force JSON Content-Type');
      const audio = body.get('audio');
      if (!audio || audio.size === 0) {
        return problem(400, 'Audio file is required and must not be empty.');
      }
      return json({
        transcript: 'Tìm sân bóng đá Nam Từ Liêm ngày mai 18 giờ dưới 400 nghìn',
        filters: {
          q: 'Bóng đá Nam Từ Liêm',
          district: 'Nam Từ Liêm',
          sportId: 1,
          sportTypeId: 1,
          sportCode: 'BONG_DA',
          targetDate: [2026, 11, 10],
          date: [2026, 11, 10],
          startTime: [18, 0],
          from: [18, 0],
          maxPricePerHour: 400000,
          maxPrice: 400000,
        },
        warnings: ['Fallback warning test'],
      });
    }

    if (/^\/venues\/\d+\/reviews\/summary$/.test(path) && method === 'GET') {
      const vid = Number(path.split('/')[2]);
      const rows = state.reviews.filter((r) => r.venueId === vid);
      if (rows.length < 3) {
        return json({
          venueId: vid,
          status: 'INSUFFICIENT_DATA',
          cached: false,
          stale: false,
          reviewCount: rows.length,
          minRequiredReviews: 3,
          summaryText: null,
          pros: [],
          cons: [],
          sentiment: 'NEUTRAL',
          updatedAt: null,
        });
      }
      return json({
        venueId: vid,
        status: 'READY',
        cached: true,
        stale: false,
        reviewCount: rows.length,
        minRequiredReviews: 3,
        summaryText: 'Sân đẹp, đèn sáng và chủ sân hỗ trợ nhiệt tình.',
        pros: ['Mặt cỏ êm', 'Đèn LED sáng'],
        cons: ['Giờ tối đông'],
        sentiment: 'POSITIVE',
        updatedAt: '2026-11-09T09:00:00',
      });
    }

    if (/^\/equipment-rentals\/\d+\/damage-assessment$/.test(path)) {
      if (!principal) return problem(401, 'Authentication required');
      if (!['OWNER', 'ADMIN'].includes(principal.role)) return problem(403, 'Access denied');
      const rid = Number(path.split('/')[2]);
      state.damageAssessments ||= new Map();
      if (method === 'GET') {
        const existing = state.damageAssessments.get(rid);
        if (!existing) {
          return new Response(
            JSON.stringify({
              status: 404,
              code: 'DAMAGE_ASSESSMENT_NOT_FOUND',
              detail: `No damage assessment found for equipment rental #${rid}.`,
            }),
            { status: 404, headers: { 'Content-Type': 'application/problem+json' } },
          );
        }
        return json({ ...existing, cached: true });
      }
      if (method === 'POST') {
        const force = url.searchParams.get('force') === 'true';
        const existing = state.damageAssessments.get(rid);
        if (!force && existing) return json({ ...existing, cached: true });
        const photos = state.photos.filter((p) => p.rentalId === rid);
        if (photos.length < 4) {
          return new Response(
            JSON.stringify({
              status: 422,
              code: 'INCOMPLETE_RENTAL_PHOTOS',
              detail: 'Cannot assess damage because required photo slots are missing.',
            }),
            { status: 422, headers: { 'Content-Type': 'application/problem+json' } },
          );
        }
        const saved = {
          id: existing ? existing.id : 900 + rid,
          rentalId: rid,
          conditionStatus: force ? 'DAMAGED' : 'MINOR_WEAR',
          damageScore: force ? 42 : 12,
          confidence: 0.91,
          findings: [
            {
              area: 'Khung vợt',
              severity: force ? 'MEDIUM' : 'LOW',
              description: force ? 'Phát hiện vết nứt nhỏ ở mép khung.' : 'Xước nhẹ ngoài sơn.',
            },
          ],
          recommendation: force ? 'Kiểm tra kỹ và trao đổi phụ thu với khách.' : 'Đạt chuẩn hoàn trả.',
          modelName: 'gemini-3.5-flash-lite',
          cached: false,
          assessedAt: '2026-11-09T11:30:00',
        };
        state.damageAssessments.set(rid, saved);
        return json(saved);
      }
    }

    if (path === '/owner-requests' || path === '/owner-requests/me' || /^\/owner-requests\/\d+\/(approve|reject)$/.test(path)) {
      if (!principal) return problem(401, 'Authentication required');
      const mask4 = (val) => {
        if (!val) return null;
        const s = String(val).trim();
        return s.length <= 4 ? '*'.repeat(s.length) : '*'.repeat(s.length - 4) + s.slice(-4);
      };
      const serializeReq = (r, isAdminView) => {
        const u = state.users.find((x) => x.id === r.userId);
        return {
          id: r.id,
          userId: r.userId,
          userEmail: u?.email || null,
          userFullName: u?.fullName || null,
          userRole: u?.role || null,
          applicantFullName: u?.fullName || null,
          applicantEmail: u?.email || null,
          applicantPhone: u?.phone || null,
          businessName: r.businessName,
          phone: r.phone,
          note: r.note,
          businessLicenseNumber: r.businessLicenseNumber,
          sportsLicenseNumber: r.sportsLicenseNumber,
          bankName: r.bankName,
          bankAccountHolder: r.bankAccountHolder,
          kycComplete: Boolean(
            r.idCardNumber &&
              r.businessLicenseNumber &&
              r.bankName &&
              r.bankAccountNumber &&
              r.bankAccountHolder,
          ),
          idCardNumberMasked: mask4(r.idCardNumber),
          bankAccountNumberMasked: mask4(r.bankAccountNumber),
          ...(isAdminView
            ? { idCardNumber: r.idCardNumber, bankAccountNumber: r.bankAccountNumber }
            : {}),
          status: r.status,
          reviewedBy: r.reviewedBy,
          reviewNote: r.reviewNote,
          createdAt: r.createdAt,
          reviewedAt: r.reviewedAt,
        };
      };
      if (path === '/owner-requests' && method === 'POST') {
        if (principal.role !== 'CUSTOMER') return problem(403, 'Access denied');
        const created = {
          id: state.ownerRequests.length + 1,
          userId: principal.userId,
          businessName: body.businessName,
          phone: body.phone,
          note: body.note ?? null,
          idCardNumber: body.idCardNumber ?? null,
          businessLicenseNumber: body.businessLicenseNumber ?? null,
          sportsLicenseNumber: body.sportsLicenseNumber ?? null,
          bankName: body.bankName ?? null,
          bankAccountNumber: body.bankAccountNumber ?? null,
          bankAccountHolder: body.bankAccountHolder ?? null,
          status: 'PENDING',
          reviewedBy: null,
          reviewNote: null,
          createdAt: toLocalIso(NOW),
          reviewedAt: null,
        };
        state.ownerRequests.unshift(created);
        return json({ data: serializeReq(created, false) }, 201);
      }
      if (path === '/owner-requests/me' && method === 'GET') {
        const mine = state.ownerRequests
          .filter((r) => r.userId === principal.userId)
          .map((r) => serializeReq(r, false));
        return json({ data: mine });
      }
      if (path === '/owner-requests' && method === 'GET') {
        if (principal.role !== 'ADMIN') return problem(403, 'Access denied');
        const st = url.searchParams.get('status');
        const rows = st ? state.ownerRequests.filter((r) => r.status === st) : state.ownerRequests;
        return json({ data: rows.map((r) => serializeReq(r, true)) });
      }
      if (/^\/owner-requests\/\d+\/(approve|reject)$/.test(path) && method === 'POST') {
        if (principal.role !== 'ADMIN') return problem(403, 'Access denied');
        const reqId = Number(path.split('/')[2]);
        const action = path.split('/')[3];
        const req = state.ownerRequests.find((r) => r.id === reqId);
        if (!req) return notFound('Owner request not found');
        req.status = action === 'approve' ? 'APPROVED' : 'REJECTED';
        req.reviewedBy = principal.userId;
        req.reviewNote = body?.reviewNote || null;
        req.reviewedAt = toLocalIso(NOW);
        if (action === 'approve') {
          const u = state.users.find((x) => x.id === req.userId);
          if (u) u.role = 'OWNER';
        }
        return json({ data: serializeReq(req, true) });
      }
    }

    return notFound(`Unhandled ${method} ${path}`);
  }

  return { fetchImpl, calls, state };
}

test('backend adapter connects to real /auth/*, Bearer headers, Idempotency-Key, /venues search, court pricing, availability and quote', async () => {
  const spring = createMockSpringBackend();
  const adapter = createBackendTransport({ fetchImpl: spring.fetchImpl, now: () => NOW });

  async function call(path, { token, headers = {}, ...options } = {}) {
    const res = await adapter.send(
      path,
      {
        ...options,
        headers: {
          ...(token ? { Authorization: `Bearer ${token}` } : {}),
          ...headers,
        },
      },
      '/api/v1',
    );
    const body = res.status === 204 ? null : await res.json();
    return { status: res.status, body };
  }

  // 1. Sport types & server-backed venue search (q, district, date, from, to, maxPrice)
  const sports = await call('/sport-types');
  assert.equal(sports.status, 200);
  assert.deepEqual(sports.body.data, [{ id: '1', name: 'Bóng đá' }]);

  const tomorrow = addDays(localDate(NOW), 1);
  const venues = await call(
    `/venues?keyword=M%E1%BB%B9%20%C4%90%C3%ACnh&district=Nam%20T%E1%BB%AB%20Li%C3%AAm&date=${tomorrow}&from=18:00&to=20:00&maxPrice=400000`,
  );
  assert.equal(venues.status, 200);
  assert.equal(venues.body.data.length, 1);
  assert.equal(venues.body.data[0].minPrice, 300000);
  const venueSearchCall = spring.calls.find((c) => c.method === 'GET' && c.path === '/venues');
  assert.ok(venueSearchCall.search.includes('q='));
  assert.ok(venueSearchCall.search.includes('from=18%3A00'));
  assert.ok(venueSearchCall.search.includes('maxPrice=400000'));

  // 2. Priced & unpriced courts use backend /availability and /quote directly
  const availPriced = await call(`/courts/10/availability?date=${tomorrow}`);
  assert.equal(availPriced.status, 200);
  assert.equal(availPriced.body.data.slots[0].available, true);

  const availUnpriced = await call(`/courts/11/availability?date=${tomorrow}`);
  assert.equal(availUnpriced.status, 200);
  assert.equal(availUnpriced.body.data.slots[0].available, false);

  const start = slotStart(tomorrow, 18); // peak hour 18:00-19:00
  const end = slotStart(tomorrow, 19);
  const quotePriced = await call(
    `/courts/10/quote?start=${encodeURIComponent(start)}&end=${encodeURIComponent(end)}`,
  );
  assert.equal(quotePriced.status, 200);
  assert.equal(quotePriced.body.data.totalPrice, 400000);
  assert.equal(quotePriced.body.data.available, true);

  const quoteUnpriced = await call(
    `/courts/11/quote?start=${encodeURIComponent(start)}&end=${encodeURIComponent(end)}`,
  );
  assert.equal(quoteUnpriced.status, 200);
  assert.equal(quoteUnpriced.body.data.totalPrice, null);
  assert.equal(quoteUnpriced.body.data.available, false);

  // 3. Real /auth/register, /auth/login, /auth/refresh, and /users/me with Bearer token
  const reg = await call('/auth/register', {
    method: 'POST',
    body: {
      email: 'newplayer@keosan.demo',
      password: 'Password123',
      fullName: 'Tân Binh',
      phone: '0912345678',
    },
  });
  assert.equal(reg.status, 201);
  assert.equal(reg.body.data.role, 'CUSTOMER');

  const login = await call('/auth/login', {
    method: 'POST',
    body: { email: 'player@keosan.demo', password: 'Demo@12345' },
  });
  assert.equal(login.status, 200);
  const playerToken = login.body.data.accessToken;
  assert.ok(playerToken);

  const refreshed = await call('/auth/refresh', { method: 'POST' });
  assert.equal(refreshed.status, 200);
  const activePlayerToken = refreshed.body.data.accessToken;
  assert.notEqual(activePlayerToken, playerToken);

  const profileUpdate = await call('/users/me', {
    method: 'PUT',
    token: activePlayerToken,
    body: { fullName: 'Minh Anh Updated', phone: '0911111111' },
  });
  assert.equal(profileUpdate.status, 200);
  assert.equal(profileUpdate.body.data.fullName, 'Minh Anh Updated');

  // 4. Empty bookings 404 -> empty list without hitting closed GET /bookings
  const emptyBookings = await call('/users/me/bookings', { token: activePlayerToken });
  assert.equal(emptyBookings.status, 200);
  assert.deepEqual(emptyBookings.body.data, []);

  // 5. Create booking forwards Idempotency-Key and omits server-computed fields
  const idemKey = 'booking-idem-1';
  const createdBooking = await call('/bookings', {
    method: 'POST',
    token: activePlayerToken,
    headers: { 'Idempotency-Key': idemKey },
    body: { courtId: '10', startTime: start, endTime: end, note: 'Thuê bóng' },
  });
  assert.equal(createdBooking.status, 201);
  assert.equal(createdBooking.body.data.status, 'pending');
  assert.equal(createdBooking.body.data.totalPrice, 400000);

  const replayBooking = await call('/bookings', {
    method: 'POST',
    token: activePlayerToken,
    headers: { 'Idempotency-Key': idemKey },
    body: { courtId: '10', startTime: start, endTime: end },
  });
  assert.equal(replayBooking.status, 201);
  assert.equal(replayBooking.body.data.id, createdBooking.body.data.id);

  const conflictReplay = await call('/bookings', {
    method: 'POST',
    token: activePlayerToken,
    headers: { 'Idempotency-Key': idemKey },
    body: { courtId: '10', startTime: slotStart(tomorrow, 19), endTime: slotStart(tomorrow, 20) },
  });
  assert.equal(conflictReplay.status, 409);

  // 6. Owner login, /owner/venues, court basePricePerHour CRUD, confirm -> pay -> complete -> review
  const ownerLogin = await call('/auth/login', {
    method: 'POST',
    body: { email: 'owner@keosan.demo', password: 'Demo@12345' },
  });
  const ownerToken = ownerLogin.body.data.accessToken;

  const ownerVenues = await call('/owner/venues', { token: ownerToken });
  assert.equal(ownerVenues.status, 200);
  assert.equal(ownerVenues.body.data.length, 1);

  const updatedCourt = await call('/courts/11', {
    method: 'PUT',
    token: ownerToken,
    body: { name: 'Sân số 2 (5 người)', sportTypeId: '1', basePricePerHour: 220000, status: 'active' },
  });
  assert.equal(updatedCourt.status, 200);
  assert.equal(updatedCourt.body.data.basePricePerHour, 220000);

  const confirmed = await call(`/bookings/${createdBooking.body.data.id}/confirm`, {
    method: 'POST',
    token: ownerToken,
  });
  assert.equal(confirmed.status, 200);
  assert.equal(confirmed.body.data.status, 'confirmed');

  const payment = await call(`/bookings/${createdBooking.body.data.id}/payments`, {
    method: 'POST',
    token: activePlayerToken,
    body: { method: 'momo' },
  });
  assert.equal(payment.status, 201);
  assert.equal(payment.body.data.method, 'momo');
  assert.equal(payment.body.data.amount, 400000);

  const completed = await call(`/bookings/${createdBooking.body.data.id}/complete`, {
    method: 'POST',
    token: ownerToken,
  });
  assert.equal(completed.status, 200);
  assert.equal(completed.body.data.status, 'completed');
  assert.equal(completed.body.data.paymentStatus, 'paid');

  const review = await call('/venues/1/reviews', {
    method: 'POST',
    token: activePlayerToken,
    body: { bookingId: createdBooking.body.data.id, rating: 5, comment: 'Sân đẹp, đèn sáng.' },
  });
  assert.equal(review.status, 201);
  assert.equal(review.body.data.rating, 5);

  const logout = await call('/auth/logout', { method: 'POST', token: ownerToken });
  assert.equal(logout.status, 204);

  // Confirm no closed legacy routes were ever called.
  assert.equal(
    spring.calls.some(
      (c) =>
        (c.path === '/users/me' && (c.method === 'POST' || c.search.includes('id='))) ||
        (c.path === '/bookings' && c.method === 'GET') ||
        (c.path === '/payments' && c.method === 'GET') ||
        /^\/owner\/venues\/\d+$/.test(c.path),
    ),
    false,
  );
});

test('backend adapter handles all 16 addon, check-in, check-out and Cloudinary rental photo endpoints', async () => {
  const spring = createMockSpringBackend();
  const adapter = createBackendTransport({ fetchImpl: spring.fetchImpl, now: () => NOW });

  async function call(path, { token, headers = {}, ...options } = {}) {
    const res = await adapter.send(
      path,
      {
        ...options,
        headers: {
          ...(token ? { Authorization: `Bearer ${token}` } : {}),
          ...headers,
        },
      },
      '/api/v1',
    );
    const body = res.status === 204 ? null : await res.json();
    return { status: res.status, body };
  }

  const ownerToken = (
    await call('/auth/login', {
      method: 'POST',
      body: { email: 'owner@keosan.demo', password: 'Demo@12345' },
    })
  ).body.data.accessToken;
  const playerToken = (
    await call('/auth/login', {
      method: 'POST',
      body: { email: 'player@keosan.demo', password: 'Demo@12345' },
    })
  ).body.data.accessToken;

  // 1. Venue services & equipment assets (CONSUMABLE + RENTAL)
  const drink = await call('/venues/1/services', {
    method: 'POST',
    token: ownerToken,
    body: { name: 'Nước suối', kind: 'CONSUMABLE', unitPrice: 15000, stockOnHand: 20 },
  });
  assert.equal(drink.status, 201);
  assert.equal(drink.body.data.stockOnHand, 20);

  const rentalSvc = await call('/venues/1/services', {
    method: 'POST',
    token: ownerToken,
    body: { name: 'Thuê vợt', kind: 'RENTAL', unitPrice: 50000 },
  });
  assert.equal(rentalSvc.status, 201);
  assert.equal(rentalSvc.body.data.stockOnHand, null);

  const updatedDrink = await call(`/venues/1/services/${drink.body.data.id}`, {
    method: 'PUT',
    token: ownerToken,
    body: { name: 'Nước suối 500ml', unitPrice: 18000, active: true, stockOnHand: 25 },
  });
  assert.equal(updatedDrink.status, 200);
  assert.equal(updatedDrink.body.data.unitPrice, 18000);

  const asset = await call(`/venues/1/services/${rentalSvc.body.data.id}/assets`, {
    method: 'POST',
    token: ownerToken,
    body: { code: 'VOT-007' },
  });
  assert.equal(asset.status, 201);
  assert.equal(asset.body.data.code, 'VOT-007');

  const assetsList = await call(`/venues/1/services/${rentalSvc.body.data.id}/assets`, {
    token: ownerToken,
  });
  assert.equal(assetsList.status, 200);
  assert.equal(assetsList.body.data.length, 1);

  const assetMaint = await call(
    `/venues/1/services/${rentalSvc.body.data.id}/assets/${asset.body.data.id}`,
    { method: 'PUT', token: ownerToken, body: { state: 'MAINTENANCE' } },
  );
  assert.equal(assetMaint.body.data.state, 'MAINTENANCE');
  await call(`/venues/1/services/${rentalSvc.body.data.id}/assets/${asset.body.data.id}`, {
    method: 'PUT',
    token: ownerToken,
    body: { state: 'AVAILABLE' },
  });

  const catalog = await call('/venues/1/services');
  assert.equal(catalog.status, 200);
  assert.equal(catalog.body.data.length, 2);

  // 2. Book court, confirm, reserve consumable & rental orders, cancel consumable, check-in, deliver rental
  const tomorrow = addDays(localDate(NOW), 1);
  const booking = await call('/bookings', {
    method: 'POST',
    token: playerToken,
    headers: { 'Idempotency-Key': 'addon-booking-1' },
    body: {
      courtId: '10',
      startTime: slotStart(tomorrow, 18),
      endTime: slotStart(tomorrow, 19),
    },
  });
  const bid = booking.body.data.id;
  await call(`/bookings/${bid}/confirm`, { method: 'POST', token: ownerToken });

  const drinkOrder = await call(`/bookings/${bid}/services`, {
    method: 'POST',
    token: playerToken,
    headers: { 'Idempotency-Key': 'ord-drink-1' },
    body: { serviceId: drink.body.data.id, quantity: 2 },
  });
  assert.equal(drinkOrder.status, 201);
  const delDrink = await call(`/bookings/${bid}/services/${drinkOrder.body.data.id}`, {
    method: 'DELETE',
    token: playerToken,
  });
  assert.equal(delDrink.status, 204);

  const rentalOrder = await call(`/bookings/${bid}/services`, {
    method: 'POST',
    token: playerToken,
    headers: { 'Idempotency-Key': 'ord-rental-1' },
    body: { serviceId: rentalSvc.body.data.id, quantity: 1 },
  });
  assert.equal(rentalOrder.status, 201);
  const rentalId = rentalOrder.body.data.rentals[0].id;
  const assetId = Number(rentalOrder.body.data.rentals[0].assetId);

  const checkedIn = await call(`/bookings/${bid}/check-in`, { method: 'POST', token: ownerToken });
  assert.equal(checkedIn.status, 200);
  assert.ok(checkedIn.body.data.checkedInAt);

  const delivered = await call(`/bookings/${bid}/services/${rentalOrder.body.data.id}/deliver`, {
    method: 'POST',
    token: ownerToken,
    body: { assetIds: [assetId] },
  });
  assert.equal(delivered.status, 200);
  assert.equal(delivered.body.data.status, 'DELIVERED');

  // 3. Rental photos multipart upload, list, signed link & raw binary download
  const form = new FormData();
  form.append('phase', 'CHECK_IN');
  form.append('angle', 'OVERVIEW');
  form.append('file', new Blob([new Uint8Array([137, 80, 78, 71])], { type: 'image/png' }), 'test.png');

  const uploaded = await call(`/rentals/${rentalId}/photos`, {
    method: 'POST',
    token: playerToken,
    body: form,
  });
  assert.equal(uploaded.status, 200);
  assert.equal(uploaded.body.data.phase, 'CHECK_IN');
  const photoId = uploaded.body.data.id;

  const photoList = await call(`/rentals/${rentalId}/photos`, { token: ownerToken });
  assert.equal(photoList.body.data.length, 1);

  const photoLink = await call(`/rentals/${rentalId}/photos/${photoId}/link`, { token: ownerToken });
  assert.match(photoLink.body.data.url, /^https:\/\/res\.cloudinary\.com\//);

  const rawDownloadRes = await adapter.send(
    `/rentals/${rentalId}/photos/${photoId}`,
    { headers: { Authorization: `Bearer ${ownerToken}` } },
    '/api/v1',
  );
  assert.equal(rawDownloadRes.status, 200);
  assert.equal(rawDownloadRes.headers.get('Content-Type'), 'image/png');
  assert.equal((await rawDownloadRes.arrayBuffer()).byteLength, 4);

  // 4. Booking services summary & check-out
  const summary = await call(`/bookings/${bid}/services`, { token: playerToken });
  assert.equal(summary.body.data.deliveredServicesTotal, 50000);
  assert.equal(summary.body.data.total, 450000);

  const checkedOut = await call(`/bookings/${bid}/check-out`, { method: 'POST', token: playerToken });
  assert.equal(checkedOut.status, 200);
  assert.ok(checkedOut.body.data.checkedOutAt);
});

test('backend adapter preserves RFC 9457 field errors, exact interval search, server review pagination, /payments/{id}, /courts and /reviews', async () => {
  const spring = createMockSpringBackend();
  const baseFetch = spring.fetchImpl;
  const fetchImpl = async (url, options = {}) => {
    const parsed = new URL(url, 'http://127.0.0.1:8080');
    if (parsed.pathname === '/api/v1/auth/register' && options.method === 'POST') {
      const payload = JSON.parse(options.body);
      if (payload.phone === 'bad') {
        return new Response(
          JSON.stringify({
            type: 'urn:keosan:problem:validation-error',
            title: 'Bad Request',
            status: 400,
            detail: 'Registration validation failed for 1 field(s).',
            instance: '/api/v1/auth/register',
            code: 'VALIDATION_ERROR',
            timestamp: '2026-11-09T02:00:00Z',
            errors: [
              {
                field: 'phone',
                code: 'Pattern',
                message: 'Phone number must be 10 digits starting with 0.',
                rejectedValue: 'bad',
              },
            ],
          }),
          { status: 400, headers: { 'Content-Type': 'application/problem+json' } },
        );
      }
    }
    return baseFetch(url, options);
  };

  const adapter = createBackendTransport({ fetchImpl, now: () => NOW });
  async function call(path, { token, headers = {}, ...options } = {}) {
    const res = await adapter.send(
      path,
      {
        ...options,
        headers: {
          ...(token ? { Authorization: `Bearer ${token}` } : {}),
          ...headers,
        },
      },
      '/api/v1',
    );
    const body = res.status === 204 ? null : await res.json();
    return { status: res.status, body };
  }

  // 1. RFC 9457 Problem Details code, timestamp and errors[] are preserved intact
  const badReg = await call('/auth/register', {
    method: 'POST',
    body: { email: 'bad@keosan.demo', password: 'Password123', fullName: 'Test', phone: 'bad' },
  });
  assert.equal(badReg.status, 400);
  assert.equal(badReg.body.code, 'VALIDATION_ERROR');
  assert.equal(badReg.body.timestamp, '2026-11-09T02:00:00Z');
  assert.equal(badReg.body.errors.length, 1);
  assert.equal(badReg.body.errors[0].field, 'phone');

  // 2. Standalone GET /courts, GET /courts?venueId=1, GET /users/me, GET /payments/{id}, GET /reviews
  const allCourts = await call('/courts');
  assert.equal(allCourts.status, 200);
  assert.equal(allCourts.body.data.length, 2);

  const venueCourts = await call('/courts?venueId=1');
  assert.equal(venueCourts.status, 200);
  assert.equal(venueCourts.body.data.length, 2);

  const playerToken = (
    await call('/auth/login', {
      method: 'POST',
      body: { email: 'player@keosan.demo', password: 'Demo@12345' },
    })
  ).body.data.accessToken;
  const ownerToken = (
    await call('/auth/login', {
      method: 'POST',
      body: { email: 'owner@keosan.demo', password: 'Demo@12345' },
    })
  ).body.data.accessToken;

  const me = await call('/users/me', { token: playerToken });
  assert.equal(me.status, 200);
  assert.equal(me.body.data.email, 'player@keosan.demo');

  // 3. Exact interval search (start + end) excludes venues whose only priced court is occupied
  const tomorrow = addDays(localDate(NOW), 1);
  const start = slotStart(tomorrow, 18);
  const end = slotStart(tomorrow, 19);

  const freeExact = await call(
    `/venues?start=${encodeURIComponent(start)}&end=${encodeURIComponent(end)}`,
  );
  assert.equal(freeExact.body.data.length, 1);

  const booking = await call('/bookings', {
    method: 'POST',
    token: playerToken,
    headers: { 'Idempotency-Key': 'exact-search-bk-1' },
    body: { courtId: '10', startTime: start, endTime: end },
  });
  const bid = booking.body.data.id;

  const occupiedExact = await call(
    `/venues?start=${encodeURIComponent(start)}&end=${encodeURIComponent(end)}`,
  );
  assert.equal(occupiedExact.body.data.length, 0);

  // 4. Confirm, create payment with Idempotency-Key forwarded, and read single GET /payments/{id}
  await call(`/bookings/${bid}/confirm`, { method: 'POST', token: ownerToken });
  const payRes = await call(`/bookings/${bid}/payments`, {
    method: 'POST',
    token: playerToken,
    headers: { 'Idempotency-Key': 'pay-idem-99' },
    body: { method: 'bank_transfer' },
  });
  assert.equal(payRes.status, 201);
  const payPostCall = spring.calls.find(
    (c) => c.method === 'POST' && c.path === `/bookings/${bid}/payments`,
  );
  assert.equal(payPostCall.headers['idempotency-key'], 'pay-idem-99');

  const singlePayment = await call(`/payments/${payRes.body.data.id}`, { token: playerToken });
  assert.equal(singlePayment.status, 200);
  assert.equal(singlePayment.body.data.id, payRes.body.data.id);

  // 5. Server-side pagination on GET /venues/{id}/reviews and standalone GET /reviews
  spring.state.reviews.push(
    { id: 1, venue: { id: 1 }, booking: { id: 1 }, user: { id: 1, fullName: 'A' }, rating: 5, comment: 'Tot 1', createdAt: '2026-11-10T10:00:00' },
    { id: 2, venue: { id: 1 }, booking: { id: 2 }, user: { id: 1, fullName: 'B' }, rating: 4, comment: 'Tot 2', createdAt: '2026-11-10T11:00:00' },
    { id: 3, venue: { id: 1 }, booking: { id: 3 }, user: { id: 1, fullName: 'C' }, rating: 5, comment: 'Tot 3', createdAt: '2026-11-10T12:00:00' },
  );
  const revPage2 = await call('/venues/1/reviews?page=2&limit=2');
  assert.equal(revPage2.status, 200);
  assert.equal(revPage2.body.data.length, 1);
  assert.equal(revPage2.body.meta.total, 3);
  assert.equal(revPage2.body.meta.totalPages, 2);
  assert.ok(revPage2.body.links.prev);
  assert.equal(revPage2.body.links.next, null);

  const allReviews = await call('/reviews');
  assert.equal(allReviews.status, 200);
  assert.equal(allReviews.body.data.length, 3);
});

test('cross-browser metadata persistence (V004) and payment confirm/cancel lifecycle without localStorage sharing', async () => {
  const spring = createMockSpringBackend();
  // Override POST /bookings/{id}/payments to create PENDING payments like V004 PaymentService
  const baseFetch = spring.fetchImpl;
  const fetchImpl = async (url, options = {}) => {
    const parsed = new URL(url, 'http://127.0.0.1:8080');
    const path = parsed.pathname.replace(/^\/api\/v1/, '');
    if (/^\/bookings\/\d+\/payments$/.test(path) && options.method === 'POST') {
      const bid = Number(path.split('/')[2]);
      const b = spring.state.bookings.find((x) => x.id === bid);
      const body = JSON.parse(options.body);
      const delivered = spring.state.orders
        .filter((o) => o.bookingId === bid && o.deliveredAt)
        .reduce((sum, o) => sum + o.total, 0);
      const paidSum = spring.state.payments
        .filter((p) => p.booking.id === bid && p.status === 'SUCCEEDED')
        .reduce((sum, p) => sum + p.amount, 0);
      const created = {
        id: 900 + spring.state.payments.length,
        booking: { id: bid },
        amount: b.totalPrice + delivered - paidSum,
        method: body.method,
        status: 'PENDING',
        transactionRef: null,
        paidAt: null,
        createdAt: toLocalIso(NOW),
      };
      spring.state.payments.push(created);
      return new Response(JSON.stringify(created), {
        status: 201,
        headers: { 'Content-Type': 'application/json' },
      });
    }
    return baseFetch(url, options);
  };

  const makeIsolatedStorage = () => {
    const m = new Map();
    return {
      getItem: (k) => (m.has(k) ? m.get(k) : null),
      setItem: (k, v) => m.set(k, String(v)),
      removeItem: (k) => m.delete(k),
    };
  };

  // Browser A (Owner) and Browser B (Customer) do NOT share localStorage
  const ownerAdapter = createBackendTransport({ fetchImpl, storage: makeIsolatedStorage(), now: () => NOW });
  const playerAdapter = createBackendTransport({ fetchImpl, storage: makeIsolatedStorage(), now: () => NOW });

  const callAs = (adapter, token) => async (path, options = {}) => {
    const res = await adapter.send(
      path,
      {
        ...options,
        headers: {
          ...(token ? { Authorization: `Bearer ${token}` } : {}),
          ...(options.headers || {}),
        },
      },
      '/api/v1',
    );
    const body = res.status === 204 ? null : await res.json();
    return { status: res.status, body };
  };

  const ownerLogin = await callAs(ownerAdapter, null)('/auth/login', {
    method: 'POST',
    body: { email: 'owner@keosan.demo', password: 'Demo@12345' },
  });
  const playerLogin = await callAs(playerAdapter, null)('/auth/login', {
    method: 'POST',
    body: { email: 'player@keosan.demo', password: 'Demo@12345' },
  });
  const ownerCall = callAs(ownerAdapter, ownerLogin.body.data.accessToken);
  const playerCall = callAs(playerAdapter, playerLogin.body.data.accessToken);

  // 1. Owner creates venue & court with V004 metadata on Browser A
  const newVenue = await ownerCall('/venues', {
    method: 'POST',
    body: {
      name: 'Cơ sở Cầu Giấy Mới',
      address: '88 Trần Thái Tông',
      district: 'Cầu Giấy',
      city: 'Hà Nội',
      description: 'Cơ sở mới khai trương',
      openTime: '06:00',
      closeTime: '23:00',
      status: 'active',
      amenities: ['parking', 'changing'],
      imageKey: 'pitch-2',
    },
  });
  assert.equal(newVenue.status, 201);
  const vid = newVenue.body.data.id;

  const newCourt = await ownerCall(`/venues/${vid}/courts`, {
    method: 'POST',
    body: {
      name: 'Sân chuyên nghiệp A',
      sportTypeId: '1',
      teamSize: 11,
      basePricePerHour: 500000,
      description: 'Cỏ FIFA Quality Pro',
      imageKey: 'pitch-3',
      status: 'active',
    },
  });
  assert.equal(newCourt.status, 201);
  const cid = newCourt.body.data.id;

  // 2. Customer on Browser B (empty localStorage) sees exact venue & court metadata from Backend
  const remoteVenue = await playerCall(`/venues/${vid}`);
  assert.deepEqual(remoteVenue.body.data.amenities, ['parking', 'changing']);
  assert.equal(remoteVenue.body.data.imageKey, 'pitch-2');

  const remoteCourt = await playerCall(`/courts/${cid}`);
  assert.equal(remoteCourt.body.data.teamSize, 11);
  assert.equal(remoteCourt.body.data.description, 'Cỏ FIFA Quality Pro');
  assert.equal(remoteCourt.body.data.imageKey, 'pitch-3');

  // 3. Customer books with note -> cancels one booking with reason -> Owner sees note & cancelReason on Browser A
  const tomorrow = addDays(localDate(NOW), 1);
  const bkCancel = await playerCall('/bookings', {
    method: 'POST',
    headers: { 'Idempotency-Key': 'v004-bk-cancel' },
    body: {
      courtId: cid,
      startTime: slotStart(tomorrow, 16),
      endTime: slotStart(tomorrow, 17),
      note: 'Nhờ bật đèn sớm 10 phút',
    },
  });
  await playerCall(`/bookings/${bkCancel.body.data.id}/cancel`, {
    method: 'POST',
    body: { reason: 'Trời mưa to quá' },
  });
  const ownerSeesCancelled = await ownerCall(`/bookings/${bkCancel.body.data.id}`);
  assert.equal(ownerSeesCancelled.body.data.note, 'Nhờ bật đèn sớm 10 phút');
  assert.equal(ownerSeesCancelled.body.data.cancelReason, 'Trời mưa to quá');

  // 4. Payment lifecycle: PENDING -> cancel (FAILED) -> new PENDING -> Owner confirm (SUCCEEDED -> paid)
  const bkPay = await playerCall('/bookings', {
    method: 'POST',
    headers: { 'Idempotency-Key': 'v004-bk-pay' },
    body: {
      courtId: cid,
      startTime: slotStart(tomorrow, 18),
      endTime: slotStart(tomorrow, 19),
    },
  });
  const bid = bkPay.body.data.id;
  await ownerCall(`/bookings/${bid}/confirm`, { method: 'POST' });

  const attempt1 = await playerCall(`/bookings/${bid}/payments`, {
    method: 'POST',
    headers: { 'Idempotency-Key': 'v004-pay-1' },
    body: { method: 'momo' },
  });
  assert.equal(attempt1.body.data.status, 'pending');

  const cancelledPay = await playerCall(`/payments/${attempt1.body.data.id}/cancel`, {
    method: 'POST',
  });
  assert.equal(cancelledPay.body.data.status, 'failed');

  const attempt2 = await playerCall(`/bookings/${bid}/payments`, {
    method: 'POST',
    headers: { 'Idempotency-Key': 'v004-pay-2' },
    body: { method: 'cash' },
  });
  assert.equal(attempt2.body.data.status, 'pending');

  const confirmedPay = await ownerCall(`/payments/${attempt2.body.data.id}/confirm`, {
    method: 'POST',
    body: { transactionRef: 'CASH-COUNTER-01' },
  });
  assert.equal(confirmedPay.body.data.status, 'succeeded');
  assert.equal(confirmedPay.body.data.transactionRef, 'CASH-COUNTER-01');

  const finalBooking = await playerCall(`/bookings/${bid}`);
  assert.equal(finalBooking.body.data.paymentStatus, 'paid');
});

test('backend adapter wires AI voice search, venue review summary, and rental damage assessment', async () => {
  const spring = createMockSpringBackend();
  const adapter = createBackendTransport({ fetchImpl: spring.fetchImpl, now: () => NOW });

  async function call(path, { token, ...options } = {}) {
    const res = await adapter.send(
      path,
      {
        ...options,
        headers: {
          ...(token ? { Authorization: `Bearer ${token}` } : {}),
          ...(options.headers || {}),
        },
      },
      '/api/v1',
    );
    const body = res.status === 204 ? null : await res.json();
    return { status: res.status, body };
  }

  // 1. Voice search forwards multipart FormData and normalizes date/time arrays & IDs
  const voiceForm = new FormData();
  voiceForm.append('audio', new Blob(['sample-audio'], { type: 'audio/webm' }), 'voice.webm');
  const voiceRes = await call('/ai/voice-search', { method: 'POST', body: voiceForm });
  assert.equal(voiceRes.status, 200);
  assert.equal(voiceRes.body.data.filters.district, 'Nam Từ Liêm');
  assert.equal(voiceRes.body.data.filters.sportTypeId, '1');
  assert.equal(voiceRes.body.data.filters.date, '2026-11-10');
  assert.equal(voiceRes.body.data.filters.from, '18:00');
  assert.equal(voiceRes.body.data.filters.maxPrice, 400000);
  assert.deepEqual(voiceRes.body.data.warnings, ['Fallback warning test']);

  // 2. Venue review summary returns INSUFFICIENT_DATA then READY when >= 3 reviews exist
  const summaryLow = await call('/venues/1/reviews/summary');
  assert.equal(summaryLow.status, 200);
  assert.equal(summaryLow.body.data.status, 'INSUFFICIENT_DATA');
  assert.equal(summaryLow.body.data.venueId, '1');

  spring.state.reviews.push(
    { id: 101, venueId: 1, rating: 5, comment: 'Rất tốt' },
    { id: 102, venueId: 1, rating: 4, comment: 'Đèn sáng' },
    { id: 103, venueId: 1, rating: 5, comment: 'Sân đẹp' },
  );
  const summaryReady = await call('/venues/1/reviews/summary');
  assert.equal(summaryReady.status, 200);
  assert.equal(summaryReady.body.data.status, 'READY');
  assert.equal(summaryReady.body.data.sentiment, 'POSITIVE');
  assert.deepEqual(summaryReady.body.data.pros, ['Mặt cỏ êm', 'Đèn LED sáng']);
  assert.ok(summaryReady.body.data.updatedAt.endsWith('Z'));

  // 3. Damage assessment enforces OWNER/ADMIN auth, 4-photo gate, cached GET, and ?force=true
  const playerLogin = await call('/auth/login', {
    method: 'POST',
    body: { email: 'player@keosan.demo', password: 'Demo@12345' },
  });
  const ownerLogin = await call('/auth/login', {
    method: 'POST',
    body: { email: 'owner@keosan.demo', password: 'Demo@12345' },
  });
  const playerToken = playerLogin.body.data.accessToken;
  const ownerToken = ownerLogin.body.data.accessToken;

  const forbidden = await call('/equipment-rentals/500/damage-assessment', {
    method: 'POST',
    token: playerToken,
  });
  assert.equal(forbidden.status, 403);

  const notYet = await call('/equipment-rentals/500/damage-assessment', {
    method: 'GET',
    token: ownerToken,
  });
  assert.equal(notYet.status, 404);
  assert.equal(notYet.body.code, 'DAMAGE_ASSESSMENT_NOT_FOUND');

  const incomplete = await call('/equipment-rentals/500/damage-assessment', {
    method: 'POST',
    token: ownerToken,
  });
  assert.equal(incomplete.status, 422);
  assert.equal(incomplete.body.code, 'INCOMPLETE_RENTAL_PHOTOS');

  // Seed 4 photos for rental 500
  for (const [phase, angle] of [
    ['CHECK_IN', 'OVERVIEW'],
    ['CHECK_IN', 'DETAIL'],
    ['CHECK_OUT', 'OVERVIEW'],
    ['CHECK_OUT', 'DETAIL'],
  ]) {
    const form = new FormData();
    form.append('phase', phase);
    form.append('angle', angle);
    form.append('file', new Blob(['img'], { type: 'image/png' }), `${phase}_${angle}.png`);
    await call('/rentals/500/photos', { method: 'POST', token: playerToken, body: form });
  }

  const assessed = await call('/equipment-rentals/500/damage-assessment', {
    method: 'POST',
    token: ownerToken,
  });
  assert.equal(assessed.status, 200);
  assert.equal(assessed.body.data.id, '1400');
  assert.equal(assessed.body.data.rentalId, '500');
  assert.equal(assessed.body.data.conditionStatus, 'MINOR_WEAR');
  assert.equal(assessed.body.data.damageScore, 12);
  assert.equal(assessed.body.data.cached, false);

  const cachedGet = await call('/equipment-rentals/500/damage-assessment', {
    method: 'GET',
    token: ownerToken,
  });
  assert.equal(cachedGet.status, 200);
  assert.equal(cachedGet.body.data.cached, true);

  const forced = await call('/equipment-rentals/500/damage-assessment?force=true', {
    method: 'POST',
    token: ownerToken,
  });
  assert.equal(forced.status, 200);
  assert.equal(forced.body.data.conditionStatus, 'DAMAGED');
  assert.equal(forced.body.data.damageScore, 42);
  assert.equal(forced.body.data.cached, false);
});

test('owner KYC upgrade workflow, last-3 masking helper, and V006 venue coordinates/deposit/policy', async () => {
  const spring = createMockSpringBackend();
  const adapter = createBackendTransport({ fetchImpl: spring.fetchImpl, now: () => NOW });

  async function call(path, { token, ...options } = {}) {
    const res = await adapter.send(
      path,
      {
        ...options,
        headers: {
          ...(token ? { Authorization: `Bearer ${token}` } : {}),
          ...(options.headers || {}),
        },
      },
      '/api/v1',
    );
    const body = res.status === 204 ? null : await res.json();
    return { status: res.status, body };
  }

  // 1. Masking helper always keeps only trailing 3 characters prefixed with ****
  assert.equal(maskSensitiveLast3('001234567890'), '****890');
  assert.equal(maskSensitiveLast3('********7890'), '****890');
  assert.equal(maskSensitiveLast3('0101234567'), '****567');
  assert.equal(maskSensitiveLast3('GCN-TT-2026-089'), '****089');
  assert.equal(maskSensitiveLast3('123'), '****');
  assert.equal(maskSensitiveLast3(''), 'Chưa cung cấp');

  // 2. Customer submits full KYC owner-upgrade request
  const playerToken = (
    await call('/auth/login', {
      method: 'POST',
      body: { email: 'player@keosan.demo', password: 'Demo@12345' },
    })
  ).body.data.accessToken;

  const submitted = await call('/owner-requests', {
    method: 'POST',
    token: playerToken,
    body: {
      businessName: 'Cụm Sân Thể Thao Cầu Giấy',
      phone: '0901234567',
      note: '4 sân cầu lông trong nhà',
      idCardNumber: '001234567890',
      businessLicenseNumber: '0109876543',
      sportsLicenseNumber: 'GCN-TT-2026-089',
      bankName: 'Vietcombank',
      bankAccountNumber: '1023456789',
      bankAccountHolder: 'MINH ANH',
    },
  });
  assert.equal(submitted.status, 201);
  assert.equal(submitted.body.data.kycComplete, true);
  assert.equal(submitted.body.data.idCardNumber, undefined);
  assert.equal(submitted.body.data.bankAccountNumber, undefined);
  assert.equal(maskSensitiveLast3(submitted.body.data.idCardNumberMasked), '****890');
  assert.equal(maskSensitiveLast3(submitted.body.data.bankAccountNumberMasked), '****789');

  // 3. Admin views full unmasked KYC fields and approves
  const adminToken = (
    await call('/auth/login', {
      method: 'POST',
      body: { email: 'admin@keosan.demo', password: 'Demo@12345' },
    })
  ).body.data.accessToken;

  const adminList = await call('/owner-requests?status=PENDING', { token: adminToken });
  assert.equal(adminList.status, 200);
  assert.equal(adminList.body.data.length, 1);
  const full = adminList.body.data[0];
  assert.equal(full.idCardNumber, '001234567890');
  assert.equal(full.businessLicenseNumber, '0109876543');
  assert.equal(full.sportsLicenseNumber, 'GCN-TT-2026-089');
  assert.equal(full.bankName, 'Vietcombank');
  assert.equal(full.bankAccountNumber, '1023456789');
  assert.equal(full.bankAccountHolder, 'MINH ANH');

  const approved = await call(`/owner-requests/${full.id}/approve`, {
    method: 'POST',
    token: adminToken,
    body: { reviewNote: 'Đã xác minh đủ giấy tờ' },
  });
  assert.equal(approved.status, 200);
  assert.equal(approved.body.data.status, 'APPROVED');

  // 4. Newly upgraded owner checks /owner-requests/me (masked, no raw PII)
  const myReqs = await call('/owner-requests/me', { token: playerToken });
  assert.equal(myReqs.status, 200);
  assert.equal(myReqs.body.data[0].status, 'APPROVED');
  assert.equal(myReqs.body.data[0].idCardNumber, undefined);
  assert.equal(maskSensitiveLast3(myReqs.body.data[0].idCardNumberMasked), '****890');

  // 5. Owner creates & edits venue with latitude, longitude, depositPercent, cancellationPolicy
  const ownerToken = (
    await call('/auth/login', {
      method: 'POST',
      body: { email: 'owner@keosan.demo', password: 'Demo@12345' },
    })
  ).body.data.accessToken;

  const createdVenue = await call('/venues', {
    method: 'POST',
    token: ownerToken,
    body: {
      name: 'Sân Bóng Tọa Độ Mới',
      address: '100 Xuân Thủy, Cầu Giấy, Hà Nội',
      district: 'Cầu Giấy',
      city: 'Hà Nội',
      description: 'Cụm sân đầy đủ tọa độ và chính sách đặt cọc.',
      openTime: '06:00',
      closeTime: '23:00',
      status: 'active',
      amenities: ['parking', 'lights'],
      imageKey: 'pitch-1',
      latitude: 21.036237,
      longitude: 105.782699,
      depositPercent: 30,
      cancellationPolicy: 'Đặt cọc 30%. Hủy trước 2 giờ hoàn 100% tiền cọc.',
    },
  });
  assert.equal(createdVenue.status, 201);
  assert.equal(createdVenue.body.data.latitude, 21.036237);
  assert.equal(createdVenue.body.data.longitude, 105.782699);
  assert.equal(createdVenue.body.data.depositPercent, 30);
  assert.equal(
    createdVenue.body.data.cancellationPolicy,
    'Đặt cọc 30%. Hủy trước 2 giờ hoàn 100% tiền cọc.',
  );

  const updatedVenue = await call(`/venues/${createdVenue.body.data.id}`, {
    method: 'PUT',
    token: ownerToken,
    body: {
      name: 'Sân Bóng Tọa Độ Mới',
      address: '100 Xuân Thủy, Cầu Giấy, Hà Nội',
      district: 'Cầu Giấy',
      city: 'Hà Nội',
      description: 'Cụm sân đã cập nhật chính sách.',
      openTime: '06:00',
      closeTime: '23:00',
      status: 'active',
      amenities: ['parking', 'lights'],
      imageKey: 'pitch-1',
      latitude: 21.04,
      longitude: 105.79,
      depositPercent: 50,
      cancellationPolicy: 'Cọc 50%, hủy trước 4 giờ hoàn cọc.',
    },
  });
  assert.equal(updatedVenue.status, 200);
  assert.equal(updatedVenue.body.data.latitude, 21.04);
  assert.equal(updatedVenue.body.data.longitude, 105.79);
  assert.equal(updatedVenue.body.data.depositPercent, 50);
  assert.equal(updatedVenue.body.data.cancellationPolicy, 'Cọc 50%, hủy trước 4 giờ hoàn cọc.');
});
