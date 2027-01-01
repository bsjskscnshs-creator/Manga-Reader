-- ============================================================================
-- MY MANGA — Admin Delete RLS Policies & ON DELETE CASCADE Constraints
-- Project: https://ijgotsdyqtmijmikniif.supabase.co
-- Safe & idempotent: run in Supabase SQL Editor.
-- Preserves Auth, Google OAuth, public read RLS, and super_admin (jzhsbbsbskz@gmail.com).
-- ============================================================================

-- ----------------------------------------------------------------------------
-- 1. Ensure is_admin() exists and recognizes super_admin / admin roles
-- ----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.is_admin()
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
  SELECT EXISTS (
    SELECT 1
    FROM public.admin_roles ar
    WHERE ar.user_id = auth.uid()
      AND ar.role IN ('admin', 'super_admin')
  );
$$;

-- ----------------------------------------------------------------------------
-- 2. Enforce ON DELETE CASCADE on chapters -> manga and chapter_pages -> chapters
--    so deleting a manga cleanly removes all dependent chapters and pages.
-- ----------------------------------------------------------------------------
DO $$
DECLARE
  fk_name text;
BEGIN
  -- chapters.manga_id -> manga.id (ON DELETE CASCADE)
  FOR fk_name IN
    SELECT tc.constraint_name
    FROM information_schema.table_constraints tc
    JOIN information_schema.key_column_usage kcu
      ON tc.constraint_name = kcu.constraint_name
     AND tc.table_schema = kcu.table_schema
    WHERE tc.table_schema = 'public'
      AND tc.table_name = 'chapters'
      AND tc.constraint_type = 'FOREIGN KEY'
      AND kcu.column_name = 'manga_id'
  LOOP
    EXECUTE format('ALTER TABLE public.chapters DROP CONSTRAINT IF EXISTS %I', fk_name);
  END LOOP;

  ALTER TABLE public.chapters
    ADD CONSTRAINT fk_chapters_manga_cascade
    FOREIGN KEY (manga_id) REFERENCES public.manga(id) ON DELETE CASCADE;

  -- chapter_pages.chapter_id -> chapters.id (ON DELETE CASCADE)
  FOR fk_name IN
    SELECT tc.constraint_name
    FROM information_schema.table_constraints tc
    JOIN information_schema.key_column_usage kcu
      ON tc.constraint_name = kcu.constraint_name
     AND tc.table_schema = kcu.table_schema
    WHERE tc.table_schema = 'public'
      AND tc.table_name = 'chapter_pages'
      AND tc.constraint_type = 'FOREIGN KEY'
      AND kcu.column_name = 'chapter_id'
  LOOP
    EXECUTE format('ALTER TABLE public.chapter_pages DROP CONSTRAINT IF EXISTS %I', fk_name);
  END LOOP;

  ALTER TABLE public.chapter_pages
    ADD CONSTRAINT fk_chapter_pages_chapter_cascade
    FOREIGN KEY (chapter_id) REFERENCES public.chapters(id) ON DELETE CASCADE;
EXCEPTION
  WHEN others THEN
    RAISE NOTICE 'Cascade constraint check notice: %', SQLERRM;
END $$;

-- ----------------------------------------------------------------------------
-- 3. Strict Admin-Only DELETE RLS Policies (regular users cannot delete)
-- ----------------------------------------------------------------------------
ALTER TABLE public.manga ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.chapters ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.chapter_pages ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "Admins can delete manga" ON public.manga;
CREATE POLICY "Admins can delete manga"
  ON public.manga
  FOR DELETE
  TO authenticated
  USING (public.is_admin());

DROP POLICY IF EXISTS "Admins can delete chapters" ON public.chapters;
CREATE POLICY "Admins can delete chapters"
  ON public.chapters
  FOR DELETE
  TO authenticated
  USING (public.is_admin());

DROP POLICY IF EXISTS "Admins can delete chapter pages" ON public.chapter_pages;
CREATE POLICY "Admins can delete chapter pages"
  ON public.chapter_pages
  FOR DELETE
  TO authenticated
  USING (public.is_admin());

-- Optional cascade on favorites / reading_history referencing manga (if present)
DO $$
DECLARE
  fk_name text;
BEGIN
  IF EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema = 'public' AND table_name = 'favorites') THEN
    FOR fk_name IN
      SELECT tc.constraint_name
      FROM information_schema.table_constraints tc
      JOIN information_schema.key_column_usage kcu
        ON tc.constraint_name = kcu.constraint_name AND tc.table_schema = kcu.table_schema
      WHERE tc.table_schema = 'public' AND tc.table_name = 'favorites'
        AND tc.constraint_type = 'FOREIGN KEY' AND kcu.column_name = 'manga_id'
    LOOP
      EXECUTE format('ALTER TABLE public.favorites DROP CONSTRAINT IF EXISTS %I', fk_name);
    END LOOP;
    ALTER TABLE public.favorites
      ADD CONSTRAINT fk_favorites_manga_cascade
      FOREIGN KEY (manga_id) REFERENCES public.manga(id) ON DELETE CASCADE;
  END IF;

  IF EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema = 'public' AND table_name = 'reading_history') THEN
    FOR fk_name IN
      SELECT tc.constraint_name
      FROM information_schema.table_constraints tc
      JOIN information_schema.key_column_usage kcu
        ON tc.constraint_name = kcu.constraint_name AND tc.table_schema = kcu.table_schema
      WHERE tc.table_schema = 'public' AND tc.table_name = 'reading_history'
        AND tc.constraint_type = 'FOREIGN KEY' AND kcu.column_name = 'manga_id'
    LOOP
      EXECUTE format('ALTER TABLE public.reading_history DROP CONSTRAINT IF EXISTS %I', fk_name);
    END LOOP;
    ALTER TABLE public.reading_history
      ADD CONSTRAINT fk_reading_history_manga_cascade
      FOREIGN KEY (manga_id) REFERENCES public.manga(id) ON DELETE CASCADE;
  END IF;
EXCEPTION
  WHEN others THEN
    RAISE NOTICE 'User-table cascade check notice: %', SQLERRM;
END $$;

-- ----------------------------------------------------------------------------
-- 4. Preserve super_admin role for jzhsbbsbskz@gmail.com (idempotent)
-- ----------------------------------------------------------------------------
INSERT INTO public.admin_roles (user_id, role)
SELECT id, 'super_admin'
FROM auth.users
WHERE lower(email) = 'jzhsbbsbskz@gmail.com'
ON CONFLICT (user_id) DO UPDATE SET role = 'super_admin';

-- ----------------------------------------------------------------------------
-- 5. Verification Queries (read-only)
-- ----------------------------------------------------------------------------
-- SELECT u.email, ar.role FROM public.admin_roles ar JOIN auth.users u ON u.id = ar.user_id WHERE lower(u.email) = 'jzhsbbsbskz@gmail.com';
-- SELECT tablename, policyname, cmd FROM pg_policies WHERE schemaname = 'public' AND cmd = 'DELETE' ORDER BY tablename;
-- SELECT tc.table_name, tc.constraint_name, rc.delete_rule
-- FROM information_schema.table_constraints tc
-- JOIN information_schema.referential_constraints rc ON tc.constraint_name = rc.constraint_name
-- WHERE tc.table_schema = 'public' AND tc.table_name IN ('chapters', 'chapter_pages', 'favorites', 'reading_history');
