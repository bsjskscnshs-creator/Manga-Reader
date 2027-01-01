-- ============================================================================
-- MY MANGA - Complete Supabase PostgreSQL Schema & Row-Level Security (RLS)
-- Project: https://ijgotsdyqtmijmikniif.supabase.co
-- Run this script once in the Supabase SQL Editor.
-- ============================================================================

CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- ----------------------------------------------------------------------------
-- 1. PROFILES
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.profiles (
    id UUID PRIMARY KEY REFERENCES auth.users(id) ON DELETE CASCADE,
    email TEXT,
    username TEXT UNIQUE,
    display_name TEXT NOT NULL DEFAULT '',
    avatar_url TEXT,
    bio TEXT NOT NULL DEFAULT '',
    preferred_language TEXT NOT NULL DEFAULT 'ar' CHECK (preferred_language IN ('ar', 'en', 'fr')),
    reading_direction TEXT NOT NULL DEFAULT 'vertical' CHECK (reading_direction IN ('vertical', 'rtl', 'ltr')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Safe migration if public.profiles already exists without email column
ALTER TABLE public.profiles ADD COLUMN IF NOT EXISTS email TEXT;

-- ----------------------------------------------------------------------------
-- 2. ADMIN ROLES (Server-side RBAC — never trust client flags)
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.admin_roles (
    user_id UUID PRIMARY KEY REFERENCES auth.users(id) ON DELETE CASCADE,
    role TEXT NOT NULL DEFAULT 'moderator' CHECK (role IN ('super_admin', 'admin', 'moderator')),
    granted_by UUID REFERENCES auth.users(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE OR REPLACE FUNCTION public.is_admin()
RETURNS BOOLEAN
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
    SELECT EXISTS (
        SELECT 1 FROM public.admin_roles
        WHERE user_id = auth.uid()
          AND role IN ('super_admin', 'admin', 'moderator')
    );
$$;

CREATE OR REPLACE FUNCTION public.is_super_admin()
RETURNS BOOLEAN
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
    SELECT EXISTS (
        SELECT 1 FROM public.admin_roles
        WHERE user_id = auth.uid()
          AND role = 'super_admin'
    );
$$;

-- ----------------------------------------------------------------------------
-- 3. CATEGORIES
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.categories (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    slug TEXT NOT NULL UNIQUE,
    name_ar TEXT NOT NULL,
    name_en TEXT NOT NULL,
    name_fr TEXT NOT NULL,
    description TEXT NOT NULL DEFAULT '',
    sort_order INT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ----------------------------------------------------------------------------
-- 4. SOURCES (External Authorized APIs / Public Domain Feeds)
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.sources (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name TEXT NOT NULL,
    base_url TEXT NOT NULL CHECK (base_url ~* '^https://'),
    adapter_type TEXT NOT NULL DEFAULT 'custom_json' CHECK (adapter_type IN ('mangadex', 'internet_archive', 'gutendex', 'custom_json', 'opds_json')),
    api_endpoint TEXT NOT NULL,
    auth_header_name TEXT,
    field_mapping JSONB NOT NULL DEFAULT '{}'::jsonb,
    schedule_hours INT NOT NULL DEFAULT 24 CHECK (schedule_hours >= 1 AND schedule_hours <= 720),
    terms_confirmed BOOLEAN NOT NULL DEFAULT false,
    enabled BOOLEAN NOT NULL DEFAULT true,
    last_checked_at TIMESTAMPTZ,
    last_status TEXT NOT NULL DEFAULT 'idle' CHECK (last_status IN ('idle', 'ok', 'error', 'disabled')),
    last_latency_ms INT,
    last_error TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ----------------------------------------------------------------------------
-- 5. MANGA (Published Library — Approved Content Only)
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.manga (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    slug TEXT UNIQUE,
    title TEXT NOT NULL,
    title_alt TEXT NOT NULL DEFAULT '',
    description TEXT NOT NULL DEFAULT '',
    cover_url TEXT NOT NULL DEFAULT '',
    banner_url TEXT,
    author TEXT NOT NULL DEFAULT '',
    artist TEXT NOT NULL DEFAULT '',
    status TEXT NOT NULL DEFAULT 'ongoing' CHECK (status IN ('ongoing', 'completed', 'hiatus', 'cancelled')),
    content_type TEXT NOT NULL DEFAULT 'manga' CHECK (content_type IN ('manga', 'novel')),
    origin_country TEXT NOT NULL DEFAULT '',
    original_language TEXT NOT NULL DEFAULT '',
    approval_status TEXT NOT NULL DEFAULT 'approved' CHECK (approval_status IN ('pending', 'approved', 'rejected', 'failed')),
    is_featured BOOLEAN NOT NULL DEFAULT false,
    rating_avg NUMERIC(3,2) NOT NULL DEFAULT 0.00,
    rating_count INT NOT NULL DEFAULT 0,
    views_count BIGINT NOT NULL DEFAULT 0,
    chapters_count INT NOT NULL DEFAULT 0,
    source_id UUID REFERENCES public.sources(id) ON DELETE SET NULL,
    external_id TEXT,
    license_note TEXT NOT NULL DEFAULT '',
    last_chapter_at TIMESTAMPTZ,
    created_by UUID REFERENCES auth.users(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (source_id, external_id)
);

-- Safe migrations for existing deployments
ALTER TABLE public.manga ADD COLUMN IF NOT EXISTS origin_country TEXT NOT NULL DEFAULT '';
ALTER TABLE public.manga ADD COLUMN IF NOT EXISTS original_language TEXT NOT NULL DEFAULT '';
ALTER TABLE public.manga ADD COLUMN IF NOT EXISTS title_alt TEXT NOT NULL DEFAULT '';
ALTER TABLE public.manga ADD COLUMN IF NOT EXISTS content_type TEXT NOT NULL DEFAULT 'manga';
ALTER TABLE public.manga ADD COLUMN IF NOT EXISTS chapters_count INT NOT NULL DEFAULT 0;
ALTER TABLE public.manga ADD COLUMN IF NOT EXISTS license_note TEXT NOT NULL DEFAULT '';

-- ----------------------------------------------------------------------------
-- 6. MANGA <-> CATEGORIES (Many-to-Many)
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.manga_categories (
    manga_id UUID NOT NULL REFERENCES public.manga(id) ON DELETE CASCADE,
    category_id UUID NOT NULL REFERENCES public.categories(id) ON DELETE CASCADE,
    PRIMARY KEY (manga_id, category_id)
);

-- ----------------------------------------------------------------------------
-- 7. CHAPTERS
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.chapters (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    manga_id UUID NOT NULL REFERENCES public.manga(id) ON DELETE CASCADE,
    chapter_number NUMERIC(8,2) NOT NULL,
    title TEXT NOT NULL DEFAULT '',
    language TEXT NOT NULL DEFAULT 'ar',
    body_text TEXT NOT NULL DEFAULT '',
    pages_count INT NOT NULL DEFAULT 0,
    views_count BIGINT NOT NULL DEFAULT 0,
    approval_status TEXT NOT NULL DEFAULT 'approved' CHECK (approval_status IN ('pending', 'approved', 'rejected', 'failed')),
    source_id UUID REFERENCES public.sources(id) ON DELETE SET NULL,
    external_id TEXT,
    external_url TEXT NOT NULL DEFAULT '',
    published_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (manga_id, chapter_number, language)
);

ALTER TABLE public.chapters ADD COLUMN IF NOT EXISTS external_url TEXT NOT NULL DEFAULT '';

-- ----------------------------------------------------------------------------
-- 8. CHAPTER PAGES
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.chapter_pages (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    chapter_id UUID NOT NULL REFERENCES public.chapters(id) ON DELETE CASCADE,
    page_number INT NOT NULL CHECK (page_number >= 1),
    image_url TEXT NOT NULL,
    width INT,
    height INT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (chapter_id, page_number)
);

-- ----------------------------------------------------------------------------
-- 9. FAVORITES & FOLLOWING
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.favorites (
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    manga_id UUID NOT NULL REFERENCES public.manga(id) ON DELETE CASCADE,
    is_following BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, manga_id)
);

-- ----------------------------------------------------------------------------
-- 10. READING HISTORY (Auto-saved progress)
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.reading_history (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    manga_id UUID NOT NULL REFERENCES public.manga(id) ON DELETE CASCADE,
    chapter_id UUID NOT NULL REFERENCES public.chapters(id) ON DELETE CASCADE,
    last_page INT NOT NULL DEFAULT 1,
    total_pages INT NOT NULL DEFAULT 1,
    progress_percent REAL NOT NULL DEFAULT 0.0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (user_id, manga_id)
);

-- ----------------------------------------------------------------------------
-- 11. RATINGS
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.ratings (
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    manga_id UUID NOT NULL REFERENCES public.manga(id) ON DELETE CASCADE,
    score INT NOT NULL CHECK (score BETWEEN 1 AND 5),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, manga_id)
);

-- ----------------------------------------------------------------------------
-- 12. COMMENTS
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.comments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    manga_id UUID NOT NULL REFERENCES public.manga(id) ON DELETE CASCADE,
    chapter_id UUID REFERENCES public.chapters(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    body TEXT NOT NULL CHECK (char_length(body) BETWEEN 1 AND 2000),
    is_hidden BOOLEAN NOT NULL DEFAULT false,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ----------------------------------------------------------------------------
-- 13. NOTIFICATIONS
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.notifications (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    manga_id UUID REFERENCES public.manga(id) ON DELETE CASCADE,
    chapter_id UUID REFERENCES public.chapters(id) ON DELETE CASCADE,
    title TEXT NOT NULL,
    body TEXT NOT NULL,
    is_read BOOLEAN NOT NULL DEFAULT false,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ----------------------------------------------------------------------------
-- 14. IMPORT JOBS (Operation & Error Log)
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.import_jobs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    source_id UUID REFERENCES public.sources(id) ON DELETE SET NULL,
    status TEXT NOT NULL DEFAULT 'running' CHECK (status IN ('running', 'completed', 'failed', 'partial')),
    items_fetched INT NOT NULL DEFAULT 0,
    items_queued INT NOT NULL DEFAULT 0,
    duplicates_skipped INT NOT NULL DEFAULT 0,
    error_message TEXT,
    started_by UUID REFERENCES auth.users(id) ON DELETE SET NULL,
    started_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    finished_at TIMESTAMPTZ
);

-- ----------------------------------------------------------------------------
-- 15. PENDING CONTENT (Admin Moderation Queue before Publishing)
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.pending_content (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    source_id UUID REFERENCES public.sources(id) ON DELETE SET NULL,
    job_id UUID REFERENCES public.import_jobs(id) ON DELETE SET NULL,
    external_id TEXT NOT NULL,
    content_type TEXT NOT NULL DEFAULT 'manga' CHECK (content_type IN ('manga', 'chapter')),
    title TEXT NOT NULL,
    title_alt TEXT NOT NULL DEFAULT '',
    description TEXT NOT NULL DEFAULT '',
    cover_url TEXT NOT NULL DEFAULT '',
    author TEXT NOT NULL DEFAULT '',
    artist TEXT NOT NULL DEFAULT '',
    origin_country TEXT NOT NULL DEFAULT '',
    original_language TEXT NOT NULL DEFAULT '',
    work_status TEXT NOT NULL DEFAULT 'ongoing',
    status TEXT NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'approved', 'rejected', 'failed')),
    raw_payload JSONB NOT NULL DEFAULT '{}'::jsonb,
    page_urls JSONB NOT NULL DEFAULT '[]'::jsonb,
    categories_text TEXT NOT NULL DEFAULT '',
    license_note TEXT NOT NULL DEFAULT '',
    rejection_reason TEXT,
    reviewed_by UUID REFERENCES auth.users(id) ON DELETE SET NULL,
    reviewed_at TIMESTAMPTZ,
    published_manga_id UUID REFERENCES public.manga(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (source_id, external_id)
);

ALTER TABLE public.pending_content ADD COLUMN IF NOT EXISTS title_alt TEXT NOT NULL DEFAULT '';
ALTER TABLE public.pending_content ADD COLUMN IF NOT EXISTS origin_country TEXT NOT NULL DEFAULT '';
ALTER TABLE public.pending_content ADD COLUMN IF NOT EXISTS original_language TEXT NOT NULL DEFAULT '';
ALTER TABLE public.pending_content ADD COLUMN IF NOT EXISTS work_status TEXT NOT NULL DEFAULT 'ongoing';

-- ----------------------------------------------------------------------------
-- 16. REPORTS (Broken chapters / Missing images / Content issues)
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.reports (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID REFERENCES auth.users(id) ON DELETE SET NULL,
    manga_id UUID REFERENCES public.manga(id) ON DELETE CASCADE,
    chapter_id UUID REFERENCES public.chapters(id) ON DELETE CASCADE,
    report_type TEXT NOT NULL CHECK (report_type IN ('broken_chapter', 'missing_images', 'wrong_info', 'other')),
    description TEXT NOT NULL DEFAULT '',
    status TEXT NOT NULL DEFAULT 'open' CHECK (status IN ('open', 'resolved', 'dismissed')),
    resolved_by UUID REFERENCES auth.users(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    resolved_at TIMESTAMPTZ
);

-- ============================================================================
-- INDEXES
-- ============================================================================
CREATE INDEX IF NOT EXISTS idx_manga_approval_updated ON public.manga(approval_status, updated_at DESC);
CREATE INDEX IF NOT EXISTS idx_manga_views ON public.manga(views_count DESC);
CREATE INDEX IF NOT EXISTS idx_manga_rating ON public.manga(rating_avg DESC);
CREATE INDEX IF NOT EXISTS idx_manga_status ON public.manga(status);
CREATE INDEX IF NOT EXISTS idx_manga_origin_country ON public.manga(origin_country);
CREATE INDEX IF NOT EXISTS idx_manga_content_type ON public.manga(content_type);
CREATE INDEX IF NOT EXISTS idx_manga_title ON public.manga(title);
CREATE INDEX IF NOT EXISTS idx_manga_title_alt ON public.manga(title_alt);
CREATE INDEX IF NOT EXISTS idx_chapters_manga ON public.chapters(manga_id, chapter_number DESC);
CREATE INDEX IF NOT EXISTS idx_chapters_external ON public.chapters(source_id, external_id);
CREATE INDEX IF NOT EXISTS idx_chapter_pages_chapter ON public.chapter_pages(chapter_id, page_number ASC);
CREATE INDEX IF NOT EXISTS idx_favorites_user ON public.favorites(user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_history_user ON public.reading_history(user_id, updated_at DESC);
CREATE INDEX IF NOT EXISTS idx_comments_manga ON public.comments(manga_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_notifications_user ON public.notifications(user_id, is_read, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_pending_status ON public.pending_content(status, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_import_jobs_started ON public.import_jobs(started_at DESC);
CREATE INDEX IF NOT EXISTS idx_reports_status ON public.reports(status, created_at DESC);

-- ============================================================================
-- TRIGGERS
-- ============================================================================
CREATE OR REPLACE FUNCTION public.touch_updated_at()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    NEW.updated_at = now();
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_profiles_updated ON public.profiles;
CREATE TRIGGER trg_profiles_updated BEFORE UPDATE ON public.profiles FOR EACH ROW EXECUTE FUNCTION public.touch_updated_at();

DROP TRIGGER IF EXISTS trg_manga_updated ON public.manga;
CREATE TRIGGER trg_manga_updated BEFORE UPDATE ON public.manga FOR EACH ROW EXECUTE FUNCTION public.touch_updated_at();

DROP TRIGGER IF EXISTS trg_sources_updated ON public.sources;
CREATE TRIGGER trg_sources_updated BEFORE UPDATE ON public.sources FOR EACH ROW EXECUTE FUNCTION public.touch_updated_at();

CREATE OR REPLACE FUNCTION public.handle_new_user()
RETURNS TRIGGER LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
BEGIN
    INSERT INTO public.profiles (id, email, display_name, avatar_url)
    VALUES (
        NEW.id,
        NEW.email,
        COALESCE(
            NULLIF(NEW.raw_user_meta_data->>'full_name', ''),
            NULLIF(NEW.raw_user_meta_data->>'name', ''),
            NULLIF(NEW.raw_user_meta_data->>'display_name', ''),
            split_part(COALESCE(NEW.email, ''), '@', 1)
        ),
        COALESCE(
            NULLIF(NEW.raw_user_meta_data->>'avatar_url', ''),
            NULLIF(NEW.raw_user_meta_data->>'picture', '')
        )
    )
    ON CONFLICT (id) DO NOTHING;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS on_auth_user_created ON auth.users;
CREATE TRIGGER on_auth_user_created AFTER INSERT ON auth.users FOR EACH ROW EXECUTE FUNCTION public.handle_new_user();

CREATE OR REPLACE FUNCTION public.recalc_manga_rating()
RETURNS TRIGGER LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE
    target_manga UUID := COALESCE(NEW.manga_id, OLD.manga_id);
BEGIN
    UPDATE public.manga
    SET rating_avg = COALESCE((SELECT ROUND(AVG(score)::numeric, 2) FROM public.ratings WHERE manga_id = target_manga), 0),
        rating_count = (SELECT COUNT(*) FROM public.ratings WHERE manga_id = target_manga)
    WHERE id = target_manga;
    RETURN NULL;
END;
$$;

DROP TRIGGER IF EXISTS trg_rating_changed ON public.ratings;
CREATE TRIGGER trg_rating_changed AFTER INSERT OR UPDATE OR DELETE ON public.ratings FOR EACH ROW EXECUTE FUNCTION public.recalc_manga_rating();

-- ============================================================================
-- ROW-LEVEL SECURITY (RLS)
-- ============================================================================
ALTER TABLE public.profiles ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.admin_roles ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.categories ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.sources ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.manga ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.manga_categories ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.chapters ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.chapter_pages ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.favorites ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.reading_history ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ratings ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.comments ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.notifications ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.import_jobs ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.pending_content ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.reports ENABLE ROW LEVEL SECURITY;

-- ============================================================================
-- TABLE PRIVILEGES (Required alongside RLS policies to avoid HTTP 401 / 42501)
-- ============================================================================
GRANT USAGE ON SCHEMA public TO anon, authenticated;

-- Public catalog & community read-only privileges (RLS still filters approved/visible rows)
GRANT SELECT ON public.categories, public.manga, public.manga_categories,
    public.chapters, public.chapter_pages, public.ratings, public.comments
    TO anon, authenticated;

-- Authenticated user privileges (strictly restricted per-row by RLS policies below)
GRANT SELECT, INSERT, UPDATE ON public.profiles TO authenticated;
GRANT SELECT ON public.admin_roles TO authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.favorites, public.reading_history,
    public.ratings, public.comments TO authenticated;
GRANT SELECT, UPDATE ON public.notifications TO authenticated;
GRANT SELECT, INSERT ON public.reports TO authenticated;

-- Admin pipeline table privileges (RLS policies still enforce public.is_admin())
GRANT SELECT, INSERT, UPDATE, DELETE ON public.categories, public.manga,
    public.manga_categories, public.chapters, public.chapter_pages,
    public.sources, public.import_jobs, public.pending_content,
    public.notifications, public.reports TO authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.admin_roles TO authenticated;

-- Profiles (Users read, insert, and update ONLY their own profile; admins may read all)
DROP POLICY IF EXISTS "profiles_read_public" ON public.profiles;
DROP POLICY IF EXISTS "profiles_read_own" ON public.profiles;
DROP POLICY IF EXISTS "profiles_update_own" ON public.profiles;
DROP POLICY IF EXISTS "profiles_insert_own" ON public.profiles;
CREATE POLICY "profiles_read_own" ON public.profiles FOR SELECT USING (auth.uid() = id OR public.is_admin());
CREATE POLICY "profiles_update_own" ON public.profiles FOR UPDATE USING (auth.uid() = id) WITH CHECK (auth.uid() = id);
CREATE POLICY "profiles_insert_own" ON public.profiles FOR INSERT WITH CHECK (auth.uid() = id);

-- Admin roles (strictly server-enforced)
CREATE POLICY "admin_roles_read_own_or_admin" ON public.admin_roles FOR SELECT USING (auth.uid() = user_id OR public.is_admin());
CREATE POLICY "admin_roles_manage_super" ON public.admin_roles FOR ALL USING (public.is_super_admin()) WITH CHECK (public.is_super_admin());

-- Categories
DROP POLICY IF EXISTS "categories_read_all" ON public.categories;
DROP POLICY IF EXISTS "categories_admin_write" ON public.categories;
CREATE POLICY "categories_read_all" ON public.categories FOR SELECT USING (true);
CREATE POLICY "categories_admin_write" ON public.categories FOR ALL USING (public.is_admin()) WITH CHECK (public.is_admin());

-- Manga (ALL users — guests & new accounts — see approved content; admins see & manage all)
DROP POLICY IF EXISTS "manga_read_approved_or_admin" ON public.manga;
DROP POLICY IF EXISTS "manga_admin_write" ON public.manga;
CREATE POLICY "manga_read_approved_or_admin" ON public.manga FOR SELECT USING (approval_status = 'approved' OR public.is_admin());
CREATE POLICY "manga_admin_write" ON public.manga FOR ALL USING (public.is_admin()) WITH CHECK (public.is_admin());

-- Manga Categories
DROP POLICY IF EXISTS "manga_categories_read_all" ON public.manga_categories;
DROP POLICY IF EXISTS "manga_categories_admin_write" ON public.manga_categories;
CREATE POLICY "manga_categories_read_all" ON public.manga_categories FOR SELECT USING (true);
CREATE POLICY "manga_categories_admin_write" ON public.manga_categories FOR ALL USING (public.is_admin()) WITH CHECK (public.is_admin());

-- Chapters & Pages (ALL users — guests & new accounts — see approved chapters/pages)
DROP POLICY IF EXISTS "chapters_read_approved_or_admin" ON public.chapters;
DROP POLICY IF EXISTS "chapters_admin_write" ON public.chapters;
CREATE POLICY "chapters_read_approved_or_admin" ON public.chapters FOR SELECT USING (approval_status = 'approved' OR public.is_admin());
CREATE POLICY "chapters_admin_write" ON public.chapters FOR ALL USING (public.is_admin()) WITH CHECK (public.is_admin());

DROP POLICY IF EXISTS "pages_read_approved_or_admin" ON public.chapter_pages;
DROP POLICY IF EXISTS "pages_admin_write" ON public.chapter_pages;
CREATE POLICY "pages_read_approved_or_admin" ON public.chapter_pages FOR SELECT USING (
    EXISTS (
        SELECT 1 FROM public.chapters c
        WHERE c.id = chapter_pages.chapter_id
          AND (c.approval_status = 'approved' OR public.is_admin())
    )
);
CREATE POLICY "pages_admin_write" ON public.chapter_pages FOR ALL USING (public.is_admin()) WITH CHECK (public.is_admin());

-- User-owned tables
CREATE POLICY "favorites_own_all" ON public.favorites FOR ALL USING (auth.uid() = user_id) WITH CHECK (auth.uid() = user_id);
CREATE POLICY "history_own_all" ON public.reading_history FOR ALL USING (auth.uid() = user_id) WITH CHECK (auth.uid() = user_id);
CREATE POLICY "ratings_read_all" ON public.ratings FOR SELECT USING (true);
CREATE POLICY "ratings_own_write" ON public.ratings FOR ALL USING (auth.uid() = user_id) WITH CHECK (auth.uid() = user_id);

-- Comments
CREATE POLICY "comments_read_visible" ON public.comments FOR SELECT USING (NOT is_hidden OR auth.uid() = user_id OR public.is_admin());
CREATE POLICY "comments_insert_auth" ON public.comments FOR INSERT WITH CHECK (auth.uid() = user_id);
CREATE POLICY "comments_update_own_or_admin" ON public.comments FOR UPDATE USING (auth.uid() = user_id OR public.is_admin());
CREATE POLICY "comments_delete_own_or_admin" ON public.comments FOR DELETE USING (auth.uid() = user_id OR public.is_admin());

-- Notifications
CREATE POLICY "notifications_own_read_update" ON public.notifications FOR SELECT USING (auth.uid() = user_id);
CREATE POLICY "notifications_own_update" ON public.notifications FOR UPDATE USING (auth.uid() = user_id) WITH CHECK (auth.uid() = user_id);
CREATE POLICY "notifications_admin_insert" ON public.notifications FOR INSERT WITH CHECK (public.is_admin());

-- Admin-only pipeline tables
CREATE POLICY "sources_admin_only" ON public.sources FOR ALL USING (public.is_admin()) WITH CHECK (public.is_admin());
CREATE POLICY "import_jobs_admin_only" ON public.import_jobs FOR ALL USING (public.is_admin()) WITH CHECK (public.is_admin());
CREATE POLICY "pending_content_admin_only" ON public.pending_content FOR ALL USING (public.is_admin()) WITH CHECK (public.is_admin());

-- Reports
CREATE POLICY "reports_insert_auth" ON public.reports FOR INSERT WITH CHECK (auth.uid() IS NOT NULL AND auth.uid() = user_id);
CREATE POLICY "reports_read_own_or_admin" ON public.reports FOR SELECT USING (auth.uid() = user_id OR public.is_admin());
CREATE POLICY "reports_admin_update" ON public.reports FOR UPDATE USING (public.is_admin()) WITH CHECK (public.is_admin());

-- ============================================================================
-- STORAGE BUCKETS (Images only, max 10MB)
-- ============================================================================
INSERT INTO storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
VALUES
    ('covers', 'covers', true, 10485760, ARRAY['image/jpeg', 'image/png', 'image/webp']),
    ('pages', 'pages', true, 10485760, ARRAY['image/jpeg', 'image/png', 'image/webp']),
    ('avatars', 'avatars', true, 10485760, ARRAY['image/jpeg', 'image/png', 'image/webp'])
ON CONFLICT (id) DO UPDATE SET
    public = EXCLUDED.public,
    file_size_limit = EXCLUDED.file_size_limit,
    allowed_mime_types = EXCLUDED.allowed_mime_types;

DROP POLICY IF EXISTS "covers_public_read" ON storage.objects;
DROP POLICY IF EXISTS "covers_admin_write" ON storage.objects;
DROP POLICY IF EXISTS "pages_public_read" ON storage.objects;
DROP POLICY IF EXISTS "pages_admin_write" ON storage.objects;
DROP POLICY IF EXISTS "avatars_public_read" ON storage.objects;
DROP POLICY IF EXISTS "avatars_auth_write" ON storage.objects;
DROP POLICY IF EXISTS "avatars_auth_update" ON storage.objects;
DROP POLICY IF EXISTS "avatars_auth_delete" ON storage.objects;

CREATE POLICY "covers_public_read" ON storage.objects FOR SELECT USING (bucket_id = 'covers');
CREATE POLICY "covers_admin_write" ON storage.objects FOR INSERT WITH CHECK (bucket_id = 'covers' AND public.is_admin());
CREATE POLICY "pages_public_read" ON storage.objects FOR SELECT USING (bucket_id = 'pages');
CREATE POLICY "pages_admin_write" ON storage.objects FOR INSERT WITH CHECK (bucket_id = 'pages' AND public.is_admin());
CREATE POLICY "avatars_public_read" ON storage.objects FOR SELECT USING (bucket_id = 'avatars');
CREATE POLICY "avatars_auth_write" ON storage.objects FOR INSERT WITH CHECK (
    bucket_id = 'avatars' AND auth.uid() IS NOT NULL AND (storage.foldername(name))[1] = auth.uid()::text
);
CREATE POLICY "avatars_auth_update" ON storage.objects FOR UPDATE USING (
    bucket_id = 'avatars' AND auth.uid() IS NOT NULL AND (storage.foldername(name))[1] = auth.uid()::text
) WITH CHECK (
    bucket_id = 'avatars' AND auth.uid() IS NOT NULL AND (storage.foldername(name))[1] = auth.uid()::text
);
CREATE POLICY "avatars_auth_delete" ON storage.objects FOR DELETE USING (
    bucket_id = 'avatars' AND auth.uid() IS NOT NULL AND (storage.foldername(name))[1] = auth.uid()::text
);

-- ============================================================================
-- DEVELOPER / SUPER ADMIN GRANT (Run after jzhsbbsbskz@gmail.com signs in once)
-- ============================================================================
INSERT INTO public.admin_roles (user_id, role)
SELECT id, 'super_admin'
FROM auth.users
WHERE lower(email) = 'jzhsbbsbskz@gmail.com'
ON CONFLICT (user_id) DO UPDATE SET role = 'super_admin';

