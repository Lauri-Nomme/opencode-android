package ai.opencode.server.model

import kotlinx.serialization.Serializable

/** The repository the session's directory belongs to (`GET /api/vcs`). */
@Serializable
data class OpenCodeVcsBranch(
    val provider: String? = null,
    val current: String,
    val default: String? = null,
) {
    val isDefault: Boolean get() = default == null || current == default
}

/** What a diff compares: the working tree, or the branch against its default. */
@Serializable
enum class OpenCodeVcsDiffMode(val rawValue: String) {
    Working("working"),
    Branch("branch"),
}

/** One changed file (`GET /api/vcs/status`). */
@Serializable
data class OpenCodeVcsFileStatus(
    val file: String,
    val additions: Int = 0,
    val deletions: Int = 0,
    /** `added`, `deleted` or `modified`. */
    val status: String = "modified",
) {
    val isAdded: Boolean get() = status == "added"
    val isDeleted: Boolean get() = status == "deleted"
}

/** One changed file's unified patch (`GET /api/vcs/diff`). */
@Serializable
data class OpenCodeVcsFileDiff(
    val file: String,
    val patch: String? = null,
    val additions: Int = 0,
    val deletions: Int = 0,
    val status: String? = null,
) {
    val isBinary: Boolean get() = patch?.contains("Binary files ") == true
}

/** A finished or running shell command the server ran for a session (`!command`). */
@Serializable
data class OpenCodeShellRecord(
    val id: String,
    val command: String,
    val status: String,
    val exit: Int? = null,
    val output: String = "",
    /** True when the server kept only part of a long output. */
    val truncated: Boolean = false,
) {
    val isExited: Boolean get() = status == "exited" || status == "timeout" || status == "killed"
    val succeeded: Boolean get() = status == "exited" && exit == 0
}
