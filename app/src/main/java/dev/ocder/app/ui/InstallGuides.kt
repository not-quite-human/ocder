package dev.ocder.app.ui

import dev.ocder.shared.AgentKind

/**
 * Yapay zekâ araçlarının Termux kurulum rehberi (yalnızca veri; ekranı InstallGuideUi.kt'de).
 *
 * Her komut üreticinin resmî belgesinden ya da Termux'un kendi paket deposundan alındı; uydurma komut yok.
 * Resmî Android/Termux desteği olmayan araçlarda bu açıkça yazılır. Komut değişirse kaynağı yeniden oku,
 * sonra InstallGuidesTest'i çalıştır.
 */
enum class GuideSupport(val label: String, val tone: Tone) {
    /** Ocder kurulumu aracı kendisi kurar. */
    OCDER("Ocder kurar", Tone.SUCCESS),
    /** Termux'un resmî paket deposunda var (pkg install). */
    TERMUX("Termux deposunda", Tone.SUCCESS),
    /** Üretici Termux'u desteklemiyor ama çoğu zaman kurulabiliyor. */
    UNOFFICIAL("Resmî destek yok", Tone.WARNING),
    /** Üretici desteklemiyor ve Termux'ta çalışmadığı biliniyor. */
    UNSUPPORTED("Termux'ta çalışmıyor", Tone.DANGER),
}

/** Rehberde bir adım: kısa açıklama ve isteğe bağlı, tek başına kopyalanabilen komut. */
data class InstallStep(val text: String, val command: String? = null)

data class InstallGuide(
    val id: String,
    val name: String,
    val support: GuideSupport,
    val summary: String,
    val steps: List<InstallStep>,
    val note: String? = null,
    /** Komutların doğrulandığı resmî kaynak. */
    val source: String,
)

val installGuides: List<InstallGuide> = listOf(
    InstallGuide(
        id = "opencode", name = "OpenCode", support = GuideSupport.OCDER,
        summary = "Ocder kurulumu OpenCode 1.19.6'yı kendisi indirir, SHA-512 ile doğrular ve glibc-runner ile çalıştırır. Ek bir şey yapman gerekmez.",
        steps = listOf(
            InstallStep("Kurulumun çalıştığını Termux'ta denetle:", "~/.ocder/bin/opencode --version"),
            InstallStep("Hesabı Ocder'da oluştur, sonra hesap ekranında ⋮ > Termux'ta giriş yap'a dokun ve sağlayıcının anahtarını OpenCode'a gir."),
            InstallStep("Termux deposundaki yeni sürümü denemek istersen kur ve Ayarlar > Komutlar'da OpenCode komutunu opencode yap:", "pkg install opencode"),
        ),
        note = "opencode.ai'deki resmî komutlar (install betiği ve npm install -g opencode-ai) glibc ister; Termux'ta doğrudan çalışmaz. " +
            "Termux deposundaki sürüm daha yenidir ve Ocder onunla denenmedi.",
        source = "https://opencode.ai/docs",
    ),
    InstallGuide(
        id = "claude-code", name = "Claude Code", support = GuideSupport.UNSUPPORTED,
        summary = "Anthropic Android'i ve Termux'u desteklemiyor. Güncel sürümlerin Android için ikilisi yayımlanmadığından resmî komut kurulmuş görünse de claude çalışmaz.",
        steps = listOf(
            InstallStep("Node.js'i kur:", "pkg install nodejs"),
            InstallStep("Resmî npm komutu (sistem kontrolünün önerdiği):", "npm install -g @anthropic-ai/claude-code"),
            InstallStep("Çalışıp çalışmadığını dene:", "claude --version"),
            InstallStep("Resmî olmayan geçici yol: topluluk, Android'de çalışan son sürümü sabitliyor. Anthropic bunu onaylamadı ve eski sürüm yeni modelleri desteklemeyebilir.",
                "npm install -g @anthropic-ai/claude-code@2.1.112"),
            InstallStep("claude --version çalışınca hesap ekranında ⋮ > Termux'ta giriş yap'a dokun ve açılan oturumda /login yaz."),
        ),
        note = "Sorun Anthropic'in hata kaydında açık (anthropics/claude-code #50270). Claude Code başka bir yerde kuruluysa yolunu Ayarlar > Claude Code ve MCP'deki Claude Code komutu alanına yazabilirsin.",
        source = "https://code.claude.com/docs/en/setup",
    ),
    InstallGuide(
        id = "codex", name = "OpenAI Codex CLI", support = GuideSupport.TERMUX,
        summary = "OpenAI Android'i resmî olarak listelemiyor, ama Codex Termux'un kendi paket deposunda var.",
        steps = listOf(
            InstallStep("Termux deposundan kur:", "pkg install codex"),
            InstallStep("Başlat ve ekrandaki adımlarla ChatGPT hesabınla ya da API anahtarınla giriş yap:", "codex"),
        ),
        note = "OpenAI'nin npm paketi (npm install -g @openai/codex) yalnızca Linux, macOS ve Windows için ikili getirir; Termux'ta eksik paket hatası verebilir.",
        source = "https://github.com/openai/codex",
    ),
    InstallGuide(
        id = "gemini-cli", name = "Gemini CLI", support = GuideSupport.UNOFFICIAL,
        summary = "Google Termux'u desteklemiyor ama npm paketi genelde kurulur. Node.js 20 ya da üstü gerekir.",
        steps = listOf(
            InstallStep("Node.js'i kur:", "pkg install nodejs"),
            InstallStep("Gemini CLI'ı kur:", "npm install -g @google/gemini-cli"),
            InstallStep("Başlat ve giriş yap:", "gemini"),
        ),
        note = "Google'ın duyurusuna göre Gemini CLI 18 Haziran 2026'dan beri Google AI Pro, Ultra ve ücretsiz bireysel hesaplarda çalışmıyor; " +
            "ücretli Gemini API anahtarıyla çalışmaya devam ediyor. Terminal ve anahtarlık için isteğe bağlı yerel modüller Termux'ta derlenemeyebilir; npm bunları atlar.",
        source = "https://github.com/google-gemini/gemini-cli",
    ),
    InstallGuide(
        id = "antigravity", name = "Google Antigravity", support = GuideSupport.UNSUPPORTED,
        summary = "Antigravity IDE ve uygulaması yalnızca macOS, Windows ve Linux içindir. Antigravity CLI'ın resmî komutu macOS ve Linux içindir; Google Android'i listelemiyor ve kullanıcılar Termux'ta çalışmadığını bildiriyor.",
        steps = listOf(
            InstallStep("Bilgisayarında (macOS ya da Linux) Antigravity CLI'ı kurmak için resmî komut:", "curl -fsSL https://antigravity.google/cli/install.sh | bash"),
        ),
        note = "Telefonda Gemini modellerini kullanmak için Ocder'da Gemini API hesabı aç.",
        source = "https://antigravity.google/download",
    ),
)

/** Hesap türüne göre ilgili rehberler, en ilgili olan başta. */
fun guidesFor(kind: AgentKind): List<InstallGuide> {
    val ids = when (kind) {
        AgentKind.OPENCODE -> listOf("opencode")
        AgentKind.CLAUDE_CODE -> listOf("claude-code")
        AgentKind.GEMINI -> listOf("gemini-cli", "antigravity")
        AgentKind.OPENAI -> listOf("codex")
        AgentKind.ANTHROPIC -> listOf("claude-code")
    }
    return ids.mapNotNull { id -> installGuides.firstOrNull { it.id == id } }
}

/** API hesaplarında Termux'ta kurulacak bir şey yoktur; rehberin başında bunu söyleriz. */
fun guideIntro(kind: AgentKind): String? = when (kind) {
    AgentKind.GEMINI, AgentKind.OPENAI, AgentKind.ANTHROPIC ->
        "${kindLabel(kind)} hesabı Termux'ta kurulum istemez; Ayarlar > API anahtarları'na eklediğin anahtarla çalışır. " +
            "Aynı sağlayıcının terminal aracını da kullanmak istersen:"
    else -> null
}
