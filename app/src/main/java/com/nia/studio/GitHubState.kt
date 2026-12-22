package com.nia.studio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nia.studio.data.AppSettings
import com.nia.studio.data.Attachment
import com.nia.studio.data.AttachmentStore
import com.nia.studio.logic.RepoFile
import com.nia.studio.logic.RepoLink
import com.nia.studio.logic.commitMessage
import com.nia.studio.logic.decodeUtf8
import com.nia.studio.logic.formatSize
import com.nia.studio.logic.isAllCrlf
import com.nia.studio.logic.isRepoPath
import com.nia.studio.logic.lineCount
import com.nia.studio.net.ApiException
import com.nia.studio.net.GitHubClient
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 푸시 창 하나의 상태. */
class PushDraft(val artifact: ArtifactState, val repo: String, val branch: String, path: String, val based: Attachment?) {
    var path by mutableStateOf(path)
    private var customMessage by mutableStateOf<String?>(null)
    var message: String
        get() = customMessage ?: commitMessage(path)
        set(value) {
            customMessage = value
        }
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)

    /** 덮어써도 되는지 묻는 말. null이 아니면 확인 버튼이 덮어쓰기가 된다. */
    var question by mutableStateOf<String?>(null)
    var conflict by mutableStateOf(false)

    /** 사용자가 덮어쓰기를 확인한 원격 버전. 그 뒤에 또 바뀌면 다시 409가 난다. */
    var overwriteSha: String? = null
    var overwriteCrlf = false

    fun changePath(value: String) {
        path = value
        question = null
        error = null
    }
}

/** 저장소 탐색, 파일 읽기, 커밋과 푸시. */
class GitHubState(
    private val scope: CoroutineScope,
    private val settings: () -> AppSettings,
    private val toast: (String) -> Unit,
) {
    private val client = GitHubClient()

    var sheetOpen by mutableStateOf(false)
        private set
    var paths by mutableStateOf<List<String>>(emptyList())
        private set
    var truncated by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** 목록을 마지막으로 정상적으로 받은 저장소. */
    var loadedFrom by mutableStateOf<String?>(null)
        private set

    var selected by mutableStateOf<String?>(null)
        private set
    var file by mutableStateOf<RepoFile?>(null)
        private set
    var fileError by mutableStateOf<String?>(null)
        private set

    var push by mutableStateOf<PushDraft?>(null)
        private set

    private var listJob: Job? = null
    private var readJob: Job? = null

    val configured: Boolean get() = settings().let { it.githubToken.isNotBlank() && it.githubRepo.isNotBlank() }
    private val source: String get() = settings().let { "${it.githubRepo}@${it.githubBranch}" }

    fun openSheet() {
        sheetOpen = true
        if (configured && loadedFrom != source && !loading) refresh()
    }

    fun closeSheet() {
        sheetOpen = false
        select(null)
    }

    /** 저장소나 토큰이 바뀌었을 때 이전 목록을 지운다. */
    fun reset() {
        listJob?.cancel()
        select(null)
        paths = emptyList()
        truncated = false
        loading = false
        error = null
        loadedFrom = null
    }

    fun refresh() {
        val config = settings()
        val from = source
        listJob?.cancel()
        loading = true
        error = null
        listJob = scope.launch {
            try {
                val tree = client.tree(config.githubToken, config.githubRepo, config.githubBranch)
                paths = tree.paths
                truncated = tree.truncated
                loadedFrom = from
            } catch (e: IOException) {
                if (e is ApiException && e.code == 409) {
                    // 커밋이 하나도 없는 저장소. 첫 파일은 푸시로 만들 수 있다.
                    paths = emptyList()
                    loadedFrom = from
                } else {
                    error = describe(e)
                }
            }
            loading = false
        }
    }

    /** 파일을 골라 바로 읽는다. null이면 선택을 푼다. */
    fun select(path: String?) {
        readJob?.cancel()
        selected = path
        file = null
        fileError = null
        if (path == null) return
        if (!isRepoPath(path)) {
            fileError = "올바른 경로가 아닙니다."
            return
        }
        val config = settings()
        readJob = scope.launch {
            try {
                file = read(config.githubToken, config.githubRepo, config.githubBranch, path)
            } catch (e: IOException) {
                fileError = describe(e)
            }
        }
    }

    private suspend fun read(token: String, repo: String, branch: String, path: String): RepoFile {
        val content = client.content(token, repo, branch, path)
        val bytes = content.bytes
        if (bytes == null || content.size > AttachmentStore.MAX_TEXT_BYTES) {
            throw IOException("파일이 너무 큽니다 (${formatSize(content.size)}). 최대 ${AttachmentStore.MAX_TEXT_BYTES / 1024}KB입니다.")
        }
        val text = decodeUtf8(bytes) ?: throw IOException("UTF-8 텍스트 파일만 열 수 있습니다.")
        val crlf = isAllCrlf(text)
        return RepoFile(RepoLink(repo, branch, path, content.sha, crlf), if (crlf) text.replace("\r\n", "\n") else text)
    }

    // ---- 푸시 ----

    /** @param based 이 대화에 첨부된 저장소 파일. AI가 고친 코드의 경로를 짐작하는 데 쓴다. */
    fun startPush(artifact: ArtifactState, fallbackPath: String, based: Attachment?) {
        val link = artifact.link
        val config = settings()
        push = PushDraft(
            artifact,
            link?.repo ?: config.githubRepo,
            link?.branch ?: config.githubBranch,
            link?.path ?: based?.repoPath ?: fallbackPath,
            based,
        )
    }

    fun cancelPush() {
        if (push?.busy != true) push = null
    }

    fun confirmPush() {
        val draft = push ?: return
        val path = draft.path.trim()
        val message = draft.message.trim()
        val link = draft.artifact.link
        val code = draft.artifact.code
        draft.error = when {
            draft.busy -> return
            !isRepoPath(path) -> "올바른 파일 경로를 입력하세요. 예: src/main.c"
            message.isEmpty() -> "커밋 메시지를 입력하세요."
            link != null && !draft.artifact.modified -> "마지막으로 읽거나 푸시한 뒤 바뀐 내용이 없습니다."
            else -> null
        }
        if (draft.error != null) return
        val token = settings().githubToken
        draft.busy = true
        var sent: String? = null
        scope.launch {
            try {
                val crlf = if (draft.question != null) draft.overwriteCrlf else link?.crlf ?: false
                val sha = when {
                    draft.question != null -> draft.overwriteSha
                    link != null -> link.sha
                    else -> {
                        val existing = find(token, draft, path)
                        if (existing != null) {
                            ask(draft, existing, code)
                            return@launch
                        }
                        null
                    }
                }
                sent = sha
                // 코드 블록에서 온 글에는 마지막 줄바꿈이 없다. 저장소에서 읽은 파일은 원래대로 둔다.
                val body = if (link == null && !code.endsWith("\n")) code + "\n" else code
                val bytes = (if (crlf) body.replace("\n", "\r\n") else body).toByteArray()
                val pushed = client.put(token, draft.repo, draft.branch, path, message, bytes, sha)
                draft.artifact.markPushed(code, RepoLink(draft.repo, draft.branch, path, pushed.sha, crlf))
                if (loadedFrom == "${draft.repo}@${draft.branch}" && path !in paths) paths = (paths + path).sorted()
                if (push === draft) push = null
                toast("푸시 완료: ${path.substringAfterLast('/')} (${pushed.commit.take(7)})")
            } catch (e: IOException) {
                val stale = e is ApiException && (e.code == 409 || e.code == 422 && "sha" in e.message.orEmpty())
                val latest = if (stale) runCatching { find(token, draft, path) } else null
                // 브랜치 보호처럼 다른 이유의 409도 있으므로 원격이 실제로 달라졌을 때만 충돌로 본다.
                if (latest != null && latest.isSuccess && latest.getOrNull()?.sha != sent) {
                    draft.conflict = true
                    remember(draft, latest.getOrNull())
                    draft.question = "읽어 온 뒤 원격 파일이 바뀌었습니다. 덮어쓰면 그 변경이 이 커밋에서 사라집니다."
                } else {
                    draft.error = describe(e)
                }
                toast("푸시 실패: ${path.substringAfterLast('/')}")
            } finally {
                draft.busy = false
            }
        }
    }

    /** 원격에 파일이 없으면 null. 저장소나 브랜치가 없을 때도 404지만 그 경우는 이어지는 PUT이 실패로 알려 준다. */
    private suspend fun find(token: String, draft: PushDraft, path: String): GitHubClient.Content? = try {
        client.content(token, draft.repo, draft.branch, path)
    } catch (e: ApiException) {
        if (e.code == 404) null else throw e
    }

    private fun remember(draft: PushDraft, remote: GitHubClient.Content?) {
        draft.overwriteSha = remote?.sha
        draft.overwriteCrlf = remote?.bytes?.let(::decodeUtf8)?.let(::isAllCrlf) ?: false
    }

    private fun ask(draft: PushDraft, existing: GitHubClient.Content, code: String) {
        remember(draft, existing)
        val before = existing.bytes?.let(::decodeUtf8)?.let { "${lineCount(it)}줄" } ?: formatSize(existing.size)
        val stale = draft.based?.takeIf { it.repoPath == draft.path.trim() }?.let { it.repoSha != existing.sha } ?: false
        draft.question = "이미 있는 파일입니다. 기존 $before 전체를 이 코드 ${lineCount(code)}줄로 바꿉니다." +
            if (stale) " AI에게 보낸 뒤 원격 파일이 바뀌었습니다." else ""
    }

    /** 충돌했을 때 내 수정본을 버리고 원격의 최신 파일을 연다. */
    fun discardForLatest(open: (RepoFile) -> Unit) {
        val draft = push ?: return
        if (draft.busy) return
        draft.busy = true
        scope.launch {
            try {
                val latest = read(settings().githubToken, draft.repo, draft.branch, draft.path.trim())
                push = null
                open(latest)
            } catch (e: IOException) {
                draft.error = describe(e)
            } finally {
                draft.busy = false
            }
        }
    }

    private fun describe(e: IOException): String {
        if (e !is ApiException) return e.message ?: "네트워크 오류"
        val hint = when (e.code) {
            401 -> "토큰이 올바르지 않거나 만료되었습니다."
            403 -> "토큰 권한(Contents: Read and write)이나 브랜치 보호, 요청 한도를 확인하세요."
            404 -> "저장소, 브랜치, 경로가 맞는지, 토큰이 이 저장소에 접근할 수 있는지 확인하세요."
            409 -> "브랜치 보호 규칙이나 동시 변경을 확인하세요."
            else -> ""
        }
        return "GitHub 오류 ${e.code}: ${e.message} $hint".trim()
    }
}
