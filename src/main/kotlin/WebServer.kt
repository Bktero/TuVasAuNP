import io.github.oshai.kotlinlogging.KLogger
import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.http.ContentType
import io.ktor.http.encodeURLPath
import io.ktor.server.application.Application
import io.ktor.server.engine.embeddedServer
import io.ktor.server.http.content.staticResources
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.NotFoundException
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondFile
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.util.escapeHTML
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.concurrent.Volatile
import kotlin.io.path.Path
import kotlin.io.path.extension

class WebServer(
    private val finder: SuperchillGravelFinder,
    private val port: Int,
    private val baseUrl: String,
    private val notifier: Notifier,
) {
    @Volatile
    private var superchillGravel: SuperchillGravel? = null
    private val logger: KLogger = KotlinLogging.logger {}

    init {
        synchronize(UseCache.YES)
    }

    fun start() {
        embeddedServer(
            factory = Netty,
            port = port,
        ) {
            module()
        }.start(wait = false)
    }

    private fun Application.module() {
        routing {
            get("/") {
                val useCache =
                    if (call.request.queryParameters["forceSynchronization"] == "true") {
                        UseCache.NO
                    } else {
                        UseCache.YES
                    }
                synchronize(useCache)

                val spg = superchillGravel

                if (spg == null) {
                    call.respondText { "No superchill gravel trace found..." }
                } else {
                    val html =
                        renderIndex(
                            spg.ride.title,
                            spg.group.name,
                            spg.ride.date.toString(),
                            spg.finish?.name ?: "On ne sait pas",
                            spg.finish?.address ?: "",
                            spg.mapFile?.fileName?.toString(),
                            spg.retrievedAt.toString(),
                        )
                    call.respondText(html, ContentType.Text.Html)
                }
            }
            get("/index.css") {
                call.respondText(readTextResource("index.css"), ContentType.Text.CSS)
            }
            staticResources("/favicon", "favicon")
            get("/favicon.ico") {
                // Normally not needed on modern browsers, added as a fallback
                // Note that the HTML file says that icon is at /favicon/favicon.ico, not /favicon.ico
                logger.warn { "Request made to /favicon.ico" }
                call.respondBytes(readBinResource("favicon/favicon.ico"), ContentType.Image.XIcon)
            }
            get("{filename}") {
                val parameter = call.parameters["filename"] ?: throw BadRequestException("Missing filename parameter")
                val filename = Path(parameter)
                logger.debug { "Trying to download $filename..." }

                val mapFile = superchillGravel?.mapFile
                when {
                    filename.extension != "gpx" -> {
                        logger.error { "File extension is not supported: $filename" }
                        throw BadRequestException("Expecting 'gpx' extension")
                    }

                    mapFile == null -> {
                        logger.error { "Map file is missing" }
                        throw NotFoundException("Map file missing")
                    }

                    mapFile.fileName == filename -> {
                        call.respondFile(mapFile.toFile())
                        // TODO we can configure nginx to forward info about the client
                        //  We would then need Ktor to get the forwarded headers
                        notifier.notifyDownloadFromWebsite(
                            filename.toString(),
                            call.request.headers["User-Agent"].toString(),
                        )
                    }
                }
            }
        }
    }

    private fun readTextResource(name: String): String =
        Application::class.java
            .getResource("/$name")
            ?.readText() ?: throw NotFoundException("Cannot load $name")

    private fun readBinResource(name: String): ByteArray =
        Application::class.java
            .getResource("/$name")
            ?.readBytes() ?: throw NotFoundException("Cannot load $name")

    // Read the template from the classpath and fill the {{placeholders}} in memory
    private fun renderIndex(
        ride: String,
        group: String,
        date: String,
        finish: String,
        address: String,
        filename: String?,
        retrievedAt: String,
    ): String =
        readTextResource("index.html")
            .replace("{{baseUrl}}", baseUrl)
            .replace("{{ride}}", ride.escapeHTML())
            .replace("{{group}}", group.escapeHTML())
            .replace("{{date}}", date.escapeHTML())
            .replace("{{finish}}", finish.escapeHTML())
            .replace("{{address}}", address.escapeHTML())
            .replace("{{urlFilename}}", filename.orEmpty().encodeURLPath())
            .replace("{{filename}}", filename.orEmpty().escapeHTML())
            .replace("{{urlRide}}", ride.replace(' ', '_').replace("#", "").encodeURLPath())
            .replace("{{retrievedAt}}", retrievedAt.escapeHTML())

    private fun synchronize(useCache: UseCache) {
        val today = LocalDate.now()
        superchillGravel =
            when (today.dayOfWeek) {
                DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY -> {
                    // Maps are generally published on Tuesday
                    finder.findNext(useCache) ?: finder.findPrevious(useCache)
                }

                else -> {
                    // Don't try to find the next ride, it doesn't exist for sure
                    // Since NP's server is slow, don't waste of time requesting it
                    // Synchronization delays sending the page back to the super
                    finder.findPrevious(useCache)
                }
            }
    }
}
