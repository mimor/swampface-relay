package be.morraye.swampface.relay.stats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertTrue
import org.junit.Test

class StatsFetcherTest {
  private val recorded = javaClass.getResource("/users-response.json")!!.readText()
  private val now = 1765814280L

  /** The recorded response with [change] applied to its top-level fields. */
  private fun recordedWith(change: MutableMap<String, JsonElement>.() -> Unit): String {
    val fields = Json.parseToJsonElement(recorded).jsonObject.toMutableMap()
    fields.change()
    return JsonObject(fields).toString()
  }

  private fun fetchBody(body: String, status: Int = 200) =
    StatsFetcher { HttpResponse(status, body) }.fetch("mimor", 10, now)

  @Test
  fun recordedUsersResponseBecomesTheStatsFile() {
    val fetcher = StatsFetcher { HttpResponse(200, recorded) }

    val result = fetcher.fetch("mimor", 10, now)

    assertEquals(
      FetchResult.Fetched(
        """{"v":1,"ts":1765814280,"interval":10,"member":"mimor",""" +
          """"rank":{"score":718454,"tier":"Murk Beast"},""" +
          """"pass":{"tier":12,"of":15,"into":240,"span":750}}""",
      ),
      result,
    )
  }

  @Test
  fun usernameIsSentWithItsCaseAndA404MeansUnknownMember() {
    var asked = ""
    val fetcher = StatsFetcher { url ->
      asked = url
      HttpResponse(404, """{"message":"user not found"}""")
    }

    val result = fetcher.fetch("MIMOR", 10, now)

    assertEquals("https://swamp-club.com/api/v1/users/MIMOR", asked)
    assertEquals(FetchResult.UnknownMember("MIMOR"), result)
  }

  @Test
  fun noNetworkWhenTheRequestCannotBeMade() {
    val fetcher = StatsFetcher { throw java.net.UnknownHostException("swamp-club.com") }

    assertSame(FetchResult.NoNetwork, fetcher.fetch("mimor", 10, now))
  }

  @Test
  fun endpointChangedShapeWhenTheScoreIsMissing() {
    val result = fetchBody(recordedWith { remove("canonicalScore") })

    assertTrue(result.toString(), result is FetchResult.EndpointChanged)
  }

  @Test
  fun noSeasonPassMeansRankOnly() {
    val result = fetchBody(recordedWith { remove("genesisPass") })

    assertEquals(
      FetchResult.Fetched(
        """{"v":1,"ts":1765814280,"interval":10,"member":"mimor",""" +
          """"rank":{"score":718454,"tier":"Murk Beast"}}""",
      ),
      result,
    )
  }

  @Test
  fun aSeasonPassUnderANewCampaignNameIsStillFound() {
    val result = fetchBody(
      recordedWith {
        val pass = remove("genesisPass")!!
        put("bogwaterPass", pass)
      },
    )

    assertTrue(result.toString(), result.toString().contains(""""pass":{"tier":12,"of":15"""))
  }

  @Test
  fun standingUnavailableMeansNoRank() {
    val result = fetchBody(
      recordedWith {
        put("standingUnavailable", JsonPrimitive(true))
        remove("canonicalScore")
        put("tierData", JsonNull)
      },
    )

    assertEquals(
      FetchResult.Fetched(
        """{"v":1,"ts":1765814280,"interval":10,"member":"mimor",""" +
          """"pass":{"tier":12,"of":15,"into":240,"span":750}}""",
      ),
      result,
    )
  }

  @Test
  fun anyOtherStatusIsServerTrouble() {
    assertEquals(FetchResult.ServerTrouble(503), fetchBody("<html>busy</html>", status = 503))
  }

  @Test
  fun endpointChangedShapeWhenTheBodyIsNotAnObject() {
    assertTrue(fetchBody("<html>moved</html>") is FetchResult.EndpointChanged)
    assertTrue(fetchBody("[]") is FetchResult.EndpointChanged)
  }

  @Test
  fun endpointChangedShapeWhenTheRankTierNameIsMissing() {
    val result = fetchBody(recordedWith { put("tierData", JsonObject(mapOf("tier" to JsonPrimitive(4)))) })

    assertTrue(result.toString(), result is FetchResult.EndpointChanged)
  }

  /** The recorded response with [field] of the season pass set to [value]. */
  private fun recordedWithPass(field: String, value: Long) = recordedWith {
    val pass = this["genesisPass"]!!.jsonObject.toMutableMap()
    pass[field] = JsonPrimitive(value)
    put("genesisPass", JsonObject(pass))
  }

  @Test
  fun numbersUpToTheFacesLimitAreWrittenAsTheyAre() {
    val result = fetchBody(recordedWithPass("xpForNext", 4_294_967_295L))

    assertTrue(result.toString(), result.toString().contains(""""span":4294967295}"""))
  }

  @Test
  fun aScoreTooBigForTheFaceIsAnEndpointChange() {
    val result = fetchBody(recordedWith { put("canonicalScore", JsonPrimitive(4_294_967_296L)) })

    assertTrue(result.toString(), result is FetchResult.EndpointChanged)
    assertTrue(result.toString(), result.toString().contains("canonicalScore"))
  }

  @Test
  fun aNegativeScoreIsAnEndpointChange() {
    val result = fetchBody(recordedWith { put("canonicalScore", JsonPrimitive(-1)) })

    assertTrue(result.toString(), result is FetchResult.EndpointChanged)
  }

  @Test
  fun aNegativeSeasonPassNumberIsAnEndpointChange() {
    for (field in listOf("currentTier", "totalTiers", "xpIntoCurrent", "xpForNext")) {
      val result = fetchBody(recordedWithPass(field, -5))

      assertTrue("$field: $result", result is FetchResult.EndpointChanged)
      assertTrue("$field: $result", result.toString().contains(field))
    }
  }

  @Test
  fun aFinishedSeasonPassHasNoSpanLeft() {
    val result = fetchBody(
      recordedWith {
        val pass = this["genesisPass"]!!.jsonObject.toMutableMap()
        pass["currentTier"] = JsonPrimitive(15)
        pass["nextTier"] = JsonNull
        pass["xpIntoCurrent"] = JsonPrimitive(1300)
        pass["xpForNext"] = JsonPrimitive(0)
        pass["toNext"] = JsonPrimitive(0)
        put("genesisPass", JsonObject(pass))
      },
    )

    assertTrue(result.toString(), result.toString().contains(""""pass":{"tier":15,"of":15,"into":1300,"span":0}"""))
  }
}
