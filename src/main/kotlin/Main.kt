import io.github.oshai.kotlinlogging.KotlinLogging
import org.telegram.telegrambots.client.okhttp.OkHttpTelegramClient
import org.telegram.telegrambots.longpolling.TelegramBotsLongPollingApplication
import org.telegram.telegrambots.meta.exceptions.TelegramApiException
import org.telegram.telegrambots.meta.generics.TelegramClient
import kotlin.io.path.Path

private val logger = KotlinLogging.logger {}

fun main() {
    logger.info { "Starting TuVasAuNP..." }

    val configuration = Configuration.getFromEnv()
    val telegramClient: TelegramClient = OkHttpTelegramClient(configuration.token)
    val notifier: Notifier = TelegramAdminNotifier(configuration.adminId, telegramClient)

    // Download the latest maps
    //
    // It takes a few seconds to get it from NP's server.
    // The first `/ride` or `/rattrapage` commands in the bot, or the first request to our web server
    // won't pay the delay of downloading by having in cache.
    val finder = SuperchillGravelFinder(Path("working/downloads"))
    finder.findPrevious(UseCache.NO)
    finder.findNext(UseCache.NO)

    // Run the webserver
    val server = WebServer(finder, port = 8080, baseUrl = configuration.baseUrl, notifier)
    server.start()

    // Run the bot
    runTelegramBot(telegramClient, configuration, finder)

    // The application is up \o/
    notifier.notifyApplicationStarts()
}

private fun runTelegramBot(
    telegramClient: TelegramClient,
    configuration: Configuration,
    finder: SuperchillGravelFinder,
) {
    val bot = Bot(telegramClient, configuration.adminId, configuration.userIds, finder)
    val app = TelegramBotsLongPollingApplication()

    try {
        app.registerBot(configuration.token, bot)
    } catch (e: TelegramApiException) {
        e.printStackTrace()
        logger.error {
            """
            "
            Cannot start telegram bot: ${e.message}
            Are you connected to the Internet?
            """.trimIndent()
        }
    }
}
