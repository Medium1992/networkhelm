package com.vasmarfas.networkhelm.ui.assistant

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.math.BigInteger
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.RSAPublicKeySpec
import java.util.Base64
import kotlin.coroutines.ContinuationInterceptor

internal const val OPENAI_ISSUER = "https://auth.openai.com"
internal const val PLAN_RESOURCE = "https://api.openai.com/v1"
internal const val PLAN_CALLBACK = "/auth/callback"
private const val REGISTRATION = "dynamic_agent_client"
private val urlEncoder = Base64.getUrlEncoder().withoutPadding()
private val urlDecoder = Base64.getUrlDecoder()
private val random = SecureRandom()

private fun randomCode() = urlEncoder.encodeToString(ByteArray(32).also { random.nextBytes(it) })

internal fun Map<String, String>.form() = entries.joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") }

internal fun JsonObject.claim(name: String) = get(name)?.jsonPrimitive?.takeIf { it.isString }?.content.orEmpty()

internal class PlanLogin(private val host: String, private val issued: String) {
    val nonce = randomCode()
    private val verifier = randomCode()
    private val state = randomCode()
    private val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray())

    fun address(redirect: String): String {
        val fields = buildMap {
            put("client_id", issued.ifEmpty { REGISTRATION })
            if (issued.isEmpty()) put("agent_name_hint", "NetworkHelm")
            put("ext_agent_host_id", host)
            put("response_type", "code")
            put("redirect_uri", redirect)
            put("scope", "openid profile email offline_access resource.invoke chatgpt.tokens.use.direct")
            put("resource", PLAN_RESOURCE)
            put("state", state)
            put("nonce", nonce)
            put("code_challenge_method", "S256")
            put("code_challenge", urlEncoder.encodeToString(digest))
        }
        return OPENAI_ISSUER + "/api/accounts/authorize?" + fields.form()
    }

    fun exchange(redirect: String, request: String): Map<String, String>? {
        if (!request.startsWith("$PLAN_CALLBACK?") || '#' in request) return null
        val args = mutableMapOf<String, String>()
        try {
            for (entry in URI(request).rawQuery.split('&')) {
                val key = URLDecoder.decode(entry.substringBefore('='), "UTF-8")
                if (key in args) return null
                args[key] = URLDecoder.decode(entry.substringAfter('=', ""), "UTF-8")
            }
        } catch (e: IllegalArgumentException) {
            return null
        } catch (e: URISyntaxException) {
            return null
        }
        if (args["state"] != state) return null
        if ("error" in args) return emptyMap()
        val client = args["client_id"] ?: issued
        if (client.isBlank() || client == REGISTRATION || client.length > 512 || issued.isNotEmpty() && client != issued) return null
        val code = args["code"]?.takeIf { it.isNotBlank() } ?: return null
        return mapOf(
            "grant_type" to "authorization_code", "client_id" to client, "code" to code,
            "code_verifier" to verifier, "redirect_uri" to redirect, "resource" to PLAN_RESOURCE,
        )
    }

    suspend fun receive(message: String, open: (String) -> Unit): Map<String, String> {
        val caller = currentCoroutineContext()[ContinuationInterceptor] ?: Dispatchers.Main
        return withTimeout(300_000) {
            withContext(Dispatchers.IO) {
                ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).use { server ->
                    val hostPort = "127.0.0.1:" + server.localPort
                    val redirect = "http://" + hostPort + PLAN_CALLBACK
                    server.soTimeout = 400
                    withContext(caller) { open(address(redirect)) }
                    var result: Map<String, String>? = null
                    while (result == null) {
                        currentCoroutineContext().ensureActive()
                        try {
                            server.accept().use request@{ socket ->
                                socket.soTimeout = 1500
                                val input = socket.getInputStream().buffered()
                                val headers = StringBuilder()
                                val started = System.nanoTime()
                                while (headers.length < 16384) {
                                    currentCoroutineContext().ensureActive()
                                    if (System.nanoTime() - started > 3_000_000_000L) return@request
                                    val ch = input.read()
                                    if (ch < 0) return@request
                                    headers.append(ch.toChar())
                                    if (ch == 10 && headers.endsWith("\r\n\r\n")) break
                                }
                                val lines = headers.lines()
                                val line = lines.first().split(' ')
                                val hosts = lines.filter { it.startsWith("Host:", ignoreCase = true) }
                                val valid = headers.endsWith("\r\n\r\n") && line.size == 3 && line[0] == "GET" &&
                                    hosts.singleOrNull()?.substringAfter(':')?.trim() == hostPort
                                result = if (valid) exchange(redirect, line[1]) else null
                                val body = if (result == null) byteArrayOf() else message.toByteArray()
                                val status = if (result == null) "400 Bad Request" else "200 OK"
                                val response = "HTTP/1.1 $status\r\nContent-Type: text/plain; charset=utf-8\r\n" +
                                    "Cache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\nContent-Length: ${body.size}\r\n\r\n"
                                socket.getOutputStream().write(response.toByteArray() + body)
                            }
                        } catch (e: IOException) {
                            currentCoroutineContext().ensureActive()
                            if (server.isClosed) throw e
                        }
                    }
                    requireNotNull(result).also { require(it.isNotEmpty()) }
                }
            }
        }
    }
}

internal fun validateIdentity(token: String, keys: JsonObject, client: String, nonce: String?, now: Long): JsonObject {
    val pieces = token.split('.')
    require(pieces.size == 3 && token.length <= 32768)
    fun parse(i: Int) = Json.parseToJsonElement(urlDecoder.decode(pieces[i]).decodeToString()).jsonObject
    val header = parse(0)
    val kid = header.claim("kid")
    require(kid.isNotBlank() && header.claim("alg") == "RS256" && "crit" !in header)
    val key = keys.getValue("keys").jsonArray.map { it.jsonObject }.single { it.claim("kid") == kid }
    require(key.claim("kty") == "RSA" && key.claim("use") in setOf("", "sig") && key.claim("alg") in setOf("", "RS256"))
    fun number(name: String) = BigInteger(1, urlDecoder.decode(key.claim(name)))
    val spec = RSAPublicKeySpec(number("n"), number("e"))
    require(spec.modulus.bitLength() in 2048..8192)
    val signature = Signature.getInstance("SHA256withRSA")
    signature.initVerify(KeyFactory.getInstance("RSA").generatePublic(spec))
    signature.update((pieces[0] + "." + pieces[1]).toByteArray())
    require(signature.verify(urlDecoder.decode(pieces[2])))
    val identity = parse(1)
    val aud = identity.getValue("aud")
    val audiences = if (aud is JsonArray) aud.map { it.jsonPrimitive.content } else listOf(aud.jsonPrimitive.content)
    require(client in audiences && identity.claim("iss") == OPENAI_ISSUER)
    if (audiences.size > 1 || "azp" in identity) require(identity.claim("azp") == client)
    require(identity.getValue("exp").jsonPrimitive.content.toLong() > now)
    if ("nbf" in identity) require(identity.getValue("nbf").jsonPrimitive.content.toLong() <= now)
    if (nonce != null) require(identity.claim("nonce") == nonce)
    require(identity.claim("sub").isNotBlank())
    return identity
}
