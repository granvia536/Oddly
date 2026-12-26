package com.granvia536.oddly

import com.granvia536.oddly.data.reader.ArticleReaderRepository
import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import org.junit.Test

class ArticleReaderRepositoryTest {
    private val reader = ArticleReaderRepository(OkHttpClient())

    @Test
    fun extractsElPaisStyleArticleBodyFromPublisherContainer() {
        val paragraphs = listOf(
            "El mapa europeo de distribución muestra las zonas donde estas especies están presentes y dónde crían.",
            "El treparriscos habita en paredes verticales de alta montaña y aparece principalmente en los Pirineos y los Alpes.",
            "El martín pescador se distribuye ampliamente por Europa y depende de los ríos donde encuentra peces e insectos acuáticos.",
            "El abejaruco europeo ha ampliado sus dominios hacia el norte y realiza una migración de larga distancia hasta África.",
            "La cigüeña blanca se distribuye por el centro y sur de Europa y algunas poblaciones permanecen en España durante el invierno.",
            "La avoceta común ocupa humedales y costas, mientras que el alcatraz atlántico visita las costas españolas durante sus pasos migratorios."
        )
        val html = """
            <html><body>
              <div class="articulo-cuerpo">
                ${paragraphs.joinToString("\n") { "<p>$it</p>" }}
              </div>
              <div class="related"><p>Contenido recomendado que no debe formar parte del artículo.</p></div>
            </body></html>
        """.trimIndent()

        val result = reader.extractReadableText(html, "https://elpais.com/")

        assertTrue(result.contains("treparriscos"))
        assertTrue(result.contains("alcatraz atlántico"))
        assertTrue(!result.contains("Contenido recomendado"))
        assertTrue(result.length >= 400)
    }


    @Test
    fun insertsPublisherPhotosBetweenArticleParagraphs() {
        val paragraphs = listOf(
            "The first paragraph explains the discovery and gives the reader the background needed to understand the report.",
            "The second paragraph describes the research team and the observations collected during the expedition.",
            "The third paragraph explains what the photographs reveal about the animals and their natural habitat.",
            "The final paragraph discusses why the discovery matters and what researchers plan to investigate next."
        )
        val html = """
            <html><body>
              <article>
                ${paragraphs[0].let { "<p>$it</p>" }}
                ${paragraphs[1].let { "<p>$it</p>" }}
                <figure><img src="/images/research-photo.jpg" width="900" height="600"></figure>
                ${paragraphs[2].let { "<p>$it</p>" }}
                ${paragraphs[3].let { "<p>$it</p>" }}
              </article>
            </body></html>
        """.trimIndent()

        val result = reader.extractReadableText(html, "https://example.com/story")

        assertTrue(result.contains("[[ODDLY_IMAGE:https://example.com/images/research-photo.jpg]]"))
        assertTrue(result.indexOf("observations collected") < result.indexOf("[[ODDLY_IMAGE:"))
        assertTrue(result.indexOf("[[ODDLY_IMAGE:") < result.indexOf("photographs reveal"))
    }

    @Test
    fun readsStructuredArticleBodyBeforeRemovingScripts() {
        val body = "Este es el texto completo del artículo. ".repeat(18)
        val html = """
            <html><head>
              <script type="application/ld+json">
                {"@context":"https://schema.org","@type":"NewsArticle","articleBody":"$body"}
              </script>
            </head><body><p>Texto breve de introducción.</p></body></html>
        """.trimIndent()

        val result = reader.extractReadableText(html)

        assertTrue(result.startsWith("Este es el texto completo"))
        assertTrue(result.length >= 400)
    }
}
