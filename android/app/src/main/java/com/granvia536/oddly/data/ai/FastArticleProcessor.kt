package com.granvia536.oddly.data.ai

import com.granvia536.oddly.data.debug.DeveloperMonitor
import com.granvia536.oddly.data.db.ArticleDao
import com.granvia536.oddly.data.db.PreferenceWeightDao
import com.granvia536.oddly.data.db.PreferenceWeightEntity
import com.granvia536.oddly.data.prefs.AppPreferences
import com.granvia536.oddly.data.ai.GemmaKeywordStore
import com.granvia536.oddly.data.prefs.OddlySettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Normalizer
import java.util.Locale

/** Fast deterministic curation. Gemma inference is reserved for the overnight worker. */
class FastArticleProcessor(
    private val articleDao: ArticleDao,
    private val preferenceWeightDao: PreferenceWeightDao,
    private val preferences: AppPreferences,
    private val monitor: DeveloperMonitor,
    private val gemmaKeywordStore: GemmaKeywordStore? = null
) {
    suspend fun processPendingBatch(maxItems: Int = 40): Int = withContext(Dispatchers.IO) {
        val pending = articleDao.getUnprocessedArticles(maxItems)
        if (pending.isEmpty()) return@withContext 0
        val settings = preferences.settings.value
        val weights = preferenceWeightDao.getAll()
        val subjectWeights = weights.filter {
            it.dimension == PreferenceWeightEntity.DIM_SUBJECT
        }.associate { normalize(it.label) to it.weight }

        var processed = 0
        for (article in pending) {
            val started = System.currentTimeMillis()
            monitor.start("Rule-based article processing", article.title)
            val text = "${article.title} ${article.description}"
            val extractedKeywords = ArticleKeywordExtractor.extract(article.title, article.description)
            // Gemma inference never runs in normal feed curation. Only its saved overnight
            // phrase list is applied here as a deterministic local exclusion rule.
            val gemmaMatch = gemmaKeywordStore?.findMatch(text)
            val otherMeaningfulKeyword = if (gemmaMatch == null) false else extractedKeywords.any { keyword ->
                keyword.length > 3 && !keyword.equals(gemmaMatch, ignoreCase = true) &&
                    !gemmaKeywordStore.blockedKeywords().any { it.equals(keyword, ignoreCase = true) }
            }
            val exclusion = if (gemmaMatch != null && !otherMeaningfulKeyword) {
                "Gemma overnight keyword: $gemmaMatch"
            } else {
                findExclusionReason(text, settings)
            }
            if (exclusion != null) {
                articleDao.update(article.copy(
                    aiProcessed = true,
                    aiProcessedAtEpochMs = System.currentTimeMillis(),
                    aiExcluded = true,
                    aiExclusionReason = exclusion,
                    aiSimilaritySummary = "Excluded by local content rules",
                    aiConfidence = 1f,
                    keywordsCsv = extractedKeywords.joinToString(",")
                ))
            } else {
                val topics = (listOfNotNull(article.aiMainSubject?.takeIf { it.isNotBlank() }) +
                    classifyTopics(text)).distinct().toMutableList()
                val primary = topics.maxByOrNull { subjectWeights[normalize(it)] ?: 0f }
                    ?: "Curiosities"

                // Preserve learned topic labels when the words actually occur in this story.
                val matchedTasteLabels = weights.asSequence()
                    .filter { it.dimension == PreferenceWeightEntity.DIM_SUBJECT }
                    .filter { kotlin.math.abs(it.weight) > 0.05f }
                    .map { it.label.trim() }
                    .filter { it.isNotBlank() && containsPhrase(text, it) }
                    .distinct()
                    .take(3)
                    .toList()
                val subcategories = (topics.filterNot { it.equals(primary, true) } + matchedTasteLabels)
                    .distinct().take(3)

                // Extract and save keywords for every story, including stories that already
                // have a publisher image. They are also used by the local taste engine.
                val imageTerms = if (article.imageUrl.isNullOrBlank()) {
                    extractedKeywords.take(8).joinToString(" ").take(120)
                } else article.imageSearchTerms.ifBlank {
                    extractedKeywords.take(8).joinToString(" ").take(120)
                }

                articleDao.update(article.copy(
                    aiProcessed = true,
                    aiProcessedAtEpochMs = System.currentTimeMillis(),
                    aiMainSubject = primary,
                    aiSubcategoriesCsv = (listOf(primary) + subcategories).distinct().take(4).joinToString(","),
                    aiHumourType = "None",
                    aiEditorialTone = "Intriguing",
                    aiUnusualnessScore = 0.45f,
                    aiQualitiesCsv = "Fast rule-based",
                    aiExcluded = false,
                    aiExclusionReason = null,
                    aiSimilaritySummary = if (matchedTasteLabels.isNotEmpty()) {
                        "Topic matches learned interests: ${matchedTasteLabels.joinToString(", ")}"
                    } else "Classified from headline and RSS summary",
                    aiConfidence = if (topics.isEmpty()) 0.25f else 0.55f,
                    imageSearchTerms = imageTerms,
                    keywordsCsv = extractedKeywords.joinToString(",")
                ))
            }
            processed++
            monitor.finish(
                "Rule-based article processing",
                true,
                System.currentTimeMillis() - started,
                article.title
            )
        }
        processed
    }

    private fun classifyTopics(text: String): List<String> {
        val normalized = normalize(text)
        return TOPIC_RULES.mapNotNull { (label, terms) ->
            label.takeIf { terms.any { term -> containsNormalized(normalized, normalize(term)) } }
        }
    }

    companion object {
        private val TOPIC_RULES = listOf(
            "Animals" to listOf("animal", "animals", "wildlife", "fauna", "fish", "peix", "peixos", "pez", "peces", "shark", "tiburon", "tiburón", "tauró", "whale", "ballena", "balena", "dolphin", "delfin", "dofí", "bird", "birds", "ave", "aves", "ocell", "insect", "insecto", "insecte", "species", "especie", "espècie", "reef", "arrecife", "escull", "aquarium", "acuario", "aquari", "coral", "corall", "octopus", "pulpo", "pop", "crocodile", "cocodrilo", "cocodril", "turtle", "tortuga", "lobster", "langosta", "llagosta", "angelfish"),
            "Science" to listOf("science", "ciencia", "ciència", "scientist", "cientifico", "científico", "cientifica", "científica", "científic", "research", "investigacion", "investigación", "investigacio", "investigació", "study", "estudio", "estudi", "researchers", "discovery", "descubrimiento", "descobriment", "experiment", "experimento", "fossil", "fosil", "fósil", "fòssil", "genome", "genoma", "biology", "biologia", "biología", "chemistry", "quimica", "química", "physics", "fisica", "física"),
            "Archaeology" to listOf("archaeology", "arqueologia", "arqueología", "arqueòleg", "archaeologist", "arqueologo", "arqueólogo", "excavation", "excavacion", "excavación", "excavacio", "excavació", "ancient remains", "restos antiguos", "restes antigues", "burial", "entierro", "enterrament", "artefact", "artefacto", "artifact", "ruins", "ruinas", "ruïnes"),
            "History" to listOf("history", "historia", "història", "historical", "historico", "histórico", "historic", "century", "siglo", "segle", "medieval", "roman", "romano", "romà", "egyptian", "egipcio", "egipci", "ancient", "antiguo", "antic", "heritage", "patrimonio", "patrimoni"),
            "Architecture" to listOf("architecture", "arquitectura", "arquitecte", "architect", "arquitecto", "building", "buildings", "edificio", "edifici", "design", "diseño", "disseny", "house", "casa", "bridge", "puente", "pont", "tower", "torre", "cathedral", "catedral"),
            "Food Curiosities" to listOf("food", "comida", "menjar", "recipe", "receta", "recepta", "cooking", "cocina", "cuina", "chef", "cocinero", "cuiner", "restaurant", "restaurante", "bread", "pan", "pa", "cheese", "queso", "formatge", "chocolate", "coffee", "cafe", "café", "cafè", "dish", "plato", "plat", "cuisine", "gastronomia", "gastronomía", "sourdough"),
            "Inventions" to listOf("invention", "invento", "invent", "inventor", "invented", "inventado", "inventat", "prototype", "prototipo", "prototip", "robot", "technology", "tecnologia", "tecnología", "device", "dispositivo", "dispositiu", "machine", "maquina", "máquina", "gadget"),
            "Unusual Places" to listOf("island", "isla", "illa", "village", "pueblo", "poble", "cave", "cueva", "cova", "desert", "desierto", "desert", "forest", "bosque", "bosc", "lake", "lago", "llac", "mountain", "montaña", "muntanya", "underwater", "submarino", "submarí"),
            "Human Stories" to listOf("people", "gente", "gent", "person", "persona", "family", "familia", "família", "community", "comunidad", "comunitat", "woman", "mujer", "dona", "man", "hombre", "home", "child", "children", "niño", "niños", "infant", "humano", "human", "volunteer", "voluntario", "voluntari"),
            "Space" to listOf("space", "espacio", "espai", "nasa", "planet", "planeta", "mars", "marte", "mart", "moon", "luna", "lluna", "asteroid", "asteroide", "telescope", "telescopio", "telescopi", "galaxy", "galaxia", "galàxia", "astronomy", "astronomia", "astronomía", "meteorite", "meteorito", "meteorit"),
            "Culture" to listOf("art", "arte", "artista", "artist", "museum", "museo", "museu", "music", "musica", "música", "film", "pelicula", "película", "pel·lícula", "book", "libro", "llibre", "literature", "literatura", "festival", "tradition", "tradicion", "tradición", "tradicio", "tradició", "culture", "cultura")
        )

        private val POLITICAL_TERMS = listOf(
            "politics", "political", "election", "elections", "electoral", "referendum", "parliament",
            "politician", "politicians", "political party", "puigdemont", "junts per catalunya", "erc", "psc", "psoe", "gobierno", "presidente del gobierno", "president del govern", "ministro", "ministra", "ministerio", "parlamento", "partido politico", "partido político", "campana electoral", "campaña electoral", "alcalde", "alcaldesa", "govern", "conseller", "consellera", "parlament", "eleccions municipals",
            "vox", "partido popular", "pedro sanchez", "salvador illa", "oriol junqueras",
            "independentismo", "procés", "legislation", "congreso de los diputados", "senado español",
            "elecciones", "política", "político", "partidos políticos", "referéndum", "eleccions", "congrés"
        )
        private val WAR_TERMS = listOf(
            "war", "armed conflict", "military strike", "airstrike", "missile attack", "invasion", "invasión", "invasio", "invasió",
            "terrorism", "terrorist attack", "hostage", "bombing", "guerra", "conflicto armado", "conflicte armat", "bombardeo", "bombardeig", "rehén", "ostatge", "ataque militar", "atac militar", "terrorismo", "terrorisme", "atentado", "atemptat"
        )
        private val DISASTER_TERMS = listOf(
            "earthquake", "tsunami", "hurricane", "wildfire", "flood", "landslide", "fatal accident",
            "plane crash", "train crash", "tragedy", "terremoto", "terratrèmol", "inundación", "inundacio", "inundació", "huracan", "huracán", "huracà", "incendio forestal", "incendi forestal", "accidente mortal", "accident mortal", "accidente de tren", "accidente aéreo", "tragedia", "tragèdia"
        )
        private val CRIME_TERMS = listOf(
            "murder", "homicide", "manslaughter", "rape", "sexual assault", "kidnapping", "violent crime",
            "court trial", "abuse", "robbery", "asesinato", "assassinat", "homicidio", "homicidi", "violación", "violacio", "violació", "secuestro", "segrest", "agresión sexual", "agressió sexual", "robo violento", "robatori violent", "juicio penal"
        )
        private val FINANCE_TERMS = listOf(
            "stock market", "quarterly earnings", "share price", "interest rates", "central bank",
            "inflation report", "market close", "earnings report", "bolsa", "inflacion", "inflación", "inflacio", "inflació", "tipos de interés", "tipus d interes", "resultados trimestrales", "resultats trimestrals"
        )

        fun findExclusionReason(text: String, settings: OddlySettings): String? {
            val normalized = normalize(text)
            fun match(terms: List<String>) = terms.firstOrNull {
                containsNormalized(normalized, normalize(it))
            }
            if (settings.excludePoliticsAndElections) match(POLITICAL_TERMS)?.let { return "Politics/elections: $it" }
            if (settings.excludeWarsAndTerrorism) match(WAR_TERMS)?.let { return "War/terrorism: $it" }
            if (settings.excludeDisastersAndTragedies) match(DISASTER_TERMS)?.let { return "Disaster/tragedy: $it" }
            if (settings.excludeSeriousCrime) match(CRIME_TERMS)?.let { return "Serious crime: $it" }
            if (settings.excludeRoutineFinance) match(FINANCE_TERMS)?.let { return "Routine finance: $it" }
            val strictTerms = settings.customBlockedKeywords.split(",").map { it.trim() }.filter { it.isNotBlank() }
            strictTerms.firstOrNull { containsNormalized(normalized, normalize(it)) }
                ?.let { return "Strict exclusion: $it" }
            return null
        }

        private fun containsPhrase(text: String, phrase: String) =
            containsNormalized(normalize(text), normalize(phrase))

        private fun containsNormalized(text: String, phrase: String): Boolean {
            if (phrase.isBlank()) return false
            return Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(phrase) + "(?![\\p{L}\\p{N}])")
                .containsMatchIn(text)
        }

        private fun normalize(value: String): String {
            val decomposed = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            return decomposed.replace(Regex("\\p{Mn}+"), "")
                .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
                .trim()
        }
    }
}

/**
 * Offline headline/description keyword extraction.
 *
 * Phrase concepts are checked before individual words so that synonyms and
 * multi-word subjects resolve to stable labels (for example, "coral reefs"
 * and "esculls de coral" both become "coral reef").
 */
object ArticleKeywordExtractor {
    private data class Concept(
        val label: String,
        val aliases: List<String>,
        val related: List<String> = emptyList()
    )

    private val concepts = listOf(
        Concept("coral reef", listOf("coral reef", "coral reefs", "reef", "reefs", "arrecife", "arrecifes", "escull", "esculls"), listOf("marine life", "ocean")),
        Concept("marine life", listOf("marine life", "sea life", "ocean life", "vida marina", "vida marinha", "vida marina", "vida marina"), listOf("ocean", "wildlife")),
        Concept("fish", listOf("fish", "fishes", "peix", "peixos", "pez", "peces"), listOf("marine life")),
        Concept("shark", listOf("shark", "sharks", "tiburon", "tiburones", "tauró", "taurons"), listOf("marine life")),
        Concept("whale", listOf("whale", "whales", "ballena", "ballenas", "balena", "balenes"), listOf("marine life")),
        Concept("dolphin", listOf("dolphin", "dolphins", "delfin", "delfines", "dofí", "dofins"), listOf("marine life")),
        Concept("octopus", listOf("octopus", "octopuses", "pulpo", "pulpos", "pop", "pops"), listOf("marine life")),
        Concept("sea turtle", listOf("sea turtle", "sea turtles", "marine turtle", "marine turtles", "tortuga marina", "tortugas marinas"), listOf("marine life")),
        Concept("lobster", listOf("lobster", "lobsters", "langosta", "langostas", "llagosta", "llagostes"), listOf("marine life")),
        Concept("crustacean", listOf("crustacean", "crustaceans", "crustaceo", "crustaceos", "crustaci", "crustacis"), listOf("marine life")),
        Concept("jellyfish", listOf("jellyfish", "medusa", "medusas"), listOf("marine life")),
        Concept("deep sea", listOf("deep sea", "deep-sea", "ocean depths", "fondo marino", "fondos marinos", "mar profundo"), listOf("ocean", "marine life")),
        Concept("ocean", listOf("ocean", "oceans", "sea", "seas", "oceano", "oceanos", "oceà", "oceans", "mar", "mares"), listOf("marine life")),
        Concept("bird", listOf("bird", "birds", "ave", "aves", "ocell", "ocells"), listOf("wildlife")),
        Concept("insect", listOf("insect", "insects", "insecto", "insectos", "insecte", "insectes"), listOf("wildlife")),
        Concept("mammal", listOf("mammal", "mammals", "mamifero", "mamiferos", "mamífer", "mamifers"), listOf("wildlife")),
        Concept("reptile", listOf("reptile", "reptiles", "reptil", "reptiles"), listOf("wildlife")),
        Concept("wildlife", listOf("wildlife", "fauna", "vida salvaje", "vida silvestre", "fauna salvaje"), listOf("nature")),
        Concept("fossil", listOf("fossil", "fossils", "fosil", "fosiles", "fòssil", "fòssils"), listOf("palaeontology", "science")),
        Concept("dinosaur", listOf("dinosaur", "dinosaurs", "dinosaurio", "dinosaurios", "dinosaure", "dinosaures"), listOf("fossil", "palaeontology")),
        Concept("archaeology", listOf("archaeology", "archaeologist", "archaeologists", "arqueologia", "arqueólogo", "arqueóloga", "arqueologos", "arqueòleg", "arqueòloga"), listOf("history")),
        Concept("ancient history", listOf("ancient history", "ancient rome", "ancient egypt", "historia antigua", "historia antiga"), listOf("history", "archaeology")),
        Concept("space", listOf("outer space", "space", "espacio", "espai"), listOf("astronomy", "science")),
        Concept("astronomy", listOf("astronomy", "astronomer", "astronomers", "astronomia", "astronomía"), listOf("space", "science")),
        Concept("planet", listOf("planet", "planets", "planeta", "planetas", "planetes"), listOf("space")),
        Concept("robotics", listOf("robotics", "robot", "robots", "robotica", "robótica", "robòtica"), listOf("technology")),
        Concept("artificial intelligence", listOf("artificial intelligence", "machine learning", "inteligencia artificial", "intel·ligència artificial"), listOf("technology")),
        Concept("technology", listOf("technology", "technologies", "tecnologia", "tecnología", "tecnologies"), listOf("science")),
        Concept("architecture", listOf("architecture", "architect", "arquitectura", "arquitecto", "arquitecta", "arquitecte"), listOf("design")),
        Concept("nonstick surface", listOf("nonstick surface", "non-stick surface", "nonstick coating", "non-stick coating", "superficie antiadherente", "superfície antiadherent"), listOf("cookware")),
        Concept("social media", listOf("social media", "social-media", "social networks", "redes sociales", "xarxes socials")),
        Concept("food", listOf("food", "cuisine", "comida", "alimento", "alimentos", "menjar", "gastronomia"), listOf("cooking")),
        Concept("history", listOf("history", "historical", "historia", "història", "historic"), listOf("culture")),
        Concept("art", listOf("art", "artist", "artists", "arte", "artista", "artistes"), listOf("culture")),
        Concept("museum", listOf("museum", "museums", "museo", "museos", "museu", "museus"), listOf("culture")),
        Concept("climate change", listOf("climate change", "global warming", "cambio climatico", "canvi climatic", "calentamiento global"), listOf("climate", "environment")),
        Concept("environment", listOf("environment", "environmental", "medio ambiente", "medi ambient"), listOf("nature")),
        Concept("plants", listOf("plant", "plants", "botany", "planta", "plantas", "plantes", "botanica", "botànica"), listOf("nature")),
        Concept("geology", listOf("geology", "geologist", "geologists", "geologia", "geología", "geòleg"), listOf("science"))
    )

    private val conceptAliasWords = concepts
        .flatMap { concept -> concept.aliases.flatMap { normalize(it).split(" ") } }
        .toSet()

    private val stopWords = setOf(
        "the", "and", "for", "with", "from", "that", "this", "about", "into", "how", "why",
        "what", "when", "where", "who", "new", "one", "two", "after", "before", "over",
        "under", "their", "they", "them", "his", "her", "has", "have", "was", "were", "are",
        "but", "not", "its", "all", "can", "could", "would", "should", "will", "off", "near",
        "seen", "around", "una", "uno", "unos", "unas", "para", "con", "desde", "sobre",
        "como", "que", "por", "del", "las", "los", "este", "esta", "estos", "estas", "nuevo",
        "nueva", "tras", "entre", "mas", "muy", "sus", "han", "fue", "son", "els", "les",
        "dels", "amb", "per", "el", "la", "un", "en", "de", "y", "o", "a", "al", "es",
        "se", "su", "lo", "le", "les", "the", "its", "our", "their", "than", "then",
        "says", "said", "say", "drop", "even", "though", "according", "report", "reports", "reported", "study",
        "studies", "research", "researchers", "scientists", "scientist", "reveals",
        "revealed", "finds", "found", "discovers", "discovered", "discovery", "newly",
        "could", "may", "might", "would", "video", "watch", "photos", "photo",
        "descubre", "descubren", "revela", "revelan", "hallan", "segun", "estudio",
        "investigadores", "cientificos", "cientificas", "nuevo", "nueva", "asi", "hoy",
        "aquest", "aquesta", "aquests", "aquestes", "amb", "per", "dels", "d'una"
    )

    fun extract(title: String, description: String, limit: Int = 12): List<String> {
        val titleText = normalize(title)
        val descriptionText = normalize(description)
        val selected = linkedSetOf<String>()

        fun addConcepts(source: String) {
            concepts.forEach { concept ->
                if (concept.aliases.any { containsPhrase(source, normalize(it)) }) {
                    selected += concept.label
                    concept.related.forEach { selected += it }
                }
            }
        }

        // Collect every dictionary concept from both fields before adding loose words.
        // This prevents early headline filler terms pushing useful summary concepts out
        // of the keyword limit.
        addConcepts(titleText)
        addConcepts(descriptionText)
        addWords(title, selected)
        addWords(description, selected)

        // If a phrase was found in the summary, keep its canonical label; no AI is involved.
        return selected.asSequence()
            .map { normalize(it) }
            .filter { it.length >= 3 && it !in stopWords }
            .distinct()
            .take(limit.coerceAtLeast(1))
            .toList()
    }

    private fun addWords(source: String, output: MutableSet<String>) {
        Regex("[\\p{L}\\p{N}]{3,}").findAll(normalize(source)).forEach { match ->
            val word = match.value
            if (word.length >= 3 && word !in stopWords && word !in conceptAliasWords &&
                !word.all(Char::isDigit)
            ) {
                output += singularize(word)
            }
        }
    }

    private fun singularize(word: String): String {
        if (word.length > 5 && word.endsWith("ies")) return word.dropLast(3) + "y"
        if (word.length > 4 && word.endsWith("s") && !word.endsWith("ss") &&
            word !in setOf("news", "species", "series", "analysis", "business")
        ) return word.dropLast(1)
        return word
    }

    private fun normalize(value: String): String {
        val decomposed = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")
    }

    private fun containsPhrase(text: String, phrase: String): Boolean {
        if (phrase.isBlank()) return false
        return Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(phrase) + "(?![\\p{L}\\p{N}])")
            .containsMatchIn(text)
    }
}

/** Backwards-compatible image query generator, now using the same offline dictionary. */
object ImageKeywordGenerator {
    fun generate(title: String, description: String): String =
        ArticleKeywordExtractor.extract(title, description, limit = 12)
            .joinToString(" ")
            .take(120)
            .ifBlank { title.trim().take(100) }
}
