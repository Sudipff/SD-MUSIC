import './globals.css';
import type { Metadata, Viewport } from 'next';
import PwaRuntime from '../components/PwaRuntime';
import ScrollGlassController from '../components/ScrollGlassController';
import DesktopPinchZoomController from '../components/DesktopPinchZoomController';
import NotificationBanner from '../components/NotificationBanner';
import { ThemeProvider } from '../components/ThemeProvider';
import { FeatureFlagsProvider } from '../components/FeatureFlagsProvider';
import MotionProvider from '../components/MotionProvider';
import { GlobalModalScrollLockProvider } from '../components/GlobalModalScrollLock';
import { MusicPlayerProvider } from '../components/MusicPlayerProvider';
import { getSupabaseConfig } from '@/utils/supabase/config';

const FALLBACK_APP_URL =
  'https://ais-pre-e6ozjhcsj3jcjn2wushno5-901334434410.asia-southeast1.run.app';

function resolveSafeBaseUrl(): string {
  const candidate =
    process.env.APP_URL ||
    process.env.NEXT_PUBLIC_APP_URL ||
    FALLBACK_APP_URL;
  try {
    return new URL(candidate).origin;
  } catch {
    return FALLBACK_APP_URL;
  }
}

const APP_BASE_URL = resolveSafeBaseUrl();

export const metadata: Metadata = {
  metadataBase: new URL(APP_BASE_URL),
  applicationName: 'SD MUSIC',
  title: 'SD MUSIC • Stream, Discover & Synced Lyrics',
  description: 'SD MUSIC — Stream full tracks, browse albums and artists, view synced lyrics, and sign in securely.',
  manifest: '/manifest.webmanifest?v=14',
  openGraph: {
    type: 'website',
    url: APP_BASE_URL,
    siteName: 'SD MUSIC',
    title: 'SD MUSIC • Stream, Discover & Synced Lyrics',
    description:
      'SD MUSIC — Stream full tracks, browse albums and artists, view synced lyrics, and sign in securely.',
    images: [
      {
        url: `${APP_BASE_URL}/pwa-512x512.png`,
        width: 512,
        height: 512,
        type: 'image/png',
        alt: 'SD MUSIC Logo',
      },
    ],
  },
  twitter: {
    card: 'summary_large_image',
    title: 'SD MUSIC • Stream, Discover & Synced Lyrics',
    description:
      'SD MUSIC — Stream full tracks, browse albums and artists, view synced lyrics, and sign in securely.',
    images: [`${APP_BASE_URL}/pwa-512x512.png`],
  },
  appleWebApp: {
    capable: true,
    statusBarStyle: 'black-translucent',
    title: 'SD MUSIC',
  },
  icons: {
    icon: [
      { url: '/pwa-192x192.png', sizes: '192x192', type: 'image/png' },
      { url: '/pwa-512x512.png', sizes: '512x512', type: 'image/png' },
      { url: '/favicon-32x32.png', sizes: '32x32', type: 'image/png' },
    ],
    shortcut: [{ url: '/pwa-192x192.png', type: 'image/png' }],
    apple: [{ url: '/apple-touch-icon.png', sizes: '180x180', type: 'image/png' }],
  },
  other: {
    'application-name': 'SD MUSIC',
    'mobile-web-app-capable': 'yes',
    'msapplication-navbutton-color': '#eaf0f8',
    'msapplication-TileImage': '/pwa-192x192.png',
    'window-layout-in-display-cutout-mode': 'ShortEdges',
  },
  formatDetection: {
    telephone: false,
  },
};

export const viewport: Viewport = {
  width: 'device-width',
  initialScale: 1,
  minimumScale: 1,
  maximumScale: 1,
  userScalable: false,
  viewportFit: 'cover',
  interactiveWidget: 'resizes-content',
  themeColor: [
    { media: '(prefers-color-scheme: light)', color: '#eaf0f8' },
    { media: '(prefers-color-scheme: dark)', color: '#060a14' },
  ],
};

const themeInitScript = `
(function() {
  try {
    var userSet = localStorage.getItem('calculator-max-user-theme-set') === 'true';
    var saved = localStorage.getItem('calculator-max-theme');
    var theme = (userSet && (saved === 'light' || saved === 'dark')) ? saved : 'light';
    var tc = theme === 'dark' ? '#060a14' : '#eaf0f8';
    document.documentElement.dataset.theme = theme;
    document.documentElement.dataset.edgeToEdge = 'true';
    document.documentElement.dataset.displayCutoutMode = 'ShortEdges';
    document.documentElement.classList.toggle('dark', theme === 'dark');
    document.documentElement.style.colorScheme = theme;
    document.documentElement.style.backgroundColor = tc;
    localStorage.setItem('calculator-max-theme', theme);
    var metas = document.querySelectorAll('meta[name="theme-color"], meta[name="msapplication-navbutton-color"]');
    if (metas.length > 0) {
      metas.forEach(function(m) {
        m.removeAttribute('media');
        m.setAttribute('content', tc);
      });
    } else {
      var meta = document.createElement('meta');
      meta.name = 'theme-color';
      meta.content = tc;
      document.head.appendChild(meta);
    }
  } catch (e) {
    document.documentElement.dataset.theme = 'light';
    document.documentElement.dataset.edgeToEdge = 'true';
    document.documentElement.dataset.displayCutoutMode = 'ShortEdges';
    document.documentElement.classList.remove('dark');
    document.documentElement.style.backgroundColor = '#eaf0f8';
  }
  try {
    var hostname = (window.location && window.location.hostname ? window.location.hostname : '').toLowerCase();
    var isDevPreviewHost =
      hostname === 'localhost' ||
      hostname === '127.0.0.1' ||
      hostname === '::1' ||
      hostname === '0.0.0.0' ||
      hostname.indexOf('ais-dev-') === 0 ||
      hostname.indexOf('ais-pre-') === 0 ||
      hostname.slice(-6) === '.local';

    var RECOVERY_KEY = 'calcmax_chunk_recovery_ts';
    var RECOVERY_COOLDOWN_MS = 15000;
    var recoveryInFlight = false;

    var purgeCachesAndDevWorkers = function(unregisterAll) {
      var tasks = [];
      try {
        if ('caches' in window) {
          tasks.push(
            caches.keys().then(function(keys) {
              return Promise.all(keys.map(function(k) { return caches.delete(k); }));
            }).catch(function() {})
          );
        }
      } catch (e) {}
      try {
        if (unregisterAll && 'serviceWorker' in navigator) {
          tasks.push(
            navigator.serviceWorker.getRegistrations().then(function(regs) {
              return Promise.all(regs.map(function(r) { return r.unregister().catch(function() {}); }));
            }).catch(function() {})
          );
        }
      } catch (e) {}
      return Promise.all(tasks);
    };

    var isStaleChunkErrorText = function(text) {
      if (!text) return false;
      var s = String(text).toLowerCase();
      return (
        s.indexOf("unexpected token '<'") !== -1 ||
        s.indexOf('unexpected token <') !== -1 ||
        s.indexOf('invalid or unexpected token') !== -1 ||
        s.indexOf('unexpected end of input') !== -1 ||
        s.indexOf('chunkloaderror') !== -1 ||
        s.indexOf('loading chunk') !== -1 ||
        s.indexOf('loading css chunk') !== -1 ||
        s.indexOf('failed to fetch dynamically imported module') !== -1 ||
        s.indexOf('importing a module script failed') !== -1 ||
        s.indexOf('error loading dynamically imported module') !== -1
      );
    };

    var triggerSilentRecovery = function() {
      if (recoveryInFlight) return;
      try {
        var now = Date.now();
        var prev = Number(sessionStorage.getItem(RECOVERY_KEY) || '0');
        if (prev && (now - prev) < RECOVERY_COOLDOWN_MS) {
          return;
        }
        sessionStorage.setItem(RECOVERY_KEY, String(now));
      } catch (e) {
        return;
      }
      recoveryInFlight = true;
      purgeCachesAndDevWorkers(isDevPreviewHost).finally(function() {
        window.location.reload();
      });
    };

    window.addEventListener('error', function(event) {
      try {
        var msg = event && (event.message || (event.error && event.error.message) || '');
        if (
          msg === 'ResizeObserver loop completed with undelivered notifications.' ||
          msg === 'ResizeObserver loop limit exceeded'
        ) {
          if (typeof event.stopImmediatePropagation === 'function') event.stopImmediatePropagation();
          if (typeof event.preventDefault === 'function') event.preventDefault();
          return;
        }
        var file = event && event.filename ? String(event.filename) : '';
        if (
          isStaleChunkErrorText(msg) ||
          (file.indexOf('/_next/static/') !== -1 &&
            String(msg).toLowerCase().indexOf('syntaxerror') !== -1)
        ) {
          if (typeof event.stopImmediatePropagation === 'function') event.stopImmediatePropagation();
          if (typeof event.preventDefault === 'function') event.preventDefault();
          triggerSilentRecovery();
          return;
        }
        var target = event && event.target;
        if (target && target !== window) {
          var tag = (target.tagName || '').toUpperCase();
          var src = target.src || target.href || '';
          if ((tag === 'SCRIPT' || tag === 'LINK') && src.indexOf('/_next/static/') !== -1) {
            if (typeof event.stopImmediatePropagation === 'function') event.stopImmediatePropagation();
            if (typeof event.preventDefault === 'function') event.preventDefault();
            triggerSilentRecovery();
          }
        }
      } catch (e) {}
    }, true);

    window.addEventListener('unhandledrejection', function(event) {
      try {
        var reason = event && event.reason;
        var text = typeof reason === 'string'
          ? reason
          : (reason && ((reason.name || '') + ' ' + (reason.message || ''))) || '';
        if (isStaleChunkErrorText(text)) {
          if (typeof event.stopImmediatePropagation === 'function') event.stopImmediatePropagation();
          if (typeof event.preventDefault === 'function') event.preventDefault();
          triggerSilentRecovery();
        }
      } catch (e) {}
    });

    var runIdleCacheMaintenance = function() {
      if (isDevPreviewHost) {
        purgeCachesAndDevWorkers(true);
      } else if ('caches' in window) {
        caches.keys().then(function(keys) {
          keys.forEach(function(key) {
            if (key.indexOf('calculator-max-pwa-v12') !== 0) {
              caches.delete(key).catch(function() {});
            } else {
              caches.open(key).then(function(cache) {
                cache.delete('/manifest.webmanifest', { ignoreSearch: true }).catch(function() {});
                cache.delete('/manifest.json', { ignoreSearch: true }).catch(function() {});
              }).catch(function() {});
            }
          });
        }).catch(function() {});
      }
    };

    if (typeof window.requestIdleCallback === 'function') {
      window.requestIdleCallback(runIdleCacheMaintenance, { timeout: 1200 });
    } else {
      window.setTimeout(runIdleCacheMaintenance, 180);
    }
  } catch (e) {}
  try {
    window.__deferredPWAInstallPrompt = window.__deferredPWAInstallPrompt || null;
    window.addEventListener('beforeinstallprompt', function(e) {
      e.preventDefault();
      window.__deferredPWAInstallPrompt = e;
      window.dispatchEvent(new CustomEvent('calcmax:pwa-prompt-ready'));
    });
    window.addEventListener('appinstalled', function() {
      window.__deferredPWAInstallPrompt = null;
      window.dispatchEvent(new CustomEvent('calcmax:pwa-installed'));
    });
  } catch (e) {}
  try {
    var rootEl = document.documentElement;
    rootEl.dataset.startupPortraitLock = 'true';
    var getStartupAngle = function() {
      try {
        if (window.screen && window.screen.orientation && typeof window.screen.orientation.angle === 'number') {
          return window.screen.orientation.angle;
        }
        if (typeof window.orientation === 'number') {
          return window.orientation;
        }
      } catch (e) {}
      return 0;
    };
    var syncStartupPortrait = function() {
      if (rootEl.dataset.startupPortraitLock !== 'true') return;
      rootEl.dataset.startupTiltAngle = String(getStartupAngle());
      try {
        if (window.screen && window.screen.orientation && typeof window.screen.orientation.lock === 'function') {
          window.screen.orientation.lock('portrait-primary').catch(function() {
            try {
              window.screen.orientation.lock('portrait').catch(function() {});
            } catch (err) {}
          });
        }
      } catch (e) {}
      try {
        if (window.Android && typeof window.Android.lockOrientation === 'function') {
          window.Android.lockOrientation('portrait');
        }
      } catch (e) {}
    };
    syncStartupPortrait();
    window.addEventListener('orientationchange', syncStartupPortrait, { passive: true });
    if (window.matchMedia && window.matchMedia('(min-width: 1024px)').matches) {
      var vpMeta = document.querySelector('meta[name="viewport"]');
      if (vpMeta) {
        vpMeta.setAttribute(
          'content',
          'width=device-width, initial-scale=1, minimum-scale=0.75, maximum-scale=2.5, user-scalable=yes, viewport-fit=cover, interactive-widget=resizes-content'
        );
      }
    }
  } catch (e) {}
})();
`;

export default function RootLayout({
  children,
}: {
  children: React.ReactNode;
}) {
  let supabaseOrigin = '';
  try {
    supabaseOrigin = new URL(getSupabaseConfig().url).origin;
  } catch {
    supabaseOrigin = '';
  }

  return (
    <html
      lang="en"
      data-theme="light"
      data-edge-to-edge="true"
      data-display-cutout-mode="ShortEdges"
      data-startup-portrait-lock="true"
      suppressHydrationWarning
      className="h-full w-full max-w-full m-0 p-0 overflow-x-clip overflow-y-visible bg-[#eaf0f8]"
    >
      <head>
        <meta name="google-site-verification" content="sBlRqa8QMWy3a5OWfUJ5TIzNLT2KncwoxVcztjcKKEM" />
        <meta property="og:type" content="website" />
        <meta property="og:site_name" content="SD MUSIC" />
        <meta property="og:title" content="SD MUSIC • Stream, Discover & Synced Lyrics" />
        <meta
          property="og:description"
          content="SD MUSIC — Stream full tracks, browse albums and artists, view synced lyrics, and sign in securely."
        />
        <meta property="og:url" content={APP_BASE_URL} />
        <meta property="og:image" content={`${APP_BASE_URL}/pwa-512x512.png`} />
        <meta property="og:image:secure_url" content={`${APP_BASE_URL}/pwa-512x512.png`} />
        <meta property="og:image:type" content="image/png" />
        <meta property="og:image:width" content="512" />
        <meta property="og:image:height" content="512" />
        <meta property="og:image:alt" content="SD MUSIC Logo" />
        <meta name="twitter:card" content="summary_large_image" />
        <meta name="twitter:title" content="SD MUSIC • Stream, Discover & Synced Lyrics" />
        <meta
          name="twitter:description"
          content="SD MUSIC — Stream full tracks, browse albums and artists, view synced lyrics, and sign in securely."
        />
        <meta name="twitter:image" content={`${APP_BASE_URL}/pwa-512x512.png`} />
        <link rel="icon" type="image/png" sizes="192x192" href="/pwa-192x192.png" />
        <link rel="icon" type="image/png" sizes="512x512" href="/pwa-512x512.png" />
        <link rel="icon" type="image/png" sizes="32x32" href="/favicon-32x32.png" />
        <link rel="shortcut icon" type="image/png" href="/pwa-192x192.png" />
        <link rel="apple-touch-icon" sizes="180x180" href="/apple-touch-icon.png" />
        {supabaseOrigin && (
          <>
            <link rel="preconnect" href={supabaseOrigin} crossOrigin="anonymous" />
            <link rel="dns-prefetch" href={supabaseOrigin} />
          </>
        )}
        <script dangerouslySetInnerHTML={{ __html: themeInitScript }} />
      </head>
      <body className="min-h-full w-full max-w-full m-0 p-0 overflow-x-clip overflow-y-visible bg-transparent antialiased transition-colors duration-200">
        <ThemeProvider>
          <FeatureFlagsProvider>
            <MotionProvider>
              <GlobalModalScrollLockProvider>
                <MusicPlayerProvider>
                  {children}
                  <ScrollGlassController />
                  <DesktopPinchZoomController />
                  <PwaRuntime />
                  <NotificationBanner />
                </MusicPlayerProvider>
              </GlobalModalScrollLockProvider>
            </MotionProvider>
          </FeatureFlagsProvider>
        </ThemeProvider>
      </body>
    </html>
  );
}

