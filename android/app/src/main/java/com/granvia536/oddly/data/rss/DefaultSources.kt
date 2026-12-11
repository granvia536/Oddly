package com.granvia536.oddly.data.rss

import com.granvia536.oddly.data.db.FeedSourceEntity

object DefaultSources {
    val all: List<FeedSourceEntity> = listOf(
        FeedSourceEntity(
            id = "bbc_science",
            name = "BBC Science & Environment",
            publisher = "BBC",
            feedUrl = "https://feeds.bbci.co.uk/news/science_and_environment/rss.xml",
            language = "en",
            categoryHint = "Science & Nature",
            enabled = true
        ),
        FeedSourceEntity(
            id = "bbc_entertainment",
            name = "BBC Entertainment & Arts",
            publisher = "BBC",
            feedUrl = "https://feeds.bbci.co.uk/news/entertainment_and_arts/rss.xml",
            language = "en",
            categoryHint = "Culture & Arts",
            enabled = true
        ),
        FeedSourceEntity(
            id = "guardian_science",
            name = "The Guardian — Science",
            publisher = "The Guardian",
            feedUrl = "https://www.theguardian.com/science/rss",
            language = "en",
            categoryHint = "Science & Discovery",
            enabled = true
        ),
        FeedSourceEntity(
            id = "guardian_life",
            name = "The Guardian — Life & Style",
            publisher = "The Guardian",
            feedUrl = "https://www.theguardian.com/lifeandstyle/rss",
            language = "en",
            categoryHint = "Quirky & Human",
            enabled = true
        ),
        FeedSourceEntity(
            id = "guardian_travel",
            name = "The Guardian — Travel",
            publisher = "The Guardian",
            feedUrl = "https://www.theguardian.com/travel/rss",
            language = "en",
            categoryHint = "Unusual Places",
            enabled = true
        ),
        FeedSourceEntity(
            id = "guardian_culture",
            name = "The Guardian — Culture",
            publisher = "The Guardian",
            feedUrl = "https://www.theguardian.com/culture/rss",
            language = "en",
            categoryHint = "Culture & Architecture",
            enabled = true
        ),
        FeedSourceEntity(
            id = "smithsonian_latest",
            name = "Smithsonian Magazine",
            publisher = "Smithsonian",
            feedUrl = "https://www.smithsonianmag.com/rss/latest_articles/",
            language = "en",
            categoryHint = "History, Archaeology & Wonder",
            enabled = true
        ),
        FeedSourceEntity(
            id = "elpais_ciencia",
            name = "EL PAÍS — Ciencia",
            publisher = "El País",
            feedUrl = "https://feeds.elpais.com/mrss-s/pages/ep/site/elpais.com/section/ciencia/portada",
            language = "es",
            categoryHint = "Ciencia y Descubrimientos",
            enabled = true
        ),
        FeedSourceEntity(
            id = "elpais_cultura",
            name = "EL PAÍS — Cultura",
            publisher = "El País",
            feedUrl = "https://feeds.elpais.com/mrss-s/pages/ep/site/elpais.com/section/cultura/portada",
            language = "es",
            categoryHint = "Cultura e Historia",
            enabled = true
        ),
        FeedSourceEntity(
            id = "elpais_english",
            name = "EL PAÍS — English Edition",
            publisher = "El País",
            feedUrl = "https://feeds.elpais.com/mrss-s/pages/ep/site/english.elpais.com/portada",
            language = "en",
            categoryHint = "Culture & Features",
            enabled = true
        ),
        FeedSourceEntity(
            id = "npr_science",
            name = "NPR — Science",
            publisher = "NPR",
            feedUrl = "https://feeds.npr.org/1007/rss.xml",
            language = "en",
            categoryHint = "Science & Space",
            enabled = true
        ),
        FeedSourceEntity(
            id = "npr_arts",
            name = "NPR — Arts & Life",
            publisher = "NPR",
            feedUrl = "https://feeds.npr.org/1008/rss.xml",
            language = "en",
            categoryHint = "Food, Culture & Stories",
            enabled = true
        ),
        FeedSourceEntity(
            id = "atlas_obscura",
            name = "Atlas Obscura",
            publisher = "Atlas Obscura",
            feedUrl = "https://www.atlasobscura.com/feeds/latest",
            language = "en",
            categoryHint = "Unusual Places & Food",
            enabled = true
        ),
        FeedSourceEntity(
            id = "quanta_magazine",
            name = "Quanta Magazine",
            publisher = "Quanta Magazine",
            feedUrl = "https://api.quantamagazine.org/feed/",
            language = "en",
            categoryHint = "Deep Science & Math",
            enabled = true
        ),
        FeedSourceEntity(
            id = "livescience",
            name = "Live Science",
            publisher = "Live Science",
            feedUrl = "https://www.livescience.com/feeds.xml",
            language = "en",
            categoryHint = "Archaeology, Animals & Space",
            enabled = true
        )
    )
}
