import { db, safeDbQuery } from './index';
import { users, securityAuditLogs } from './schema';
import { eq } from 'drizzle-orm';
import { getSupabaseConfig } from '@/utils/supabase/config';
import { deleteStoredUserByEmailOrUid } from '../emailAuthStore';

export async function getOrCreateUser(
  uid: string,
  email: string,
  displayName?: string,
  photoURL?: string
) {
  return await safeDbQuery(
    async () => {
      const result = await db
        .insert(users)
        .values({
          uid,
          email: email || '',
          displayName: displayName || '',
          photoURL: photoURL || '',
          role: 'user',
        })
        .onConflictDoUpdate({
          target: users.uid,
          set: {
            email: email || '',
            displayName: displayName || '',
            photoURL: photoURL || '',
            updatedAt: new Date(),
          },
        })
        .returning({
          id: users.id,
          uid: users.uid,
          email: users.email,
          displayName: users.displayName,
          photoURL: users.photoURL,
          role: users.role,
          createdAt: users.createdAt,
          updatedAt: users.updatedAt,
        });
      return result[0];
    },
    { uid, email, displayName, photoURL, role: 'user' }
  );
}

export async function updateUserPassword(uid: string, passwordHash: string, email?: string) {
  return await safeDbQuery(
    async () => {
      const result = await db
        .insert(users)
        .values({
          uid,
          email: email || '',
          passwordHash,
          updatedAt: new Date(),
        })
        .onConflictDoUpdate({
          target: users.uid,
          set: {
            passwordHash,
            updatedAt: new Date(),
            ...(email ? { email } : {}),
          },
        })
        .returning({ uid: users.uid, updatedAt: users.updatedAt });
      return result[0];
    },
    { uid, updated: true }
  );
}

export async function deleteAllUserAccountData(
  uid: string,
  email?: string,
  userToken?: string
): Promise<boolean> {
  try {
    const { url: supabaseUrl, key: supabaseKey } = getSupabaseConfig();
    if (supabaseUrl && supabaseKey && userToken) {
      try {
        const { createClient } = await import('@supabase/supabase-js');
        const supabase = createClient(supabaseUrl, supabaseKey, {
          global: { headers: { Authorization: `Bearer ${userToken}` } },
        });
        await Promise.allSettled([
          supabase.from('user_active_sessions').delete().eq('user_id', uid),
        ]);
      } catch {
        // Ignore if Supabase tables are not provisioned
      }
    }

    await safeDbQuery(async () => {
      const userRecords = await db.select().from(users).where(eq(users.uid, uid)).limit(1);
      if (userRecords.length > 0) {
        const dbUserId = userRecords[0].id;
        await db.delete(securityAuditLogs).where(eq(securityAuditLogs.userUid, uid));
        await db.delete(users).where(eq(users.id, dbUserId));
      }
    }, undefined);

    await deleteStoredUserByEmailOrUid(email, uid);
    return true;
  } catch {
    return false;
  }
}
