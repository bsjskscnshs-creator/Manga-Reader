// ============================================================================
// MY MANGA — Supabase Edge Function: sync-new-chapters
// Periodically (or manually) checks MangaDex for NEW chapters across works
// with a valid external_id, deduplicating by (manga_id, chapter_number, language).
// Never modifies admin_roles, Auth, or RLS policies.
//
// Deploy:
//   supabase functions deploy sync-new-chapters --no-verify-jwt=false
// Schedule (pg_cron / Supabase Cron) or invoke manually as authenticated admin.
// Required Secrets (Server-Side Only):
//   SUPABASE_URL, SUPABASE_SERVICE_ROLE_KEY
// ============================================================================

import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

const MANGADEX_API = "https://api.mangadex.org";
const USER_AGENT = "MY-MANGA-SyncFunction/1.0";
const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

interface FeedChapter {
  id: string;
  attributes?: {
    chapter?: string | null;
    title?: string | null;
    translatedLanguage?: string | null;
    pages?: number | null;
    externalUrl?: string | null;
    publishAt?: string | null;
    readableAt?: string | null;
  };
}

function parseChapterNumber(raw?: string | null): number {
  if (!raw) return 0;
  const cleaned = raw.trim().replace(",", ".");
  const parsed = Number.parseFloat(cleaned);
  return Number.isFinite(parsed) && parsed >= 0 ? parsed : 0;
}

async function fetchAllMangaDexChapters(
  mangaExternalId: string,
  languages: string[],
  maxChapters = 5000
): Promise<{ chapters: FeedChapter[]; externalOnlySkipped: number; total: number }> {
  const pageSize = 100;
  const maxPages = Math.ceil(maxChapters / pageSize);
  const collected: FeedChapter[] = [];
  let offset = 0;
  let totalRemote = 0;
  let externalOnlySkipped = 0;

  for (let page = 0; page < maxPages; page++) {
    const url = new URL(`${MANGADEX_API}/manga/${mangaExternalId}/feed`);
    url.searchParams.set("limit", String(pageSize));
    url.searchParams.set("offset", String(offset));
    url.searchParams.set("order[chapter]", "asc");
    url.searchParams.set("includeEmptyPages", "0");
    url.searchParams.set("includeExternalUrl", "0");
    url.searchParams.append("contentRating[]", "safe");
    url.searchParams.append("contentRating[]", "suggestive");
    for (const lang of languages) {
      url.searchParams.append("translatedLanguage[]", lang);
    }

    let resp = await fetch(url.toString(), {
      headers: { "User-Agent": USER_AGENT, Accept: "application/json" },
    });
    let retries = 0;
    while ((resp.status === 429 || resp.status >= 500) && retries < 2) {
      retries++;
      await new Promise((r) => setTimeout(r, retries === 1 ? 800 : 1800));
      resp = await fetch(url.toString(), {
        headers: { "User-Agent": USER_AGENT, Accept: "application/json" },
      });
    }
    if (!resp.ok) {
      throw new Error(`MangaDex HTTP ${resp.status} for ${mangaExternalId} offset=${offset}`);
    }

    const body = await resp.json();
    const data: FeedChapter[] = Array.isArray(body?.data) ? body.data : [];
    const total = typeof body?.total === "number" ? body.total : 0;
    if (total > 0) totalRemote = total;

    for (const ch of data) {
      const extUrl = ch.attributes?.externalUrl?.trim() ?? "";
      const pages = ch.attributes?.pages ?? 0;
      if (extUrl.length > 0) {
        externalOnlySkipped++;
        continue;
      }
      if (pages > 0 && ch.id) {
        collected.push(ch);
      }
    }

    offset += pageSize;
    if (data.length === 0) break;
    if (totalRemote > 0 && offset >= totalRemote) break;
    if (totalRemote === 0 && data.length < pageSize) break;
    await new Promise((r) => setTimeout(r, 250));
  }

  return { chapters: collected, externalOnlySkipped, total: totalRemote };
}

Deno.serve(async (req: Request) => {
  try {
    const supabaseUrl = Deno.env.get("SUPABASE_URL") ?? "";
    const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
    if (!supabaseUrl || !serviceRoleKey) {
      return new Response(
        JSON.stringify({ error: "Missing SUPABASE_URL or SUPABASE_SERVICE_ROLE_KEY" }),
        { status: 500, headers: { "Content-Type": "application/json" } }
      );
    }

    const supabase = createClient(supabaseUrl, serviceRoleKey, {
      auth: { persistSession: false },
    });

    // Optional JSON body: { arabicOnly?: boolean, allowEnglishFallback?: boolean, backfill?: boolean, mangaId?: string }
    const body = await req.json().catch(() => ({}));
    const arabicOnly = body?.arabicOnly === true;
    const backfill = body?.backfill === true;
    const allowEnglishFallback = body?.allowEnglishFallback !== false;
    const singleMangaId = typeof body?.mangaId === "string" ? body.mangaId.trim() : "";

    let mangaQuery = supabase
      .from("manga")
      .select("id, title, external_id, license_note")
      .eq("approval_status", "approved")
      .not("external_id", "is", null);

    if (singleMangaId && UUID_RE.test(singleMangaId)) {
      mangaQuery = mangaQuery.eq("id", singleMangaId);
    }

    const { data: works, error: worksErr } = await mangaQuery;
    if (worksErr) {
      return new Response(JSON.stringify({ error: worksErr.message }), {
        status: 500,
        headers: { "Content-Type": "application/json" },
      });
    }

    const report = {
      mangaChecked: 0,
      chaptersInserted: 0,
      duplicatesSkipped: 0,
      externalOnlySkipped: 0,
      errors: [] as string[],
    };

    for (const work of works ?? []) {
      const extId = String(work.external_id ?? "").trim();
      if (!UUID_RE.test(extId)) continue;
      report.mangaChecked++;

      try {
        // Load existing chapter keys for strict duplicate-free sync
        const { data: existingRows, error: exErr } = await supabase
          .from("chapters")
          .select("chapter_number, language, external_id")
          .eq("manga_id", work.id);
        if (exErr) throw new Error(exErr.message);

        const existingKeys = new Set<string>();
        const existingExtIds = new Set<string>();
        for (const r of existingRows ?? []) {
          const numKey = Math.round(Number(r.chapter_number ?? 0) * 100);
          const lang = String(r.language ?? "ar").trim().toLowerCase() || "ar";
          existingKeys.add(`${numKey}_${lang}`);
          if (r.external_id) existingExtIds.add(String(r.external_id));
        }

        let feed: { chapters: FeedChapter[]; externalOnlySkipped: number };
        if (backfill) {
          // Fetch BOTH languages completely (offset=0..total) so partial Arabic (e.g. Ch. 118+)
          // still backfills chapters 1..117 and all gaps from English.
          const arFeed = await fetchAllMangaDexChapters(extId, ["ar"], 5000);
          const enFeed = await fetchAllMangaDexChapters(extId, ["en"], 5000);
          feed = {
            chapters: [...arFeed.chapters, ...enFeed.chapters],
            externalOnlySkipped: arFeed.externalOnlySkipped + enFeed.externalOnlySkipped,
          };
        } else {
          const primaryLangs = arabicOnly ? ["ar"] : ["ar", "en"];
          feed = await fetchAllMangaDexChapters(extId, primaryLangs, 5000);
          if (arabicOnly && allowEnglishFallback && feed.chapters.length === 0) {
            feed = await fetchAllMangaDexChapters(extId, ["en"], 5000);
          }
        }
        report.externalOnlySkipped += feed.externalOnlySkipped;

        // Deduplicate fetched feed by (chapterNumber, language), keeping release with most pages
        const bestByKey = new Map<string, FeedChapter>();
        for (const ch of feed.chapters) {
          const num = parseChapterNumber(ch.attributes?.chapter);
          const lang = (ch.attributes?.translatedLanguage ?? "en").trim().toLowerCase();
          const key = `${Math.round(num * 100)}_${lang}`;
          const prev = bestByKey.get(key);
          const pages = ch.attributes?.pages ?? 0;
          const prevPages = prev?.attributes?.pages ?? -1;
          if (!prev || pages > prevPages) {
            bestByKey.set(key, ch);
          }
        }

        const toInsert: Record<string, unknown>[] = [];
        for (const [key, ch] of bestByKey.entries()) {
          if (existingKeys.has(key) || existingExtIds.has(ch.id)) {
            report.duplicatesSkipped++;
            continue;
          }
          const num = parseChapterNumber(ch.attributes?.chapter);
          const lang = (ch.attributes?.translatedLanguage ?? "en").trim().toLowerCase();
          toInsert.push({
            id: ch.id,
            manga_id: work.id,
            chapter_number: num,
            title: (ch.attributes?.title ?? "").trim(),
            language: lang,
            pages_count: ch.attributes?.pages ?? 0,
            approval_status: "approved",
            external_id: ch.id,
            external_url: "",
            published_at: ch.attributes?.publishAt ?? ch.attributes?.readableAt ?? new Date().toISOString(),
          });
        }

        for (let i = 0; i < toInsert.length; i += 100) {
          const chunk = toInsert.slice(i, i + 100);
          const { error: insErr } = await supabase
            .from("chapters")
            .upsert(chunk, {
              onConflict: "manga_id,chapter_number,language",
              ignoreDuplicates: true,
            });
          if (insErr) throw new Error(insErr.message);
          report.chaptersInserted += chunk.length;
        }
      } catch (err) {
        const msg = err instanceof Error ? err.message : String(err);
        report.errors.push(`${work.title}: ${msg}`);
      }
    }

    return new Response(JSON.stringify(report), {
      status: 200,
      headers: { "Content-Type": "application/json" },
    });
  } catch (err) {
    const msg = err instanceof Error ? err.message : String(err);
    return new Response(JSON.stringify({ error: msg }), {
      status: 500,
      headers: { "Content-Type": "application/json" },
    });
  }
});
