function isPrivateSupabaseKey(val: string): boolean {
  if (!val) return false;
  if (val.startsWith('sb_secret_')) return true;
  // Detect JWT with role=service_role in payload
  const parts = val.split('.');
  if (parts.length === 3) {
    try {
      const b64 = parts[1].replace(/-/g, '+').replace(/_/g, '/');
      const json =
        typeof atob === 'function'
          ? atob(b64)
          : Buffer.from(b64, 'base64').toString('utf8');
      if (json.includes('"service_role"')) return true;
    } catch {
      // Ignore non-JWT publishable keys
    }
  }
  return false;
}

/**
 * Utility to reliably extract and validate public Supabase browser configuration.
 * Only reads public URL and publishable/anon keys; rejects private service_role keys.
 */
export function getSupabaseConfig(): { url: string; key: string } {
  const envUrl = (
    process.env.NEXT_PUBLIC_SUPABASE_URL ||
    process.env.SUPABASE_URL ||
    ''
  ).trim();

  const envKey = (
    process.env.NEXT_PUBLIC_SUPABASE_PUBLISHABLE_KEY ||
    process.env.NEXT_PUBLIC_SUPABASE_ANON_KEY ||
    ''
  ).trim();

  const defaultUrl = 'https://ouzymmnemjkzogggkqul.supabase.co';
  const defaultKey = 'sb_publishable_ufDuKzAuvNSq_AzkGUuIFg_wp_J2dc2';

  let resolvedUrl = defaultUrl;
  let resolvedKey = defaultKey;

  const isUrl = (val: string): boolean => {
    try {
      if (!val) return false;
      const u = new URL(val);
      return u.protocol === 'http:' || u.protocol === 'https:';
    } catch {
      return false;
    }
  };

  if (isUrl(envUrl)) {
    resolvedUrl = envUrl;
  } else if (isUrl(envKey)) {
    resolvedUrl = envKey;
  }

  if (envKey && !isUrl(envKey) && !isPrivateSupabaseKey(envKey)) {
    resolvedKey = envKey;
  } else if (envUrl && !isUrl(envUrl) && !isPrivateSupabaseKey(envUrl)) {
    resolvedKey = envUrl;
  }

  return { url: resolvedUrl, key: resolvedKey };
}
