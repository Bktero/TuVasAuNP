import biketeam.Client
import biketeam.data.Group
import biketeam.data.Ride
import io.github.oshai.kotlinlogging.KotlinLogging
import io.jenetics.jpx.GPX
import org.json.JSONException
import java.io.IOException
import java.nio.file.Path
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.absolute
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteRecursively
import kotlin.io.path.div
import kotlin.io.path.moveTo

enum class UseCache {
    YES,
    NO,
}

@OptIn(ExperimentalPathApi::class)
class SuperchillGravelFinder(
    val downloadDirectory: Path,
) {
    private val client = Client()
    private val cache = HashMap<LocalDate, SuperchillGravel>()
    private val logger = KotlinLogging.logger {}

    init {
        // Delete all files downloaded during a previous execution
        downloadDirectory.deleteRecursively()

        // Recreate the download directory
        logger.debug { "Creating directory $downloadDirectory..." }
        downloadDirectory.createDirectories()
    }

    @Synchronized
    fun find(
        date: LocalDate,
        useCache: UseCache,
    ): SuperchillGravel? {
        when (useCache) {
            UseCache.YES -> {
                val cached = cache[date]
                if (cached != null) {
                    logger.debug { "Found cache entry for date $date" }
                    return cached
                }
            }

            UseCache.NO -> {
                logger.info { "Cache is not used" }
            }
        }

        logger.debug { "No cache entry for $date, downloading..." }
        val downloaded =
            try {
                download(date)
            } catch (e: IOException) {
                logger.error(e) { "Cannot reach the NP server for $date: ${e.message}" }
                null
            } catch (e: JSONException) {
                logger.error(e) { "Unexpected answer from the NP server for $date: ${e.message}" }
                null
            }

        if (downloaded == null) {
            logger.warn { "Cannot find something to download for $date" }
        } else {
            cache[date] = downloaded
        }

        return downloaded
    }

    fun findNext(useCache: UseCache): SuperchillGravel? {
        val date = dateOfNextWednesday()
        return find(date, useCache)
    }

    fun findPrevious(useCache: UseCache): SuperchillGravel? {
        var date = dateOfNextWednesday()

        repeat(10) {
            // max 10 weeks, or max 10 tries if NP server is down or unresponsive
            date = date.minusWeeks(1) // travel back in time
            val spg = find(date, useCache)
            if (spg != null) {
                return spg
            }
        }

        return null
    }

    private fun dateOfNextWednesday(): LocalDate {
        var date = LocalDate.now()
        while (date.dayOfWeek != DayOfWeek.WEDNESDAY) {
            date = date.plusDays(1)
        }
        return date
    }

    private fun download(date: LocalDate): SuperchillGravel? {
        val rides = client.requestRides(date)
        val (ride, group) = findSuperchillGravelRideAndGroup(rides) ?: return null

        // Find the map
        val map =
            if (group.map != null) {
                // Download the file
                val temp = client.requestMapFile(group.map)
                val shortRideTitle = ride.title.replace("N-Peloton", "NP")
                val name = "$shortRideTitle Superchill Gravel"
                val target = downloadDirectory / "$name.gpx"
                // 'overwrite = true' because cache is not used all the time, so the file may already exist.
                // This is the point of bypassing the cache sometimes: the maps can be updated after
                // their initial publication, so we want to download the updated maps and overwrite the old ones.
                temp.moveTo(target, overwrite = true)
                logger.debug { "Map is now available here: ${target.absolute()}" }

                // Change the metadata and track name
                val gpx = GPX.read(target)

                val updatedGpx =
                    gpx
                        .toBuilder()
                        .metadata { metadataBuilder -> metadataBuilder.name(name) }
                        .trackFilter()
                        .map { track -> track.toBuilder().name(name).build() }
                        .build()
                        .build()

                GPX.write(updatedGpx, target)

                // Return the file
                target
            } else {
                null
            }

        // Find the bar
        val entries = client.requestFeed()
        val bar =
            entries
                .find {
                    // The title and the date are the same, we have normally found our entry
                    it.title == ride.title && it.date == ride.date
                }?.endPlace

        return SuperchillGravel(ride, group, map, bar, LocalDateTime.now())
    }

    private fun findSuperchillGravelRideAndGroup(rides: List<Ride>): Pair<Ride, Group>? {
        for (ride in rides) {
            for (group in ride.groups) {
                val name = group.name.lowercase()
                if (name.contains("super") && name.contains("chill") && name.contains("gravel")) {
                    return Pair(ride, group)
                }
            }
        }

        return null
    }
}
