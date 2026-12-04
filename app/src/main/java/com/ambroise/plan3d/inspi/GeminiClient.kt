package com.ambroise.plan3d.inspi

import com.ambroise.plan3d.model.HouseLLM
import com.ambroise.plan3d.model.HouseProgram
import com.ambroise.plan3d.model.LlmResult
import java.net.HttpURLConnection
import java.net.URL

/** Envoi de la description à Gemini (à appeler hors du fil principal). La clé est celle d'Ambroise, saisie dans l'appli. */
object GeminiClient {

    sealed class Outcome {
        class Ok(val r: LlmResult) : Outcome()
        class Fail(val reason: String) : Outcome()
    }

    fun ask(key: String, text: String, base: HouseProgram): Outcome {
        val body = HouseLLM.buildRequest(text, base).toString().toByteArray(Charsets.UTF_8)
        val conn = try { URL(HouseLLM.endpoint()).openConnection() as HttpURLConnection } catch (e: Exception) { return Outcome.Fail("pas de réseau") }
        return try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 8000
            conn.readTimeout = 15000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("x-goog-api-key", key)
            conn.outputStream.use { it.write(body) }
            val code = conn.responseCode
            when {
                code == 429 -> Outcome.Fail("quota atteint, réessaie plus tard")
                code in listOf(400, 401, 403) -> Outcome.Fail("clé refusée")
                code !in 200..299 -> Outcome.Fail("service indisponible ($code)")
                else -> {
                    val raw = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    HouseLLM.parseResponse(raw, base)?.let { Outcome.Ok(it) } ?: Outcome.Fail("réponse illisible")
                }
            }
        } catch (e: java.net.SocketTimeoutException) {
            Outcome.Fail("délai dépassé")
        } catch (e: java.io.IOException) {
            Outcome.Fail("pas de réseau")
        } finally {
            conn.disconnect()
        }
    }
}
