# İlerleme

Her oturumun başında oku. İş bitince aynı PR'da güncelle: "Şu an"ı düzelt, biten adımı işaretle, günlüğün en üstüne bir satır ekle.
Günlükte yalnızca son 10 satır tutulur.

## Şu an
- PR akışı `pr-akisi` skill'inde. CI yeşil olunca GitHub auto-merge birleştirir.
- OpenCode, Claude Code ve Codex Ubuntu'da (proot-distro) çalışıyor: `install.sh` Ubuntu 24.04'ü kurar, araçlar `~/.ocder/bin/{opencode,claude,codex}`
  başlatıcılarıyla Ubuntu'da açılır. Telefonda doğrulandı.
- Akışlar: hedefin lideri artık "koordinatör". Koordinatör (kullanıcı seçer) planla birlikte rolleri de kurar (`GoalDto.flow`,
  `FlowRole`: COORDINATOR, MANAGER, WORKER, REVIEWER). Doğrulama `Planner.normalizeFlow`'da; akış yöneticisi `Board.managerFor`.

- Sohbet ekranı: her hesabın kaydı daemon'da (`chat/Transcript.kt`, `chat_log` tablosu). Pano işleri `AgentRuntimes.run`'da,
  araç adımları `agent.activity` olaylarından yazılır; panel `chat.entry` olayıyla canlı günceller.

- Ortak kurallar: `rules/Rules.kt`. `AgentRuntimes.run` her işin başına kural bloğunu ekler (her zaman + anahtar kelime eşleşen
  tam metin, gerisi haritada). Doğrudan sohbet `Rules.forChat` ile oturum başına bir kez.

- Gemini (AI Studio): `GET /keys/{id}/models` (`GeminiClient.listModels`) anahtarı dener ve modelleri listeler. OpenCode hesabına
  tek Gemini anahtarı bağlanabilir (`Keys.validate`); `OpenCodeManager.withGeminiKey` onu `provider.google.options.apiKey = {file:…}` yapar.

- İptal: `Board.cancel` (birleşmiş hariç her görev) ve `Board.cancelGoal` (`GoalState.CANCELLED`); iptal edilen görevi `fail`/`retryOrFail` ezmez.
- Playbook yazdırma: `playbook/PlaybookWriter.kt` (`POST /playbooks/draft`, salt okunur çalıştırır, `Playbooks.check` ile doğrular, bir kez düzelttirir).
  MCP: `get_playbook`, `create_playbook` (kapalı başlar), `update_playbook`.
- Model listesi: `Daemon.agentModels` (`GET /agents/{id}/models`) ve `Daemon.keyModels` (`GET /keys/{id}/models`); `LlmClient.listModels`.

## Sıradaki adımlar
- [x] 1. İnceleme ve araştırma (skill'ler, Ubuntu yolu, PR akışı)
- [x] 2. Temizlik, CLAUDE.md, HARITA.md, ILERLEME.md, skill'ler, oturum başı hook'u
- [x] 3. PR akışı: `pr-akisi` skill'i, GitHub auto-merge ve `main` kuralı
- [x] 4. Ubuntu kurulumu ve araçları Ubuntu'da çalıştırma (install.sh, başlatıcılar, Doctor, kurulum rehberi, test-termux)
- [x] 5. Telefonda deneme: kullanıcı kurulumun ve araçların çalıştığını doğruladı (2026-12-17).
- [ ] 6. Yapay zekâ rolleri ve akış (koordinatör/görevli, akışı kullanıcının seçtiği yapay zekâ kurar): ayrı iş.

## Açık sorular
- Gemini CLI ve Antigravity rehberi Termux'ta kaldı (Gemini CLI saf Node.js, Termux'ta genelde kurulur). Daemon bu araçları çalıştırmıyor.

## Günlük (en yeni üstte)
- 2026-12-17: Yapay zekâya playbook yazdırma (Otomasyon > Yazdır / Değiştir) ve MCP ile playbook oluşturma/güncelleme.
- 2026-12-17: Görev ve hedef iptali; platforma özel model seçme ekranı (OpenCode, Claude Code, Gemini, OpenAI, Anthropic).
- 2026-12-17: Gemini AI Studio anahtarı: hesap açarken ekleme, anahtarı deneme ve modelleri listeleme; OpenCode'a Gemini anahtarı bağlama.
- 2026-12-17: Ortak kurallar: bütün yapay zekâlara ve projelere, haritalı (her zaman / anahtar kelime / yalnızca harita); Ayarlar'da düzenlenir.
- 2026-12-17: Sohbet ekranı geliştirildi: kalıcı kayıt, pano işleri ve araç adımları, Markdown, süzgeç, hesaplar arası geçiş.
- 2026-12-17: OpenCode klonlanan depoyu görmüyordu: hesapta çalışma alanı yoktu ve sohbet eski klasördeki oturumu sürdürüyordu.
  Yeni çalışma alanı boştaki hesaplara veriliyor, sohbet oturumu klasöre bağlı (`ChatSession`). OpenCode rehberi genişletildi.
- 2026-12-17: Yapay zekâ akışları: koordinatör akışı kurar, roller (yönetici, görevli, inceleyici) atar; panelde koordinatör seçimi ve rol görünümü.
- 2026-12-17: Kullanıcı telefonda Ubuntu kurulumunun çalıştığını doğruladı. Codex de kurulumla Ubuntu'ya kuruluyor (`~/.ocder/bin/codex`).
- 2026-12-17: OpenCode ve Claude Code Ubuntu'ya (proot-distro) taşındı; glibc-runner kalktı. Termux betik testi başlatıcıları da denetliyor.
- 2026-12-17: `pr-akisi` skill'i eklendi. CLAUDE.md'deki PR kuralı auto-merge'e göre yazıldı.
