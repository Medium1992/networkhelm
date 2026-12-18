package com.vasmarfas.networkhelm.routeros

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.routeros.api.ApiClient
import com.vasmarfas.networkhelm.routeros.api.RouterOsClient
import com.vasmarfas.networkhelm.routeros.console.ConsoleClient
import com.vasmarfas.networkhelm.routeros.console.Dialect
import com.vasmarfas.networkhelm.routeros.console.quoted
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface RouterComments {
    suspend fun read(path: String): Map<String, String>
    suspend fun replace(path: String, id: String, expected: String, replacement: String): Boolean

    companion object {
        val paths = listOf(
            "interface", "interface/bridge/port", "interface/list/member", "ip/address", "ip/arp",
            "ip/dhcp-server/lease", "ip/dns/static", "ip/route", "ip/firewall/address-list",
            "ip/firewall/filter", "ip/firewall/nat", "ip/firewall/mangle", "ip/firewall/raw",
            "ipv6/address", "ipv6/route", "ipv6/firewall/address-list", "ipv6/firewall/filter",
            "ipv6/firewall/mangle", "ipv6/firewall/raw", "queue/simple", "queue/tree",
            "ppp/secret", "ip/hotspot/user", "system/scheduler", "tool/netwatch",
        )
    }
}

class CommentVerificationFailed : IllegalStateException()

private val rowId = Regex("\\*[0-9A-Fa-f]+")

internal class RawComments(
    private val client: RouterOsClient,
    private val writable: Boolean,
    private val changed: (MenuPath) -> Unit,
) : RouterComments {
    private val editing = Mutex()

    override suspend fun read(path: String): Map<String, String> {
        require(path in RouterComments.paths)
        if (client is ApiClient) return client.readComments(path)
        val console = client as ConsoleClient
        val menu = "/" + path.replace('/', ' ')
        val rows = "[$menu find where comment~\".\" and dynamic!=yes]"
        if (console.dialect == Dialect.Classic && console.comments(":put [:len $rows]", false) == "0") return emptyMap()
        val convert = if (console.dialect == Dialect.Serialize) ":local h [:convert to=hex \$c]" else classicHex
        val script = ":foreach n in=$rows do={ :local c [$menu get \$n comment]; :if ([:len \$c] > 0) do={ " +
            "$convert; :put (\$n . \"|\" . [:len \$c] . \"|\" . \$h) } }"
        return console.comments(script, false).lineSequence().filter { it.isNotBlank() }.associate { line ->
            val parts = line.trim().split('|')
            require(parts.size == 3 && rowId.matches(parts[0]) && parts[1].toInt() * 2 == parts[2].length)
            parts[0] to parts[2].lowercase()
        }
    }

    private suspend fun ApiClient.readComments(path: String, id: String? = null): Map<String, String> {
        val words = listOf("/$path/print", "=.proplist=.id,comment,dynamic") + listOfNotNull(id?.let { "?.id=$it" })
        return comments(words).filter { !it["comment"].isNullOrEmpty() && it["dynamic"] != "true" }
            .associate { it.getValue(".id").also { key -> require(rowId.matches(key)) } to it.getValue("comment") }
    }

    override suspend fun replace(path: String, id: String, expected: String, replacement: String): Boolean = editing.withLock {
        if (!writable) throw DeviceException(ErrorCategory.PermissionDenied, "write")
        require(path in RouterComments.paths && rowId.matches(id) && expected.isNotEmpty() && replacement.isNotEmpty())
        val bytes = replacement.hexToByteArray()
        if (client is ApiClient) {
            if (client.readComments(path, id)[id] != expected) return@withLock false
            client.comments(listOf("/$path/set", "=.id=$id"), bytes)
            changed(MenuPath.parse(path))
            if (client.readComments(path, id)[id] != replacement) throw CommentVerificationFailed()
        } else {
            val console = client as ConsoleClient
            val menu = "/" + path.replace('/', ' ')
            val before = quoted(expected.hexToByteArray())
            val after = quoted(bytes)
            val script = ":foreach n in=[$menu find where .id=$id and dynamic!=yes] do={ " +
                ":if ([$menu get \$n comment] = $before) do={ $menu set \$n comment=$after; :put \"ok\" } }"
            if (console.comments(script, true) != "ok") return@withLock false
            changed(MenuPath.parse(path))
            if (console.comments(":put ([$menu get $id comment] = $after)", false) != "true") throw CommentVerificationFailed()
        }
        true
    }
}

// RouterOS 6 has no :convert. Keep every byte out of the terminal decoder, including CR and ESC.
private val classicHex by lazy {
    val alphabet = quoted(ByteArray(255) { (it + 1).toByte() })
    ":local a $alphabet; :local digits \"0123456789abcdef\"; :local h \"\"; " +
        ":for j from=0 to=([:len \$c] - 1) do={ :local p [:find \$a [:pick \$c \$j (\$j + 1)]]; " +
        ":local v 0; :if ([:typeof \$p] = \"num\") do={ :set v (\$p + 1) }; " +
        ":set h (\$h . [:pick \$digits (\$v / 16)] . [:pick \$digits (\$v % 16)]) }"
}
