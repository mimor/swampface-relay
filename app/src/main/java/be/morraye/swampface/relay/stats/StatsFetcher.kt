package be.morraye.swampface.relay.stats

import java.io.IOException
import java.net.URLEncoder
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** One HTTP GET; throws [IOException] when the network cannot be reached. */
fun interface HttpGet {
  @Throws(IOException::class)
  fun get(url: String): HttpResponse
}

class HttpResponse(val status: Int, val body: String)

sealed interface FetchResult {
  data class Fetched(val statsFile: String) : FetchResult
  data object NoNetwork : FetchResult
  data class ServerTrouble(val status: Int) : FetchResult

  /** The users endpoint answered, but not in the shape the mapping knows. */
  data class EndpointChanged(val detail: String) : FetchResult
  data class UnknownMember(val member: String) : FetchResult
}

/**
 * Fetches a member's stats from swamp-club.com and condenses them into the stats file.
 * The only place that knows the shape of the users endpoint.
 */
class StatsFetcher(private val http: HttpGet) {
  fun fetch(member: String, intervalMinutes: Int, nowEpochSeconds: Long): FetchResult {
    val response = try {
      http.get(usersUrl(member))
    } catch (e: IOException) {
      return FetchResult.NoNetwork
    }
    if (response.status == 404) return FetchResult.UnknownMember(member)
    if (response.status != 200) return FetchResult.ServerTrouble(response.status)
    val statsFile = try {
      toStatsFile(response.body, member, intervalMinutes, nowEpochSeconds)
    } catch (e: ShapeException) {
      return FetchResult.EndpointChanged(e.message ?: "unexpected response")
    }
    return FetchResult.Fetched(statsFile)
  }

  private class ShapeException(message: String) : Exception(message)

  private fun toStatsFile(
    body: String,
    member: String,
    intervalMinutes: Int,
    nowEpochSeconds: Long,
  ): String {
    val user = try {
      Json.parseToJsonElement(body) as? JsonObject
    } catch (e: SerializationException) {
      null
    } ?: throw ShapeException("response is not a JSON object")
    val standingUnavailable = (user["standingUnavailable"] as? JsonPrimitive)?.booleanOrNull == true
    val rank = if (standingUnavailable) {
      null
    } else {
      user.uint32("canonicalScore") to user.obj("tierData").string("tierName")
    }
    val pass = seasonPass(user)
    return buildJsonObject {
      put("v", 1)
      put("ts", nowEpochSeconds)
      put("interval", intervalMinutes)
      put("member", member)
      if (rank != null) {
        putJsonObject("rank") {
          put("score", rank.first)
          put("tier", rank.second)
        }
      }
      if (pass != null) {
        putJsonObject("pass") {
          put("tier", pass.uint32("currentTier"))
          put("of", pass.uint32("totalTiers"))
          put("into", pass.uint32("xpIntoCurrent"))
          put("span", pass.uint32("xpForNext"))
        }
      }
    }.toString()
  }

  /**
   * The season pass sits under a campaign-named key (`genesisPass` in the first season), so any
   * top-level `<campaign>Pass` object with a current tier counts. None at all means no pass.
   */
  private fun seasonPass(user: JsonObject): JsonObject? =
    user.entries
      .filter { (key, value) -> key.endsWith("Pass") && value is JsonObject }
      .map { it.value as JsonObject }
      .firstOrNull { "currentTier" in it }

  private fun JsonObject.obj(key: String): JsonObject =
    this[key] as? JsonObject ?: throw ShapeException("no object \"$key\"")

  private fun JsonObject.primitive(key: String): JsonPrimitive =
    (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }
      ?: throw ShapeException("no value \"$key\"")

  /**
   * A whole number the face can read: it takes every stats number as an unsigned 32-bit value
   * (docs/stats-file.md), so anything outside 0 to 4294967295 means the endpoint changed rather
   * than a file the face would refuse.
   */
  private fun JsonObject.uint32(key: String): Long {
    val value = primitive(key).longOrNull ?: throw ShapeException("\"$key\" is not a whole number")
    if (value !in 0..UINT32_MAX) throw ShapeException("\"$key\" is $value, outside 0 to $UINT32_MAX")
    return value
  }

  private fun JsonObject.string(key: String): String =
    primitive(key).takeIf { it.isString }?.content ?: throw ShapeException("\"$key\" is not text")

  companion object {
    private const val USERS_ENDPOINT = "https://swamp-club.com/api/v1/users/"

    /** The largest number the face reads. */
    const val UINT32_MAX = 4_294_967_295L

    /** Usernames are case-sensitive on swamp-club, so the name is only percent-encoded. */
    fun usersUrl(member: String): String =
      USERS_ENDPOINT + URLEncoder.encode(member, "UTF-8").replace("+", "%20")
  }
}
