-- ============================================================================
-- Multi-Device Active Sessions Table, RLS Policies, and Realtime Setup
-- Run this script once in Supabase Dashboard -> SQL Editor
-- ============================================================================

-- 1. Create active sessions table (one row per user + browser/device)
CREATE TABLE IF NOT EXISTS public.user_active_sessions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
  device_id TEXT NOT NULL,
  device_name TEXT NOT NULL DEFAULT 'Web Browser',
  device_type TEXT NOT NULL DEFAULT 'desktop' CHECK (device_type IN ('desktop', 'mobile', 'tablet')),
  browser TEXT NOT NULL DEFAULT 'Web Browser',
  os TEXT NOT NULL DEFAULT 'Unknown OS',
  ip_address TEXT NOT NULL DEFAULT '',
  user_agent TEXT NOT NULL DEFAULT '',
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  last_active_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  revoked_at TIMESTAMPTZ,
  CONSTRAINT user_active_sessions_user_device_unique UNIQUE (user_id, device_id)
);

-- 2. Ensure REPLICA IDENTITY FULL so Realtime UPDATE/DELETE events include full row data
ALTER TABLE public.user_active_sessions REPLICA IDENTITY FULL;

-- 3. Add indexes for fast per-user active session lookups
CREATE INDEX IF NOT EXISTS idx_user_active_sessions_user_active
  ON public.user_active_sessions (user_id, last_active_at DESC)
  WHERE revoked_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_user_active_sessions_user_device
  ON public.user_active_sessions (user_id, device_id);

-- 4. Lock down table privileges and enforce strict Row Level Security (RLS)
REVOKE ALL ON TABLE public.user_active_sessions FROM anon;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.user_active_sessions TO authenticated;

ALTER TABLE public.user_active_sessions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.user_active_sessions FORCE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "Users can view their own active sessions" ON public.user_active_sessions;
CREATE POLICY "Users can view their own active sessions"
  ON public.user_active_sessions
  FOR SELECT
  TO authenticated
  USING (auth.uid() = user_id);

DROP POLICY IF EXISTS "Users can register their own active sessions" ON public.user_active_sessions;
CREATE POLICY "Users can register their own active sessions"
  ON public.user_active_sessions
  FOR INSERT
  TO authenticated
  WITH CHECK (auth.uid() = user_id);

DROP POLICY IF EXISTS "Users can update or revoke their own active sessions" ON public.user_active_sessions;
CREATE POLICY "Users can update or revoke their own active sessions"
  ON public.user_active_sessions
  FOR UPDATE
  TO authenticated
  USING (auth.uid() = user_id)
  WITH CHECK (auth.uid() = user_id);

DROP POLICY IF EXISTS "Users can delete their own active sessions" ON public.user_active_sessions;
CREATE POLICY "Users can delete their own active sessions"
  ON public.user_active_sessions
  FOR DELETE
  TO authenticated
  USING (auth.uid() = user_id);

-- 5. Enable Supabase Realtime on user_active_sessions for instant remote sign-out
DO $$
BEGIN
  ALTER PUBLICATION supabase_realtime ADD TABLE public.user_active_sessions;
EXCEPTION
  WHEN duplicate_object THEN NULL;
  WHEN undefined_object THEN NULL;
END $$;
