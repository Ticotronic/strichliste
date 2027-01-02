package de.ticotronic.strichliste

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Base64

/** [userId] kann vom Anmeldenamen abweichen (z. B. Anmeldung per E-Mail) und steht im WebDAV-Pfad. */
data class Account(val server: String, val loginName: String, val appPassword: String, val userId: String)

class HttpError(val code: Int) : IOException("HTTP $code")

/** Alle Aufrufe blockieren und gehören auf einen Hintergrund-Thread. */
class Nextcloud(private val account: Account) {
    data class File(val text: String, val etag: String)

    private val auth = "Basic " + Base64.getEncoder().encodeToString("${account.loginName}:${account.appPassword}".toByteArray())
    private val url = "${account.server}/remote.php/dav/files/${encode(account.userId)}/$FILE"

    /** Null, wenn es die Datei noch nicht gibt. */
    fun read(): File? {
        // identity: Komprimierende Webserver hängen sonst "-gzip" an das ETag, und das spätere If-Match schlägt fehl.
        val r = http("GET", url, mapOf("Authorization" to auth, "Accept-Encoding" to "identity"))
        if (r.code == 404) return null
        if (r.code != 200) throw HttpError(r.code)
        return File(r.body, r.etag ?: throw IOException("Server liefert kein ETag"))
    }

    /** Schreibt nur, wenn die Datei noch den gelesenen Stand hat ([etag] null: noch nicht existiert). False: inzwischen geändert. */
    fun write(text: String, etag: String?): Boolean {
        val condition = if (etag == null) "If-None-Match" to "*" else "If-Match" to etag
        val r = http("PUT", url, mapOf("Authorization" to auth, "Content-Type" to "application/json", condition), text)
        if (r.code == 412) return false
        if (r.code !in 200..299) throw HttpError(r.code)
        return true
    }

    /** Macht das App-Passwort auf dem Server ungültig. */
    fun revoke() {
        http("DELETE", "${account.server}/ocs/v2.php/core/apppassword", mapOf("Authorization" to auth, "OCS-APIRequest" to "true"))
    }

    /** Anmeldung im Browser (Login Flow v2): Die App sieht nie das richtige Passwort und funktioniert auch mit Zwei-Faktor. */
    class Login private constructor(val page: String, private val endpoint: String, private val token: String) {
        /** Null, solange die Anmeldung im Browser noch nicht bestätigt ist. */
        fun poll(): Account? {
            val r = http("POST", endpoint, mapOf("Content-Type" to "application/x-www-form-urlencoded"), "token=${encode(token)}")
            if (r.code == 404) return null
            if (r.code != 200) throw HttpError(r.code)
            val o = JSONObject(r.body)
            val name = o.getString("loginName")
            val password = o.getString("appPassword")
            val server = sameScheme(o.getString("server").trimEnd('/'), endpoint)
            return Account(server, name, password, userId(server, name, password))
        }

        companion object {
            fun start(server: String): Login {
                val r = http("POST", "$server/index.php/login/v2", emptyMap(), "")
                if (r.code != 200) throw HttpError(r.code)
                val o = JSONObject(r.body)
                val poll = o.getJSONObject("poll")
                return Login(sameScheme(o.getString("login"), server), sameScheme(poll.getString("endpoint"), server), poll.getString("token"))
            }

            private fun userId(server: String, name: String, password: String): String {
                val auth = "Basic " + Base64.getEncoder().encodeToString("$name:$password".toByteArray())
                val r = http("GET", "$server/ocs/v2.php/cloud/user?format=json", mapOf("Authorization" to auth, "OCS-APIRequest" to "true"))
                if (r.code != 200) throw HttpError(r.code)
                return JSONObject(r.body).getJSONObject("ocs").getJSONObject("data").getString("id")
            }
        }
    }

    companion object {
        const val FILE = "Strichliste.json"

        /** Macht aus der Eingabe eine Basisadresse; null, wenn sie keine brauchbare https-Adresse ist. */
        fun normalize(input: String): String? {
            var s = input.trim()
            if (s.startsWith("http://", ignoreCase = true)) return null
            if (!s.startsWith("https://", ignoreCase = true)) s = "https://$s"
            s = "https://" + s.substring(8).substringBefore('?').substringBefore('#').substringBefore("/index.php").substringBefore("/apps/")
                .substringBefore("/remote.php").trimEnd('/').removeSuffix("/login").trimEnd('/')
            val host = runCatching { URL(s).host }.getOrNull().orEmpty()
            return s.takeIf { host.isNotEmpty() && ' ' !in s }
        }

        /** Hinter einem Reverse-Proxy melden manche Server http-Adressen; nie unverschlüsselt weitermachen. */
        private fun sameScheme(url: String, reference: String) =
            if (reference.startsWith("https://") && url.startsWith("http://")) "https://" + url.substring(7) else url

        private fun encode(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

        private class Response(val code: Int, val body: String, val etag: String?)

        private fun http(method: String, url: String, headers: Map<String, String>, body: String? = null): Response {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.requestMethod = method
                c.connectTimeout = 15_000
                c.readTimeout = 30_000
                c.useCaches = false
                c.setRequestProperty("User-Agent", "Strichliste (Android)") // So heißt das App-Passwort in der Nextcloud
                for ((k, v) in headers) c.setRequestProperty(k, v)
                if (body != null) {
                    val bytes = body.toByteArray()
                    c.doOutput = true
                    c.setFixedLengthStreamingMode(bytes.size)
                    c.outputStream.use { it.write(bytes) }
                }
                val code = c.responseCode
                val text = (if (code < 400) c.inputStream else c.errorStream)?.use { it.readBytes().decodeToString() }.orEmpty()
                return Response(code, text, c.getHeaderField("ETag"))
            } finally {
                c.disconnect()
            }
        }
    }
}
