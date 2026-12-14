package com.vasmarfas.networkhelm.ui.assistant

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder

private val disabled = listOf(
    "shell_tool", "shell_snapshot", "apps", "plugins", "remote_plugin",
    "tool_suggest", "hooks", "config_tools", "image_generation", "view_image",
    "browser_use", "browser_use_external", "computer_use", "in_app_browser", "agent_message_board",
    "multi_agent", "multi_agent_v2", "skill_mcp_dependency_install", "code_mode", "code_mode_host",
    "request_permissions_tool", "standalone_web_search", "goals", "memories", "sleep_tool",
)

// literal TOML strings keep their quotes through ProcessBuilder on Windows
internal val chatGptSettings = listOf(
    "cli_auth_credentials_store='file'",
    "forced_login_method='chatgpt'",
    "approval_policy='never'",
    "web_search='disabled'",
    "model_provider='openai'",
    "project_doc_max_bytes=0",
    "project_root_markers=[]",
    "mcp_servers={}",
    "default_permissions='networkhelm'",
    "permissions.networkhelm.filesystem={':root'='deny'}",
    "permissions.networkhelm.network.enabled=false",
    "features.skip_host_skill_discovery=true",
    "include_environment_context=false",
    "allow_login_shell=false",
    "check_for_update_on_startup=false",
    "history.persistence='none'",
    "include_apps_instructions=false",
    "include_permissions_instructions=false",
) + disabled.map { "features.$it=false" }

internal fun JsonObject.text(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull
internal fun JsonObject.flag(key: String) = (get(key) as? JsonPrimitive)?.booleanOrNull
internal fun JsonObject.part(key: String) = get(key) as? JsonObject ?: throw ChatGptException(ChatGptStatus.Failed)
internal fun onlyIf(safe: Boolean) {
    if (!safe) throw ChatGptException(ChatGptStatus.Unsafe)
}

internal fun checkChatGptConfig(result: JsonObject, requirements: JsonObject) {
    val layers = result["layers"] as? JsonArray
    onlyIf(!layers.isNullOrEmpty() && layers.all { value ->
        val layer = value as? JsonObject ?: return@all false
        layer.part("name").text("type") == "sessionFlags" || layer.part("config").isEmpty()
    })
    val required = requirements["requirements"] as? JsonObject
    onlyIf(requirements["requirements"] == JsonNull || required != null)
    onlyIf(required?.get("allowLocal") != JsonPrimitive(false))
    onlyIf(required.orEmpty().all { (key, value) ->
        value == JsonNull || key == "allowLocal" || key == "allowedLoginMethods"
    })
    val config = result.part("config")
    onlyIf(config.text("cli_auth_credentials_store") == "file" && config.text("forced_login_method") == "chatgpt")
    onlyIf(config.text("model_provider") == "openai" && config.text("openai_base_url") == null)
    onlyIf(config.text("chatgpt_base_url")?.trimEnd('/') == "https://chatgpt.com/backend-api")
    onlyIf(config.text("approval_policy") == "never" && config.text("web_search") == "disabled")
    onlyIf(config["project_root_markers"] == JsonArray(emptyList()) && config.text("project_doc_max_bytes") == "0")
    onlyIf(config.text("default_permissions") == "networkhelm")
    val profile = config.part("permissions").part("networkhelm")
    val filesystem = profile.part("filesystem")
    onlyIf(filesystem.text(":root") == "deny" && filesystem.all { (key, value) -> key == ":root" || value == JsonNull })
    onlyIf(profile.text("extends") == null && profile.part("network").flag("enabled") == false)
    onlyIf(config.part("mcp_servers").isEmpty() && config.part("plugins").isEmpty() && config.part("model_providers").isEmpty())
    onlyIf(config["hooks"] == JsonNull && config["notify"] == JsonNull && config.flag("include_environment_context") == false)
    val features = config.part("features")
    onlyIf(disabled.all { features.flag(it) == false } && features.flag("skip_host_skill_discovery") == true)
}

internal fun checkChatGptLoginUrl(url: String) {
    val uri = try {
        URI(url)
    } catch (e: URISyntaxException) {
        throw ChatGptException(ChatGptStatus.Unsafe)
    }
    onlyIf(uri.scheme == "https" && uri.rawAuthority == "auth.openai.com" && uri.rawPath == "/oauth/authorize" && uri.rawFragment == null)
    val params = mutableMapOf<String, String>()
    for (pair in uri.rawQuery.orEmpty().split('&')) {
        val key = URLDecoder.decode(pair.substringBefore('='), Charsets.UTF_8)
        val value = URLDecoder.decode(pair.substringAfter('=', ""), Charsets.UTF_8)
        onlyIf(params.put(key, value) == null)
    }
    onlyIf(params["response_type"] == "code" && params["code_challenge_method"] == "S256")
    onlyIf(listOf("client_id", "state", "code_challenge").all { !params[it].isNullOrBlank() })
    val callback = try {
        URI(params["redirect_uri"].orEmpty())
    } catch (e: URISyntaxException) {
        throw ChatGptException(ChatGptStatus.Unsafe)
    }
    onlyIf(callback.scheme == "http" && callback.host in setOf("127.0.0.1", "localhost") && callback.port in 1..65535)
    onlyIf(callback.rawUserInfo == null && callback.rawPath == "/auth/callback" && callback.rawFragment == null && callback.rawQuery == null)
}
