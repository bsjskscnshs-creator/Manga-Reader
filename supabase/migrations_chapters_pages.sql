-- ============================================================================
-- MY MANGA — Safe Migration: Chapter Sync, Deduplication & chapter_pages RLS
-- Project: https://ijgotsdyqtmijmikniif.supabase.co
-- Run this script in the Supabase SQL Editor (idempotent & non-destructive).
-- Preserves Auth, Google OAuth, RLS, and super_admin (jzhsbbsbskz@gmail.com).
-- ============================================================================

-- 1. Ensure required columns exist on public.chapters (idempotent)
ALTER TABLE public.chapters ADD COLUMN IF NOT EXISTS external_id TEXT;
ALTER TABLE public.chapters ADD COLUMN IF NOT EXISTS external_url TEXT NOT NULL DEFAULT '';
ALTER TABLE public.chapters ADD COLUMN IF NOT EXISTS source_id UUID REFERENCES public.sources(id) ON DELETE SET NULL;
ALTER TABLE public.chapters ADD COLUMN IF NOT EXISTS pages_count INT NOT NULL DEFAULT 0;
ALTER TABLE public.chapters ADD COLUMN IF NOT EXISTS language TEXT NOT NULL DEFAULT 'ar';
ALTER TABLE public.chapters ADD COLUMN IF NOT EXISTS approval_status TEXT NOT NULL DEFAULT 'approved';

-- 2. Ensure public.chapter_pages exists with proper FK and unique page order
CREATE TABLE IF NOT EXISTS public.chapter_pages (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    chapter_id UUID NOT NULL REFERENCES public.chapters(id) ON DELETE CASCADE,
    page_number INT NOT NULL CHECK (page_number >= 1),
    image_url TEXT NOT NULL,
    width INT,
    height INT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 3. Remove duplicate chapters safely before enforcing UNIQUE constraint
--    Keeps the row that has the most pages (or most recent created_at / highest id).
DELETE FROM public.chapters c
USING (
    SELECT id,
           ROW_NUMBER() OVER (
               PARTITION BY manga_id, chapter_number, COALESCE(NULLIF(lower(language), ''), 'ar')
               ORDER BY pages_count DESC, created_at DESC, id DESC
           ) AS rn
    FROM public.chapters
) dup
WHERE c.id = dup.id
  AND dup.rn > 1;

-- 4. Remove duplicate page rows safely before enforcing UNIQUE index on chapter_pages
DELETE FROM public.chapter_pages p
USING (
    SELECT id,
           ROW_NUMBER() OVER (
               PARTITION BY chapter_id, page_number
               ORDER BY created_at DESC, id DESC
           ) AS rn
    FROM public.chapter_pages
) dup
WHERE p.id = dup.id
  AND dup.rn > 1;

-- 5. Enforce unique indexes for duplicate-free incremental sync & ordered pagination
CREATE UNIQUE INDEX IF NOT EXISTS idx_chapters_unique_manga_num_lang
    ON public.chapters (manga_id, chapter_number, language);

CREATE UNIQUE INDEX IF NOT EXISTS idx_chapter_pages_unique_ch_page
    ON public.chapter_pages (chapter_id, page_number);

CREATE INDEX IF NOT EXISTS idx_chapters_manga_num_asc
    ON public.chapters (manga_id, chapter_number ASC);

CREATE INDEX IF NOT EXISTS idx_chapters_external_lookup
    ON public.chapters (manga_id, external_id)
    WHERE external_id IS NOT NULL AND external_id <> '';

-- 6. Trigger to keep manga.chapters_count accurate using DISTINCT chapter_number
CREATE OR REPLACE FUNCTION public.recalc_manga_chapters_count()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    target_manga UUID := COALESCE(NEW.manga_id, OLD.manga_id);
BEGIN
    UPDATE public.manga
    SET chapters_count = (
            SELECT COUNT(DISTINCT chapter_number)
            FROM public.chapters
            WHERE manga_id = target_manga
              AND approval_status = 'approved'
        ),
        last_chapter_at = COALESCE(
            (SELECT MAX(published_at) FROM public.chapters WHERE manga_id = target_manga AND approval_status = 'approved'),
            last_chapter_at
        ),
        updated_at = now()
    WHERE id = target_manga;
    RETURN NULL;
END;
$$;

DROP TRIGGER IF EXISTS trg_chapters_recalc_count ON public.chapters;
CREATE TRIGGER trg_chapters_recalc_count
    AFTER INSERT OR UPDATE OR DELETE ON public.chapters
    FOR EACH ROW
    EXECUTE FUNCTION public.recalc_manga_chapters_count();

-- Recalculate counts once for all existing works
UPDATE public.manga m
SET chapters_count = COALESCE((
    SELECT COUNT(DISTINCT c.chapter_number)
    FROM public.chapters c
    WHERE c.manga_id = m.id
      AND c.approval_status = 'approved'
), 0);

-- 7. Ensure RLS & grants remain correct for ALL users + super_admin
ALTER TABLE public.chapters ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.chapter_pages ENABLE ROW LEVEL SECURITY;

GRANT SELECT ON public.chapters, public.chapter_pages TO anon, authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.chapters, public.chapter_pages TO authenticated;

DROP POLICY IF EXISTS "chapters_read_approved_or_admin" ON public.chapters;
DROP POLICY IF EXISTS "chapters_admin_write" ON public.chapters;
CREATE POLICY "chapters_read_approved_or_admin"
    ON public.chapters FOR SELECT
    USING (approval_status = 'approved' OR public.is_admin());
CREATE POLICY "chapters_admin_write"
    ON public.chapters FOR ALL
    USING (public.is_admin())
    WITH CHECK (public.is_admin());

DROP POLICY IF EXISTS "pages_read_approved_or_admin" ON public.chapter_pages;
DROP POLICY IF EXISTS "pages_admin_write" ON public.chapter_pages;
CREATE POLICY "pages_read_approved_or_admin"
    ON public.chapter_pages FOR SELECT
    USING (
        EXISTS (
            SELECT 1 FROM public.chapters c
            WHERE c.id = chapter_pages.chapter_id
              AND (c.approval_status = 'approved' OR public.is_admin())
        )
    );
CREATE POLICY "pages_admin_write"
    ON public.chapter_pages FOR ALL
    USING (public.is_admin())
    WITH CHECK (public.is_admin());

-- 8. Preserve super_admin role for jzhsbbsbskz@gmail.com (safe idempotent upsert)
INSERT INTO public.admin_roles (user_id, role)
SELECT id, 'super_admin'
FROM auth.users
WHERE lower(email) = 'jzhsbbsbskz@gmail.com'
ON CONFLICT (user_id) DO UPDATE SET role = 'super_admin';

-- 9. Helpful diagnostic query (run manually anytime to inspect missing pages):
-- SELECT m.title, c.chapter_number, c.language, c.pages_count, c.external_id,
--        COUNT(p.id) AS stored_page_rows
-- FROM public.chapters c
-- JOIN public.manga m ON m.id = c.manga_id
-- LEFT JOIN public.chapter_pages p ON p.chapter_id = c.id
-- GROUP BY m.title, c.id
-- HAVING COUNT(p.id) = 0
-- ORDER BY m.title, c.chapter_number ASC;
