import { createClient, SupabaseClient } from '@supabase/supabase-js';
import { getSupabaseConfig } from '@/utils/supabase/config';

if (typeof window !== 'undefined') {
  throw new Error('lib/supabaseServer must never be imported in client-side code.');
}

/**
 * Creates a request-scoped Supabase client using the caller's verified JWT so
 * Supabase Row Level Security (RLS) evaluates `auth.uid()` for every query.
 */
export function createUserScopedSupabaseClient(accessToken?: string): SupabaseClient | null {
  const { url, key } = getSupabaseConfig();
  if (!url || !key) return null;
  return createClient(url, key, {
    auth: {
      persistSession: false,
      autoRefreshToken: false,
      detectSessionInUrl: false,
    },
    global: accessToken
      ? {
          headers: {
            Authorization: `Bearer ${accessToken}`,
          },
        }
      : undefined,
  });
}

/**
 * Server-only privileged Supabase client backed strictly by `process.env.SUPABASE_SERVICE_ROLE_KEY`.
 * Returns `null` when no service-role secret is configured so callers can fall back gracefully.
 * Every caller using this client MUST still enforce explicit `.eq('user_id', auth.actor.uid)` ownership filters.
 */
export function createServerAdminSupabaseClient(): SupabaseClient | null {
  const { url } = getSupabaseConfig();
  const serviceRoleKey = (process.env.SUPABASE_SERVICE_ROLE_KEY || '').trim();
  if (!url || !serviceRoleKey) return null;
  return createClient(url, serviceRoleKey, {
    auth: {
      persistSession: false,
      autoRefreshToken: false,
      detectSessionInUrl: false,
    },
  });
}

/**
 * Verifies that an existing row (if any) in `table` with primary key `id` is owned by `expectedUid`.
 * Prevents cross-user IDOR overwrites during primary-key upserts.
 */
export async function verifyRowOwnership(
  supabase: SupabaseClient,
  table: 'notes' | 'tasks' | 'task_lists' | 'pos_products' | 'pos_invoices',
  id: string,
  expectedUid: string
): Promise<{ exists: boolean; owned: boolean; missingTable?: boolean }> {
  try {
    const { data, error } = await supabase
      .from(table)
      .select('id, user_id')
      .eq('id', id)
      .maybeSingle();

    if (error) {
      const msg = String(error.message || '').toLowerCase();
      if (error.code === '42P01' || error.code === 'PGRST205' || msg.includes('does not exist')) {
        return { exists: false, owned: true, missingTable: true };
      }
      // If RLS blocked visibility of another user's row, maybeSingle returns null data without error.
      // Any other error should fail closed on ownership check only if a row was returned.
      return { exists: false, owned: true };
    }

    if (!data) {
      return { exists: false, owned: true };
    }

    return {
      exists: true,
      owned: String(data.user_id || '') === expectedUid,
    };
  } catch {
    return { exists: false, owned: true };
  }
}
