package com.nodus.app.logic

import com.nodus.app.data.Endpoint
import com.nodus.app.data.EndpointModel
import com.nodus.app.data.ModelInfo
import com.nodus.app.data.ReasoningSupport
import com.nodus.app.tr
import java.net.InetAddress
import java.net.URI

/** 엔드포인트의 모델은 `@이름/모델`로 적는다. OpenRouter의 모델 이름은 @로 시작하지 않는다. */
fun isEndpointModel(slug: String): Boolean = slug.trimStart().startsWith("@")

/** `@이름/모델`에서 이름에 맞는 엔드포인트. 지웠거나 다른 모델이면 null이다. */
fun List<Endpoint>.of(slug: String): Endpoint? {
    if (!isEndpointModel(slug)) return null
    val name = slug.trim().drop(1).substringBefore('/')
    return firstOrNull { it.name == name && slug.trim().length > name.length + 2 }
}

/** 이 엔드포인트의 서버가 아는 모델 이름 */
fun Endpoint.modelId(slug: String): String = slug.trim().removePrefix("@$name/")

/** 고를 수 있는 모델들. 직접 적은 이름이 먼저 온다. */
fun Endpoint.infos(): List<ModelInfo> = (typed.map { id -> models.firstOrNull { it.id == id } ?: EndpointModel(id) } + models).distinctBy { it.id }.map(::info)

/** 목록에 없는 이름도 쓸 수 있다. 서버가 알려 주지 않은 것은 모르는 값으로 둔다. */
fun Endpoint.info(model: EndpointModel): ModelInfo = ModelInfo(
    id = "@$name/${model.id}",
    name = model.id,
    contextLength = model.context,
    promptPrice = if (free) 0.0 else model.promptPrice,
    completionPrice = if (free) 0.0 else model.completionPrice,
    vision = model.vision,
    created = model.created,
    // 지원하는지 알려 주는 서버가 없다. 거부하면 빼고 다시 보낸다.
    reasoning = ReasoningSupport(efforts = listOf("low", "medium", "high")),
)

fun List<Endpoint>.info(slug: String): ModelInfo? {
    val endpoint = of(slug) ?: return null
    val id = endpoint.modelId(slug)
    return endpoint.info(endpoint.models.firstOrNull { it.id == id } ?: EndpointModel(id))
}

/** 자주 쓰는 곳의 주소. [free]면 요금이 없는 것으로 시작한다. */
enum class EndpointPreset(private val ko: String, private val en: String, val slug: String, val url: String, val free: Boolean, val keyHint: String = "") {
    OLLAMA("내 PC (Ollama)", "My PC (Ollama)", "ollama", "http://192.168.0.2:11434/v1", true),
    LM_STUDIO("내 PC (LM Studio)", "My PC (LM Studio)", "lmstudio", "http://192.168.0.2:1234/v1", true),
    HUGGING_FACE("Hugging Face", "Hugging Face", "hf", "https://router.huggingface.co/v1", false, "hf_..."),
    GOOGLE("Google AI Studio", "Google AI Studio", "google", "https://generativelanguage.googleapis.com/v1beta/openai", false),
    NVIDIA("NVIDIA", "NVIDIA", "nvidia", "https://integrate.api.nvidia.com/v1", false, "nvapi-..."),
    GROQ("Groq", "Groq", "groq", "https://api.groq.com/openai/v1", false, "gsk_..."),
    OTHER("직접 입력", "Other", "", "", false);

    val label: String get() = tr(ko, en)

    /** 사용자의 기기에서 도는 서버라 주소를 고쳐 써야 하는지 */
    val local: Boolean get() = this == OLLAMA || this == LM_STUDIO
}

object EndpointRules {
    private val names = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,23}")

    /** @return 쓸 수 없는 이름이면 그 이유 */
    fun nameProblem(name: String, taken: List<String>): String? = when {
        !names.matches(name) -> tr("이름은 영문, 숫자, . _ -로 24자까지 쓸 수 있습니다.", "Use up to 24 letters, digits, or . _ - for the name.")
        taken.any { it.equals(name, ignoreCase = true) } -> tr("이미 있는 이름입니다.", "This name is already in use.")
        else -> null
    }

    /**
     * 입력한 주소를 `https://host/v1` 모양으로 다듬는다. 경로가 없으면 /v1을 붙이고, 요청 주소를 통째로 붙여 넣었으면 뒤를 뗀다.
     * @return 주소로 읽을 수 없으면 null
     */
    fun normalize(input: String): String? {
        val text = input.trim()
        if (text.isEmpty() || text.any { it.isWhitespace() }) return null
        val full = when {
            "://" in text -> text
            // IP 주소나 localhost는 대개 암호화하지 않는 내 서버다.
            isPlainByDefault(text) -> "http://$text"
            else -> "https://$text"
        }
        val uri = runCatching { URI(full) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase()?.takeIf { it == "http" || it == "https" } ?: return null
        val host = uri.host?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        if (uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null || uri.port == 0 || uri.port > 65535) return null
        val path = uri.rawPath.orEmpty().trimEnd('/').removeSuffix("/chat/completions").removeSuffix("/models").trimEnd('/')
        return "$scheme://$host" + (if (uri.port > 0) ":${uri.port}" else "") + path.ifEmpty { "/v1" }
    }

    private fun isPlainByDefault(text: String): Boolean {
        val host = runCatching { URI("http://$text").host }.getOrNull() ?: return false
        return host == "localhost" || host.endsWith(".local") || literal(host)?.let(::isPrivate) == true
    }

    /** 주소가 숫자로 적힌 IP면 그 주소. 이름이면 null이고 DNS에 묻지 않는다. */
    fun literal(host: String): InetAddress? {
        val bare = host.removeSurrounding("[", "]")
        val numeric = ':' in bare || Regex("""\d{1,3}(?:\.\d{1,3}){3}""").matches(bare)
        return if (numeric) runCatching { InetAddress.getByName(bare) }.getOrNull() else null
    }

    /** 인터넷을 거치지 않는 주소인지: 이 기기, 같은 공유기 안, Tailscale(100.64.0.0/10, fd00::/8 포함) */
    fun isPrivate(address: InetAddress): Boolean {
        val bytes = address.address
        fun byte(i: Int) = bytes[i].toInt() and 0xff
        return address.isLoopbackAddress || address.isSiteLocalAddress || address.isLinkLocalAddress ||
            bytes.size == 4 && byte(0) == 100 && byte(1) in 64..127 ||
            bytes.size == 16 && byte(0) and 0xfe == 0xfc
    }

    /** 채팅에 쓸 수 없는 모델은 목록에서 뺀다. 알려 주는 필드가 없어 이름으로 판별한다. 이름을 직접 적으면 쓸 수 있다. */
    private val notChat = Regex(
        "(?:^|[/_.:-])(?:text-?)?(?:embed(?:ding|qa|code)?s?|whisper|tts|rerank(?:er|qa)?|bge|gte|e5|clip|imagen|veo|lyria|moderation|aqa|stt|parakeet|playai|orpheus|sdxl|flux)(?:$|[/_.:0-9-])|" +
            "stable-diffusion|-embed|embed-|image-generation|native-audio",
        RegexOption.IGNORE_CASE,
    )

    fun isChat(id: String): Boolean = !notChat.containsMatchIn(id)
}
