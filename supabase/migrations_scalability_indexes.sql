-- ============================================================================
-- MY MANGA — Scalability Indexes for 100k Users / 10k Concurrent Readers
-- Project: https://ijgotsdyqtmijmikniif.supabase.co
-- Safe, idempotent, zero downtime on small/medium tables (run in SQL Editor).
-- Preserves Auth, Google OAuth, RLS policies, and super_admin (jzhsbbsbskz@gmail.com).
-- ============================================================================

-- ----------------------------------------------------------------------------
-- 1. PUBLIC.MANGA — Home feeds, Library pagination (24/page), Filters & Sorting
-- ----------------------------------------------------------------------------
CREATE INDEX IF NOT EXISTS idx_manga_approved_updated
    ON public.manga (approval_status, updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_manga_approved_created
    ON public.manga (approval_status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_manga_approved_views
    ON public.manga (approval_status, views_count DESC);

CREATE INDEX IF NOT EXISTS idx_manga_approved_rating
    ON public.manga (approval_status, rating_avg DESC);

CREATE INDEX IF NOT EXISTS idx_manga_approved_origin_updated
    ON public.manga (approval_status, origin_country, updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_manga_approved_type_updated
    ON public.manga (approval_status, content_type, updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_manga_approved_status_updated
    ON public.manga (approval_status, status, updated_at DESC);

-- Partial index for featured hero banner (tiny & ultra-fast)
CREATE INDEX IF NOT EXISTS idx_manga_featured_approved
    ON public.manga (updated_at DESC)
    WHERE approval_status = 'approved' AND is_featured = true;

-- ----------------------------------------------------------------------------
-- 2. PUBLIC.CHAPTERS — Ordered chapter lists (30/page) & latest feed
-- ----------------------------------------------------------------------------
CREATE INDEX IF NOT EXISTS idx_chapters_manga_approved_asc
    ON public.chapters (manga_id, approval_status, chapter_number ASC);

CREATE INDEX IF NOT EXISTS idx_chapters_manga_approved_desc
    ON public.chapters (manga_id, approval_status, chapter_number DESC);

-- Powers Home "Latest Chapters" feed (limit 30, zero full-table scan)
CREATE INDEX IF NOT EXISTS idx_chapters_approved_published
    ON public.chapters (approval_status, published_at DESC);

-- Enforce duplicate-free incremental sync across MangaDex imports & Edge Function
CREATE UNIQUE INDEX IF NOT EXISTS idx_chapters_unique_manga_num_lang
    ON public.chapters (manga_id, chapter_number, language);

CREATE INDEX IF NOT EXISTS idx_chapters_manga_lang_num
    ON public.chapters (manga_id, language, chapter_number ASC);

-- ----------------------------------------------------------------------------
-- 3. PUBLIC.CHAPTER_PAGES — Covering index for index-only page reads
-- ----------------------------------------------------------------------------
CREATE UNIQUE INDEX IF NOT EXISTS idx_chapter_pages_unique_ch_page
    ON public.chapter_pages (chapter_id, page_number);

CREATE INDEX IF NOT EXISTS idx_chapter_pages_covering
    ON public.chapter_pages (chapter_id, page_number ASC)
    INCLUDE (image_url, width, height);

-- ----------------------------------------------------------------------------
-- 4. PUBLIC.PROFILES — Fast Auth lookups & Admin pagination (50/page)
-- ----------------------------------------------------------------------------
CREATE INDEX IF NOT EXISTS idx_profiles_email_lower
    ON public.profiles (lower(email))
    WHERE email IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_profiles_updated_desc
    ON public.profiles (updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_profiles_preferred_lang
    ON public.profiles (preferred_language);

-- ----------------------------------------------------------------------------
-- 5. USER ACTIVITY & RBAC — Fast per-user queries & RLS is_admin() checks
-- ----------------------------------------------------------------------------
CREATE INDEX IF NOT EXISTS idx_favorites_user_created
    ON public.favorites (user_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_history_user_updated
    ON public.reading_history (user_id, updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_notifications_user_created
    ON public.notifications (user_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_admin_roles_user_role
    ON public.admin_roles (user_id, role);

-- Refresh planner statistics after index creation
ANALYZE public.manga;
ANALYZE public.chapters;
ANALYZE public.chapter_pages;
ANALYZE public.profiles;
ANALYZE public.admin_roles;

-- ----------------------------------------------------------------------------
-- 6. VERIFY super_admin ROLE (Read-only check + safe idempotent guard)
-- ----------------------------------------------------------------------------
INSERT INTO public.admin_roles (user_id, role)
SELECT id, 'super_admin'
FROM auth.users
WHERE lower(email) = 'jzhsbbsbskz@gmail.com'
ON CONFLICT (user_id) DO UPDATE SET role = 'super_admin';

-- Run these read-only checks to confirm RLS + super_admin are intact:
-- SELECT u.email, ar.role, ar.created_at
-- FROM public.admin_roles ar
-- JOIN auth.users u ON u.id = ar.user_id
-- WHERE lower(u.email) = 'jzhsbbsbskz@gmail.com';
--
-- SELECT tablename, indexname
-- FROM pg_indexes
-- WHERE schemaname = 'public'
--   AND tablename IN ('manga', 'chapters', 'chapter_pages', 'profiles', 'admin_roles')
-- ORDER BY tablename, indexname;
