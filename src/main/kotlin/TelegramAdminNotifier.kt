import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.util.escapeHTML
import org.telegram.telegrambots.meta.api.methods.ParseMode
import org.telegram.telegrambots.meta.api.methods.send.SendMessage
import org.telegram.telegrambots.meta.generics.TelegramClient

class TelegramAdminNotifier(
    private val adminId: String,
    private val telegramClient: TelegramClient,
) : Notifier {
    private val logger = KotlinLogging.logger {}

    override fun notifyApplicationStarts() {
        send("<b>🔙 Back dans les bacs!</b>")
    }

    override fun notifyDownloadFromWebsite(
        filename: String,
        client: String,
    ) {
        send(
            """
            <b>📥 Download from the website</b>
            
            Filename = <code>${filename.escapeHTML()}</code>
            
            Client = <code>${client.escapeHTML()}</code>
            """.trimIndent(),
        )
    }

    private fun send(html: String) {
        val message =
            SendMessage
                .builder()
                .chatId(adminId)
                .text(html)
                .parseMode(ParseMode.HTML)
                .build()

        telegramClient.executeAsync(message).exceptionally { e ->
            logger.warn(e) {
                """
                Cannot send notification: $html
                Things to check:
                - is the adminId correct?
                - has the user started the bot?
                - are we connected to internet?
                - are we sending valid HTML?
                See the exception for more details.
                """.trimIndent()
            }
            null
        }
    }
}
