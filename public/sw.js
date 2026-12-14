const CACHE_PREFIX = 'calculator-max-pwa-v12';
let activeCacheName = CACHE_PREFIX;
let activeDeploymentVersion = 'v12';

const HOSTNAME = (self.location.hostname || '').toLowerCase();
const IS_DEV_HOST =
  HOSTNAME === 'localhost' ||
  HOSTNAME === '127.0.0.1' ||
  HOSTNAME === '::1' ||
  HOSTNAME === '0.0.0.0' ||
  HOSTNAME.startsWith('ais-dev-') ||
  HOSTNAME.startsWith('ais-pre-') ||
  HOSTNAME.endsWith('.local');

let devSelfCleanupTriggered = false;

async function cleanupAndUnregisterDevWorker() {
  try {
    const keys = await caches.keys();
    await Promise.all(keys.map((key) => caches.delete(key)));
  } catch {
    // Ignore cache cleanup failures
  }
  try {
    await self.registration.unregister();
  } catch {
    // Ignore unregister failures
  }
}

const PUSH_DB_NAME = 'calcMaxPushDB';
const PUSH_DB_VERSION = 2;
const REMINDERS_STORE = 'reminders';
const META_STORE = 'sw_meta';

const NOTIFICATION_BADGE_ICON = '/notification-badge-96x96.png';
// 96x96 100% transparent RGBA PNG suppresses Android Chrome's automatic RoundedIconGenerator
// fallback letter avatar (e.g. 'C') on the right side while keeping the right side visually blank.
const NOTIFICATION_TRANSPARENT_ICON = '/notification-transparent-icon.png';

const PRECACHE_URLS = [
  '/',
  '/icon.svg',
  '/pwa-192x192.png',
  '/pwa-512x512.png',
  '/pwa-maskable-512x512.png',
  '/apple-touch-icon.png',
  '/notification-badge-96x96.png',
  '/notification-transparent-icon.png',
];

const NON_CACHEABLE_API_PREFIXES = [
  '/api/auth/',
  '/api/sw-version',
  '/api/app-version',
  '/api/chat',
  '/api/push/',
  '/api/payments/',
];

const RELATED_STORAGE_API_PREFIXES = [
  '/api/calculations',
  '/api/notes',
  '/api/tasks',
  '/api/pos',
  '/api/backup-settings',
];

function getApiCacheName(baseCacheName = activeCacheName) {
  return `${baseCacheName}-api`;
}

const AUDIO_FIFO_CACHE_NAME = 'calculator-max-audio-fifo-v1';
const AUDIO_FIRST_CHUNK_CACHE_NAME = 'calculator-max-audio-chunks-v1';
const AUDIO_FIFO_ORDER_META_KEY = 'audioFifoOrder';
const AUDIO_FIFO_MAX_ENTRIES = 12;
const AUDIO_FIRST_CHUNK_MAX_ENTRIES = 32;
const AUDIO_FIRST_CHUNK_BYTES = 262_144; // 256 KB eager first audio chunk
const AUDIO_STREAM_META_TTL_MS = 45 * 60 * 1000; // 45 minutes for signed stream URL freshness
const AUDIO_MAX_CACHEABLE_BYTES = 45 * 1024 * 1024; // 45 MB per track safety guard

// Network timeout & automatic retry settings for long listening sessions and rapid track skipping
const AUDIO_STREAM_META_TIMEOUT_MS = 10_000;
const AUDIO_RANGE_FETCH_TIMEOUT_MS = 12_000;
const AUDIO_MEDIA_FETCH_TIMEOUT_MS = 18_000;
const AUDIO_LIVE_RETRY_MAX_ATTEMPTS = 3;
const AUDIO_BG_RETRY_MAX_ATTEMPTS = 2;
const AUDIO_RETRY_BASE_DELAY_MS = 280;
const AUDIO_RETRY_MAX_DELAY_MS = 2_600;
const RETRYABLE_AUDIO_HTTP_STATUSES = new Set([408, 425, 429, 500, 502, 503, 504]);

let audioFifoOrderMemory = null;
const inFlightAudioPrefetches = new Set();
const inFlightAudioChunkPrebuffers = new Set();

function createAbortError(message = 'Aborted') {
  try {
    return new DOMException(message, 'AbortError');
  } catch {
    const err = new Error(message);
    err.name = 'AbortError';
    return err;
  }
}

function sleepWithAbort(ms, signal) {
  if (!Number.isFinite(ms) || ms <= 0) return Promise.resolve();
  if (signal && signal.aborted) {
    return Promise.reject(createAbortError('Caller aborted during retry backoff'));
  }
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => {
      if (signal) signal.removeEventListener('abort', onAbort);
      resolve();
    }, ms);
    function onAbort() {
      clearTimeout(timer);
      reject(createAbortError('Caller aborted during retry backoff'));
    }
    if (signal) {
      signal.addEventListener('abort', onAbort, { once: true });
    }
  });
}

function buildAudioFetchRequest(requestOrUrl, extraHeaders, attempt) {
  const isReq = typeof Request !== 'undefined' && requestOrUrl instanceof Request;
  const targetUrl = isReq ? requestOrUrl.url : String(requestOrUrl);
  const headers = new Headers();

  if (isReq && requestOrUrl.headers) {
    const range = requestOrUrl.headers.get('range');
    const accept = requestOrUrl.headers.get('accept');
    if (range) headers.set('Range', range);
    if (accept) headers.set('Accept', accept);
  }

  if (extraHeaders && typeof extraHeaders === 'object') {
    for (const [key, value] of Object.entries(extraHeaders)) {
      if (value !== undefined && value !== null && value !== '') {
        headers.set(key, String(value));
      }
    }
  }

  const init = {
    method: 'GET',
    headers,
    credentials: 'same-origin',
    redirect: 'follow',
  };
  if (attempt > 0) {
    init.cache = 'no-store';
  }
  return new Request(targetUrl, init);
}

/**
 * Fetches audio metadata/media with per-attempt timeout and bounded exponential-backoff retries.
 * Automatically aborts immediately without retrying if the caller (e.g., browser HTMLAudio during
 * rapid track skipping) cancels the underlying request.
 */
async function fetchWithTimeoutAndRetry(requestOrUrl, options = {}) {
  const {
    timeoutMs = AUDIO_MEDIA_FETCH_TIMEOUT_MS,
    maxRetries = AUDIO_LIVE_RETRY_MAX_ATTEMPTS,
    baseDelayMs = AUDIO_RETRY_BASE_DELAY_MS,
    headers = null,
    callerSignal = typeof Request !== 'undefined' && requestOrUrl instanceof Request
      ? requestOrUrl.signal
      : null,
  } = options;

  let lastError = null;
  let lastResponse = null;

  for (let attempt = 0; attempt <= maxRetries; attempt += 1) {
    if (callerSignal && callerSignal.aborted) {
      throw createAbortError('Request aborted by caller');
    }

    const attemptController = new AbortController();
    let timedOut = false;

    const onCallerAbort = () => {
      attemptController.abort();
    };
    if (callerSignal) {
      callerSignal.addEventListener('abort', onCallerAbort, { once: true });
    }

    const timeoutId = setTimeout(() => {
      timedOut = true;
      attemptController.abort();
    }, timeoutMs);

    try {
      const req = buildAudioFetchRequest(requestOrUrl, headers, attempt);
      const response = await fetch(req, { signal: attemptController.signal });
      clearTimeout(timeoutId);
      if (callerSignal) {
        callerSignal.removeEventListener('abort', onCallerAbort);
      }

      if (!RETRYABLE_AUDIO_HTTP_STATUSES.has(response.status) || attempt === maxRetries) {
        return response;
      }

      // Release body stream before retrying transient server/timeout errors so connections are not held open
      lastResponse = response;
      try {
        if (response.body && typeof response.body.cancel === 'function') {
          await response.body.cancel();
        }
      } catch {
        // Ignore stream cancellation error
      }
    } catch (err) {
      clearTimeout(timeoutId);
      if (callerSignal) {
        callerSignal.removeEventListener('abort', onCallerAbort);
      }

      if (callerSignal && callerSignal.aborted) {
        throw err;
      }

      lastError = timedOut ? createAbortError('Audio request timed out') : err;
      if (attempt === maxRetries) {
        break;
      }
    }

    const exponentialDelay = Math.min(AUDIO_RETRY_MAX_DELAY_MS, baseDelayMs * Math.pow(2, attempt));
    const jitter = Math.floor(Math.random() * 140);
    await sleepWithAbort(exponentialDelay + jitter, callerSignal);
  }

  if (lastResponse) {
    return lastResponse;
  }
  throw lastError || new Error('Audio fetch failed after retries');
}

function isAudioProxyOrMediaUrl(url) {
  return (
    url.pathname.startsWith('/api/proxy') ||
    /\.(?:mp3|wav|m4a|aac|ogg|flac|webm)$/i.test(url.pathname)
  );
}

function isAudioStreamMetadataUrl(url) {
  return url.pathname.startsWith('/api/stream');
}

function isValidAudioMediaResponse(response) {
  if (!response || response.status !== 200) return false;
  if (response.type !== 'basic' && response.type !== 'cors') return false;
  const contentType = (response.headers.get('content-type') || '').toLowerCase();
  if (contentType.includes('text/html') || contentType.includes('application/json')) {
    return false;
  }
  const contentLength = Number.parseInt(response.headers.get('content-length') || '0', 10);
  if (Number.isFinite(contentLength) && contentLength > AUDIO_MAX_CACHEABLE_BYTES) {
    return false;
  }
  return (
    !contentType ||
    contentType.startsWith('audio/') ||
    contentType.startsWith('video/mp4') ||
    contentType.startsWith('video/webm') ||
    contentType.includes('octet-stream')
  );
}

function isValidStreamJsonResponse(response) {
  if (!response || response.status !== 200) return false;
  if (response.type !== 'basic' && response.type !== 'cors') return false;
  const contentType = (response.headers.get('content-type') || '').toLowerCase();
  return contentType.includes('application/json');
}

async function loadAudioFifoOrder(audioCache) {
  const cachedKeys = await audioCache.keys();
  const existingUrls = new Set(cachedKeys.map((req) => req.url));

  let order = Array.isArray(audioFifoOrderMemory) ? audioFifoOrderMemory.slice() : null;
  if (!order) {
    const stored = await readMetaValue(AUDIO_FIFO_ORDER_META_KEY);
    order = Array.isArray(stored)
      ? stored.filter((item) => typeof item === 'string')
      : [];
  }

  // Keep only URLs still present in the cache, preserving strict FIFO insertion order
  const reconciled = [];
  const seen = new Set();
  for (const keyUrl of order) {
    if (existingUrls.has(keyUrl) && !seen.has(keyUrl)) {
      reconciled.push(keyUrl);
      seen.add(keyUrl);
    }
  }
  // Append any cache entries missing from metadata at the tail
  for (const req of cachedKeys) {
    if (!seen.has(req.url)) {
      reconciled.push(req.url);
      seen.add(req.url);
    }
  }

  audioFifoOrderMemory = reconciled;
  return reconciled;
}

async function putIntoAudioFifoCache(cacheKeyUrl, response) {
  if (IS_DEV_HOST || !cacheKeyUrl || !response) return;
  try {
    const audioCache = await caches.open(AUDIO_FIFO_CACHE_NAME);
    const fifoOrder = await loadAudioFifoOrder(audioCache);

    const headers = new Headers(response.headers);
    headers.set('X-SW-Cached-At', String(Date.now()));
    const bodyBuffer = await response.clone().arrayBuffer();
    if (bodyBuffer.byteLength === 0 || bodyBuffer.byteLength > AUDIO_MAX_CACHEABLE_BYTES) {
      return;
    }
    headers.set('Content-Length', String(bodyBuffer.byteLength));

    const cacheableResponse = new Response(bodyBuffer, {
      status: 200,
      statusText: 'OK',
      headers,
    });

    await audioCache.put(cacheKeyUrl, cacheableResponse);

    // True First-In-First-Out: only append when newly inserted; preserve original position on refresh
    if (!fifoOrder.includes(cacheKeyUrl)) {
      fifoOrder.push(cacheKeyUrl);
    }

    // Evict oldest entries first when exceeding capacity
    while (fifoOrder.length > AUDIO_FIFO_MAX_ENTRIES) {
      const oldestUrl = fifoOrder.shift();
      if (oldestUrl) {
        await audioCache.delete(oldestUrl).catch(() => {});
      }
    }

    audioFifoOrderMemory = fifoOrder;
    await writeMetaValue(AUDIO_FIFO_ORDER_META_KEY, fifoOrder);
  } catch {
    // Ignore cache quota or write errors so streaming playback is never interrupted
  }
}

async function createRangeResponseFromCached(cachedResponse, rangeHeader) {
  const fullBuffer = await cachedResponse.clone().arrayBuffer();
  const totalBytes = fullBuffer.byteLength;
  const contentType = cachedResponse.headers.get('content-type') || 'audio/mp4';

  const rangeMatch = /^bytes=(\d*)-(\d*)$/i.exec((rangeHeader || '').trim());
  if (!rangeMatch || totalBytes === 0) {
    return new Response(fullBuffer, {
      status: 200,
      statusText: 'OK',
      headers: {
        'Content-Type': contentType,
        'Content-Length': String(totalBytes),
        'Accept-Ranges': 'bytes',
      },
    });
  }

  let start;
  let end;
  if (rangeMatch[1] === '' && rangeMatch[2] !== '') {
    const suffixLength = Number.parseInt(rangeMatch[2], 10);
    start = Math.max(0, totalBytes - suffixLength);
    end = totalBytes - 1;
  } else {
    start = rangeMatch[1] ? Number.parseInt(rangeMatch[1], 10) : 0;
    end = rangeMatch[2] ? Number.parseInt(rangeMatch[2], 10) : totalBytes - 1;
  }

  if (
    !Number.isFinite(start) ||
    !Number.isFinite(end) ||
    start < 0 ||
    start >= totalBytes ||
    start > end
  ) {
    return new Response(null, {
      status: 416,
      statusText: 'Range Not Satisfiable',
      headers: {
        'Content-Range': `bytes */${totalBytes}`,
      },
    });
  }

  const clampedEnd = Math.min(end, totalBytes - 1);
  const slicedBuffer = fullBuffer.slice(start, clampedEnd + 1);
  const headers = new Headers();
  headers.set('Content-Type', contentType);
  headers.set('Accept-Ranges', 'bytes');
  headers.set('Content-Range', `bytes ${start}-${clampedEnd}/${totalBytes}`);
  headers.set('Content-Length', String(slicedBuffer.byteLength));

  return new Response(slicedBuffer, {
    status: 206,
    statusText: 'Partial Content',
    headers,
  });
}

function pickStreamProxyUrlForQuality(streamJson, preferredQuality) {
  if (!streamJson || typeof streamJson !== 'object') return null;
  if (streamJson.playbackMode !== 'direct') return null;
  const streams = Array.isArray(streamJson.streams) ? streamJson.streams : [];
  if (streams.length === 0) {
    if (typeof streamJson.proxyAudioUrl === 'string' && streamJson.proxyAudioUrl.startsWith('/')) {
      return streamJson.proxyAudioUrl;
    }
    if (typeof streamJson.bestAudioUrl === 'string' && streamJson.bestAudioUrl) {
      return `/api/proxy?url=${encodeURIComponent(streamJson.bestAudioUrl)}`;
    }
    return null;
  }

  const targetBitrateBps =
    typeof preferredQuality === 'number' && Number.isFinite(preferredQuality) && preferredQuality > 0
      ? preferredQuality * 1000
      : 64_000;

  let chosen = streams[0];
  let minDiff = Number.POSITIVE_INFINITY;
  for (const stream of streams) {
    if (!stream) continue;
    const diff = Math.abs((Number(stream.bitrate) || targetBitrateBps) - targetBitrateBps);
    if (diff < minDiff) {
      minDiff = diff;
      chosen = stream;
    }
  }

  if (chosen && typeof chosen.proxyUrl === 'string' && chosen.proxyUrl.startsWith('/')) {
    return chosen.proxyUrl;
  }
  if (chosen && typeof chosen.url === 'string' && chosen.url) {
    return `/api/proxy?url=${encodeURIComponent(chosen.url)}`;
  }
  return null;
}

async function prefetchSingleAudioTrack(track, preferredQuality) {
  if (IS_DEV_HOST || !track || typeof track !== 'object') return;
  const dedupeKey =
    (typeof track.audioProxyUrl === 'string' && track.audioProxyUrl) ||
    (typeof track.streamApiUrl === 'string' && track.streamApiUrl) ||
    (typeof track.videoId === 'string' && track.videoId) ||
    '';
  if (!dedupeKey || inFlightAudioPrefetches.has(dedupeKey)) return;

  inFlightAudioPrefetches.add(dedupeKey);
  try {
    const audioCache = await caches.open(AUDIO_FIFO_CACHE_NAME);
    let resolvedAudioProxyPath =
      typeof track.audioProxyUrl === 'string' && track.audioProxyUrl.startsWith('/')
        ? track.audioProxyUrl
        : null;

    if (
      !resolvedAudioProxyPath &&
      typeof track.streamApiUrl === 'string' &&
      track.streamApiUrl.startsWith('/api/stream')
    ) {
      const fullStreamUrl = new URL(track.streamApiUrl, self.location.origin).href;
      let streamJson = null;

      const cachedStreamRes = await audioCache.match(fullStreamUrl);
      if (cachedStreamRes && isValidStreamJsonResponse(cachedStreamRes)) {
        const cachedAt = Number.parseInt(cachedStreamRes.headers.get('X-SW-Cached-At') || '0', 10);
        if (cachedAt > 0 && Date.now() - cachedAt < AUDIO_STREAM_META_TTL_MS) {
          try {
            streamJson = await cachedStreamRes.clone().json();
          } catch {
            streamJson = null;
          }
        }
      }

      if (!streamJson) {
        const streamRes = await fetchWithTimeoutAndRetry(fullStreamUrl, {
          timeoutMs: AUDIO_STREAM_META_TIMEOUT_MS,
          maxRetries: AUDIO_BG_RETRY_MAX_ATTEMPTS,
        });
        if (isValidStreamJsonResponse(streamRes)) {
          await putIntoAudioFifoCache(fullStreamUrl, streamRes.clone());
          try {
            streamJson = await streamRes.json();
          } catch {
            streamJson = null;
          }
        }
      }

      if (streamJson) {
        resolvedAudioProxyPath = pickStreamProxyUrlForQuality(streamJson, preferredQuality);
      }
    }

    if (!resolvedAudioProxyPath) return;

    const fullAudioUrl = new URL(resolvedAudioProxyPath, self.location.origin).href;
    const existingAudio = await audioCache.match(fullAudioUrl);
    if (existingAudio && isValidAudioMediaResponse(existingAudio)) {
      return;
    }

    const audioRes = await fetchWithTimeoutAndRetry(fullAudioUrl, {
      timeoutMs: AUDIO_MEDIA_FETCH_TIMEOUT_MS,
      maxRetries: AUDIO_BG_RETRY_MAX_ATTEMPTS,
    });
    if (isValidAudioMediaResponse(audioRes)) {
      await putIntoAudioFifoCache(fullAudioUrl, audioRes);
    }
  } catch {
    // Ignore individual pre-fetch network errors to keep active playback uninterrupted
  } finally {
    inFlightAudioPrefetches.delete(dedupeKey);
  }
}

async function prefetchUpcomingAudioTracks(tracks, preferredQuality) {
  if (IS_DEV_HOST || !Array.isArray(tracks) || tracks.length === 0) return;
  // Pre-fetch sequentially (capped at 3 entries per batch) to avoid competing with active stream bandwidth
  const batch = tracks.slice(0, 3);
  for (const track of batch) {
    await prefetchSingleAudioTrack(track, preferredQuality);
  }
}

function isValidAudioChunkResponse(response) {
  if (!response || (response.status !== 206 && response.status !== 200)) return false;
  if (response.type !== 'basic' && response.type !== 'cors') return false;
  const contentType = (response.headers.get('content-type') || '').toLowerCase();
  if (contentType.includes('text/html') || contentType.includes('application/json')) {
    return false;
  }
  return (
    !contentType ||
    contentType.startsWith('audio/') ||
    contentType.startsWith('video/mp4') ||
    contentType.startsWith('video/webm') ||
    contentType.includes('octet-stream')
  );
}

async function putIntoFirstChunkCache(canonicalUrl, response) {
  if (IS_DEV_HOST || !isValidAudioChunkResponse(response)) return;
  try {
    const chunkCache = await caches.open(AUDIO_FIRST_CHUNK_CACHE_NAME);
    const headers = new Headers(response.headers);
    headers.set('X-SW-Cached-At', String(Date.now()));
    const bodyBuffer = await response.clone().arrayBuffer();
    if (bodyBuffer.byteLength === 0 || bodyBuffer.byteLength > AUDIO_FIRST_CHUNK_BYTES * 2) {
      return;
    }
    const stored = new Response(bodyBuffer, {
      status: response.status,
      statusText: response.statusText,
      headers,
    });
    await chunkCache.put(new Request(canonicalUrl, { method: 'GET' }), stored);

    const keys = await chunkCache.keys();
    while (keys.length > AUDIO_FIRST_CHUNK_MAX_ENTRIES) {
      const oldest = keys.shift();
      if (oldest) {
        await chunkCache.delete(oldest).catch(() => false);
      }
    }
  } catch {
    // Ignore storage quota errors
  }
}

async function createRangeResponseFromFirstChunk(cachedChunkResponse, rangeHeader) {
  const match = /^bytes=0-(\d*)$/i.exec((rangeHeader || '').trim());
  if (!match) return null;

  const requestedEnd = match[1] ? Number.parseInt(match[1], 10) : null;
  const cachedBuffer = await cachedChunkResponse.clone().arrayBuffer();
  const cachedLen = cachedBuffer.byteLength;
  if (cachedLen === 0) return null;

  const contentType = cachedChunkResponse.headers.get('content-type') || 'audio/mp4';
  const storedRange = cachedChunkResponse.headers.get('content-range') || '';
  const totalMatch = /\/(\d+)$/.exec(storedRange);
  const totalBytes = totalMatch ? Number.parseInt(totalMatch[1], 10) : cachedLen;
  const availableEnd = cachedLen - 1;

  if (requestedEnd !== null && requestedEnd <= availableEnd) {
    const sliced = cachedBuffer.slice(0, requestedEnd + 1);
    const headers = new Headers();
    headers.set('Content-Type', contentType);
    headers.set('Accept-Ranges', 'bytes');
    headers.set('Content-Range', `bytes 0-${requestedEnd}/${totalBytes}`);
    headers.set('Content-Length', String(sliced.byteLength));
    return new Response(sliced, {
      status: 206,
      statusText: 'Partial Content',
      headers,
    });
  }

  // Open-ended `Range: bytes=0-` or larger range: immediately return cached initial 256 KB chunk as valid 206 Partial Content
  const headers = new Headers();
  headers.set('Content-Type', contentType);
  headers.set('Accept-Ranges', 'bytes');
  headers.set('Content-Range', `bytes 0-${availableEnd}/${totalBytes}`);
  headers.set('Content-Length', String(cachedLen));
  return new Response(cachedBuffer, {
    status: 206,
    statusText: 'Partial Content',
    headers,
  });
}

async function prebufferAudioFirstChunks(tracks, byteLength = AUDIO_FIRST_CHUNK_BYTES) {
  if (IS_DEV_HOST || !Array.isArray(tracks) || tracks.length === 0) return;
  const chunkSize = Math.min(524_288, Math.max(65_536, Number(byteLength) || AUDIO_FIRST_CHUNK_BYTES));
  const audioCache = await caches.open(AUDIO_FIFO_CACHE_NAME);
  const chunkCache = await caches.open(AUDIO_FIRST_CHUNK_CACHE_NAME);

  for (const track of tracks.slice(0, 8)) {
    const audioProxyUrl =
      track && typeof track.audioProxyUrl === 'string' && track.audioProxyUrl.startsWith('/')
        ? track.audioProxyUrl
        : null;
    if (!audioProxyUrl) continue;

    const canonicalUrl = new URL(audioProxyUrl, self.location.origin).href;
    if (inFlightAudioChunkPrebuffers.has(canonicalUrl)) continue;

    const existingFull = await audioCache.match(canonicalUrl);
    if (existingFull && isValidAudioMediaResponse(existingFull)) continue;
    const existingChunk = await chunkCache.match(canonicalUrl);
    if (existingChunk && isValidAudioChunkResponse(existingChunk)) continue;

    inFlightAudioChunkPrebuffers.add(canonicalUrl);
    try {
      const chunkRes = await fetchWithTimeoutAndRetry(canonicalUrl, {
        timeoutMs: AUDIO_RANGE_FETCH_TIMEOUT_MS,
        maxRetries: AUDIO_BG_RETRY_MAX_ATTEMPTS,
        headers: { Range: `bytes=0-${chunkSize - 1}` },
      });
      if (isValidAudioChunkResponse(chunkRes)) {
        await putIntoFirstChunkCache(canonicalUrl, chunkRes);
      }
    } catch {
      // Best-effort chunk pre-buffering
    } finally {
      inFlightAudioChunkPrebuffers.delete(canonicalUrl);
    }
  }
}

function respondWithAudioFifoCache(event, request, url) {
  const canonicalUrl = url.href;
  const isStreamMeta = isAudioStreamMetadataUrl(url);
  const rangeHeader = request.headers.get('range');

  event.respondWith(
    (async () => {
      const audioCache = await caches.open(AUDIO_FIFO_CACHE_NAME);
      const cachedResponse = await audioCache.match(canonicalUrl);

      if (isStreamMeta) {
        if (cachedResponse && isValidStreamJsonResponse(cachedResponse)) {
          const cachedAt = Number.parseInt(cachedResponse.headers.get('X-SW-Cached-At') || '0', 10);
          const isFresh = cachedAt > 0 && Date.now() - cachedAt < AUDIO_STREAM_META_TTL_MS;
          if (isFresh) {
            return cachedResponse;
          }
        }

        try {
          const networkResponse = await fetchWithTimeoutAndRetry(request, {
            timeoutMs: AUDIO_STREAM_META_TIMEOUT_MS,
            maxRetries: AUDIO_LIVE_RETRY_MAX_ATTEMPTS,
            callerSignal: request.signal,
          });
          if (isValidStreamJsonResponse(networkResponse)) {
            event.waitUntil(putIntoAudioFifoCache(canonicalUrl, networkResponse.clone()));
          }
          return networkResponse;
        } catch {
          if (cachedResponse && isValidStreamJsonResponse(cachedResponse)) {
            return cachedResponse;
          }
          return Response.error();
        }
      }

      // Direct audio proxy / audio file: serve from full FIFO cache immediately (with proper 206 Range slicing)
      if (cachedResponse && isValidAudioMediaResponse(cachedResponse)) {
        if (rangeHeader) {
          return createRangeResponseFromCached(cachedResponse, rangeHeader);
        }
        return cachedResponse;
      }

      // Eager First-Chunk Cache hit for `Range: bytes=0-...`: instant start from byte 0 while remaining bytes stream seamlessly
      if (rangeHeader && /^bytes=0-/i.test(rangeHeader.trim())) {
        try {
          const chunkCache = await caches.open(AUDIO_FIRST_CHUNK_CACHE_NAME);
          const cachedChunk = await chunkCache.match(canonicalUrl);
          if (cachedChunk && isValidAudioChunkResponse(cachedChunk)) {
            const chunkHit = await createRangeResponseFromFirstChunk(cachedChunk, rangeHeader);
            if (chunkHit) {
              return chunkHit;
            }
          }
        } catch {
          // Fall through to network
        }
      }

      // Cache miss: stream from network with automatic timeout & retry recovery for long sessions / rapid track skipping
      try {
        const networkResponse = await fetchWithTimeoutAndRetry(request, {
          timeoutMs: rangeHeader ? AUDIO_RANGE_FETCH_TIMEOUT_MS : AUDIO_MEDIA_FETCH_TIMEOUT_MS,
          maxRetries: AUDIO_LIVE_RETRY_MAX_ATTEMPTS,
          callerSignal: request.signal,
        });
        if (!rangeHeader && isValidAudioMediaResponse(networkResponse)) {
          event.waitUntil(putIntoAudioFifoCache(canonicalUrl, networkResponse.clone()));
        } else if (
          rangeHeader &&
          /^bytes=0-\d+$/i.test(rangeHeader.trim()) &&
          isValidAudioChunkResponse(networkResponse)
        ) {
          event.waitUntil(putIntoFirstChunkCache(canonicalUrl, networkResponse.clone()));
        }
        return networkResponse;
      } catch {
        if (cachedResponse) {
          return rangeHeader
            ? createRangeResponseFromCached(cachedResponse, rangeHeader)
            : cachedResponse;
        }
        if (rangeHeader && /^bytes=0-/i.test(rangeHeader.trim())) {
          try {
            const chunkCache = await caches.open(AUDIO_FIRST_CHUNK_CACHE_NAME);
            const cachedChunk = await chunkCache.match(canonicalUrl);
            if (cachedChunk && isValidAudioChunkResponse(cachedChunk)) {
              const chunkHit = await createRangeResponseFromFirstChunk(cachedChunk, rangeHeader);
              if (chunkHit) {
                return chunkHit;
              }
            }
          } catch {
            // Fall through to error
          }
        }
        return Response.error();
      }
    })()
  );
}

const OFFLINE_SHELL_HTML = `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>Calculator Max • Offline</title>
  <style>
    body { font-family: system-ui, -apple-system, sans-serif; margin: 0; min-height: 100dvh; display: flex; flex-direction: column; justify-content: space-between; align-items: center; background: #f8fafc; color: #0f172a; padding: 32px 24px; box-sizing: border-box; }
    .spacer { height: 24px; }
    .card { max-width: 360px; background: #ffffff; border: 1px solid #e2e8f0; border-radius: 20px; padding: 24px; text-align: center; box-shadow: 0 10px 30px rgba(15,23,42,0.06); }
    h1 { font-size: 18px; margin: 0 0 8px; }
    p { font-size: 14px; color: #475569; margin: 0 0 16px; line-height: 1.5; }
    button { background: #2563eb; color: #fff; border: 0; border-radius: 12px; padding: 10px 18px; font-weight: 600; cursor: pointer; }
    .brand-footer { text-align: center; padding-bottom: 8px; }
    .brand-name { font-size: 20px; font-weight: 800; letter-spacing: -0.02em; color: #0f172a; margin: 0; }
  </style>
</head>
<body>
  <div class="spacer"></div>
  <div class="card">
    <h1>Offline Mode Ready</h1>
    <p>You are currently offline. Reconnect or tap Retry to reload the cached workspace.</p>
    <button onclick="window.location.reload()">Retry</button>
  </div>
  <div class="brand-footer">
    <p class="brand-name">Calculator Max</p>
  </div>
</body>
</html>`;

const scheduledTimeouts = new Map();

function openRemindersDB() {
  return new Promise((resolve) => {
    try {
      const req = self.indexedDB.open(PUSH_DB_NAME, PUSH_DB_VERSION);
      req.onupgradeneeded = () => {
        const db = req.result;
        if (!db.objectStoreNames.contains(REMINDERS_STORE)) {
          db.createObjectStore(REMINDERS_STORE, { keyPath: 'id' });
        }
        if (!db.objectStoreNames.contains(META_STORE)) {
          db.createObjectStore(META_STORE, { keyPath: 'key' });
        }
      };
      req.onsuccess = () => resolve(req.result);
      req.onerror = () => resolve(null);
    } catch {
      resolve(null);
    }
  });
}

async function readMetaValue(key) {
  const db = await openRemindersDB();
  if (!db) return null;
  return new Promise((resolve) => {
    try {
      const tx = db.transaction(META_STORE, 'readonly');
      const store = tx.objectStore(META_STORE);
      const req = store.get(key);
      req.onsuccess = () => {
        db.close();
        resolve(req.result ? req.result.value : null);
      };
      req.onerror = () => {
        db.close();
        resolve(null);
      };
    } catch {
      db.close();
      resolve(null);
    }
  });
}

async function writeMetaValue(key, value) {
  const db = await openRemindersDB();
  if (!db) return;
  return new Promise((resolve) => {
    try {
      const tx = db.transaction(META_STORE, 'readwrite');
      const store = tx.objectStore(META_STORE);
      store.put({ key, value });
      tx.oncomplete = () => {
        db.close();
        resolve();
      };
      tx.onerror = () => {
        db.close();
        resolve();
      };
    } catch {
      db.close();
      resolve();
    }
  });
}

async function hydrateSavedCacheVersion() {
  const savedVersion = await readMetaValue('deploymentVersion');
  const savedCacheName = await readMetaValue('activeCacheName');
  if (savedVersion && typeof savedVersion === 'string') {
    activeDeploymentVersion = savedVersion;
  }
  if (savedCacheName && typeof savedCacheName === 'string') {
    activeCacheName = savedCacheName;
  } else if (savedVersion && typeof savedVersion === 'string') {
    activeCacheName = `${CACHE_PREFIX}-${savedVersion}`;
  }
}

function extractStaticAssetUrlsFromHtml(htmlText) {
  if (!htmlText || typeof htmlText !== 'string') return [];
  const discovered = new Set();
  const assetRegex = /(?:href|src)=["'](\/_next\/static\/[^"'?#\\\s]+)["']/gi;
  for (const match of htmlText.matchAll(assetRegex)) {
    const candidate = match[1];
    if (
      candidate &&
      !candidate.includes('/webpack/') &&
      /\.(?:js|css|woff2?)$/i.test(candidate)
    ) {
      discovered.add(candidate);
    }
  }
  return Array.from(discovered);
}

/**
 * Validates that a Response has a safe status and a Content-Type matching the Request expectation.
 * Prevents HTML error/fallback pages from ever being cached or served as JavaScript/CSS/JSON.
 */
function isValidResponseForRequest(request, url, response, isRscRequest = false) {
  if (!response || response.status !== 200) return false;
  if (response.type !== 'basic' && response.type !== 'cors') return false;

  const contentType = (response.headers.get('content-type') || '').toLowerCase();

  // Never allow HTML to be served for JS scripts (prevents Uncaught SyntaxError: Unexpected token '<')
  if (
    request.destination === 'script' ||
    /\.m?js$/i.test(url.pathname)
  ) {
    return (
      contentType.includes('javascript') ||
      contentType.includes('ecmascript')
    );
  }

  // Stylesheets must be text/css
  if (
    request.destination === 'style' ||
    /\.css$/i.test(url.pathname)
  ) {
    return contentType.includes('text/css');
  }

  // RSC flight requests must never be HTML documents
  if (isRscRequest) {
    return !contentType.includes('text/html');
  }

  // Page navigations must be text/html
  if (request.mode === 'navigate') {
    return contentType.includes('text/html');
  }

  // PDF invoice API endpoints must return application/pdf
  if (url.pathname.startsWith('/api/pos/invoice-pdf/')) {
    return contentType.includes('application/pdf');
  }

  // JSON / Manifest / API endpoints must return JSON or manifest content-type
  if (
    url.pathname === '/manifest.webmanifest' ||
    url.pathname === '/manifest.json' ||
    /\.json$/i.test(url.pathname) ||
    url.pathname.startsWith('/api/') ||
    url.hostname.includes('exchangerate-api.com') ||
    url.hostname.includes('frankfurter.app') ||
    url.hostname.includes('er-api.com')
  ) {
    return (
      contentType.includes('json') ||
      contentType.includes('manifest')
    );
  }

  // For images/fonts/icons, ensure it is not an HTML error page
  return !contentType.includes('text/html');
}

async function precacheCoreAssets(cacheName) {
  if (IS_DEV_HOST) {
    return;
  }
  const cache = await caches.open(cacheName);
  let rootHtmlText = '';

  await Promise.allSettled(
    PRECACHE_URLS.map(async (urlPath) => {
      try {
        const req = new Request(urlPath, { cache: 'reload' });
        const response = await fetch(req);
        const parsedUrl = new URL(urlPath, self.location.origin);
        const contentType = (response.headers.get('content-type') || '').toLowerCase();
        if (response && response.status === 200) {
          if (urlPath === '/' && contentType.includes('text/html')) {
            try {
              rootHtmlText = await response.clone().text();
            } catch {
              // Ignore text extraction error
            }
            await cache.put(urlPath, response.clone());
          } else if (urlPath !== '/' && !contentType.includes('text/html')) {
            await cache.put(urlPath, response.clone());
          }
        }
      } catch {
        // Ignore offline/unreachable URLs during background install
      }
    })
  );

  // Also precache core Next.js static JS/CSS/font bundles referenced by the root app shell
  if (rootHtmlText) {
    const bundleUrls = extractStaticAssetUrlsFromHtml(rootHtmlText);
    if (bundleUrls.length > 0) {
      await Promise.allSettled(
        bundleUrls.map(async (bundleUrl) => {
          try {
            const existing = await cache.match(bundleUrl);
            if (existing) return;
            const req = new Request(bundleUrl, { cache: 'force-cache' });
            const res = await fetch(req);
            const parsedUrl = new URL(bundleUrl, self.location.origin);
            if (isValidResponseForRequest(req, parsedUrl, res, false)) {
              await cache.put(bundleUrl, res.clone());
            }
          } catch {
            // Ignore individual chunk fetch failure
          }
        })
      );
    }
  }
}

async function purgeOutdatedCaches(keepCacheName) {
  const keepApiCacheName = getApiCacheName(keepCacheName);
  const keys = await caches.keys();
  await Promise.all(
    keys
      .filter(
        (key) =>
          key !== keepCacheName &&
          key !== keepApiCacheName &&
          key !== AUDIO_FIFO_CACHE_NAME &&
          key !== AUDIO_FIRST_CHUNK_CACHE_NAME
      )
      .map((oldKey) => caches.delete(oldKey))
  );
}

/**
 * Read-only deployment version check: inspects /api/sw-version without downloading,
 * precaching, activating, or purging any caches in the background.
 */
async function checkDeploymentVersionReadOnly() {
  await hydrateSavedCacheVersion();
  try {
    const res = await fetch('/api/sw-version', {
      method: 'GET',
      cache: 'no-store',
      headers: { Accept: 'application/json' },
    });
    if (!res || !res.ok) {
      return {
        hasUpdate: false,
        serverVersion: activeDeploymentVersion,
        nextCacheName: activeCacheName,
      };
    }
    const data = await res.json();
    const serverVersion =
      data && typeof data.version === 'string' && data.version.trim()
        ? data.version.trim()
        : activeDeploymentVersion;
    const serverPrefix =
      data && typeof data.cachePrefix === 'string' && data.cachePrefix.trim()
        ? data.cachePrefix.trim()
        : CACHE_PREFIX;
    const nextCacheName = `${serverPrefix}-${serverVersion}`;
    const hasUpdate =
      serverVersion !== activeDeploymentVersion || activeCacheName !== nextCacheName;

    return {
      hasUpdate,
      serverVersion,
      nextCacheName,
    };
  } catch {
    return {
      hasUpdate: false,
      serverVersion: activeDeploymentVersion,
      nextCacheName: activeCacheName,
    };
  }
}

/**
 * Applies a new deployment version & refreshes caches ONLY after the user
 * explicitly clicks "Confirm" on the update prompt (or during first-ever install).
 */
async function applyConfirmedDeploymentUpdate(explicitTargetVersion = null, preloadUrls = null) {
  await hydrateSavedCacheVersion();
  let serverVersion =
    typeof explicitTargetVersion === 'string' && explicitTargetVersion.trim()
      ? explicitTargetVersion.trim()
      : null;
  let serverPrefix = CACHE_PREFIX;

  try {
    const res = await fetch('/api/sw-version', {
      method: 'GET',
      cache: 'no-store',
      headers: { Accept: 'application/json' },
    });
    if (res && res.ok) {
      const data = await res.json();
      if (data && typeof data.version === 'string' && data.version.trim()) {
        serverVersion = data.version.trim();
      }
      if (data && typeof data.cachePrefix === 'string' && data.cachePrefix.trim()) {
        serverPrefix = data.cachePrefix.trim();
      }
    }
  } catch {
    // Offline or endpoint unreachable; fall back to explicit target or active version
  }

  const resolvedVersion = serverVersion || activeDeploymentVersion || 'v12';
  const nextCacheName = `${serverPrefix}-${resolvedVersion}`;

  activeDeploymentVersion = resolvedVersion;
  activeCacheName = nextCacheName;
  await writeMetaValue('deploymentVersion', resolvedVersion);
  await writeMetaValue('activeCacheName', nextCacheName);
  await precacheCoreAssets(nextCacheName);
  if (Array.isArray(preloadUrls) && preloadUrls.length > 0) {
    await preloadUrlListIntoCache(nextCacheName, preloadUrls);
  }
  await purgeOutdatedCaches(nextCacheName);
  return true;
}

async function readRemindersFromDB() {
  const db = await openRemindersDB();
  if (!db) return [];
  return new Promise((resolve) => {
    try {
      const tx = db.transaction(REMINDERS_STORE, 'readonly');
      const store = tx.objectStore(REMINDERS_STORE);
      const req = store.getAll();
      req.onsuccess = () => {
        db.close();
        resolve(req.result || []);
      };
      req.onerror = () => {
        db.close();
        resolve([]);
      };
    } catch {
      db.close();
      resolve([]);
    }
  });
}

async function writeRemindersToDB(reminders) {
  const db = await openRemindersDB();
  if (!db) return;
  return new Promise((resolve) => {
    try {
      const tx = db.transaction(REMINDERS_STORE, 'readwrite');
      const store = tx.objectStore(REMINDERS_STORE);
      reminders.forEach((rem) => store.put(rem));
      tx.oncomplete = () => {
        db.close();
        resolve();
      };
      tx.onerror = () => {
        db.close();
        resolve();
      };
    } catch {
      db.close();
      resolve();
    }
  });
}

const HOURLY_REPEAT_MS = 3600000;

function isReminderAcknowledgedInSW(rem, ackMeta) {
  if (!rem) return false;
  if (rem.acknowledgedAt) return true;
  if (!ackMeta) return false;
  if (rem.sourceType === 'inventory' || rem.id === 'inventory:out-of-stock') {
    return Boolean(rem.ackSignature && ackMeta.ackSignature && ackMeta.ackSignature === rem.ackSignature);
  }
  return Boolean(ackMeta.remindAt && ackMeta.remindAt === rem.remindAt);
}

function buildReminderDeepLinkInSW(rem) {
  if (rem && typeof rem.url === 'string' && rem.url) {
    if ((rem.sourceType === 'task' || rem.sourceType === 'inventory') && !rem.url.includes('ackReminderId=')) {
      const sep = rem.url.includes('?') ? '&' : '?';
      let nextUrl = `${rem.url}${sep}ackReminderId=${encodeURIComponent(rem.id)}`;
      if (rem.ackSignature) {
        nextUrl += `&ackSignature=${encodeURIComponent(rem.ackSignature)}`;
      }
      return nextUrl;
    }
    return rem.url;
  }
  if (rem && rem.sourceType === 'task') {
    return rem.sourceId
      ? `/?tab=tasks&taskId=${encodeURIComponent(rem.sourceId)}&ackReminderId=${encodeURIComponent(rem.id || `task:${rem.sourceId}`)}`
      : `/?tab=tasks&ackReminderId=${encodeURIComponent(rem.id || 'task')}`;
  }
  if (rem && rem.sourceType === 'inventory') {
    let url = `/?tab=bill&subtab=inventory&ackReminderId=${encodeURIComponent(rem.id || 'inventory:out-of-stock')}`;
    if (rem.ackSignature) {
      url += `&ackSignature=${encodeURIComponent(rem.ackSignature)}`;
    }
    return url;
  }
  if (rem && rem.sourceType === 'note') {
    return rem.sourceId
      ? `/?tab=notes&noteId=${encodeURIComponent(rem.sourceId)}`
      : '/?tab=notes';
  }
  return '/';
}

function sanitizeSafeRelativeUrlInSW(rawUrl) {
  if (typeof rawUrl !== 'string') return '/';
  const trimmed = rawUrl.trim();
  if (!trimmed.startsWith('/') || trimmed.startsWith('//')) return '/';
  return trimmed;
}

async function closeNotificationsForReminderInSW(reminderId) {
  if (!reminderId || !self.registration || typeof self.registration.getNotifications !== 'function') return;
  const matchAndClose = (list) => {
    for (const notif of list) {
      const dataId = notif && notif.data && notif.data.reminderId;
      const tag = notif && typeof notif.tag === 'string' ? notif.tag : '';
      if (
        dataId === reminderId ||
        tag.startsWith(`calcmax-rem-${reminderId}`) ||
        tag.startsWith(`calcmax-trig-${reminderId}`)
      ) {
        notif.close();
      }
    }
  };
  try {
    const existing = await self.registration.getNotifications({ includeTriggered: true });
    matchAndClose(existing);
  } catch {
    try {
      const existing = await self.registration.getNotifications();
      matchAndClose(existing);
    } catch {
      // Ignore notification query errors
    }
  }
}

async function acknowledgeReminderInSW(reminderId, ackSignature) {
  if (!reminderId) return;
  const nowIso = new Date().toISOString();

  if (scheduledTimeouts.has(reminderId)) {
    clearTimeout(scheduledTimeouts.get(reminderId));
    scheduledTimeouts.delete(reminderId);
  }

  const reminders = await readRemindersFromDB();
  const target = reminders.find((r) => r && r.id === reminderId);
  const resolvedSignature = ackSignature || (target && target.ackSignature) || null;

  await writeMetaValue(`ack_${reminderId}`, {
    remindAt: (target && target.remindAt) || null,
    ackSignature: resolvedSignature,
    acknowledgedAt: nowIso,
  });

  if (target) {
    target.acknowledgedAt = nowIso;
    target.repeatHourly = false;
    target.nextFireAt = null;
    if (resolvedSignature) {
      target.ackSignature = resolvedSignature;
    }
    await writeRemindersToDB([target]);
  }

  await closeNotificationsForReminderInSW(reminderId);
}

function resolveSwAssetUrl(assetPath) {
  try {
    return new URL(assetPath, self.location.origin).href;
  } catch {
    return assetPath;
  }
}

function normalizeNotificationTextInSW(value) {
  if (typeof value === 'string') {
    const trimmed = value.trim();
    return trimmed || '';
  }
  if (typeof value === 'number' || typeof value === 'boolean') {
    return String(value);
  }
  return '';
}

function formatNotificationItemsInSW(items) {
  if (!Array.isArray(items) || items.length === 0) return '';
  const parts = [];
  for (const entry of items) {
    if (typeof entry === 'string') {
      const trimmed = entry.trim();
      if (trimmed) parts.push(trimmed);
    } else if (entry && typeof entry === 'object') {
      const label =
        normalizeNotificationTextInSW(entry.name) ||
        normalizeNotificationTextInSW(entry.title) ||
        normalizeNotificationTextInSW(entry.label) ||
        normalizeNotificationTextInSW(entry.text) ||
        normalizeNotificationTextInSW(entry.body);
      const detail =
        normalizeNotificationTextInSW(entry.detail) ||
        normalizeNotificationTextInSW(entry.status) ||
        normalizeNotificationTextInSW(entry.value);
      if (label && detail) {
        parts.push(`${label} (${detail})`);
      } else if (label) {
        parts.push(label);
      }
    }
  }
  return parts.join(', ');
}

/**
 * Extracts complete, untruncated notification title, body, metadata, and actions
 * from flat or nested push/reminder payloads (e.g. { title, body }, { notification, data },
 * { message, content, description, details, items }, or plain text) so full message
 * content is displayed immediately without collapsing or hiding text.
 */
function extractFullNotificationPayloadInSW(
  rawInput,
  fallbackTitle = 'Calculator Max',
  fallbackBody = 'You have a new Calculator Max notification.'
) {
  const root = rawInput && typeof rawInput === 'object' ? rawInput : {};
  const notifObj =
    root.notification && typeof root.notification === 'object' ? root.notification : {};
  const dataObj = root.data && typeof root.data === 'object' ? root.data : {};

  const titleCandidates = [
    root.title,
    notifObj.title,
    dataObj.title,
    root.heading,
    dataObj.heading,
    root.subject,
    dataObj.subject,
  ];
  let title = '';
  for (const candidate of titleCandidates) {
    const normalized = normalizeNotificationTextInSW(candidate);
    if (normalized) {
      title = normalized;
      break;
    }
  }
  if (!title) title = fallbackTitle;

  const bodySegments = [];
  const appendUniqueSegment = (rawVal) => {
    const text = normalizeNotificationTextInSW(rawVal);
    if (!text) return;
    const lowered = text.toLowerCase();
    const alreadyCovered = bodySegments.some((existing) => {
      const existingLower = existing.toLowerCase();
      return existingLower === lowered || existingLower.includes(lowered);
    });
    if (!alreadyCovered) {
      bodySegments.push(text);
    }
  };

  // Primary message text candidates (preserve full multi-line content verbatim)
  appendUniqueSegment(root.body);
  appendUniqueSegment(notifObj.body);
  appendUniqueSegment(dataObj.body);
  appendUniqueSegment(root.message);
  appendUniqueSegment(notifObj.message);
  appendUniqueSegment(dataObj.message);
  appendUniqueSegment(root.content);
  appendUniqueSegment(dataObj.content);
  appendUniqueSegment(root.text);
  appendUniqueSegment(dataObj.text);

  // Supplemental details so nothing is hidden or collapsed
  appendUniqueSegment(root.subtitle);
  appendUniqueSegment(notifObj.subtitle);
  appendUniqueSegment(dataObj.subtitle);
  appendUniqueSegment(root.description);
  appendUniqueSegment(dataObj.description);
  appendUniqueSegment(root.details);
  appendUniqueSegment(dataObj.details);
  appendUniqueSegment(root.summary);
  appendUniqueSegment(dataObj.summary);
  appendUniqueSegment(root.notes);
  appendUniqueSegment(dataObj.notes);

  const itemsLine =
    formatNotificationItemsInSW(root.items) ||
    formatNotificationItemsInSW(dataObj.items) ||
    formatNotificationItemsInSW(root.lines) ||
    formatNotificationItemsInSW(dataObj.lines);
  if (itemsLine) {
    appendUniqueSegment(itemsLine);
  }

  const body = bodySegments.length > 0 ? bodySegments.join('\n') : fallbackBody;

  const url =
    normalizeNotificationTextInSW(root.url) ||
    normalizeNotificationTextInSW(dataObj.url) ||
    normalizeNotificationTextInSW(notifObj.click_action) ||
    '/';

  const reminderId =
    normalizeNotificationTextInSW(root.reminderId) ||
    normalizeNotificationTextInSW(dataObj.reminderId) ||
    null;

  const ackSignature =
    normalizeNotificationTextInSW(root.ackSignature) ||
    normalizeNotificationTextInSW(dataObj.ackSignature) ||
    null;

  const sourceType =
    normalizeNotificationTextInSW(root.sourceType) ||
    normalizeNotificationTextInSW(dataObj.sourceType) ||
    null;

  const sourceId =
    normalizeNotificationTextInSW(root.sourceId) ||
    normalizeNotificationTextInSW(dataObj.sourceId) ||
    null;

  const remindAt =
    normalizeNotificationTextInSW(root.remindAt) ||
    normalizeNotificationTextInSW(dataObj.remindAt) ||
    null;

  const isEmergency = Boolean(
    root.isEmergency || dataObj.isEmergency || root.urgent || dataObj.urgent
  );

  const requireInteraction = Boolean(
    isEmergency ||
      root.requireInteraction ||
      notifObj.requireInteraction ||
      dataObj.requireInteraction
  );

  const rawTag =
    normalizeNotificationTextInSW(root.tag) ||
    normalizeNotificationTextInSW(notifObj.tag) ||
    normalizeNotificationTextInSW(dataObj.tag) ||
    '';

  const parsedTs = Number(root.timestamp || notifObj.timestamp || dataObj.timestamp);
  const timestamp = Number.isFinite(parsedTs) && parsedTs > 0 ? parsedTs : Date.now();

  const actions = Array.isArray(root.actions)
    ? root.actions
    : Array.isArray(notifObj.actions)
    ? notifObj.actions
    : null;

  return {
    title,
    body,
    url,
    reminderId,
    ackSignature,
    sourceType,
    sourceId,
    remindAt,
    isEmergency,
    requireInteraction,
    rawTag,
    timestamp,
    actions,
    extraData: dataObj,
  };
}

function buildNotificationOptionsInSW(baseOptions) {
  const sanitized = { ...(baseOptions || {}) };
  // Explicitly strip any large preview image, collapse key, or fallback avatar fields
  delete sanitized.image;
  delete sanitized.avatar;
  delete sanitized.letterIcon;
  delete sanitized.collapseKey;
  delete sanitized.collapse_key;
  return {
    ...sanitized,
    silent: false,
    renotify: true,
    timestamp:
      typeof sanitized.timestamp === 'number' && Number.isFinite(sanitized.timestamp)
        ? sanitized.timestamp
        : Date.now(),
    badge: resolveSwAssetUrl(NOTIFICATION_BADGE_ICON),
    icon: resolveSwAssetUrl(NOTIFICATION_TRANSPARENT_ICON),
  };
}

async function fireReminderNotificationInSW(rem) {
  const targetUrl = sanitizeSafeRelativeUrlInSW(buildReminderDeepLinkInSW(rem));
  const extracted = extractFullNotificationPayloadInSW(
    rem,
    'Calculator Max Reminder',
    'Scheduled Calculator Max reminder. Tap to open details.'
  );
  // Unique timestamped suffix keeps the `calcmax-rem-${rem.id}` prefix (for tap cancellation)
  // while preventing Android/Chrome from collapsing or suppressing repeated/consecutive alerts.
  const uniqueTag = `calcmax-rem-${rem.id}-${Date.now()}`;
  const options = buildNotificationOptionsInSW({
    body: extracted.body,
    tag: uniqueTag,
    renotify: true,
    silent: false,
    timestamp: extracted.timestamp,
    requireInteraction: extracted.requireInteraction,
    vibrate: extracted.isEmergency ? [220, 100, 220, 100, 320] : [160, 80, 160],
    data: {
      url: targetUrl,
      reminderId: rem.id,
      ackSignature: rem.ackSignature || null,
      sourceType: rem.sourceType,
      sourceId: rem.sourceId,
    },
    actions: extracted.actions || [
      { action: 'open', title: 'Open Details' },
      { action: 'dismiss', title: 'Dismiss' },
    ],
  });

  try {
    await self.registration.showNotification(extracted.title, options);
  } catch {
    // Ignore if notification permission revoked
  }
}

function scheduleExactInWorkerTimer(rem, dueMs, delayMs, isRepeat) {
  if (delayMs > 24 * 60 * 60 * 1000) return;
  const timerId = setTimeout(async () => {
    scheduledTimeouts.delete(rem.id);
    const remainingMs = dueMs - Date.now();
    if (remainingMs > 0) {
      // Timer woke early due to OS/browser drift; re-arm remaining milliseconds strictly
      scheduleExactInWorkerTimer(rem, dueMs, remainingMs, isRepeat);
      return;
    }

    const [taskAlertsFlag, ackMeta, freshList] = await Promise.all([
      readMetaValue('taskAlertsEnabled'),
      readMetaValue(`ack_${rem.id}`),
      readRemindersFromDB(),
    ]);
    if (rem.sourceType === 'task' && taskAlertsFlag === false) return;

    const current = freshList.find((r) => r.id === rem.id);
    if (!current || isReminderAcknowledgedInSW(current, ackMeta)) {
      return;
    }

    if (!isRepeat) {
      if (current.remindAt !== rem.remindAt || current.firedAt === current.remindAt) {
        return;
      }
      const scheduledAtMs = current.scheduledAt ? new Date(current.scheduledAt).getTime() : NaN;
      if (Number.isFinite(scheduledAtMs) && dueMs <= scheduledAtMs) {
        return;
      }
    } else if (!current.repeatHourly) {
      return;
    }

    const nowMs = Date.now();
    const nowIso = new Date(nowMs).toISOString();
    current.firedAt = current.remindAt;
    current.lastFiredAt = nowIso;
    if (current.repeatHourly) {
      const nextMs = nowMs + HOURLY_REPEAT_MS;
      current.nextFireAt = new Date(nextMs).toISOString();
    }
    await writeRemindersToDB([current]);
    await fireReminderNotificationInSW(current);

    if (current.repeatHourly && current.nextFireAt) {
      await checkAndScheduleRemindersInSW();
    }
  }, Math.max(1, delayMs));
  scheduledTimeouts.set(rem.id, timerId);
}

async function cancelStaleTriggeredNotifications(validTriggerTags) {
  if (!self.registration || typeof self.registration.getNotifications !== 'function') return;
  try {
    const existing = await self.registration.getNotifications({ includeTriggered: true });
    for (const notif of existing) {
      const tag = notif && typeof notif.tag === 'string' ? notif.tag : '';
      if (tag.startsWith('calcmax-trig-') && !validTriggerTags.has(tag)) {
        notif.close();
      }
    }
  } catch {
    // Fallback for browsers where includeTriggered option is unsupported
    try {
      const existing = await self.registration.getNotifications();
      for (const notif of existing) {
        const tag = notif && typeof notif.tag === 'string' ? notif.tag : '';
        if (tag.startsWith('calcmax-trig-') && !validTriggerTags.has(tag)) {
          notif.close();
        }
      }
    } catch {
      // Ignore notification query errors
    }
  }
}

async function checkAndScheduleRemindersInSW() {
  if (!self.registration || typeof self.registration.showNotification !== 'function') {
    return;
  }

  // Clear stale timers and reschedule cleanly
  scheduledTimeouts.forEach((timerId) => clearTimeout(timerId));
  scheduledTimeouts.clear();

  const [reminders, taskAlertsFlag] = await Promise.all([
    readRemindersFromDB(),
    readMetaValue('taskAlertsEnabled'),
  ]);
  const taskAlertsEnabled = taskAlertsFlag !== false;
  const now = Date.now();
  const updatedToSave = [];
  const validTriggerTags = new Set();

  for (const rem of reminders) {
    if (!rem || !rem.remindAt) continue;
    if (rem.sourceType === 'task' && !taskAlertsEnabled) continue;

    const ackMeta = await readMetaValue(`ack_${rem.id}`);
    if (isReminderAcknowledgedInSW(rem, ackMeta)) continue;

    const alreadyFiredInitial = rem.firedAt === rem.remindAt;
    const isHourlyCycle =
      Boolean(rem.repeatHourly) &&
      (rem.sourceType === 'task' || rem.sourceType === 'inventory') &&
      (alreadyFiredInitial || rem.sourceType === 'inventory');

    let targetMs;
    if (isHourlyCycle) {
      if (!rem.nextFireAt) continue;
      targetMs = new Date(rem.nextFireAt).getTime();
      if (Number.isNaN(targetMs)) continue;
    } else {
      if (rem.sourceType === 'inventory') continue;
      if (alreadyFiredInitial) continue;
      targetMs = new Date(rem.remindAt).getTime();
      if (Number.isNaN(targetMs)) continue;
      const scheduledAtMs = rem.scheduledAt ? new Date(rem.scheduledAt).getTime() : NaN;
      if (Number.isFinite(scheduledAtMs) && targetMs <= scheduledAtMs) {
        continue;
      }
    }

    let delta = targetMs - now;

    // Strictly due (never fire early): arrived at or before `now` within 24h catch-up window
    if (delta <= 0 && now - targetMs <= 86400000) {
      const fireTime = Date.now();
      rem.firedAt = rem.remindAt;
      rem.lastFiredAt = new Date(fireTime).toISOString();
      if (rem.repeatHourly && (rem.sourceType === 'task' || rem.sourceType === 'inventory')) {
        targetMs = fireTime + HOURLY_REPEAT_MS;
        rem.nextFireAt = new Date(targetMs).toISOString();
        delta = HOURLY_REPEAT_MS;
      } else {
        delta = -1;
      }
      updatedToSave.push(rem);
      await fireReminderNotificationInSW(rem);
    }

    if (delta > 0 && delta <= 2147483647) {
      let usedTimestampTrigger = false;
      const trigTag = `calcmax-trig-${rem.id}-${targetMs}`;

      // Attempt native Notification Trigger if browser supports TimestampTrigger
      if (typeof self.TimestampTrigger === 'function') {
        try {
          const extracted = extractFullNotificationPayloadInSW(
            rem,
            'Calculator Max Reminder',
            'Scheduled Calculator Max reminder. Tap to open details.'
          );
          await self.registration.showNotification(
            extracted.title,
            buildNotificationOptionsInSW({
              body: extracted.body,
              tag: trigTag,
              renotify: true,
              silent: false,
              timestamp: targetMs,
              requireInteraction: extracted.requireInteraction,
              vibrate: extracted.isEmergency ? [220, 100, 220, 100, 320] : [160, 80, 160],
              showTrigger: new self.TimestampTrigger(targetMs),
              data: {
                url: sanitizeSafeRelativeUrlInSW(buildReminderDeepLinkInSW(rem)),
                reminderId: rem.id,
                ackSignature: rem.ackSignature || null,
                sourceType: rem.sourceType,
                sourceId: rem.sourceId,
              },
              actions: extracted.actions || [
                { action: 'open', title: 'Open Details' },
                { action: 'dismiss', title: 'Dismiss' },
              ],
            })
          );
          usedTimestampTrigger = true;
          validTriggerTags.add(trigTag);
        } catch {
          usedTimestampTrigger = false;
        }
      }

      // Schedule in-worker timer only when native TimestampTrigger is unavailable
      if (!usedTimestampTrigger) {
        scheduleExactInWorkerTimer(rem, targetMs, delta, isHourlyCycle || Boolean(rem.nextFireAt));
      }
    }
  }

  await cancelStaleTriggeredNotifications(validTriggerTags);

  if (updatedToSave.length > 0) {
    await writeRemindersToDB(updatedToSave);
  }
}

self.addEventListener('install', (event) => {
  if (IS_DEV_HOST) {
    self.skipWaiting();
    event.waitUntil(cleanupAndUnregisterDevWorker());
    return;
  }

  // Completely pause background update installation when an active service worker
  // is already controlling the app. Do NOT call skipWaiting() and do NOT download
  // or overwrite caches until the user explicitly clicks "Confirm" on the update prompt.
  const isBackgroundUpdate = Boolean(self.registration && self.registration.active);
  if (isBackgroundUpdate) {
    event.waitUntil(Promise.resolve());
    return;
  }

  // First-ever installation only: record baseline version and cache initial shell
  event.waitUntil(
    (async () => {
      await applyConfirmedDeploymentUpdate(null, null);
    })()
  );
});

self.addEventListener('activate', (event) => {
  if (IS_DEV_HOST) {
    event.waitUntil(cleanupAndUnregisterDevWorker());
    return;
  }
  event.waitUntil(
    (async () => {
      await hydrateSavedCacheVersion();
      await self.clients.claim();
      const backgroundTasks = Promise.allSettled([
        checkAndScheduleRemindersInSW(),
      ]);

      const clients = await self.clients.matchAll({
        type: 'window',
        includeUncontrolled: true,
      });
      clients.forEach((client) => {
        client.postMessage({
          type: 'CALCMAX_SW_ACTIVATED',
          version: activeDeploymentVersion,
          cacheName: activeCacheName,
        });
      });

      await backgroundTasks;
    })()
  );
});

async function preloadUrlListIntoCache(cacheName, urls) {
  if (IS_DEV_HOST || !Array.isArray(urls) || urls.length === 0) return;
  try {
    const cache = await caches.open(cacheName);
    const uniqueUrls = Array.from(
      new Set(urls.filter((u) => typeof u === 'string' && u.startsWith('/')))
    );
    const batchSize = 4;
    for (let i = 0; i < uniqueUrls.length; i += batchSize) {
      const slice = uniqueUrls.slice(i, i + batchSize);
      await Promise.allSettled(
        slice.map(async (urlPath) => {
          try {
            const req = new Request(urlPath, {
              cache: urlPath === '/' ? 'no-cache' : 'force-cache',
            });
            const res = await fetch(req);
            const parsedUrl = new URL(urlPath, self.location.origin);
            if (isValidResponseForRequest(req, parsedUrl, res, false)) {
              await cache.put(urlPath, res.clone());
            }
          } catch {
            // Ignore single resource preload failure
          }
        })
      );
    }
  } catch {
    // Ignore cache open errors
  }
}

self.addEventListener('message', (event) => {
  const payload = event.data;
  if (!payload || typeof payload !== 'object') return;

  if (payload.type === 'ACKNOWLEDGE_REMINDER' && payload.reminderId) {
    event.waitUntil(
      acknowledgeReminderInSW(String(payload.reminderId), payload.ackSignature || null)
    );
  } else if (payload.type === 'SYNC_REMINDERS' && Array.isArray(payload.reminders)) {
    event.waitUntil(
      (async () => {
        if (typeof payload.taskAlertsEnabled === 'boolean') {
          await writeMetaValue('taskAlertsEnabled', payload.taskAlertsEnabled);
        }
        const ackMetas = new Map();
        await Promise.all(
          payload.reminders.map(async (rem) => {
            if (rem && rem.id) {
              const meta = await readMetaValue(`ack_${rem.id}`);
              if (meta) ackMetas.set(rem.id, meta);
            }
          })
        );

        const db = await openRemindersDB();
        if (db) {
          await new Promise((resolve) => {
            try {
              const tx = db.transaction(REMINDERS_STORE, 'readwrite');
              const store = tx.objectStore(REMINDERS_STORE);
              const existingReq = store.getAll();
              existingReq.onsuccess = () => {
                const existingList = existingReq.result || [];
                const existingById = new Map();
                existingList.forEach((item) => {
                  if (item && item.id) existingById.set(item.id, item);
                });
                store.clear();
                payload.reminders.forEach((rem) => {
                  if (!rem || !rem.id) return;
                  const prev = existingById.get(rem.id);
                  const sameTimestamp = Boolean(prev && prev.remindAt === rem.remindAt);
                  const ackMeta = ackMetas.get(rem.id);
                  const acknowledged = isReminderAcknowledgedInSW(rem, ackMeta) ||
                    (sameTimestamp && isReminderAcknowledgedInSW(prev, ackMeta));

                  const merged = {
                    ...rem,
                    scheduledAt:
                      rem.scheduledAt || (sameTimestamp && prev && prev.scheduledAt) || new Date().toISOString(),
                    firedAt:
                      rem.firedAt ||
                      (sameTimestamp && prev && prev.firedAt === prev.remindAt ? prev.firedAt : null),
                    lastFiredAt:
                      rem.lastFiredAt || (sameTimestamp && prev && prev.lastFiredAt) || null,
                    nextFireAt: acknowledged
                      ? null
                      : rem.nextFireAt || (sameTimestamp && prev && prev.nextFireAt) || null,
                    acknowledgedAt: acknowledged
                      ? rem.acknowledgedAt || (prev && prev.acknowledgedAt) || (ackMeta && ackMeta.acknowledgedAt) || new Date().toISOString()
                      : null,
                    repeatHourly: acknowledged ? false : Boolean(rem.repeatHourly),
                  };
                  store.put(merged);
                });
              };
              tx.oncomplete = () => {
                db.close();
                resolve();
              };
              tx.onerror = () => {
                db.close();
                resolve();
              };
            } catch {
              db.close();
              resolve();
            }
          });
        }
        await checkAndScheduleRemindersInSW();
      })()
    );
  } else if (payload.type === 'CHECK_REMINDERS') {
    event.waitUntil(checkAndScheduleRemindersInSW());
  } else if (payload.type === 'SKIP_WAITING') {
    // Only activate a waiting service worker when the user explicitly clicked "Confirm"
    if (payload.confirmedByUser === true) {
      self.skipWaiting();
    }
  } else if (payload.type === 'PRELOAD_UPDATE_RESOURCES') {
    // Only preload new update resources after explicit user confirmation
    if (payload.confirmedByUser !== true) return;
    event.waitUntil(
      (async () => {
        await hydrateSavedCacheVersion();
        await preloadUrlListIntoCache(activeCacheName, payload.urls || PRECACHE_URLS);
        const clients = await self.clients.matchAll({
          type: 'window',
          includeUncontrolled: true,
        });
        clients.forEach((client) => {
          client.postMessage({
            type: 'CALCMAX_SW_PRELOAD_COMPLETE',
            version: activeDeploymentVersion,
            cacheName: activeCacheName,
          });
        });
      })()
    );
  } else if (payload.type === 'REFRESH_CACHES_ASYNC') {
    // Only download new version caches and purge old ones after explicit user confirmation
    if (payload.confirmedByUser !== true) return;
    event.waitUntil(
      (async () => {
        await applyConfirmedDeploymentUpdate(
          payload.targetVersion || null,
          Array.isArray(payload.preloadUrls) ? payload.preloadUrls : null
        );
        const clients = await self.clients.matchAll({
          type: 'window',
          includeUncontrolled: true,
        });
        clients.forEach((client) => {
          client.postMessage({
            type: 'CALCMAX_SW_CACHE_REFRESHED',
            version: activeDeploymentVersion,
            cacheName: activeCacheName,
          });
        });
      })()
    );
  } else if (payload.type === 'CLEAR_API_CACHE') {
    event.waitUntil(
      (async () => {
        await hydrateSavedCacheVersion();
        await caches.delete(getApiCacheName(activeCacheName)).catch(() => false);
      })()
    );
  } else if (payload.type === 'PREFETCH_AUDIO_TRACKS' && Array.isArray(payload.tracks)) {
    event.waitUntil(
      prefetchUpcomingAudioTracks(payload.tracks, payload.preferredQuality)
    );
  } else if (payload.type === 'PREBUFFER_AUDIO_CHUNKS' && Array.isArray(payload.tracks)) {
    event.waitUntil(
      prebufferAudioFirstChunks(payload.tracks, payload.byteLength)
    );
  } else if (payload.type === 'CLEAR_AUDIO_FIFO_CACHE') {
    event.waitUntil(
      (async () => {
        audioFifoOrderMemory = [];
        await writeMetaValue(AUDIO_FIFO_ORDER_META_KEY, []);
        await caches.delete(AUDIO_FIFO_CACHE_NAME).catch(() => false);
        await caches.delete(AUDIO_FIRST_CHUNK_CACHE_NAME).catch(() => false);
      })()
    );
  } else if (payload.type === 'CHECK_FOR_UPDATES') {
    // Read-only update check: never installs or modifies caches in the background
    event.waitUntil(
      (async () => {
        const result = await checkDeploymentVersionReadOnly();
        const clients = await self.clients.matchAll({
          type: 'window',
          includeUncontrolled: true,
        });
        clients.forEach((client) => {
          client.postMessage({
            type: 'CALCMAX_SW_CHECK_COMPLETE',
            updated: result.hasUpdate,
            version: result.serverVersion,
            cacheName: result.nextCacheName,
          });
        });
      })()
    );
  }
});

// Real Web Push event handler (background/closed-app notifications when push payload arrives)
self.addEventListener('push', (event) => {
  let rawPayload = {};

  if (event.data) {
    try {
      rawPayload = event.data.json();
    } catch {
      try {
        const text = event.data.text();
        if (text) {
          try {
            rawPayload = JSON.parse(text);
          } catch {
            rawPayload = { body: text };
          }
        }
      } catch {
        rawPayload = {};
      }
    }
  }

  const extracted = extractFullNotificationPayloadInSW(
    rawPayload,
    'Calculator Max',
    'You have a scheduled note or task reminder.'
  );
  const safeUrl = sanitizeSafeRelativeUrlInSW(extracted.url);
  const uniqueSuffix = `${Date.now()}-${Math.random().toString(36).slice(2, 7)}`;
  // Ensure each push notification receives a distinct tag so OS/browser never collapses
  // or hides consecutive messages while preserving the reminderId prefix when applicable.
  const notificationTag = extracted.reminderId
    ? `calcmax-rem-${extracted.reminderId}-${uniqueSuffix}`
    : extracted.rawTag
    ? `${extracted.rawTag}-${uniqueSuffix}`
    : `calcmax-push-${uniqueSuffix}`;

  event.waitUntil(
    (async () => {
      if (extracted.reminderId) {
        const ackMeta = await readMetaValue(`ack_${extracted.reminderId}`);
        if (ackMeta) {
          if (
            extracted.sourceType === 'inventory' ||
            extracted.reminderId === 'inventory:out-of-stock'
          ) {
            if (extracted.ackSignature && ackMeta.ackSignature === extracted.ackSignature) return;
          } else if (extracted.remindAt && ackMeta.remindAt === extracted.remindAt) {
            return;
          }
        }
      }

      await self.registration.showNotification(
        extracted.title,
        buildNotificationOptionsInSW({
          body: extracted.body,
          tag: notificationTag,
          renotify: true,
          silent: false,
          timestamp: extracted.timestamp,
          requireInteraction: extracted.requireInteraction,
          vibrate: extracted.isEmergency ? [220, 100, 220, 100, 320] : [160, 80, 160],
          data: {
            ...extracted.extraData,
            url: safeUrl,
            reminderId: extracted.reminderId || null,
            ackSignature: extracted.ackSignature || null,
            sourceType: extracted.sourceType || null,
            sourceId: extracted.sourceId || null,
          },
          ...(extracted.actions ? { actions: extracted.actions } : {}),
        })
      );
    })()
  );
});

self.addEventListener('notificationclick', (event) => {
  event.notification.close();
  if (event.action === 'dismiss') return;

  const data = event.notification.data || {};
  const targetUrl = sanitizeSafeRelativeUrlInSW(data.url || '/');
  const reminderId = data.reminderId || null;
  const ackSignature = data.ackSignature || null;

  event.waitUntil(
    (async () => {
      if (reminderId) {
        await acknowledgeReminderInSW(reminderId, ackSignature);
      }
      const clientList = await self.clients.matchAll({ type: 'window', includeUncontrolled: true });
      for (const client of clientList) {
        if ('focus' in client) {
          client.focus();
          client.postMessage({
            type: 'CALCMAX_OPEN_REMINDER_TARGET',
            url: targetUrl,
            ackReminderId: reminderId,
            ackSignature,
          });
          return;
        }
      }
      if (self.clients.openWindow) {
        return self.clients.openWindow(targetUrl);
      }
    })()
  );
});

// Background Sync: replays offline queue & checks scheduled reminders (never installs updates in background)
self.addEventListener('sync', (event) => {
  if (event.tag === 'calcmax-offline-sync') {
    event.waitUntil(
      Promise.all([
        checkAndScheduleRemindersInSW(),
        self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then((clients) => {
          clients.forEach((client) => {
            client.postMessage({ type: 'CALCMAX_TRIGGER_OFFLINE_SYNC' });
          });
        }),
      ])
    );
  } else if (event.tag === 'calcmax-reminder-check') {
    event.waitUntil(checkAndScheduleRemindersInSW());
  }
});

// Periodic Background Sync: checks scheduled reminders only (never installs updates in background)
self.addEventListener('periodicsync', (event) => {
  if (event.tag === 'calcmax-reminder-periodic') {
    event.waitUntil(checkAndScheduleRemindersInSW());
  }
});

function hashAuthTokenFallback(token) {
  let hash = 2166136261;
  for (let i = 0; i < token.length; i++) {
    hash ^= token.charCodeAt(i);
    hash = Math.imul(hash, 16777619);
  }
  return (hash >>> 0).toString(16);
}

function getApiAuthScope(request) {
  try {
    const authHeader = request.headers.get('Authorization') || request.headers.get('authorization');
    if (!authHeader) return 'cookie';
    const bearer = authHeader.replace(/^Bearer\s+/i, '').trim();
    if (!bearer) return 'cookie';
    const parts = bearer.split('.');
    if (parts.length === 3 && parts[1]) {
      const normalized = parts[1].replace(/-/g, '+').replace(/_/g, '/');
      const padded = normalized + '='.repeat((4 - (normalized.length % 4)) % 4);
      const parsed = JSON.parse(atob(padded));
      if (parsed && typeof parsed.sub === 'string' && parsed.sub.trim()) {
        return `u_${parsed.sub.trim()}`;
      }
    }
    return `t_${hashAuthTokenFallback(bearer)}`;
  } catch {
    return 'cookie';
  }
}

function buildApiCacheKeyRequest(request, url) {
  const scope = getApiAuthScope(request);
  const scopedUrl = new URL(url.href);
  scopedUrl.searchParams.set('__sw_scope', scope);
  return new Request(scopedUrl.toString(), { method: 'GET' });
}

function resolveApiInvalidationBase(pathname) {
  const segments = pathname.split('/').filter(Boolean);
  if (segments.length >= 2 && segments[0] === 'api') {
    return `/api/${segments[1]}`;
  }
  return pathname;
}

async function invalidateApiCacheEntries(url) {
  try {
    await hydrateSavedCacheVersion();
    const apiCacheName = getApiCacheName(activeCacheName);

    if (
      url.pathname.startsWith('/api/auth/') ||
      url.pathname.startsWith('/api/privacy')
    ) {
      await caches.delete(apiCacheName).catch(() => false);
      return;
    }

    const cache = await caches.open(apiCacheName);
    const keys = await cache.keys();
    const basePrefix = resolveApiInvalidationBase(url.pathname);
    const shouldAlsoInvalidateStorage = RELATED_STORAGE_API_PREFIXES.some((prefix) =>
      url.pathname.startsWith(prefix)
    );

    await Promise.allSettled(
      keys
        .filter((cachedReq) => {
          try {
            const cachedUrl = new URL(cachedReq.url);
            if (cachedUrl.pathname === url.pathname || cachedUrl.pathname.startsWith(`${basePrefix}/`) || cachedUrl.pathname === basePrefix) {
              return true;
            }
            if (shouldAlsoInvalidateStorage && cachedUrl.pathname.startsWith('/api/storage')) {
              return true;
            }
            return false;
          } catch {
            return false;
          }
        })
        .map((cachedReq) => cache.delete(cachedReq))
    );
  } catch {
    // Ignore cache invalidation errors
  }
}

async function warmDiscoveredHtmlBundles(cacheName, htmlText) {
  if (IS_DEV_HOST || !htmlText) return;
  try {
    const bundleUrls = extractStaticAssetUrlsFromHtml(htmlText);
    if (bundleUrls.length === 0) return;
    const cache = await caches.open(cacheName);
    const missingUrls = [];
    for (const bundleUrl of bundleUrls) {
      const existing = (await cache.match(bundleUrl)) || (await caches.match(bundleUrl));
      if (!existing) {
        missingUrls.push(bundleUrl);
      }
    }
    if (missingUrls.length > 0) {
      await preloadUrlListIntoCache(cacheName, missingUrls);
    }
  } catch {
    // Ignore background bundle warmup errors
  }
}

/**
 * Stale-While-Revalidate helper:
 * Serves validated cached response immediately if present for instant launch and navigation,
 * while concurrently fetching fresh content in the background and updating the active cache.
 */
function respondWithStaleWhileRevalidate(event, request, url, options = {}) {
  const {
    ignoreSearch = false,
    cacheRootAlias = false,
    navigationFallback = false,
    allowCors = false,
    isRscRequest = false,
    isApiRequest = false,
    prewarmHtmlAssets = false,
    pauseBackgroundRevalidate = false,
  } = options;

  event.respondWith(
    (async () => {
      await hydrateSavedCacheVersion();
      const targetCacheName = isApiRequest ? getApiCacheName(activeCacheName) : activeCacheName;
      const cache = await caches.open(targetCacheName);
      const cacheKey = isApiRequest ? buildApiCacheKeyRequest(request, url) : request;

      let cachedResponse = await cache.match(cacheKey, { ignoreSearch });
      if (!cachedResponse && !isApiRequest) {
        cachedResponse = await caches.match(cacheKey, { ignoreSearch });
      }

      // For root route with query params (e.g. /?tab=notes), serve cached '/' HTML immediately
      if (!cachedResponse && navigationFallback && url.pathname === '/' && url.search) {
        cachedResponse = (await cache.match('/')) || (await caches.match('/'));
      }

      if (
        cachedResponse &&
        !isValidResponseForRequest(request, url, cachedResponse, isRscRequest)
      ) {
        await cache.delete(cacheKey, { ignoreSearch }).catch(() => {});
        cachedResponse = null;
      }

      // When background update installation is paused (e.g. HTML app shell navigation),
      // serve the cached app shell as-is without silently downloading or overwriting it
      // with a newer deployment before the user clicks "Confirm".
      if (cachedResponse && pauseBackgroundRevalidate) {
        return cachedResponse;
      }

      const cachedBodyTextPromise =
        isApiRequest &&
        cachedResponse &&
        (cachedResponse.headers.get('content-type') || '').toLowerCase().includes('json')
          ? cachedResponse
              .clone()
              .text()
              .catch(() => null)
          : null;

      let lastNetworkResponse = null;

      const revalidatePromise = (async () => {
        try {
          let networkResponse;
          if (allowCors || request.mode === 'navigate') {
            networkResponse = await fetch(request);
          } else {
            networkResponse = await fetch(new Request(request, { cache: 'no-cache' }));
          }

          lastNetworkResponse = networkResponse;

          if (
            networkResponse &&
            isValidResponseForRequest(request, url, networkResponse, isRscRequest)
          ) {
            await cache.put(cacheKey, networkResponse.clone());
            if (cacheRootAlias && !isApiRequest) {
              await cache.put('/', networkResponse.clone());
            }

            if (prewarmHtmlAssets && request.mode === 'navigate') {
              try {
                const freshHtml = await networkResponse.clone().text();
                await warmDiscoveredHtmlBundles(activeCacheName, freshHtml);
              } catch {
                // Ignore HTML inspection error
              }
            }

            if (isApiRequest && cachedBodyTextPromise) {
              const ct = (networkResponse.headers.get('content-type') || '').toLowerCase();
              if (ct.includes('json')) {
                try {
                  const [prevText, nextText] = await Promise.all([
                    cachedBodyTextPromise,
                    networkResponse.clone().text(),
                  ]);
                  if (prevText !== null && prevText !== nextText) {
                    const clients = await self.clients.matchAll({
                      type: 'window',
                      includeUncontrolled: true,
                    });
                    clients.forEach((client) => {
                      client.postMessage({
                        type: 'CALCMAX_API_REVALIDATED',
                        pathname: url.pathname,
                        search: url.search,
                        changed: true,
                      });
                    });
                  }
                } catch {
                  // Ignore diff errors
                }
              }
            }

            return networkResponse;
          }
          return null;
        } catch {
          return null;
        }
      })();

      // Keep background revalidation alive even after returning cached response immediately
      event.waitUntil(revalidatePromise);

      if (cachedResponse) {
        return cachedResponse;
      }

      const freshResponse = await revalidatePromise;
      if (freshResponse) {
        return freshResponse;
      }

      if (lastNetworkResponse && !navigationFallback) {
        return lastNetworkResponse;
      }

      if (navigationFallback) {
        const cachedRoot =
          (await cache.match('/')) ||
          (await caches.match('/'));
        if (
          cachedRoot &&
          isValidResponseForRequest(request, url, cachedRoot, false)
        ) {
          return cachedRoot;
        }

        return new Response(OFFLINE_SHELL_HTML, {
          status: 200,
          headers: { 'Content-Type': 'text/html; charset=utf-8' },
        });
      }

      return Response.error();
    })()
  );
}

self.addEventListener('fetch', (event) => {
  if (IS_DEV_HOST) {
    if (!devSelfCleanupTriggered) {
      devSelfCleanupTriggered = true;
      event.waitUntil(cleanupAndUnregisterDevWorker());
    }
    return;
  }

  const { request } = event;
  const url = new URL(request.url);

  // If a mutating API request occurs (POST/PUT/DELETE/PATCH), invalidate matching cached GET API data
  if (request.method !== 'GET') {
    if (url.origin === self.location.origin && url.pathname.startsWith('/api/')) {
      event.waitUntil(invalidateApiCacheEntries(url));
    }
    return;
  }

  // External FX Exchange Rate APIs: Stale-While-Revalidate for instant FX rates
  if (
    url.origin !== self.location.origin &&
    (url.hostname.includes('exchangerate-api.com') ||
      url.hostname.includes('frankfurter.app') ||
      url.hostname.includes('er-api.com'))
  ) {
    respondWithStaleWhileRevalidate(event, request, url, {
      ignoreSearch: false,
      allowCors: true,
      isApiRequest: true,
    });
    return;
  }

  if (url.origin !== self.location.origin) return;

  // Never intercept or cache sw.js, manifest files, auth callbacks, sw-version check, or Next.js dev/HMR/webpack runtime routes
  if (
    url.pathname === '/sw.js' ||
    url.pathname === '/manifest.webmanifest' ||
    url.pathname === '/manifest.json' ||
    url.pathname.startsWith('/auth/') ||
    url.pathname.startsWith('/_next/static/webpack/') ||
    url.pathname.startsWith('/__nextjs') ||
    url.pathname.includes('webpack-hmr') ||
    url.pathname.includes('hot-update') ||
    NON_CACHEABLE_API_PREFIXES.some((prefix) => url.pathname.startsWith(prefix))
  ) {
    return;
  }

  // Core audio streams and proxy audio files: First-In-First-Out (FIFO) audio track cache with 206 Range support
  if (isAudioStreamMetadataUrl(url) || isAudioProxyOrMediaUrl(url)) {
    respondWithAudioFifoCache(event, request, url);
    return;
  }

  // All cacheable same-origin GET API requests: Stale-While-Revalidate with user-scoped keys
  if (url.pathname.startsWith('/api/')) {
    respondWithStaleWhileRevalidate(event, request, url, {
      ignoreSearch: false,
      isApiRequest: true,
    });
    return;
  }

  // Next.js App Router RSC flight & dynamic data requests: Stale-While-Revalidate
  const isRscRequest =
    request.headers.get('RSC') === '1' ||
    request.headers.get('Next-Router-Prefetch') === '1' ||
    url.searchParams.has('_rsc') ||
    url.pathname.startsWith('/_next/data/');

  if (isRscRequest) {
    respondWithStaleWhileRevalidate(event, request, url, {
      ignoreSearch: false,
      isRscRequest: true,
    });
    return;
  }

  // All HTML page navigation routes (/, /login, /reset-password, etc.):
  // Serve the installed cached app shell without overwriting it in the background.
  // New app versions are installed only after the user explicitly clicks "Confirm".
  if (request.mode === 'navigate') {
    respondWithStaleWhileRevalidate(event, request, url, {
      ignoreSearch: false,
      cacheRootAlias: url.pathname === '/',
      navigationFallback: true,
      prewarmHtmlAssets: false,
      pauseBackgroundRevalidate: true,
    });
    return;
  }

  // Immutable content-hashed Next.js static bundles: Cache-First (zero redundant download of hashed bundles)
  if (url.pathname.startsWith('/_next/static/')) {
    event.respondWith(
      (async () => {
        await hydrateSavedCacheVersion();
        const cache = await caches.open(activeCacheName);
        const cached = (await cache.match(request)) || (await caches.match(request));
        if (cached && isValidResponseForRequest(request, url, cached, false)) {
          return cached;
        }
        try {
          const networkResponse = await fetch(request);
          if (networkResponse && isValidResponseForRequest(request, url, networkResponse, false)) {
            await cache.put(request, networkResponse.clone());
            return networkResponse;
          }
          return networkResponse;
        } catch {
          return cached || Response.error();
        }
      })()
    );
    return;
  }

  // Icons, images, and static media assets: Stale-While-Revalidate
  const isStaticOrMediaAsset = /\.(?:js|css|png|jpg|jpeg|svg|webp|avif|ico|woff2?|json)$/i.test(
    url.pathname
  );

  if (isStaticOrMediaAsset) {
    respondWithStaleWhileRevalidate(event, request, url, {
      ignoreSearch: false,
    });
    return;
  }

  // Default fallback for any other same-origin GET application route or asset: Stale-While-Revalidate
  respondWithStaleWhileRevalidate(event, request, url, {
    ignoreSearch: false,
  });
});
