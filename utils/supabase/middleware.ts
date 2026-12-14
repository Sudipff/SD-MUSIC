import { createServerClient } from "@supabase/ssr";
import { type NextRequest, NextResponse } from "next/server";
import { getSupabaseConfig } from "./config";

export const createClient = async (request: NextRequest) => {
  // Create an unmodified response
  let supabaseResponse = NextResponse.next({
    request: {
      headers: request.headers,
    },
  });

  // Fast-path: if no Supabase auth cookies are present on the incoming request,
  // avoid a blocking network round-trip to Supabase Auth on cold-start page loads.
  const cookies = request.cookies.getAll();
  const hasSupabaseSessionCookie = cookies.some(
    (c) => c.name.startsWith('sb-') && c.name.includes('-auth-token')
  );
  if (!hasSupabaseSessionCookie) {
    return supabaseResponse;
  }

  try {
    const { url, key } = getSupabaseConfig();
    const supabase = createServerClient(url, key, {
      cookies: {
        getAll() {
          return cookies;
        },
        setAll(cookiesToSet) {
          cookiesToSet.forEach(({ name, value }) => request.cookies.set(name, value));
          supabaseResponse = NextResponse.next({
            request,
          });
          cookiesToSet.forEach(({ name, value, options }) =>
            supabaseResponse.cookies.set(name, value, options)
          );
        },
      },
    });

    // Await session refresh so updated Supabase auth cookies are written onto the outgoing response
    await supabase.auth.getUser();
  } catch (err) {
    console.warn('Supabase middleware client init warning:', err);
  }

  return supabaseResponse;
};
