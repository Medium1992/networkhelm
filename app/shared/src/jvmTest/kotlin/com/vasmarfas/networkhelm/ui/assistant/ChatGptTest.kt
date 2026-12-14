package com.vasmarfas.networkhelm.ui.assistant

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val LOGIN_URL = "https://auth.openai.com/oauth/authorize?response_type=code&client_id=test&state=state&code_challenge=test&code_challenge_method=S256&redirect_uri=http%3A%2F%2F127.0.0.1%3A1455%2Fauth%2Fcallback"
private const val THREAD = """{"thread":{"id":"a","ephemeral":true,"environments":[],"path":null,"modelProvider":"openai"},"modelProvider":"openai","model":"test","instructionSources":[],"approvalPolicy":"never","activePermissionProfile":{"id":"networkhelm"},"sandbox":{"type":"readOnly","networkAccess":false}}"""
private const val ACCOUNT = """{"account":{"type":"chatgpt"}}"""

class ChatGptTest {
    private val work = File("chatgpt-test").absoluteFile
    private val sent = mutableListOf<JsonObject>()
    private val replies = ArrayDeque<JsonObject>()
    private val rpc = ChatGptRpc(sent::add) { replies.removeFirst() }

    private fun receive(json: String) {
        replies.addLast(Json.parseToJsonElement(json).jsonObject)
    }

    private fun reply(id: Int, json: String) = receive("""{"id":$id,"result":$json}""")

    private fun start() {
        reply(1, ACCOUNT)
        reply(2, THREAD)
        reply(3, """{"data":[],"nextCursor":null}""")
        reply(4, """{"turn":{"id":"t"}}""")
    }

    @Test
    fun catalogUsesVisibleModelsWithTheirEffortsAcrossPages() = runBlocking {
        reply(1, ACCOUNT)
        reply(2, """{"data":[{"id":"a","model":"first","displayName":"First","supportedReasoningEfforts":[{"reasoningEffort":"high"}]},{"id":"b","hidden":true}],"nextCursor":"next"}""")
        reply(3, """{"data":[{"id":"last"}],"nextCursor":null}""")
        assertEquals(listOf(PlanModel("first", "First", listOf("high")), PlanModel("last", "last")), rpc.models())
        assertEquals("next", sent.last().part("params").text("cursor"))
    }

    @Test
    fun onlyTextAndNoEnvironment() = runBlocking {
        start()
        receive("""{"method":"item/completed","params":{"threadId":"a","turnId":"t","item":{"type":"agentMessage","phase":"commentary","text":"wait"}}}""")
        receive("""{"method":"item/completed","params":{"threadId":"a","turnId":"t","item":{"type":"agentMessage","phase":"final_answer","text":"ok"}}}""")
        receive("""{"method":"item/completed","params":{"threadId":"b","turnId":"t","item":{"type":"agentMessage","text":"other"}}}""")
        receive("""{"method":"turn/completed","params":{"threadId":"a","turn":{"id":"t","status":"completed"}}}""")
        val prompt = "line\n\"method\":\"exec\""
        assertEquals("ok", rpc.ask(work, prompt, "test", "high"))
        assertEquals(listOf("account/read", "thread/start", "mcpServerStatus/list", "turn/start"), sent.map { it.text("method") })
        val thread = sent[1].part("params")
        assertEquals("never", thread.text("approvalPolicy"))
        assertEquals("networkhelm", thread.text("permissions"))
        assertEquals("test", thread.text("model"))
        assertEquals(true, thread.flag("ephemeral"))
        for (key in listOf("dynamicTools", "selectedCapabilityRoots", "runtimeWorkspaceRoots", "environments")) {
            assertEquals(JsonArray(emptyList()), thread[key])
        }
        val turn = sent.last().part("params")
        assertEquals("high", turn.text("effort"))
        assertEquals(JsonArray(emptyList()), turn["environments"])
        val input = (turn["input"] as JsonArray).single().jsonObject
        assertEquals("text", input.text("type"))
        assertEquals(prompt, input.text("text"))
    }

    @Test
    fun noPromptOnUnsafeThread() = runBlocking {
        for (change in listOf(
            """"environments":[]""" to """"environments":[{}]""",
            """"instructionSources":[]""" to """"instructionSources":["file"]""",
            "readOnly" to "workspaceWrite",
            "networkhelm" to "other",
            "openai" to "other",
            "test" to "different",
            "false" to "true",
        )) {
            sent.clear()
            reply(1, ACCOUNT)
            reply(2, THREAD.replace(change.first, change.second))
            val fresh = ChatGptRpc(sent::add) { replies.removeFirst() }
            val failure = assertFailsWith<ChatGptException> { fresh.ask(work, "private", "test") }
            assertEquals(ChatGptStatus.Unsafe, failure.status)
            assertFalse(sent.toString().contains("private"))
        }
    }

    @Test
    fun refusesMcpAndServerRequests() = runBlocking {
        reply(1, ACCOUNT)
        reply(2, THREAD)
        reply(3, """{"data":[{}],"nextCursor":null}""")
        assertEquals(ChatGptStatus.Unsafe, assertFailsWith<ChatGptException> { rpc.ask(work, "private", null) }.status)
        assertFalse(sent.toString().contains("private"))
        receive("""{"method":"item/commandExecution/requestApproval","id":9,"params":{}}""")
        assertEquals(ChatGptStatus.Unsafe, assertFailsWith<ChatGptException> { rpc.status() }.status)
        assertTrue(sent.none { "result" in it })
    }

    @Test
    fun interruptOnCancel() = runBlocking {
        start()
        val waiting = ChatGptRpc(sent::add) { replies.removeFirstOrNull() ?: awaitCancellation() }
        val request = launch(start = CoroutineStart.UNDISPATCHED) { waiting.ask(work, "private", null) }
        assertEquals("turn/start", sent.last().text("method"))
        request.cancelAndJoin()
        assertEquals("turn/interrupt", sent.last().text("method"))
        assertEquals("t", sent.last().part("params").text("turnId"))
    }

    @Test
    fun toolExecutionIsNotAnAnswer() = runBlocking {
        start()
        receive("""{"method":"item/started","params":{"threadId":"a","turnId":"t","item":{"type":"fileChange"}}}""")
        assertEquals(ChatGptStatus.Unsafe, assertFailsWith<ChatGptException> { rpc.ask(work, "private", null) }.status)
        assertEquals("turn/interrupt", sent.last().text("method"))
    }

    @Test
    fun rejectsReplacedLoginAndCallback() {
        checkChatGptLoginUrl(LOGIN_URL)
        for (url in listOf(
            LOGIN_URL.replace("https:", "http:"),
            LOGIN_URL.replace("auth.openai.com", "auth.openai.com.example.org"),
            LOGIN_URL.replace("auth.openai.com", "auth.openai.com@example.org"),
            LOGIN_URL.replace("127.0.0.1", "example.org"),
            LOGIN_URL.replace("oauth/authorize", "other"),
            LOGIN_URL + "&redirect_uri=http://example.org",
            LOGIN_URL + "&%72edirect_uri=http://example.org",
            LOGIN_URL + "#fragment",
        )) {
            assertEquals(ChatGptStatus.Unsafe, assertFailsWith<ChatGptException> { checkChatGptLoginUrl(url) }.status)
        }
    }

    @Test
    fun loginWaitsForItsOwnIdAndRechecksTheAccount() = runBlocking {
        reply(1, """{"account":null}""")
        reply(2, """{"type":"chatgpt","authUrl":"$LOGIN_URL","loginId":"login"}""")
        receive("""{"method":"account/login/completed","params":{"loginId":"other","success":false}}""")
        receive("""{"method":"account/login/completed","params":{"loginId":"login","success":true}}""")
        reply(3, ACCOUNT)
        val urls = mutableListOf<String>()
        assertEquals(ChatGptStatus.SignedIn, rpc.login { urls.add(it) })
        assertEquals(listOf(LOGIN_URL), urls)
        assertEquals("account/read", sent.last().text("method"))
    }

    @Test
    fun cancelLoginAndNeverOpenUntrustedUrl() = runBlocking {
        reply(1, """{"account":null}""")
        reply(2, """{"type":"chatgpt","authUrl":"https://example.org","loginId":"login"}""")
        assertEquals(ChatGptStatus.Unsafe, assertFailsWith<ChatGptException> { rpc.login { error("unexpected URL") } }.status)
        assertEquals("account/login/cancel", sent.last().text("method"))
    }

    @Test
    fun cancelBrowserLogin() = runBlocking {
        reply(1, """{"account":null}""")
        reply(2, """{"type":"chatgpt","authUrl":"$LOGIN_URL","loginId":"login"}""")
        val waiting = ChatGptRpc(sent::add) { replies.removeFirstOrNull() ?: awaitCancellation() }
        val request = launch(start = CoroutineStart.UNDISPATCHED) { waiting.login { assertEquals(LOGIN_URL, it) } }
        assertEquals("account/login/start", sent.last().text("method"))
        request.cancelAndJoin()
        assertEquals("account/login/cancel", sent.last().text("method"))
        assertEquals("login", sent.last().part("params").text("loginId"))
    }

    @Test
    fun configRejectsOverridesAndAdditionalFileAccess() {
        val flags = chatGptSettings.filter { it.startsWith("features.") }.joinToString(",") {
            """"${it.substringAfter('.').substringBefore('=')}":${it.substringAfter('=')}"""
        }
        val config = """{
            "layers":[{"name":{"type":"sessionFlags"}},{"name":{"type":"user"},"config":{}}],
            "config":{
                "cli_auth_credentials_store":"file", "forced_login_method":"chatgpt",
                "model_provider":"openai", "chatgpt_base_url":"https://chatgpt.com/backend-api/",
                "approval_policy":"never", "web_search":"disabled", "default_permissions":"networkhelm",
                "project_root_markers":[], "project_doc_max_bytes":0,
                "permissions":{"networkhelm":{"filesystem":{":root":"deny"},"network":{"enabled":false}}},
                "mcp_servers":{}, "plugins":{}, "model_providers":{}, "hooks":null, "notify":null,
                "include_environment_context":false, "features":{$flags}
            }
        }"""
        val limits = Json.parseToJsonElement("""{"requirements":{"allowLocal":true}}""").jsonObject
        checkChatGptConfig(Json.parseToJsonElement(config).jsonObject, limits)
        for (change in listOf(
            "chatgpt.com" to "example.org",
            """"shell_tool":false""" to """"shell_tool":true""",
            """"mcp_servers":{}""" to """"mcp_servers":{"extra":{}}""",
            """"config":{}""" to """"config":{"provider":"other"}""",
            """"deny"""" to """"deny","/other":"read"""",
        )) {
            val modified = Json.parseToJsonElement(config.replace(change.first, change.second)).jsonObject
            assertEquals(ChatGptStatus.Unsafe, assertFailsWith<ChatGptException> { checkChatGptConfig(modified, limits) }.status)
        }
    }

    @Test
    fun isolatedProcessAndSettings() {
        val home = File(work, "home")
        val process = chatGptProcess(File(work, "codex"), home, work)
        val env = process.environment()
        assertTrue(env.keys.all { it.uppercase() in setOf("SYSTEMROOT", "WINDIR", "TEMP", "TMP", "TMPDIR", "LANG", "LC_ALL", "PATH",
            "HOME", "USERPROFILE", "APPDATA", "LOCALAPPDATA", "CODEX_HOME", "XDG_CONFIG_HOME", "XDG_DATA_HOME", "XDG_CACHE_HOME") })
        assertEquals(home.path, env["CODEX_HOME"])
        assertEquals(home.path, env["HOME"])
        val args = process.command()
        for (key in listOf("shell_tool", "plugins", "apps", "hooks", "computer_use", "view_image", "image_generation", "browser_use")) {
            assertTrue("features.$key=false" in args)
        }
        assertTrue("mcp_servers={}" in args)
        assertTrue("project_root_markers=[]" in args)
        assertTrue("web_search='disabled'" in args)
        assertTrue("permissions.networkhelm.filesystem={':root'='deny'}" in args)
        assertTrue(chatGptSettings.none { '"' in it })
        assertTrue("permissions.networkhelm.network.enabled=false" in args)
    }
}
