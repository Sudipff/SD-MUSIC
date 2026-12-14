import fs from 'fs';
import path from 'path';

const packageAppVersion = (() => {
  try {
    const pkgRaw = fs.readFileSync(path.join(process.cwd(), 'package.json'), 'utf8');
    const pkg = JSON.parse(pkgRaw) as { version?: unknown };
    return typeof pkg?.version === 'string' && pkg.version.trim() ? pkg.version.trim() : '2.5.0';
  } catch {
    return '2.5.0';
  }
})();

/** @type {import('next').NextConfig} */
const nextConfig = {
  reactStrictMode: false,
  compress: true,
  poweredByHeader: false,
  productionBrowserSourceMaps: false,
  distDir: process.env.NODE_ENV === 'production' && !process.env.VERCEL ? 'build' : '.next',
  env: {
    NEXT_PUBLIC_APP_VERSION: (process.env.NEXT_PUBLIC_APP_VERSION || packageAppVersion).trim(),
    NEXT_PUBLIC_APP_BUILD_ID: (() => {
      const gitSha = (
        process.env.VERCEL_GIT_COMMIT_SHA ||
        process.env.GITHUB_SHA ||
        process.env.COMMIT_REF ||
        ''
      ).trim();
      if (gitSha) return `git-${gitSha.slice(0, 12)}`;
      const deployId = (
        process.env.VERCEL_DEPLOYMENT_ID ||
        process.env.NEXT_DEPLOYMENT_ID ||
        process.env.BUILD_ID ||
        ''
      ).trim();
      return deployId ? `deploy-${deployId.slice(0, 16)}` : '';
    })(),
  },
  images: {
    formats: ['image/avif', 'image/webp'],
    minimumCacheTTL: 31536000,
  },
  onDemandEntries: {
    maxInactiveAge: 60 * 1000,
    pagesBufferLength: 2,
  },
  experimental: {
    webpackMemoryOptimizations: true,
    webpackBuildWorker: false,
    serverSourceMaps: false,
    preloadEntriesOnStart: false,
    cpus: 1,
    workerThreads: false,
    optimizePackageImports: [
      'lucide-react',
      'motion',
      '@supabase/supabase-js',
      '@supabase/ssr',
    ],
  },
  allowedDevOrigins: Array.from(
    new Set([
      'ais-dev-e6ozjhcsj3jcjn2wushno5-901334434410.asia-southeast1.run.app',
      'ais-pre-e6ozjhcsj3jcjn2wushno5-901334434410.asia-southeast1.run.app',
      'ais-dev-k3ox7antextd2ulearkueg-139107609837.asia-southeast1.run.app',
      'ais-pre-k3ox7antextd2ulearkueg-139107609837.asia-southeast1.run.app',
      '*.asia-southeast1.run.app',
      '*.run.app',
      ...[process.env.APP_URL, process.env.NEXT_PUBLIC_APP_URL]
        .map((val) => {
          if (!val) return '';
          try {
            return new URL(val).hostname;
          } catch {
            return '';
          }
        })
        .filter(Boolean),
    ])
  ),
  eslint: {
    ignoreDuringBuilds: true,
  },
  typescript: {
    ignoreBuildErrors: true,
  },
  webpack(config: any, { dev }: { dev: boolean }) {
    if (!dev) {
      config.cache = false;
      config.devtool = false;
      config.parallelism = 1;
    } else {
      if (config.output) {
        config.output.chunkLoadTimeout = 240000;
      }
      config.cache = false;
      config.devtool = false;
      config.parallelism = 1;
    }
    return config;
  },
  async headers() {
    const csp = [
      "default-src 'self'",
      "script-src 'self' 'unsafe-inline' 'unsafe-eval' blob: https://www.youtube.com https://s.ytimg.com",
      "style-src 'self' 'unsafe-inline' https://fonts.googleapis.com",
      "font-src 'self' data: https://fonts.gstatic.com",
      "img-src 'self' data: blob: https:",
      "media-src 'self' blob: data: https:",
      "connect-src 'self' https://*.supabase.co wss://*.supabase.co",
      "frame-src 'self' https://www.youtube.com https://www.youtube-nocookie.com",
      "worker-src 'self' blob:",
      "manifest-src 'self'",
      "object-src 'none'",
      "base-uri 'self'",
      "form-action 'self'",
      "frame-ancestors 'self' https://aistudio.google.com https://*.google.com https://*.googleusercontent.com",
    ].join('; ');

    const isNonProduction = process.env.NODE_ENV !== 'production';

    const baseSecurityHeaders = [
      {
        key: 'Strict-Transport-Security',
        value: 'max-age=63072000; includeSubDomains; preload',
      },
      {
        key: 'X-Content-Type-Options',
        value: 'nosniff',
      },
      {
        key: 'Referrer-Policy',
        value: 'strict-origin-when-cross-origin',
      },
      {
        key: 'Permissions-Policy',
        value: 'camera=(), microphone=(), geolocation=(), interest-cohort=()',
      },
      {
        key: 'Cross-Origin-Opener-Policy',
        value: 'same-origin-allow-popups',
      },
      {
        key: 'Content-Security-Policy',
        value: csp,
      },
      ...(isNonProduction
        ? [
            {
              key: 'Cache-Control',
              value: 'no-store, no-cache, must-revalidate, proxy-revalidate',
            },
          ]
        : []),
    ];

    return [
      {
        source: '/sw.js',
        headers: [
          {
            key: 'Content-Type',
            value: 'application/javascript; charset=utf-8',
          },
          {
            key: 'Cache-Control',
            value: 'no-cache, no-store, must-revalidate',
          },
          {
            key: 'Service-Worker-Allowed',
            value: '/',
          },
        ],
      },
      {
        source: '/manifest.webmanifest',
        headers: [
          {
            key: 'Content-Type',
            value: 'application/manifest+json; charset=utf-8',
          },
          {
            key: 'Cache-Control',
            value: 'no-store, no-cache, must-revalidate, proxy-revalidate',
          },
        ],
      },
      {
        source: '/manifest.json',
        headers: [
          {
            key: 'Content-Type',
            value: 'application/manifest+json; charset=utf-8',
          },
          {
            key: 'Cache-Control',
            value: 'no-store, no-cache, must-revalidate, proxy-revalidate',
          },
        ],
      },
      ...(isNonProduction
        ? [
            {
              source: '/_next/static/:path*',
              headers: [
                {
                  key: 'Cache-Control',
                  value: 'no-store, no-cache, must-revalidate, proxy-revalidate',
                },
              ],
            },
          ]
        : [
            {
              source: '/_next/static/:path*',
              headers: [
                {
                  key: 'Cache-Control',
                  value: 'public, max-age=31536000, immutable',
                },
              ],
            },
            {
              source: '/:asset(icon\\.svg|pwa-192x192\\.png|pwa-512x512\\.png|pwa-maskable-512x512\\.png|apple-touch-icon\\.png|empty_state_calc\\.jpg)',
              headers: [
                {
                  key: 'Cache-Control',
                  value: 'public, max-age=31536000, immutable',
                },
              ],
            },
          ]),
      {
        source: '/(.*)',
        headers: baseSecurityHeaders,
      },
    ];
  },
};

export default nextConfig;
