import { type NextRequest } from 'next/server'
import { createClient } from '@/utils/supabase/middleware'

export async function middleware(request: NextRequest) {
  return await createClient(request)
}

export const config = {
  matcher: [
    '/((?!_next/static|_next/image|api/sw-version|favicon\\.ico|robots\\.txt|sitemap\\.xml|sw\\.js|manifest\\.json|manifest\\.webmanifest|.*\\.(?:svg|png|jpg|jpeg|gif|webp|avif|ico|woff|woff2|ttf|otf)$).*)',
  ],
}
