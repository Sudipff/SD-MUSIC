-- ============================================================================
-- CALCULATOR MAX: COMPLETE SUPABASE ROW LEVEL SECURITY (RLS) HARDENING SCRIPT
-- Run this idempotent script in Supabase Dashboard -> SQL Editor -> New Query
-- ============================================================================
-- Covers:
--   1. Enables & FORCES Row Level Security on every application table.
--   2. Revokes anonymous (`anon`) access on all private user data tables.
--   3. Enforces strict `TO authenticated` ownership policies (`auth.uid() = user_id`).
--   4. Provisions `public.pos_customers` (multi-profile per phone) with strict RLS
--      and hardens `process_pos_checkout` + `lookup_pos_customers_by_phone` RPCs.
--   5. Prevents direct client-side role or subscription-plan privilege escalation.
-- ============================================================================

-- 1. Provision POS Customers table (supports multiple customer names per phone)
CREATE TABLE IF NOT EXISTS public.pos_customers (
  user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
  phone_key TEXT NOT NULL,
  name_key TEXT NOT NULL DEFAULT '',
  customer_phone TEXT NOT NULL,
  customer_name TEXT NOT NULL,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  PRIMARY KEY (user_id, phone_key, name_key)
);

-- Required before UPDATE/DELETE when pos_customers is published in supabase_realtime without a primary key
ALTER TABLE public.pos_customers REPLICA IDENTITY FULL;

ALTER TABLE public.pos_customers
  ADD COLUMN IF NOT EXISTS name_key TEXT NOT NULL DEFAULT '';

UPDATE public.pos_customers
SET name_key = lower(regexp_replace(btrim(COALESCE(customer_name, '')), '\s+', ' ', 'g'))
WHERE name_key IS NULL OR name_key = '';

-- Deduplicate any identical (user_id, phone_key, name_key) rows keeping the most recent one
DELETE FROM public.pos_customers a
USING (
  SELECT ctid
  FROM (
    SELECT
      ctid,
      ROW_NUMBER() OVER (
        PARTITION BY user_id, phone_key, name_key
        ORDER BY updated_at DESC NULLS LAST, ctid DESC
      ) AS rn
    FROM public.pos_customers
  ) ranked
  WHERE ranked.rn > 1
) dup
WHERE a.ctid = dup.ctid;

-- Ensure composite primary key (user_id, phone_key, name_key) is present
DO $$
DECLARE
  pk_name TEXT;
  pk_cols TEXT;
  uq_name TEXT;
BEGIN
  -- Drop legacy 2-column unique constraint on (user_id, phone_key) if present
  FOR uq_name IN
    SELECT con.conname
    FROM pg_constraint con
    JOIN unnest(con.conkey) WITH ORDINALITY AS u(attnum, ord) ON true
    JOIN pg_attribute att ON att.attrelid = con.conrelid AND att.attnum = u.attnum
    WHERE con.conrelid = 'public.pos_customers'::regclass
      AND con.contype = 'u'
    GROUP BY con.conname
    HAVING string_agg(att.attname, ',' ORDER BY u.ord) = 'user_id,phone_key'
  LOOP
    EXECUTE format('ALTER TABLE public.pos_customers DROP CONSTRAINT %I', uq_name);
  END LOOP;

  SELECT con.conname,
         string_agg(att.attname, ',' ORDER BY u.ord)
  INTO pk_name, pk_cols
  FROM pg_constraint con
  JOIN unnest(con.conkey) WITH ORDINALITY AS u(attnum, ord) ON true
  JOIN pg_attribute att ON att.attrelid = con.conrelid AND att.attnum = u.attnum
  WHERE con.conrelid = 'public.pos_customers'::regclass
    AND con.contype = 'p'
  GROUP BY con.conname;

  IF pk_name IS NULL THEN
    ALTER TABLE public.pos_customers
      ADD CONSTRAINT pos_customers_pkey PRIMARY KEY (user_id, phone_key, name_key);
  ELSIF pk_cols <> 'user_id,phone_key,name_key' THEN
    EXECUTE format('ALTER TABLE public.pos_customers DROP CONSTRAINT %I', pk_name);
    ALTER TABLE public.pos_customers
      ADD CONSTRAINT pos_customers_pkey PRIMARY KEY (user_id, phone_key, name_key);
  END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_pos_customers_user_phone
  ON public.pos_customers(user_id, phone_key, updated_at DESC);

-- 2. Enable & FORCE RLS + revoke `anon` privileges on ALL user-owned tables
DO $$
DECLARE
  tbl TEXT;
  user_tables TEXT[] := ARRAY[
    'profiles',
    'calculations',
    'notes',
    'tasks',
    'task_lists',
    'user_backup_settings',
    'user_subscriptions',
    'payment_transactions',
    'push_subscriptions',
    'scheduled_reminders',
    'pos_products',
    'pos_invoices',
    'pos_store_profiles',
    'pos_customers',
    'security_audit_logs'
  ];
BEGIN
  FOREACH tbl IN ARRAY user_tables LOOP
    IF to_regclass('public.' || tbl) IS NOT NULL THEN
      EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY', tbl);
      EXECUTE format('ALTER TABLE public.%I FORCE ROW LEVEL SECURITY', tbl);
      EXECUTE format('REVOKE ALL ON TABLE public.%I FROM anon', tbl);
    END IF;
  END LOOP;

  -- Lock down standalone Drizzle `public.users` table if present in Supabase public schema
  IF to_regclass('public.users') IS NOT NULL THEN
    EXECUTE 'ALTER TABLE public.users ENABLE ROW LEVEL SECURITY';
    EXECUTE 'ALTER TABLE public.users FORCE ROW LEVEL SECURITY';
    EXECUTE 'REVOKE ALL ON TABLE public.users FROM anon, authenticated';
  END IF;
END $$;

-- 3. Strict `TO authenticated` Ownership Policies for POS Tables
DO $$
BEGIN
  -- pos_products
  IF to_regclass('public.pos_products') IS NOT NULL THEN
    DROP POLICY IF EXISTS "Users can read own pos_products" ON public.pos_products;
    CREATE POLICY "Users can read own pos_products"
      ON public.pos_products FOR SELECT TO authenticated
      USING (auth.uid() = user_id);

    DROP POLICY IF EXISTS "Users can insert own pos_products" ON public.pos_products;
    CREATE POLICY "Users can insert own pos_products"
      ON public.pos_products FOR INSERT TO authenticated
      WITH CHECK (auth.uid() = user_id);

    DROP POLICY IF EXISTS "Users can update own pos_products" ON public.pos_products;
    CREATE POLICY "Users can update own pos_products"
      ON public.pos_products FOR UPDATE TO authenticated
      USING (auth.uid() = user_id)
      WITH CHECK (auth.uid() = user_id);

    DROP POLICY IF EXISTS "Users can delete own pos_products" ON public.pos_products;
    CREATE POLICY "Users can delete own pos_products"
      ON public.pos_products FOR DELETE TO authenticated
      USING (auth.uid() = user_id);
  END IF;

  -- pos_invoices
  IF to_regclass('public.pos_invoices') IS NOT NULL THEN
    DROP POLICY IF EXISTS "Users can read own pos_invoices" ON public.pos_invoices;
    CREATE POLICY "Users can read own pos_invoices"
      ON public.pos_invoices FOR SELECT TO authenticated
      USING (auth.uid() = user_id);

    DROP POLICY IF EXISTS "Users can insert own pos_invoices" ON public.pos_invoices;
    CREATE POLICY "Users can insert own pos_invoices"
      ON public.pos_invoices FOR INSERT TO authenticated
      WITH CHECK (auth.uid() = user_id);

    DROP POLICY IF EXISTS "Users can update own pos_invoices" ON public.pos_invoices;
    CREATE POLICY "Users can update own pos_invoices"
      ON public.pos_invoices FOR UPDATE TO authenticated
      USING (auth.uid() = user_id)
      WITH CHECK (auth.uid() = user_id);

    DROP POLICY IF EXISTS "Users can delete own pos_invoices" ON public.pos_invoices;
    CREATE POLICY "Users can delete own pos_invoices"
      ON public.pos_invoices FOR DELETE TO authenticated
      USING (auth.uid() = user_id);
  END IF;

  -- pos_store_profiles
  IF to_regclass('public.pos_store_profiles') IS NOT NULL THEN
    DROP POLICY IF EXISTS "Users can read own pos_store_profiles" ON public.pos_store_profiles;
    CREATE POLICY "Users can read own pos_store_profiles"
      ON public.pos_store_profiles FOR SELECT TO authenticated
      USING (auth.uid() = user_id);

    DROP POLICY IF EXISTS "Users can insert own pos_store_profiles" ON public.pos_store_profiles;
    CREATE POLICY "Users can insert own pos_store_profiles"
      ON public.pos_store_profiles FOR INSERT TO authenticated
      WITH CHECK (auth.uid() = user_id);

    DROP POLICY IF EXISTS "Users can update own pos_store_profiles" ON public.pos_store_profiles;
    CREATE POLICY "Users can update own pos_store_profiles"
      ON public.pos_store_profiles FOR UPDATE TO authenticated
      USING (auth.uid() = user_id)
      WITH CHECK (auth.uid() = user_id);

    DROP POLICY IF EXISTS "Users can delete own pos_store_profiles" ON public.pos_store_profiles;
    CREATE POLICY "Users can delete own pos_store_profiles"
      ON public.pos_store_profiles FOR DELETE TO authenticated
      USING (auth.uid() = user_id);
  END IF;

  -- pos_customers
  IF to_regclass('public.pos_customers') IS NOT NULL THEN
    DROP POLICY IF EXISTS "Users can read own pos_customers" ON public.pos_customers;
    CREATE POLICY "Users can read own pos_customers"
      ON public.pos_customers FOR SELECT TO authenticated
      USING (auth.uid() = user_id);

    DROP POLICY IF EXISTS "Users can insert own pos_customers" ON public.pos_customers;
    CREATE POLICY "Users can insert own pos_customers"
      ON public.pos_customers FOR INSERT TO authenticated
      WITH CHECK (auth.uid() = user_id);

    DROP POLICY IF EXISTS "Users can update own pos_customers" ON public.pos_customers;
    CREATE POLICY "Users can update own pos_customers"
      ON public.pos_customers FOR UPDATE TO authenticated
      USING (auth.uid() = user_id)
      WITH CHECK (auth.uid() = user_id);

    DROP POLICY IF EXISTS "Users can delete own pos_customers" ON public.pos_customers;
    CREATE POLICY "Users can delete own pos_customers"
      ON public.pos_customers FOR DELETE TO authenticated
      USING (auth.uid() = user_id);
  END IF;

  -- user_backup_settings DELETE policy
  IF to_regclass('public.user_backup_settings') IS NOT NULL THEN
    DROP POLICY IF EXISTS "Users can delete their own backup settings" ON public.user_backup_settings;
    CREATE POLICY "Users can delete their own backup settings"
      ON public.user_backup_settings FOR DELETE TO authenticated
      USING (auth.uid() = user_id);
  END IF;

  -- Prevent self-escalation of subscription plans directly from browser clients
  -- (Server-side /api/payments/checkout uses SUPABASE_SERVICE_ROLE_KEY when configured)
  IF to_regclass('public.user_subscriptions') IS NOT NULL THEN
    DROP POLICY IF EXISTS "Users can insert their own subscription" ON public.user_subscriptions;
    CREATE POLICY "Users can insert their own subscription"
      ON public.user_subscriptions FOR INSERT TO authenticated
      WITH CHECK (
        auth.uid() = user_id
        AND plan_id = 'starter'
        AND storage_limit_bytes <= 10485760
      );

    DROP POLICY IF EXISTS "Users can update their own subscription" ON public.user_subscriptions;
    CREATE POLICY "Users can update their own subscription"
      ON public.user_subscriptions FOR UPDATE TO authenticated
      USING (auth.uid() = user_id)
      WITH CHECK (
        auth.uid() = user_id
        AND (
          plan_id = 'starter'
          OR plan_id = (SELECT s.plan_id FROM public.user_subscriptions s WHERE s.user_id = auth.uid())
        )
        AND storage_limit_bytes <= GREATEST(
          10485760,
          COALESCE((SELECT s.storage_limit_bytes FROM public.user_subscriptions s WHERE s.user_id = auth.uid()), 10485760)
        )
      );
  END IF;
END $$;

-- 4. Harden POS Checkout RPC with strict ownership guard on ON CONFLICT UPDATE
CREATE OR REPLACE FUNCTION public.process_pos_checkout(
  p_invoice JSONB
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
  v_uid UUID := auth.uid();
  v_item JSONB;
  v_product_id TEXT;
  v_qty NUMERIC(12, 3);
  v_invoice_id TEXT;
  v_existing_owner UUID;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required for POS checkout';
  END IF;

  v_invoice_id := COALESCE(p_invoice->>'id', 'inv_' || extract(epoch from now())::bigint::text);

  SELECT user_id INTO v_existing_owner
  FROM public.pos_invoices
  WHERE id = v_invoice_id;

  IF v_existing_owner IS NOT NULL AND v_existing_owner <> v_uid THEN
    RAISE EXCEPTION 'Forbidden: Invoice belongs to another user';
  END IF;

  INSERT INTO public.pos_invoices (
    id, user_id, invoice_number, customer_name, customer_phone,
    items, subtotal, discount_type, discount_value, discount_amount,
    tax_rate, tax_amount, grand_total, payment_mode, payment_splits,
    amount_paid, change_due, notes, store_snapshot, status, created_at, updated_at
  ) VALUES (
    v_invoice_id,
    v_uid,
    COALESCE(p_invoice->>'invoice_number', 'INV-0001'),
    COALESCE(p_invoice->>'customer_name', ''),
    COALESCE(p_invoice->>'customer_phone', ''),
    COALESCE(p_invoice->'items', '[]'::jsonb),
    COALESCE((p_invoice->>'subtotal')::NUMERIC, 0),
    COALESCE(p_invoice->>'discount_type', 'percent'),
    COALESCE((p_invoice->>'discount_value')::NUMERIC, 0),
    COALESCE((p_invoice->>'discount_amount')::NUMERIC, 0),
    COALESCE((p_invoice->>'tax_rate')::NUMERIC, 0),
    COALESCE((p_invoice->>'tax_amount')::NUMERIC, 0),
    COALESCE((p_invoice->>'grand_total')::NUMERIC, 0),
    COALESCE(p_invoice->>'payment_mode', 'cash'),
    COALESCE(p_invoice->'payment_splits', '[]'::jsonb),
    COALESCE((p_invoice->>'amount_paid')::NUMERIC, 0),
    COALESCE((p_invoice->>'change_due')::NUMERIC, 0),
    COALESCE(p_invoice->>'notes', ''),
    COALESCE(p_invoice->'store_snapshot', '{}'::jsonb),
    COALESCE(p_invoice->>'status', 'paid'),
    COALESCE((p_invoice->>'created_at')::TIMESTAMPTZ, NOW()),
    NOW()
  )
  ON CONFLICT (id) DO UPDATE SET
    updated_at = NOW()
  WHERE public.pos_invoices.user_id = v_uid;

  FOR v_item IN SELECT * FROM jsonb_array_elements(COALESCE(p_invoice->'items', '[]'::jsonb))
  LOOP
    v_product_id := v_item->>'productId';
    v_qty := COALESCE((v_item->>'quantity')::NUMERIC, 0);

    IF v_product_id IS NOT NULL AND v_product_id <> '' AND v_qty > 0 THEN
      UPDATE public.pos_products
      SET
        stock_qty = GREATEST(0, stock_qty - v_qty),
        updated_at = NOW()
      WHERE id = v_product_id AND user_id = v_uid;
    END IF;
  END LOOP;

  RETURN jsonb_build_object('success', true, 'invoice_id', v_invoice_id);
END;
$$;

-- 5. Hardened multi-profile customer lookup RPC scoped strictly to auth.uid()
CREATE OR REPLACE FUNCTION public.lookup_pos_customers_by_phone(
  p_phone TEXT
)
RETURNS TABLE (
  customer_name TEXT,
  customer_phone TEXT,
  updated_at TIMESTAMPTZ
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
  v_uid UUID := auth.uid();
  v_trimmed TEXT := btrim(COALESCE(p_phone, ''));
  v_digits TEXT := regexp_replace(v_trimmed, '\D', '', 'g');
  v_tail10 TEXT := CASE WHEN length(v_digits) >= 10 THEN right(v_digits, 10) ELSE v_digits END;
BEGIN
  IF v_uid IS NULL OR v_trimmed = '' THEN
    RETURN;
  END IF;

  RETURN QUERY
  WITH combined AS (
    SELECT c.customer_name, c.customer_phone, c.updated_at
    FROM public.pos_customers c
    WHERE c.user_id = v_uid
      AND btrim(c.customer_name) <> ''
      AND (
        c.customer_phone = v_trimmed
        OR (length(v_digits) >= 3 AND c.phone_key = v_digits)
        OR (
          length(v_digits) >= 10
          AND right(regexp_replace(c.customer_phone, '\D', '', 'g'), 10) = v_tail10
        )
      )
    UNION ALL
    SELECT i.customer_name, i.customer_phone, COALESCE(i.updated_at, i.created_at) AS updated_at
    FROM public.pos_invoices i
    WHERE i.user_id = v_uid
      AND btrim(i.customer_name) <> ''
      AND (
        i.customer_phone = v_trimmed
        OR (
          length(v_digits) >= 6
          AND (
            regexp_replace(i.customer_phone, '\D', '', 'g') = v_digits
            OR (
              length(v_digits) >= 10
              AND right(regexp_replace(i.customer_phone, '\D', '', 'g'), 10) = v_tail10
            )
          )
        )
      )
  )
  SELECT DISTINCT ON (lower(regexp_replace(btrim(combined.customer_name), '\s+', ' ', 'g')))
    btrim(combined.customer_name) AS customer_name,
    combined.customer_phone,
    combined.updated_at
  FROM combined
  ORDER BY lower(regexp_replace(btrim(combined.customer_name), '\s+', ' ', 'g')), combined.updated_at DESC;
END;
$$;

-- 6. Lock down RPC execution strictly to authenticated users
REVOKE ALL ON FUNCTION public.process_pos_checkout(JSONB) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.process_pos_checkout(JSONB) TO authenticated;

REVOKE ALL ON FUNCTION public.lookup_pos_customers_by_phone(TEXT) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.lookup_pos_customers_by_phone(TEXT) TO authenticated;

DO $$
BEGIN
  IF to_regprocedure('public.lookup_pos_customer_by_phone(text)') IS NOT NULL THEN
    REVOKE ALL ON FUNCTION public.lookup_pos_customer_by_phone(TEXT) FROM PUBLIC, anon;
    GRANT EXECUTE ON FUNCTION public.lookup_pos_customer_by_phone(TEXT) TO authenticated;
  END IF;
  IF to_regprocedure('public.get_user_storage_usage()') IS NOT NULL THEN
    REVOKE ALL ON FUNCTION public.get_user_storage_usage() FROM PUBLIC, anon;
    GRANT EXECUTE ON FUNCTION public.get_user_storage_usage() TO authenticated;
  END IF;
END $$;
