package com.example.data.importer

data class SourceDescriptor(
    val id: String,
    val name: String,
    val baseUrl: String,
    val languages: Set<String>,
    val enabledByDefault: Boolean = false
)

object SourceRegistry {
    val all: List<SourceDescriptor> = listOf(
        SourceDescriptor("mangadex", "MangaDex", "https://mangadex.org/", setOf("ar", "en"), true),
        SourceDescriptor("comick", "Comick", "https://comick.io/", setOf("en")),
        SourceDescriptor("mangaplus", "MANGA Plus", "https://mangaplus.shueisha.co.jp/", setOf("en")),
        SourceDescriptor("viz", "VIZ", "https://www.viz.com/", setOf("en")),
        SourceDescriptor("webtoons", "WEBTOON", "https://www.webtoons.com/", setOf("en")),
        SourceDescriptor("tapas", "Tapas", "https://tapas.io/", setOf("en")),
        SourceDescriptor("tappytoon", "Tappytoon", "https://www.tappytoon.com/", setOf("en")),
        SourceDescriptor("lezhin", "Lezhin", "https://www.lezhinus.com/", setOf("en")),
        SourceDescriptor("manta", "Manta", "https://manta.net/", setOf("en")),
        SourceDescriptor("pocketcomics", "Pocket Comics", "https://www.pocketcomics.com/", setOf("en")),
        SourceDescriptor("inkr", "INKR", "https://inkr.com/", setOf("en")),
        SourceDescriptor("azuki", "Azuki", "https://www.azuki.co/", setOf("en")),
        SourceDescriptor("bookwalker", "BOOK☆WALKER", "https://global.bookwalker.jp/", setOf("en")),
        SourceDescriptor("mangaup", "Manga UP!", "https://global.manga-up.com/", setOf("en")),
        SourceDescriptor("kmanga", "K Manga", "https://kmanga.kodansha.com/", setOf("en")),
        SourceDescriptor("piccoma", "Piccoma", "https://piccoma.com/", setOf("ja")),
        SourceDescriptor("kakaopage", "KakaoPage", "https://page.kakao.com/", setOf("ko")),
        SourceDescriptor("naverseries", "Naver Series", "https://series.naver.com/", setOf("ko")),
        SourceDescriptor("toomics", "Toomics", "https://toomics.com/", setOf("en")),
        SourceDescriptor("mangaplaza", "MangaPlaza", "https://mangaplaza.com/", setOf("en"))
    )

    fun enabledByDefault(): List<SourceDescriptor> = all.filter { it.enabledByDefault }
}
