package com.spop.poverlay.session

import java.text.SimpleDateFormat
import java.util.*

data class TrackPoint(
    val timestamp: Long,
    val powerWatts: Float,
    val cadenceRpm: Float,
    val speedMps: Float,
    val distanceMeters: Float,
    val heartRateBpm: Int? = null,
    val calories: Int? = null
)

class WorkoutSession(
    val startTime: Long = System.currentTimeMillis()
) {
    private val points = mutableListOf<TrackPoint>()
    var endTime: Long? = null
        private set

    @Synchronized
    fun addPoint(
        power: Float,
        cadence: Float,
        speedMph: Float,
        cumulativeDistanceMeters: Float,
        hr: Int? = null,
        calories: Int? = null
    ) {
        val speedMps = speedMph * 0.44704f
        points.add(
            TrackPoint(
                timestamp = System.currentTimeMillis(),
                powerWatts = power,
                cadenceRpm = cadence,
                speedMps = speedMps,
                distanceMeters = cumulativeDistanceMeters,
                heartRateBpm = hr,
                calories = calories
            )
        )
    }

    @Synchronized
    fun finish(): Long {
        endTime = System.currentTimeMillis()
        return (endTime!! - startTime) / 1000
    }

    @Synchronized
    fun getPoints(): List<TrackPoint> = points.toList()

    fun toTcx(activityName: String = "Peloton Ride"): String {
        val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val startTimeStr = isoFormat.format(Date(startTime))
        val totalSecs = ((endTime ?: System.currentTimeMillis()) - startTime) / 1000.0
        val totalDistanceMeters = points.lastOrNull()?.distanceMeters ?: 0f
        val maxSpeedMps = points.maxOfOrNull { it.speedMps } ?: 0f
        val totalCalories = points.lastOrNull()?.calories ?: 0

        // HR stats for Lap
        val hrPoints = points.mapNotNull { it.heartRateBpm }.filter { it > 0 }
        val avgHr = if (hrPoints.isNotEmpty()) hrPoints.average().toInt() else null
        val maxHr = hrPoints.maxOrNull()

        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8"?>
<TrainingCenterDatabase xmlns="http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2"
  xmlns:ns3="http://www.garmin.com/xmlschemas/ActivityExtension/v2">
  <Activities>
    <Activity Sport="Biking">
      <Id>$startTimeStr</Id>
      <Lap StartTime="$startTimeStr">
        <TotalTimeSeconds>$totalSecs</TotalTimeSeconds>
        <DistanceMeters>$totalDistanceMeters</DistanceMeters>
        <MaximumSpeed>$maxSpeedMps</MaximumSpeed>
        <Calories>$totalCalories</Calories>
""")

        if (avgHr != null && avgHr > 0) {
            sb.append("""        <AverageHeartRateBpm>
          <Value>$avgHr</Value>
        </AverageHeartRateBpm>
""")
        }
        if (maxHr != null && maxHr > 0) {
            sb.append("""        <MaximumHeartRateBpm>
          <Value>$maxHr</Value>
        </MaximumHeartRateBpm>
""")
        }

        sb.append("""        <Intensity>Active</Intensity>
        <TriggerMethod>Manual</TriggerMethod>
        <Track>
""")

        for (pt in points) {
            val ptTimeStr = isoFormat.format(Date(pt.timestamp))
            sb.append("          <Trackpoint>\n")
            sb.append("            <Time>$ptTimeStr</Time>\n")
            sb.append("            <DistanceMeters>${"%.2f".format(Locale.US, pt.distanceMeters)}</DistanceMeters>\n")
            sb.append("            <Cadence>${pt.cadenceRpm.toInt()}</Cadence>\n")

            // Standard Garmin TCX HeartRateBpm XML element
            if (pt.heartRateBpm != null && pt.heartRateBpm > 0) {
                sb.append("            <HeartRateBpm>\n")
                sb.append("              <Value>${pt.heartRateBpm}</Value>\n")
                sb.append("            </HeartRateBpm>\n")
            }

            sb.append("            <Extensions>\n")
            sb.append("              <ns3:TPX>\n")
            sb.append("                <ns3:Speed>${"%.2f".format(Locale.US, pt.speedMps)}</ns3:Speed>\n")
            sb.append("                <ns3:Watts>${pt.powerWatts.toInt()}</ns3:Watts>\n")
            sb.append("              </ns3:TPX>\n")
            sb.append("            </Extensions>\n")
            sb.append("          </Trackpoint>\n")
        }

        sb.append("""        </Track>
      </Lap>
      <Notes>$activityName</Notes>
    </Activity>
  </Activities>
</TrainingCenterDatabase>""")

        return sb.toString()
    }
}
