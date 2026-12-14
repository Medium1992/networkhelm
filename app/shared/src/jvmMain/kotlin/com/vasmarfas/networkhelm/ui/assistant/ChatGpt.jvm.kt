package com.vasmarfas.networkhelm.ui.assistant

import com.vasmarfas.networkhelm.sync.recordId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.ConcurrentHashMap

private val windows = File.separatorChar == '\\'
private val privateLocks = ConcurrentHashMap<String, Mutex>()

private fun executable(): File {
    val name = if (windows) "codex.exe" else "codex"
    return System.getenv("PATH").orEmpty().splitToSequence(File.pathSeparator)
        .map { File(it.trim('"')) }.filter { it.isAbsolute && it.canonicalFile != File(".").canonicalFile }
        .map { File(it, name) }.firstOrNull { it.isFile && it.canExecute() }
        ?: throw ChatGptException(ChatGptStatus.MissingCli)
}

private fun File.privateDirectory(name: String): File {
    val path = toPath().resolve(name)
    if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
        if (windows) Files.createDirectories(path)
        else Files.createDirectories(path, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")))
    }
    onlyIf(Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS) && path.toRealPath() == path)
    if (!windows) Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rwx------"))
    return path.toFile()
}

internal fun chatGptProcess(cli: File, home: File, work: File): ProcessBuilder {
    val args = listOf(cli.path, "app-server", "--stdio", "--strict-config") + chatGptSettings.flatMap { listOf("-c", it) }
    return ProcessBuilder(args).directory(work).redirectError(ProcessBuilder.Redirect.DISCARD).apply {
        val env = environment()
        val keep = setOf("SYSTEMROOT", "WINDIR", "TEMP", "TMP", "TMPDIR", "LANG", "LC_ALL")
        env.keys.removeIf { it.uppercase() !in keep }
        env["PATH"] = if (windows) cli.parent + ";" + env["SystemRoot"] + "\\System32" else cli.parent + ":/usr/local/bin:/usr/bin:/bin"
        for (key in listOf("HOME", "USERPROFILE", "APPDATA", "LOCALAPPDATA", "CODEX_HOME", "XDG_CONFIG_HOME", "XDG_DATA_HOME", "XDG_CACHE_HOME")) {
            env[key] = home.path
        }
    }
}

private suspend fun <T : Any> codex(
    profileId: String,
    timeout: Long,
    action: suspend ChatGptRpc.(File) -> T,
): T = try {
    onlyIf(profileId.isNotBlank())
    val id = recordId("chatgpt", profileId)
    privateLocks.computeIfAbsent(id) { Mutex() }.withLock {
        withTimeoutOrNull(timeout) {
            withContext(Dispatchers.IO) {
                val cli = executable()
                val base = File(System.getProperty("user.home")).canonicalFile.privateDirectory(".networkhelm-codex")
                val profile = base.privateDirectory(id)
                val home = profile.privateDirectory("home")
                val work = profile.privateDirectory("work")
                onlyIf(listOf("config.toml", "hooks.json", "AGENTS.md", "AGENTS.override.md").none { File(home, it).exists() })
                onlyIf(!Files.isSymbolicLink(File(home, "auth.json").toPath()))
                onlyIf(work.list()?.isEmpty() == true)
                val process = chatGptProcess(cli, home, work).start()
                // cancellation has to unblock readLine even if the server stopped responding
                val shutdown = launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        awaitCancellation()
                    } finally {
                        process.destroyForcibly()
                    }
                }
                try {
                    val input = process.inputStream.bufferedReader(Charsets.UTF_8)
                    val output = process.outputStream.bufferedWriter(Charsets.UTF_8)
                    val rpc = ChatGptRpc({ message ->
                        output.write(message.toString())
                        output.newLine()
                        output.flush()
                    }, {
                        currentCoroutineContext().ensureActive()
                        val line = input.readLine() ?: throw ChatGptException(ChatGptStatus.Failed)
                        Json.parseToJsonElement(line).jsonObject
                    })
                    rpc.initialize(home, work)
                    rpc.action(work)
                } finally {
                    shutdown.cancel()
                }
            }
        } ?: throw ChatGptException(ChatGptStatus.Failed)
    }
} catch (e: CancellationException) {
    throw e
} catch (e: ChatGptException) {
    currentCoroutineContext().ensureActive()
    throw e
} catch (e: Exception) {
    currentCoroutineContext().ensureActive()
    throw ChatGptException(ChatGptStatus.Failed)
}

private suspend fun account(profileId: String, timeout: Long, operation: suspend ChatGptRpc.() -> ChatGptStatus) = try {
    codex(profileId, timeout) { operation() }
} catch (e: ChatGptException) {
    e.status
}

internal actual val supportsCodex = true

internal actual suspend fun chatGptStatus(profileId: String?): ChatGptStatus {
    if (profileId != null) return account(profileId, 15_000) { status() }
    return try {
        withContext(Dispatchers.IO) { executable() }
        ChatGptStatus.SignedOut
    } catch (e: ChatGptException) {
        e.status
    }
}

internal actual suspend fun chatGptLogin(profileId: String, onUrl: (String) -> Unit): ChatGptStatus {
    val caller = currentCoroutineContext().minusKey(Job)
    return account(profileId, 300_000) { login { url -> withContext(caller) { onUrl(url) } } }
}

internal actual suspend fun chatGptLogout(profileId: String) = account(profileId, 30_000) { logout() }

internal actual suspend fun chatGptModels(profileId: String) = codex(profileId, 30_000) { models() }

internal actual suspend fun chatGptAsk(profileId: String, prompt: String, model: String?, reasoning: String?) =
    codex(profileId, 180_000) { work -> ask(work, prompt, model, reasoning) }
