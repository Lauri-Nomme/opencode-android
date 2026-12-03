package ai.opencode.feature.session.git

import ai.opencode.core.dependencies.Dependency
import ai.opencode.core.strings.localized
import ai.opencode.feature.session.R
import ai.opencode.core.store.Effect
import ai.opencode.core.store.Reduced
import ai.opencode.core.store.Reducer
import ai.opencode.core.store.Send
import ai.opencode.server.OpenCodeClient
import ai.opencode.server.OpenCodeServer
import ai.opencode.server.ServerID
import ai.opencode.server.model.OpenCodeVcsDiffMode
import ai.opencode.server.model.OpenCodeVcsFileStatus
import kotlinx.coroutines.delay
import java.time.Instant
import java.util.UUID

/**
 * The session's repository: working changes, and the commit history its scratch session reads
 * with git. The history runs commands through the session shell (`!git …`) because the server
 * has no history endpoint; a session of its own keeps those rows out of the conversation.
 */
class SessionGitFeature : Reducer<SessionGitFeature.State, SessionGitFeature.Action> {
    enum class Tab { Changes, History }

    data class Commit(
        val id: String,
        val shortID: String,
        val author: String,
        val date: Instant?,
        val subject: String,
        val additions: Int,
        val deletions: Int,
        val files: Int,
    )

    data class CommitFile(val file: String, val additions: Int, val deletions: Int)

    data class DiffLine(val kind: Kind, val text: String, val oldLine: Int? = null, val newLine: Int? = null) {
        enum class Kind { Header, Hunk, Context, Add, Remove, Meta }
    }

    sealed interface Detail {
        data class File(
            val title: String,
            val lines: List<DiffLine> = emptyList(),
            val loading: Boolean = true,
            val error: String? = null,
        ) : Detail

        data class CommitDetail(
            val commit: Commit,
            val message: String = "",
            val files: List<CommitFile> = emptyList(),
            val loading: Boolean = true,
            val error: String? = null,
        ) : Detail
    }

    data class State(
        val server: OpenCodeServer,
        val directory: String,
        val tab: Tab = Tab.Changes,
        val branch: String? = null,
        val loading: Boolean = true,
        val error: String? = null,
        val changes: List<OpenCodeVcsFileStatus> = emptyList(),
        val commits: List<Commit> = emptyList(),
        val hasMoreCommits: Boolean = false,
        val loadingMore: Boolean = false,
        val historyLoading: Boolean = false,
        val historyError: String? = null,
        val detail: Detail? = null,
        /** History search: message text, or a commit hash. */
        val query: String = "",
        val searchGeneration: Int = 0,
        /** The history commands reached the scratch session, which was named once. */
        val scratchNamed: Boolean = false,
        val retries: Int = 0,
        /** Git repositories to choose from: the session's folder and its immediate child repos, newest first. */
        val roots: List<String> = emptyList(),
        /** Bumped per repository load; a slower earlier answer is dropped. */
        val vcsGeneration: Int = 0,
        /** The repository the page reads. */
        val root: String = directory,
    )

    sealed interface Action {
        data object Loaded : Action
        data object Refresh : Action
        data class TabChanged(val tab: Tab) : Action
        data class LoadedState(val branch: String?, val changes: List<OpenCodeVcsFileStatus>, val generation: Int) : Action
        data class Failed(val generation: Int) : Action
        data object HistoryLoaded : Action
        data class HistoryPage(val commits: List<Commit>, val hasMore: Boolean) : Action
        data class HistoryFailed(val message: String) : Action
        data object LoadMore : Action
        data class FileTapped(val file: String) : Action
        data class CommitTapped(val commit: Commit) : Action
        data class CommitFileTapped(val commit: Commit, val file: String) : Action
        data class DetailLoaded(val lines: List<DiffLine>) : Action

        data class DetailFailed(val message: String) : Action
        data object DetailClosed : Action
        data object ScratchNamed : Action
        data class RootsLoaded(val roots: List<String>) : Action
        data class QueryChanged(val text: String) : Action
        data class SearchDue(val text: String, val generation: Int) : Action
        data class CommitFilesLoaded(val files: List<CommitFile>, val message: String) : Action
        data class RootSelected(val root: String) : Action
    }

    private val client by Dependency(OpenCodeClient)

    override fun reduce(state: State, action: Action): Reduced<State, Action> = when (action) {
        Action.Loaded -> Reduced(state, Effect.run { send -> load(state, send) })
        Action.Refresh -> Reduced(state.copy(loading = true, error = null, detail = null), Effect.run { send -> send(Action.Loaded) })
        is Action.TabChanged -> {
            val needsHistory = action.tab == Tab.History && state.commits.isEmpty() && !state.historyLoading
            Reduced(
                state.copy(tab = action.tab, historyLoading = state.historyLoading || needsHistory),
                if (needsHistory) Effect.run { send -> loadHistory(state, append = false, send) } else Effect.none(),
            )
        }
        is Action.LoadedState -> if (action.generation != state.vcsGeneration) {
            Reduced(state)
        } else {
            Reduced(state.copy(loading = false, error = null, branch = action.branch, changes = action.changes))
        }
        is Action.Failed -> if (action.generation != state.vcsGeneration) {
            Reduced(state)
        } else if (state.retries < 1) {
            Reduced(state.copy(loading = true, error = null, retries = state.retries + 1), Effect.run { send ->
                delay(1_200)
                send(Action.Loaded)
            })
        } else {
            Reduced(state.copy(loading = false, error = localized(R.string.session_git_read_failed), historyLoading = false))
        }
        Action.HistoryLoaded -> Reduced(state.copy(historyLoading = false, historyError = null))
        is Action.HistoryPage -> Reduced(
            state.copy(
                historyLoading = false,
                loadingMore = false,
                commits = if (state.loadingMore) state.commits + action.commits else action.commits,
                hasMoreCommits = action.hasMore,
            ),
        )
        is Action.HistoryFailed -> Reduced(state.copy(historyLoading = false, loadingMore = false, historyError = action.message))
        Action.LoadMore -> Reduced(
            state.copy(loadingMore = true),
            if (state.hasMoreCommits) Effect.run { send -> loadHistory(state, append = true, send = send) } else Effect.none(),
        )
        is Action.FileTapped -> {
            val detail = Detail.File(title = action.file)
            Reduced(state.copy(detail = detail), Effect.run { send -> loadWorkingDiff(state, action.file, send) })
        }
        is Action.CommitTapped -> {
            val detail = Detail.CommitDetail(commit = action.commit)
            Reduced(state.copy(detail = detail), Effect.run { send -> loadCommit(state, action.commit, send) })
        }
        is Action.CommitFileTapped -> {
            val detail = Detail.File(title = action.file)
            Reduced(state.copy(detail = detail), Effect.run { send -> loadCommitFile(state, action.commit, action.file, send) })
        }
        is Action.DetailLoaded -> Reduced(
            state.copy(detail = (state.detail as? Detail.File)?.copy(lines = action.lines, loading = false, error = null)),
        )
        is Action.CommitFilesLoaded -> Reduced(
            state.copy(detail = (state.detail as? Detail.CommitDetail)?.copy(files = action.files, message = action.message, loading = false, error = null)),
        )
        is Action.DetailFailed -> {
            val detail = when (val current = state.detail) {
                is Detail.File -> current.copy(loading = false, error = action.message)
                is Detail.CommitDetail -> current.copy(loading = false, error = action.message)
                null -> null
            }
            Reduced(state.copy(detail = detail))
        }
        Action.DetailClosed -> Reduced(state.copy(detail = null))
        Action.ScratchNamed -> Reduced(state.copy(scratchNamed = true))
        is Action.RootsLoaded -> {
            val default = action.roots.firstOrNull().takeIf { state.roots.isEmpty() } ?: state.root
            val generation = state.vcsGeneration + 1
            val next = state.copy(roots = action.roots, root = default, loading = true, error = null, branch = null, vcsGeneration = generation)
            Reduced(next, Effect.run { send -> loadVcs(next, send) })
        }
        is Action.RootSelected -> {
            val next = state.copy(
                root = action.root,
                loading = true,
                error = null,
                branch = null,
                changes = emptyList(),
                detail = null,
                retries = 1,
                commits = emptyList(),
                query = "",
                historyLoading = state.tab == Tab.History,
                vcsGeneration = state.vcsGeneration + 1,
            )
            Reduced(
                next,
                Effect.run { send ->
                    loadVcs(next, send)
                    if (next.tab == Tab.History) loadHistory(next, append = false, send)
                },
            )
        }
        is Action.QueryChanged -> {
            val generation = state.searchGeneration + 1
            Reduced(
                state.copy(query = action.text, searchGeneration = generation, historyLoading = true, historyError = null),
                Effect.run { send ->
                    delay(350)
                    send(Action.SearchDue(action.text, generation))
                },
            )
        }
        is Action.SearchDue -> if (action.generation != state.searchGeneration) {
            Reduced(state)
        } else {
            Reduced(state, Effect.run { send -> loadHistory(state, append = false, send) })
        }
    }

    private suspend fun load(state: State, send: Send<Action>) {
        val roots = runCatching { loadRoots(state, send) }.getOrNull()
        if (roots != null) send(Action.RootsLoaded(roots)) else send(Action.Failed(state.vcsGeneration))
    }

    /** The session's folder and its immediate child repositories, most recently touched first. */
    private suspend fun loadRoots(state: State, send: Send<Action>): List<String> {
        val output = runGit(
            state,
            "find . -maxdepth 2 -name .git -printf '%T@ %h\\n' 2>/dev/null | sort -rn | cut -d' ' -f2-; true",
            send,
        )
        val names = output.lineSequence().map { it.trim().removePrefix("./") }.filter { it.isNotEmpty() }.distinct().toList()
        val roots = names.map { if (it == ".") state.directory else state.directory.trimEnd('/') + "/" + it }
        return if (roots.isEmpty()) listOf(state.directory) else roots
    }

    private suspend fun loadVcs(state: State, send: Send<Action>) {
        try {
            val branch = client.vcsBranch(state.server, state.root)
            val changes = client.vcsStatus(state.server, state.root)
            send(Action.LoadedState(branch.current, changes, state.vcsGeneration))
        } catch (error: Throwable) {
            send(Action.Failed(state.vcsGeneration))
        }
    }

    private suspend fun loadHistory(state: State, append: Boolean, send: Send<Action>) {
        try {
            val skip = if (append) state.commits.size else 0
            val output = runGit(state, historyCommand(state.root, skip, state.query), send)
            val commits = parseLog(output)
            send(Action.HistoryPage(commits.take(HISTORY_PAGE), commits.size > HISTORY_PAGE))
        } catch (error: Throwable) {
            send(Action.HistoryFailed(localized(R.string.session_git_history_failed)))
        }
    }

    private suspend fun loadWorkingDiff(state: State, file: String, send: Send<Action>) {
        try {
            val diffs = client.vcsDiff(state.server, state.root, OpenCodeVcsDiffMode.Working)
            val patch = diffs.firstOrNull { it.file == file }?.patch
            send(Action.DetailLoaded(if (patch.isNullOrBlank()) emptyList() else parsePatch(patch)))
        } catch (error: Throwable) {
            send(Action.DetailFailed(localized(R.string.session_git_diff_failed)))
        }
    }

    private suspend fun loadCommit(state: State, commit: Commit, send: Send<Action>) {
        try {
            val output = runGit(state, showCommitCommand(state.root, commit.id), send)
            val separator = output.indexOf('\u001e')
            val message = if (separator >= 0) output.substring(0, separator).trim() else ""
            val stats = if (separator >= 0) output.substring(separator + 1) else output
            send(Action.CommitFilesLoaded(parseNumstat(stats), message))
        } catch (error: Throwable) {
            send(Action.DetailFailed(localized(R.string.session_git_commit_failed)))
        }
    }

    private suspend fun loadCommitFile(state: State, commit: Commit, file: String, send: Send<Action>) {
        try {
            val output = runGit(state, showPatchCommand(state.root, commit.id, file), send)
            send(Action.DetailLoaded(parsePatch(output)))
        } catch (error: Throwable) {
            send(Action.DetailFailed(localized(R.string.session_git_diff_failed)))
        }
    }

    private suspend fun runGit(state: State, command: String, send: Send<Action>): String {
        val sessionID = scratchSessionID(state.directory)
        client.createSession(state.server, state.directory, sessionID)
        if (!state.scratchNamed) {
            runCatching { client.renameSession(state.server, sessionID, "Git · " + state.directory.substringAfterLast('/')) }
            send(Action.ScratchNamed)
        }
        val marker = "ocgit-" + UUID.randomUUID().toString().replace("-", "").take(10)
        val full = "$command 2>&1 # $marker"
        client.runShellCommand(state.server, sessionID, state.directory, AGENT, full)
        repeat(POLL_COUNT) {
            val records = client.shellRecords(state.server, sessionID, state.directory, 8)
            val record = records.firstOrNull { it.command == full && it.isExited }
            if (record != null) {
                val output = record.output
                if (!record.succeeded) {
                    throw IllegalStateException(output.lines().firstOrNull { it.isNotBlank() } ?: "git exited ${record.exit}")
                }
                return output
            }
            delay(POLL_DELAY_MS)
        }
        throw IllegalStateException(localized(R.string.session_git_timeout))
    }

    companion object {
        const val HISTORY_PAGE = 50
        private const val AGENT = "build"
        private const val POLL_COUNT = 150
        private const val POLL_DELAY_MS = 120L

        /** One scratch session per directory, so history rows never enter the conversation using it. */
        fun scratchSessionID(directory: String): String =
            ServerID.newSessionID(Instant.EPOCH, UUID.nameUUIDFromBytes(("ocgit:" + directory).toByteArray()).toString())

        private fun quote(path: String) = "'" + path.replace("'", "'\\''") + "'"

        private fun logCommand(directory: String, skip: Int): String =
            "git -C ${quote(directory)} log --first-parent -n ${HISTORY_PAGE + 1} --skip=$skip " +
                "--format=%H%x1f%h%x1f%an%x1f%aI%x1f%s --numstat"

        private fun showCommitCommand(directory: String, sha: String): String =
            "git -C ${quote(directory)} show -s --format=%B%x1e $sha; " +
                "git -C ${quote(directory)} show --format= --numstat --find-renames $sha"

        private fun historyCommand(directory: String, skip: Int, query: String): String {
            val log = logCommand(directory, skip)
            if (query.isBlank()) return log
            val q = quote(query)
            return log.replace("--numstat", "--numstat --grep=$q -i") + "; " +
                "git -C ${quote(directory)} show -s --format=%H%x1f%h%x1f%an%x1f%aI%x1f%s --numstat $q 2>/dev/null; true"
        }

        private fun showPatchCommand(directory: String, sha: String, file: String): String =
            "git -C ${quote(directory)} show --format= --patch --find-renames $sha -- ${quote(file)}"

        internal fun parseLog(text: String): List<Commit> {
            val commits = ArrayList<Commit>()
            val seen = HashSet<String>()
            var id: String? = null
            var short: String? = null
            var author: String? = null
            var date: Instant? = null
            var subject: String? = null
            var additions = 0
            var deletions = 0
            var files = 0
            fun finish() {
                val currentID = id ?: return
                if (!seen.add(currentID)) {
                    additions = 0
                    deletions = 0
                    files = 0
                    return
                }
                commits += Commit(
                    id = currentID,
                    shortID = short ?: currentID.take(7),
                    author = author ?: "",
                    date = date,
                    subject = subject ?: "",
                    additions = additions,
                    deletions = deletions,
                    files = files,
                )
                additions = 0
                deletions = 0
                files = 0
            }
            for (line in text.lineSequence()) {
                if (line.isEmpty()) continue
                val fields = line.split('\u001f')
                if (fields.size == 5 && fields[0].length >= 7 && fields[0].all { it.isDigit() || it in 'a'..'f' }) {
                    finish()
                    id = fields[0]
                    short = fields[1]
                    author = fields[2]
                    date = runCatching { Instant.parse(fields[3]) }.getOrNull()
                    subject = fields[4]
                    continue
                }
                val stat = parseStat(line) ?: continue
                val add = stat.first
                val del = stat.second
                if (add != null) additions += add
                if (del != null) deletions += del
                files += 1
            }
            finish()
            return commits
        }

        internal fun parseNumstat(text: String): List<CommitFile> = text.lineSequence().mapNotNull { line ->
            val stat = parseStat(line) ?: return@mapNotNull null
            CommitFile(stat.third, stat.first ?: 0, stat.second ?: 0)
        }.toList()

        private fun parseStat(line: String): Triple<Int?, Int?, String>? {
            val parts = line.split('\t')
            if (parts.size != 3) return null
            val additions = parts[0].toIntOrNull()
            val deletions = parts[1].toIntOrNull()
            if (additions == null && parts[0] != "-") return null
            if (deletions == null && parts[1] != "-") return null
            return Triple(additions, deletions, parts[2])
        }

        internal fun parsePatch(patch: String): List<DiffLine> {
            val lines = ArrayList<DiffLine>()
            var oldLine = 0
            var newLine = 0
            for (raw in patch.lineSequence()) {
                if (lines.size >= 6_000) {
                    lines += DiffLine(DiffLine.Kind.Meta, "… diff truncated")
                    break
                }
                when {
                    raw.startsWith("@@") -> {
                        val header = HUNK.find(raw)
                        if (header != null) {
                            oldLine = header.groupValues[1].toIntOrNull() ?: 0
                            newLine = header.groupValues[2].toIntOrNull() ?: 0
                        }
                        lines += DiffLine(DiffLine.Kind.Hunk, raw)
                    }
                    raw.startsWith("diff --git") || raw.startsWith("index ") ||
                        raw.startsWith("--- ") || raw.startsWith("+++ ") -> Unit
                    raw.startsWith("new file") || raw.startsWith("deleted file") ||
                        raw.startsWith("similarity") || raw.startsWith("rename ") -> lines += DiffLine(DiffLine.Kind.Header, raw)
                    raw.startsWith("\\") -> lines += DiffLine(DiffLine.Kind.Meta, raw)
                    raw.startsWith("+") -> {
                        lines += DiffLine(DiffLine.Kind.Add, raw.drop(1), newLine = newLine)
                        newLine += 1
                    }
                    raw.startsWith("-") -> {
                        lines += DiffLine(DiffLine.Kind.Remove, raw.drop(1), oldLine = oldLine)
                        oldLine += 1
                    }
                    else -> {
                        lines += DiffLine(DiffLine.Kind.Context, raw.drop(1), oldLine = oldLine, newLine = newLine)
                        oldLine += 1
                        newLine += 1
                    }
                }
            }
            return lines
        }

        private val HUNK = Regex("^@@ -(\\d+)(?:,\\d+)? \\+(\\d+)(?:,\\d+)? @@")
    }
}
