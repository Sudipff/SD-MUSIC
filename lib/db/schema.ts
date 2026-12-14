import { pgTable, serial, text, timestamp } from 'drizzle-orm/pg-core';

export const users = pgTable('users', {
  id: serial('id').primaryKey(),
  uid: text('uid').notNull().unique(),
  email: text('email').notNull(),
  displayName: text('display_name'),
  photoURL: text('photo_url'),
  passwordHash: text('password_hash'),
  role: text('role').default('user').notNull(), // RBAC: 'user' | 'admin'
  updatedAt: timestamp('updated_at').defaultNow(),
  createdAt: timestamp('created_at').defaultNow(),
});

export const securityAuditLogs = pgTable('security_audit_logs', {
  id: serial('id').primaryKey(),
  userUid: text('user_uid'),
  actorRole: text('actor_role').default('anonymous').notNull(),
  action: text('action').notNull(),
  resource: text('resource').notNull(),
  status: text('status').notNull(), // 'success' | 'denied' | 'error'
  ipAddress: text('ip_address'),
  details: text('details'),
  createdAt: timestamp('created_at').defaultNow().notNull(),
});
