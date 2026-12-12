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
            enabled = false
        ),
        FeedSourceEntity(
            id = "bbc_entertainment",
            name = "BBC Entertainment & Arts",
            publisher = "BBC",
            feedUrl = "https://feeds.bbci.co.uk/news/entertainment_and_arts/rss.xml",
            language = "en",
            categoryHint = "Culture & Arts",
            enabled = false
        ),
        FeedSourceEntity(
            id = "guardian_science",
            name = "The Guardian — Science",
            publisher = "The Guardian",
            feedUrl = "https://www.theguardian.com/science/rss",
            language = "en",
            categoryHint = "Science & Discovery",
            enabled = false
        ),
        FeedSourceEntity(
            id = "guardian_life",
            name = "The Guardian — Life & Style",
            publisher = "The Guardian",
            feedUrl = "https://www.theguardian.com/lifeandstyle/rss",
            language = "en",
            categoryHint = "Quirky & Human",
            enabled = false
        ),
        FeedSourceEntity(
            id = "guardian_travel",
            name = "The Guardian — Travel",
            publisher = "The Guardian",
            feedUrl = "https://www.theguardian.com/travel/rss",
            language = "en",
            categoryHint = "Unusual Places",
            enabled = false
        ),
        FeedSourceEntity(
            id = "guardian_culture",
            name = "The Guardian — Culture",
            publisher = "The Guardian",
            feedUrl = "https://www.theguardian.com/culture/rss",
            language = "en",
            categoryHint = "Culture & Architecture",
            enabled = false
        ),
        FeedSourceEntity(
            id = "smithsonian_latest",
            name = "Smithsonian Magazine",
            publisher = "Smithsonian",
            feedUrl = "https://www.smithsonianmag.com/rss/latest_articles/",
            language = "en",
            categoryHint = "History, Archaeology & Wonder",
            enabled = false
        ),
        FeedSourceEntity(
            id = "elpais_ciencia",
            name = "EL PAÍS — Ciencia",
            publisher = "El País",
            feedUrl = "https://feeds.elpais.com/mrss-s/pages/ep/site/elpais.com/section/ciencia/portada",
            language = "es",
            categoryHint = "Ciencia y Descubrimientos",
            enabled = false
        ),
        FeedSourceEntity(
            id = "elpais_cultura",
            name = "EL PAÍS — Cultura",
            publisher = "El País",
            feedUrl = "https://feeds.elpais.com/mrss-s/pages/ep/site/elpais.com/section/cultura/portada",
            language = "es",
            categoryHint = "Cultura e Historia",
            enabled = false
        ),
        FeedSourceEntity(
            id = "elpais_english",
            name = "EL PAÍS — English Edition",
            publisher = "El País",
            feedUrl = "https://feeds.elpais.com/mrss-s/pages/ep/site/english.elpais.com/portada",
            language = "en",
            categoryHint = "Culture & Features",
            enabled = false
        ),
        FeedSourceEntity(
            id = "npr_science",
            name = "NPR — Science",
            publisher = "NPR",
            feedUrl = "https://feeds.npr.org/1007/rss.xml",
            language = "en",
            categoryHint = "Science & Space",
            enabled = false
        ),
        FeedSourceEntity(
            id = "npr_arts",
            name = "NPR — Arts & Life",
            publisher = "NPR",
            feedUrl = "https://feeds.npr.org/1008/rss.xml",
            language = "en",
            categoryHint = "Food, Culture & Stories",
            enabled = false
        ),
        FeedSourceEntity(
            id = "atlas_obscura",
            name = "Atlas Obscura",
            publisher = "Atlas Obscura",
            feedUrl = "https://www.atlasobscura.com/feeds/latest",
            language = "en",
            categoryHint = "Unusual Places & Food",
            enabled = false
        ),
        FeedSourceEntity(
            id = "quanta_magazine",
            name = "Quanta Magazine",
            publisher = "Quanta Magazine",
            feedUrl = "https://api.quantamagazine.org/feed/",
            language = "en",
            categoryHint = "Deep Science & Math",
            enabled = false
        ),
        FeedSourceEntity(
            id = "livescience",
            name = "Live Science",
            publisher = "Live Science",
            feedUrl = "https://www.livescience.com/feeds.xml",
            language = "en",
            categoryHint = "Archaeology, Animals & Space",
            enabled = false
        ),
        FeedSourceEntity(
            id = "padi_blog",
            name = "PADI Blog",
            publisher = "PADI",
            feedUrl = "https://blog.padi.com/feed",
            language = "en",
            categoryHint = "Diving & Marine Life",
            enabled = false
        ),
        FeedSourceEntity(
            id = "dive_magazine",
            name = "DIVE Magazine",
            publisher = "DIVE Magazine",
            feedUrl = "https://divemagazine.com/feed",
            language = "en",
            categoryHint = "Diving & Marine Life",
            enabled = false
        ),
        FeedSourceEntity(
            id = "reefbuilders",
            name = "ReefBuilders",
            publisher = "ReefBuilders",
            feedUrl = "https://reefbuilders.com/feed/",
            language = "en",
            categoryHint = "Marine Life & Aquariums",
            enabled = true
        ),
        FeedSourceEntity(
            id = "aquarium_coop",
            name = "Aquarium Co-Op",
            publisher = "Aquarium Co-Op",
            feedUrl = "https://www.aquariumcoop.com/blogs/aquarium.atom",
            language = "en",
            categoryHint = "Aquariums & Animals",
            enabled = true
        ),
        FeedSourceEntity(
            id = "reefs_com",
            name = "Reefs.com",
            publisher = "Reefs.com",
            feedUrl = "https://reefs.com/feed/",
            language = "en",
            categoryHint = "Marine Life & Aquariums",
            enabled = true
        ),
        FeedSourceEntity(
            id = "sad_and_useless",
            name = "Sad and Useless",
            publisher = "Sad and Useless",
            feedUrl = "https://www.sadanduseless.com/feed/",
            language = "en",
            categoryHint = "Funny & Absurd",
            enabled = false
        ),
        FeedSourceEntity(
            id = "eat_liver",
            name = "EatLiver",
            publisher = "EatLiver",
            feedUrl = "https://www.eatliver.com/feed/",
            language = "en",
            categoryHint = "Funny & Absurd",
            enabled = false
        ),
        FeedSourceEntity(
            id = "pleated_jeans",
            name = "Pleated Jeans",
            publisher = "Pleated Jeans",
            feedUrl = "https://pleated-jeans.com/feed/",
            language = "en",
            categoryHint = "Funny & Curiosities",
            enabled = false
        ),
        FeedSourceEntity(
            id = "awkward_family_photos",
            name = "Awkward Family Photos",
            publisher = "Awkward Family Photos",
            feedUrl = "https://awkwardfamilyphotos.com/feed/",
            language = "en",
            categoryHint = "Funny & Human Stories",
            enabled = false
        ),
        FeedSourceEntity(
            id = "lamebook",
            name = "Lamebook",
            publisher = "Lamebook",
            feedUrl = "https://www.lamebook.com/feed/",
            language = "en",
            categoryHint = "Funny & Absurd",
            enabled = false
        ),
        FeedSourceEntity(
            id = "yanko_design",
            name = "Yanko Design",
            publisher = "Yanko Design",
            feedUrl = "https://www.yankodesign.com/feed/",
            language = "en",
            categoryHint = "Design & Inventions",
            enabled = false
        ),
        FeedSourceEntity(
            id = "cool_material",
            name = "Cool Material",
            publisher = "Cool Material",
            feedUrl = "https://coolmaterial.com/feed/",
            language = "en",
            categoryHint = "Design & Interesting Things",
            enabled = false
        ),
        FeedSourceEntity(
            id = "uncrate",
            name = "Uncrate",
            publisher = "Uncrate",
            feedUrl = "https://uncrate.com/feed/",
            language = "en",
            categoryHint = "Design & Interesting Things",
            enabled = false
        ),
        FeedSourceEntity(
            id = "hackaday",
            name = "Hackaday",
            publisher = "Hackaday",
            feedUrl = "https://hackaday.com/feed/",
            language = "en",
            categoryHint = "Technology & Inventions",
            enabled = false
        ),
        FeedSourceEntity(
            id = "engadget",
            name = "Engadget",
            publisher = "Engadget",
            feedUrl = "https://www.engadget.com/rss.xml",
            language = "en",
            categoryHint = "Technology & Gadgets",
            enabled = false
        ),
        FeedSourceEntity(
            id = "the_verge",
            name = "The Verge",
            publisher = "The Verge",
            feedUrl = "https://www.theverge.com/rss/index.xml",
            language = "en",
            categoryHint = "Technology & Culture",
            enabled = false
        )
    )
}
