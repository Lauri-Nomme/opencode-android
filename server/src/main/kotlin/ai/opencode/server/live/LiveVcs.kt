package ai.opencode.server.live

import ai.opencode.server.OpenCodeServer
import ai.opencode.server.model.OpenCodeShellRecord
import ai.opencode.server.model.OpenCodeVcsBranch
import ai.opencode.server.model.OpenCodeVcsDiffMode
import ai.opencode.server.model.OpenCodeVcsFileDiff
import ai.opencode.server.model.OpenCodeVcsFileStatus
import kotlinx.serialization.Serializable
import kotlin.time.Duration.Companion.seconds

/**
 * The instance routes (VCS, a session shell) pick the directory from `x-opencode-directory`,
 * not from the `directory` query every other route uses.
 */
internal fun directoryHeader(directory: String): Map<String, String> = mapOf("x-opencode-directory" to directory)

@Serializable private data class VcsBranchEnvelope(val data: VcsBranchBody)
@Serializable private data class VcsBranchBody(val provider: String? = null, val branch: VcsBranchName)
@Serializable private data class VcsBranchName(val current: String, val default: String? = null)
@Serializable private data class VcsListEnvelope<T>(val data: List<T>)

internal suspend fun requestVcsBranch(server: OpenCodeServer, directory: String): OpenCodeVcsBranch {
    val body = request<VcsBranchEnvelope>("/api/vcs", headers = directoryHeader(directory), timeout = 30.seconds, server = server).data
    return OpenCodeVcsBranch(provider = body.provider, current = body.branch.current, default = body.branch.default ?: body.branch.current)
}

internal suspend fun requestVcsStatus(server: OpenCodeServer, directory: String): List<OpenCodeVcsFileStatus> =
    request<VcsListEnvelope<OpenCodeVcsFileStatus>>("/api/vcs/status", headers = directoryHeader(directory), timeout = 60.seconds, server = server).data

internal suspend fun requestVcsDiff(
    server: OpenCodeServer,
    directory: String,
    mode: OpenCodeVcsDiffMode,
): List<OpenCodeVcsFileDiff> = request<VcsListEnvelope<OpenCodeVcsFileDiff>>(
    "/api/vcs/diff",
    query = listOf("mode" to mode.rawValue),
    headers = directoryHeader(directory),
    timeout = 60.seconds,
    server = server,
).data

@Serializable private data class RunShellBody(val agent: String, val command: String)

/** Runs [command] in a session like `!command`; it answers 204 and the shell record lands in the session's messages. */
internal suspend fun requestRunShellCommand(
    server: OpenCodeServer,
    sessionID: String,
    directory: String,
    agent: String,
    command: String,
) {
    perform(
        "/api/session/$sessionID/shell",
        method = "POST",
        body = encodedBody(RunShellBody(agent, command)),
        timeout = 30.seconds,
        headers = directoryHeader(directory),
        server = server,
    )
}

/** A session's newest messages, for finding the shell record a command produced. */
internal suspend fun requestSessionMessages(server: OpenCodeServer, sessionID: String, directory: String, limit: Int): List<OpenCodeShellRecord> {
    val data = perform(
        "/api/session/$sessionID/message",
        query = listOf("order" to "desc", "limit" to "$limit"),
        timeout = 20.seconds,
        headers = directoryHeader(directory),
        server = server,
    )
    val payload = decoded(data.data, "messages") { element -> MessagesPayload.decode(element) }
    return payload.data.mapNotNull { message ->
        if (message.type != "shell") return@mapNotNull null
        OpenCodeShellRecord(
            id = message.shellID ?: message.id,
            command = message.command ?: "",
            status = message.status ?: "running",
            exit = message.exit,
            output = message.output?.output ?: "",
            truncated = message.output?.truncated == true,
        )
    }
}
