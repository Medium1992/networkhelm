package com.vasmarfas.networkhelm.assistant

import com.vasmarfas.networkhelm.sync.Pinning
import com.vasmarfas.networkhelm.sync.httpClient
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.utils.io.readBuffer
import kotlinx.io.readByteArray

private const val PAGE_LIMIT = 1024 * 1024
private const val RPC_LIMIT = 256 * 1024

class ReferenceReply(val text: String, val session: String? = null)

class ReferenceClient {
    private val http = httpClient(Pinning(null))

    suspend fun request(url: String, body: String? = null, version: String? = null, session: String? = null): ReferenceReply {
        val limit = if (body == null) PAGE_LIMIT else RPC_LIMIT
        return http.prepareRequest(url) {
            if (body != null) {
                method = HttpMethod.Post
                contentType(ContentType.Application.Json)
                header("Accept", "application/json, text/event-stream")
                if (version != null) header("MCP-Protocol-Version", version)
                if (session != null) header("Mcp-Session-Id", session)
                setBody(body)
            }
        }.execute { response ->
            require(response.status.value in 200..299)
            require((response.headers["Content-Length"]?.toLongOrNull() ?: 0) <= limit)
            val channel = response.bodyAsChannel()
            val bytes = channel.readBuffer(limit.toLong() + 1).readByteArray()
            require(channel.closedCause == null && bytes.size <= limit)
            ReferenceReply(bytes.decodeToString(throwOnInvalidSequence = true), response.headers["Mcp-Session-Id"])
        }
    }

    fun close() = http.close()
}
