package com.granvia536.oddly.data.ai

import com.granvia536.oddly.data.debug.DeveloperMonitor
import com.granvia536.oddly.data.db.ArticleDao
import com.granvia536.oddly.data.db.PreferenceWeightDao
import com.granvia536.oddly.data.db.PreferenceWeightEntity
import com.granvia536.oddly.data.prefs.AppPreferences
import com.granvia536.oddly.data.prefs.OddlySettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Normalizer
import java.util.Locale

/** Fast deterministic curation used while Gemma is disabled. */
class FastArticleProcessor(
    private val articleDao: ArticleDao,
    private val preferenceWeightDao: PreferenceWeightDao,
    private val preferences: AppPreferences,
    private val monitor: DeveloperMonitor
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
            val exclusion = findExclusionReason(text, settings)
            if (exclusion != null) {
                articleDao.update(article.copy(
                    aiProcessed = true,
                    aiProcessedAtEpochMs = System.currentTimeMillis(),
                    aiExcluded = true,
                    aiExclusionReason = exclusion,
                    aiSimilaritySummary = "Excluded by local content rules",
                    aiConfidence = 1f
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

                // Only generate search terms when there is no publisher-supplied image.
                val imageTerms = if (article.imageUrl.isNullOrBlank()) {
                    ImageKeywordGenerator.generate(article.title, article.description)
                } else article.imageSearchTerms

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
                    imageSearchTerms = imageTerms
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

        // These exclusions are permanent and cannot be disabled in Settings.
        private val PERMANENT_STRICT_BLOCK_TERMS = listOf(
            "trump", "barca", "soccer", "football", "padel", "futbol", "puigdemont"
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
            PERMANENT_STRICT_BLOCK_TERMS.firstOrNull { containsNormalized(normalized, normalize(it)) }
                ?.let { return "Permanent strict exclusion: $it" }
            fun match(terms: List<String>) = terms.firstOrNull {
                containsNormalized(normalized, normalize(it))
            }
            if (settings.excludePoliticsAndElections) match(POLITICAL_TERMS)?.let { return "Politics/elections: $it" }
            if (settings.excludeWarsAndTerrorism) match(WAR_TERMS)?.let { return "War/terrorism: $it" }
            if (settings.excludeDisastersAndTragedies) match(DISASTER_TERMS)?.let { return "Disaster/tragedy: $it" }
            if (settings.excludeSeriousCrime) match(CRIME_TERMS)?.let { return "Serious crime: $it" }
            if (settings.excludeRoutineFinance) match(FINANCE_TERMS)?.let { return "Routine finance: $it" }
            val custom = settings.customBlockedKeywords.split(",").map { it.trim() }.filter { it.isNotBlank() }
            custom.firstOrNull { containsNormalized(normalized, normalize(it)) }
                ?.let { return "Blocked keyword: $it" }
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

/** Extracts concise image-search terms from the title and RSS description. */
object ImageKeywordGenerator {
    fun generate(title: String, description: String): String {
        val selected = linkedSetOf<String>()
        usefulWords(title).forEach { if (selected.size < 5) selected += it }
        usefulWords(description).forEach { if (selected.size < 6) selected += it }
        return if (selected.isEmpty()) title.trim().take(100) else selected.joinToString(" ").take(120)
    }

    private fun usefulWords(value: String): List<String> =
        Regex("[\\p{L}\\p{N}]{3,}").findAll(value)
            .map { it.value }
            .filterNot { word ->
                val normalized = Normalizer.normalize(word.lowercase(Locale.ROOT), Normalizer.Form.NFD)
                    .replace(Regex("\\p{Mn}+"), "")
                normalized in STOP_WORDS || normalized in GENERIC_WORDS || normalized.all(Char::isDigit)
            }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .toList()

    private val STOP_WORDS = setOf(
        "the", "and", "for", "with", "from", "that", "this", "about", "into", "how", "why",
        "what", "when", "where", "who", "new", "one", "two", "after", "before", "over",
        "under", "their", "they", "them", "his", "her", "has", "have", "was", "were", "are",
        "but", "not", "its", "all", "can", "could", "would", "should", "will", "off", "near", "seen", "around", "una", "uno",
        "unos", "unas", "para", "con", "desde", "sobre", "como", "que", "por", "del", "las",
        "los", "este", "esta", "estos", "estas", "nuevo", "nueva", "tras", "entre", "mas",
        "muy", "sus", "han", "fue", "son", "els", "les", "dels", "amb", "per"
    )
    private val GENERIC_WORDS = setOf(
        "discovered", "reveals", "revealed", "finds", "found", "study", "scientists", "researchers",
        "might", "says", "said", "watch", "video", "explained", "unusual", "unique", "fascinating",
        "interesting", "photographed", "photograph", "photographs", "descubre", "descubren", "revela",
        "revelan", "hallan", "segun", "estudio", "investigadores", "cientificos"
    )
}
