interface Notifier {
    fun notifyApplicationStarts()

    fun notifyDownloadFromWebsite(
        filename: String,
        client: String,
    )
}
