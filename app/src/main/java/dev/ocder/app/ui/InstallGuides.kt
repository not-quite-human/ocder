package dev.ocder.app.ui

import dev.ocder.shared.AgentKind

/**
 * Yapay zekâ araçlarının kurulum rehberi (yalnızca veri; ekranı InstallGuideUi.kt'de).
 * OpenCode ve Claude Code Termux'ta değil, Ocder'ın Termux içine kurduğu Ubuntu'da (proot-distro) çalışır.
 *
 * Her komut üreticinin resmî belgesinden ya da Termux'un kendi paket deposundan alındı; uydurma komut yok.
 * Resmî Android/Termux desteği olmayan araçlarda bu açıkça yazılır. Komut değişirse kaynağı yeniden oku,
 * sonra InstallGuidesTest'i çalıştır.
 */
enum class GuideSupport(val label: String, val tone: Tone) {
    /** Ocder kurulumu aracı kendisi kurar. */
    OCDER("Ocder kurar", Tone.SUCCESS),
    /** Ubuntu'da (proot-distro) resmî Linux komutuyla elle kurulur. */
    UBUNTU("Ubuntu'da kurulur", Tone.SUCCESS),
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
        summary = "Ocder kurulumu OpenCode 1.19.6'yı indirir, SHA-512 ile doğrular ve Ubuntu'da (proot-distro) çalıştırır. Kurman gerekmez; aşağıdaki adımlarla hesabı bağlayıp projene yönlendirirsin.",
        steps = listOf(
            InstallStep("Çalıştığını Termux'ta denetle:", "~/.ocder/bin/opencode --version"),
            InstallStep("Sürüm yazmazsa Yardım > Sistem kontrolü'ne bak. Ocder OpenCode'u yalnızca aarch64 (64 bit ARM) telefonlara kurar."),
            InstallStep("Üstteki hesap menüsünden Yeni hesap'a dokun ve OpenCode hesabı oluştur."),
            InstallStep("Hesap ekranında ⋮ > Termux'ta giriş yap'a dokun. Termux'ta açılan OpenCode girişinde sağlayıcını seç ve anahtarını gir."),
            InstallStep("Projeni Depolar'dan ekle: GitHub deposunda Çalışma alanı yap'a dokun ya da bir klasör seç. Çalışma alanı olmayan hesaplar yeni eklenen projeye bağlanır."),
            InstallStep("Hesap ekranında ⋮ > Düzenle'de çalışma alanının projen olduğunu denetle. Sohbet o klasörde açılır; çalışma alanı yoksa hesap Termux'un ev klasöründe çalışır."),
        ),
        note = "Resmî OpenCode ikilisi glibc ister; Termux'ta (bionic) doğrudan çalışmaz. Bu yüzden Ocder onu Ubuntu'da çalıştırır. Her Ocder hesabının girişi ayrı saklanır; girişi Termux'ta elle değil ⋮ > Termux'ta giriş yap ile yap ki doğru hesaba kaydedilsin.",
        source = "https://opencode.ai/docs",
    ),
    InstallGuide(
        id = "claude-code", name = "Claude Code", support = GuideSupport.OCDER,
        summary = "Anthropic Android'i desteklemiyor ama Claude Code'un Linux sürümü Ubuntu'da çalışır. Ocder kurulumu Ubuntu'yu (proot-distro) ve Claude Code'u resmî komutla kurar.",
        steps = listOf(
            InstallStep("Çalıştığını Termux'ta denetle:", "~/.ocder/bin/claude --version"),
            InstallStep("Hesap ekranında ⋮ > Termux'ta giriş yap'a dokun ve açılan oturumda /login yaz."),
            InstallStep("Kurulum Claude Code'u kuramadıysa Termux'ta Ubuntu'yu aç:", "proot-distro login ubuntu"),
            InstallStep("Ubuntu'da Anthropic'in resmî komutunu çalıştır, sonra exit ile çık:", "curl -fsSL https://claude.ai/install.sh | bash"),
        ),
        note = "Termux'ta npm ile kurulan güncel sürümler çalışmaz (anthropics/claude-code #50270). Claude Code en az 4 GB RAM ister; Ubuntu yaklaşık 1-2 GB yer kaplar.",
        source = "https://code.claude.com/docs/en/setup",
    ),
    InstallGuide(
        id = "codex", name = "OpenAI Codex CLI", support = GuideSupport.OCDER,
        summary = "OpenAI Android'i listelemiyor ama Codex'in Linux arm64 sürümü Ubuntu'da çalışır. Ocder kurulumu Codex'i OpenAI'nin resmî komutuyla Ubuntu'ya kurar.",
        steps = listOf(
            InstallStep("Çalıştığını Termux'ta denetle:", "~/.ocder/bin/codex --version"),
            InstallStep("Başlat ve ekrandaki adımlarla ChatGPT hesabınla ya da API anahtarınla giriş yap:", "~/.ocder/bin/codex"),
            InstallStep("Kurulum Codex'i kuramadıysa Termux'ta Ubuntu'yu aç:", "proot-distro login ubuntu"),
            InstallStep("Ubuntu'da OpenAI'nin resmî komutunu çalıştır, sonra exit ile çık:", "curl -fsSL https://chatgpt.com/codex/install.sh | sh"),
        ),
        note = "OpenAI'nin npm paketi ve Termux deposundaki codex paketi yerine Ubuntu'daki resmî sürüm kullanılır; Ocder diğerlerini denemedi.",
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
