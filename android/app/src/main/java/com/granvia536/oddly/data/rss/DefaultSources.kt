package com.granvia536.oddly.data.rss

import com.granvia536.oddly.data.db.FeedSourceEntity

object DefaultSources {
    val all: List<FeedSourceEntity> = listOf(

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
            id = "engadget",
            name = "Engadget",
            publisher = "Engadget",
            feedUrl = "https://www.engadget.com/rss.xml",
            language = "en",
            categoryHint = "Technology & Gadgets",
            enabled = true
        ),
        FeedSourceEntity(
            id = "the_verge",
            name = "The Verge",
            publisher = "The Verge",
            feedUrl = "https://www.theverge.com/rss/index.xml",
            language = "en",
            categoryHint = "Technology & Gadgets",
            enabled = true
        ),
        FeedSourceEntity(
            id = "xataka",
            name = "Xataka",
            publisher = "Xataka",
            feedUrl = "https://www.xataka.com/feedburner.xml",
            language = "es",
            categoryHint = "Technology & Gadgets",
            enabled = true
        ),
        FeedSourceEntity(
            id = "wired",
            name = "Wired",
            publisher = "WIRED",
            feedUrl = "https://www.wired.com/feed/rss",
            language = "en",
            categoryHint = "Technology & Gadgets",
            enabled = true
        ),

        FeedSourceEntity(
            id = "xiaomi_today",
            name = "XiaomiToday",
            publisher = "XiaomiToday",
            feedUrl = "https://www.xiaomitoday.com/feed/",
            language = "en",
            categoryHint = "Xiaomi & HyperOS",
            enabled = true
        ),

        FeedSourceEntity(
            id = "serious_eats",
            name = "Serious Eats",
            publisher = "Serious Eats",
            feedUrl = "https://feeds-api.dotdashmeredith.com/v1/rss/google/ad57d421-0ff5-41e7-a5da-f2167b6d7f7a",
            language = "en",
            categoryHint = "Cooking & Food",
            enabled = true
        ),

        FeedSourceEntity(
            id = "bon_appetit",
            name = "Bon Appétit",
            publisher = "Bon Appétit",
            feedUrl = "https://www.bonappetit.com/feed/rss",
            language = "en",
            categoryHint = "Cooking & Food",
            enabled = true
        ),
        FeedSourceEntity(
            id = "budget_bytes",
            name = "Budget Bytes",
            publisher = "Budget Bytes",
            feedUrl = "https://www.budgetbytes.com/feed/",
            language = "en",
            categoryHint = "Cooking & Recipes",
            enabled = true
        ),

        // Additional gadget and technology publishers from the requested RSS shortlist.
        FeedSourceEntity(
            id = "gizmodo", name = "Gizmodo", publisher = "Gizmodo",
            feedUrl = "https://gizmodo.com/feed", language = "en",
            categoryHint = "Technology & Gadgets", enabled = true
        ),
        FeedSourceEntity(
            id = "techcrunch", name = "TechCrunch", publisher = "TechCrunch",
            feedUrl = "https://techcrunch.com/feed/", language = "en",
            categoryHint = "Technology & Startups", enabled = true
        ),

        FeedSourceEntity(
            id = "digital_trends", name = "Digital Trends", publisher = "Digital Trends",
            feedUrl = "https://www.digitaltrends.com/feed/", language = "en",
            categoryHint = "Technology & Gadgets", enabled = true
        ),
        FeedSourceEntity(
            id = "techradar", name = "TechRadar", publisher = "TechRadar",
            feedUrl = "https://www.techradar.com/feeds.xml", language = "en",
            categoryHint = "Technology & Gadgets", enabled = true
        ),



        // Additional Barcelona and Spain publishers. Political stories are filtered by article analysis.


        FeedSourceEntity(
            id = "el_mundo_spain", name = "El Mundo — Spain", publisher = "El Mundo",
            feedUrl = "https://e00-elmundo.uecdn.es/elmundo/rss/espana.xml", language = "es",
            categoryHint = "Spain", enabled = true
        ),
        FeedSourceEntity(
            id = "elpais_main", name = "EL PAÍS — España", publisher = "El País",
            feedUrl = "https://feeds.elpais.com/mrss-s/pages/ep/site/elpais.com/portada", language = "es",
            categoryHint = "Spain", enabled = true
        ),
        FeedSourceEntity(
            id = "el_confidencial_spain", name = "El Confidencial — España", publisher = "El Confidencial",
            feedUrl = "https://rss.elconfidencial.com/espana/", language = "es",
            categoryHint = "Spain", enabled = true
        ),


        // Spanish and Catalan newspapers remain enabled; politics is filtered per article.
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
            id = "elpuntavui_barcelona",
            name = "El Punt Avui — Barcelona",
            publisher = "El Punt Avui",
            feedUrl = "https://www.elpuntavui.cat/barcelona.feed?type=rss",
            language = "ca",
            categoryHint = "Barcelona",
            enabled = true
        ),
        FeedSourceEntity(
            id = "lavanguardia_catalunya",
            name = "La Vanguardia — Catalunya",
            publisher = "La Vanguardia",
            feedUrl = "https://www.lavanguardia.com/rss/local/catalunya.xml",
            language = "es",
            categoryHint = "Barcelona & Catalonia",
            enabled = true
        ),
        FeedSourceEntity(
            id = "eldiario",
            name = "eldiario.es",
            publisher = "eldiario.es",
            feedUrl = "https://www.eldiario.es/rss/",
            language = "es",
            categoryHint = "Spain",
            enabled = true
        ),

        // Additional cooking and food publishers.
        FeedSourceEntity(
            id = "the_kitchn", name = "The Kitchn", publisher = "The Kitchn",
            feedUrl = "https://www.thekitchn.com/main.rss", language = "en",
            categoryHint = "Cooking & Food", enabled = true
        ),
        FeedSourceEntity(
            id = "love_and_lemons", name = "Love and Lemons", publisher = "Love and Lemons",
            feedUrl = "https://www.loveandlemons.com/feed/", language = "en",
            categoryHint = "Cooking & Recipes", enabled = true
        ),
        FeedSourceEntity(
            id = "cafe_delites", name = "Cafe Delites", publisher = "Cafe Delites",
            feedUrl = "https://cafedelites.com/feed/", language = "en",
            categoryHint = "Cooking & Recipes", enabled = true
        ),
        FeedSourceEntity(
            id = "epicurious", name = "Epicurious", publisher = "Epicurious",
            feedUrl = "https://www.epicurious.com/feed/rss", language = "en",
            categoryHint = "Cooking & Food", enabled = true
        ),
        FeedSourceEntity(
            id = "eater", name = "Eater", publisher = "Eater",
            feedUrl = "https://www.eater.com/rss/index.xml", language = "en",
            categoryHint = "Food & Restaurants", enabled = true
        ),
        FeedSourceEntity(
            id = "tasting_table", name = "Tasting Table", publisher = "Tasting Table",
            feedUrl = "https://www.tastingtable.com/category/news/feed/", language = "en",
            categoryHint = "Cooking & Food", enabled = true
        ),



        FeedSourceEntity(
            id = "guardian_culture", name = "The Guardian — Culture", publisher = "The Guardian",
            feedUrl = "https://www.theguardian.com/culture/rss", language = "en",
            categoryHint = "Culture & Arts", enabled = true
        ),
        FeedSourceEntity(
            id = "guardian_science", name = "The Guardian — Science", publisher = "The Guardian",
            feedUrl = "https://www.theguardian.com/science/rss", language = "en",
            categoryHint = "Science & Discoveries", enabled = true
        ),
        FeedSourceEntity(
            id = "la_times", name = "Los Angeles Times", publisher = "Los Angeles Times",
            feedUrl = "https://www.latimes.com/rss2.0.xml", language = "en",
            categoryHint = "News & Features", enabled = true
        ),
        FeedSourceEntity(
            id = "xiaomitime", name = "XiaomiTime", publisher = "XiaomiTime",
            feedUrl = "https://ximitime.com/feed/", language = "en",
            categoryHint = "Xiaomi & HyperOS", enabled = true
        ),

        FeedSourceEntity(
            id = "gq", name = "GQ", publisher = "GQ",
            feedUrl = "https://www.gq.com/feed/rss", language = "en",
            categoryHint = "Style, Culture & Grooming", enabled = true
        ),

        // Added December 2026: ocean science, travel, transport and classic men's style.
        FeedSourceEntity(
            id = "mbari", name = "MBARI", publisher = "MBARI",
            feedUrl = "https://www.mbari.org/feed/", language = "en",
            categoryHint = "Marine Biology & Deep-Sea Research", enabled = true
        ),
        FeedSourceEntity(
            id = "national_oceanography_centre", name = "National Oceanography Centre",
            publisher = "National Oceanography Centre",
            feedUrl = "https://www.noc.ac.uk/rss.xml", language = "en",
            categoryHint = "Marine Biology & Ocean Science", enabled = true
        ),
        FeedSourceEntity(
            id = "new_atlas_transport", name = "New Atlas — Transport",
            publisher = "New Atlas",
            feedUrl = "https://newatlas.com/transport/index.rss", language = "en",
            categoryHint = "Electric Motorcycles & Future Transport", enabled = true
        ),
        FeedSourceEntity(
            id = "new_atlas_outdoors", name = "New Atlas — Outdoors",
            publisher = "New Atlas",
            feedUrl = "https://newatlas.com/outdoors/index.rss", language = "en",
            categoryHint = "Adventure & Travel", enabled = true
        ),
        FeedSourceEntity(
            id = "guardian_travel", name = "The Guardian — Travel",
            publisher = "The Guardian",
            feedUrl = "https://www.theguardian.com/uk/travel/rss", language = "en",
            categoryHint = "Travel & Destinations", enabled = true
        ),
        FeedSourceEntity(
            id = "gentlemans_gazette", name = "Gentleman's Gazette",
            publisher = "Gentleman's Gazette",
            feedUrl = "https://www.gentlemansgazette.com/feed/", language = "en",
            categoryHint = "Classic Men's Style & Grooming", enabled = true
        ),
    ).filterNot { it.id in setOf("padi_blog", "reefs_com", "barcelona_ajuntament", "barcelona_navigator", "efe_english", "shbarcelona", "the_gadgeteer", "xiaomi_corporation", "xiaomi_time", "aquarium_coop", "skinnytaste", "cnet", "cracked") }
}
