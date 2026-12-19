# İlerleme

Her oturumun başında oku. İş bitince aynı PR'da güncelle: "Şu an"ı düzelt, biten adımı işaretle, günlüğün en üstüne bir satır ekle.
Günlükte yalnızca son 10 satır tutulur.

## Kullanıcının kuralları (her oturumda uy)
- Kullanıcı sormadan iş başlatma. Bir sonraki adıma geçmeden onay al.
- Bitmiş bir konuyu yeniden açma.
- Soruyu yalnızca gerçekten gerektiğinde sor. Tek soru sor ve önerini de yaz.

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
- Otonom mod: `policy/Autonomy.kt` (`autonomy` ayarı, `GET/PUT /autonomy`). İzinli depoda `PermissionPolicy.decideAutonomous` ASK'ı
  ALLOW/DENY'a çevirir, izinsiz yerde her şey DENY. `Board`: plan kendiliğinden onaylanır, soru önce yönetici/koordinatöre, sonra
  `AUTONOMY_ANSWER` ile görevliye döner; izinsiz depoda hedef açılmaz. Panel: Ayarlar > Otonom mod.
- Model sırası: `AgentDto.fallbackModels`, `opencode/ModelChain.kt` (kota/hız sınırı hatasını tanır, modeli dinlendirir).
  `OpenCodeManager.withModelChain` sıradaki modele geçer, hepsi dinlenirken `AllKeysLimitedException` (pano başka hesaba verir).
  `GET /agents/{id}/model-chain`, MCP `set_model_order`, panelde hesap menüsü > Model sırası.
- OpenCode hesapları Ocder MCP'ye bağlı: `OpenCodeManager.withOcderMcp` opencode.json'a `mcp.ocder` (remote) yazar, token
  `<hesap>/ocder-mcp.token` dosyasında (`{file:…}`), `Daemon.opencodeMcpToken` hesap başına LEAD kapsamlı oturum token'ı.
- Kendini geliştirme: `playbook/SelfImprove.kt` (her gece GOAL adımı, `autoApprove`), `POST /playbooks/self-improve`, `Daemon.addSelfImprove`.
  `{{son_istekler}}` = `Transcript.recentUser(20)` (`Playbooks.extraVars`). Panel: Otonom mod > "Her gece kendini geliştirsin".
- Model listesi: `Daemon.agentModels` (`GET /agents/{id}/models`) ve `Daemon.keyModels` (`GET /keys/{id}/models`); `LlmClient.listModels`.

- Tek düğmeli "Geliştir": ana ekran `ui/DevelopScreen.kt` (alanlar 0-5 güç, `DevLevel` seviye, `DevSchedule` sıklık). Daemon
  `playbook/Develop.kt` ayarı (`develop`, `GET/PUT /develop`, `POST /develop/run`) tek adımlı, plan beklemeden onaylı "Geliştir" playbook'una
  çevirir ve açıkken depo için otonom modu açar. Ayrıntılı sekmeler "Akışı gör" ile açılır (`Tab.DEVELOP` kök).
- Plan ayrıştırma sağlamlaştı: `Planner.decodePlan` `"tasks"` içeren blokları sondan dener, `repairEscapes` geçersiz kaçışları onarır.

## Sıradaki adımlar
- [x] 1. İnceleme ve araştırma (skill'ler, Ubuntu yolu, PR akışı)
- [x] 2. Temizlik, CLAUDE.md, HARITA.md, ILERLEME.md, skill'ler, oturum başı hook'u
- [x] 3. PR akışı: `pr-akisi` skill'i, GitHub auto-merge ve `main` kuralı
- [x] 4. Ubuntu kurulumu ve araçları Ubuntu'da çalıştırma (install.sh, başlatıcılar, Doctor, kurulum rehberi, test-termux)
- [x] 5. Telefonda deneme: kullanıcı kurulumun ve araçların çalıştığını doğruladı (2026-12-17).
- [ ] 6. Yapay zekâ rolleri ve akış (koordinatör/görevli, akışı kullanıcının seçtiği yapay zekâ kurar): ayrı iş.

## Yapılacaklar: ücretsiz OpenCode modelleriyle koordinasyon (onay bekliyor)
Not (2026-12-19): kullanıcının otonom mod isteğiyle model sırası (yedek modeller, kota dinlenmesi) eklendi; aşağıdaki PR 2-4 hâlâ açık. Plan belgesi: https://claude.ai/artifact/QUr1J63q34aRYj35RihjWb
Hedef: OpenCode'un ücretsiz modellerinin tamamı güçlüden zayıfa sıralanır. Koordinatör bunları aynı anda görevlendirip çalıştırır, görevler playbook ile de yürütülebilir. Gemini erişimi tamamen kalkar.
Başlamadan önce kullanıcıdan onay al. Her madde ayrı PR'dır, sıra şöyledir:
- [ ] PR 1, Gemini'yi kaldır: `AgentKind.GEMINI`, `GeminiClient`, OpenCode'a Gemini anahtarı bağlama (`withGeminiKey`, `gemini.key`), panelde `GeminiKeyPicker` ve Gemini seçenekleri, Gemini CLI ve Antigravity rehberleri, testler ve belgeler.
  Dikkat: sabit kalkınca veritabanındaki `GEMINI` kayıtları okunamaz. `Db.MIGRATIONS`'a bunları silen bir adım ekle, OpenCode hesaplarının `keyIds`'ini boşalt, artık kalan `gemini.key` dosyalarını ve şifreli anahtarları temizle.
- [ ] PR 2, model kataloğu ve sıralama: ücretsiz modeller `opencode models` çıktısından, maliyeti 0 olan `opencode/*` modelleri olarak alınır.
  Sıralama için Ocder'la gelen hazır puan tablosu kullanılır (Artificial Analysis Intelligence Index). Kullanıcı sırayı panelde değiştirebilir. Puanı olmayan modeller sona eklenir.
- [ ] PR 3, aynı anda çok model: görevli birimi "hesap + model" olur. Tek `opencode serve` farklı modellerle birden çok oturumu aynı anda çalıştırır.
  `Board.busyAgents` ve `Router` buna göre değişir. Varsayılan eşzamanlılık sınırı 3 olur ve Ayarlar'dan değiştirilebilir. Kota beklemesi (`markLimited`) model düzeyine iner.
- [ ] PR 4, koordinatör ve playbook: planlayıcıya sıralı model listesi verilir. Playbook adımına "model" ya da "en güçlü boştaki ücretsiz model" hedefi eklenir. MCP araçları da buna göre güncellenir.

Kararlar (kullanıcı onayladı, en basit yol):
- Tek OpenCode hesabı yeterli. Ücretsiz kota büyük ölçüde IP'ye bağlı, ikinci hesap kotayı artırmaz. Kotayı aşmaya yönelik bir şey yapılmaz.
- Sıralamada hazır puan tablosu kullanılır, kullanıcı sırayı istediği zaman değiştirebilir.
- İşe Gemini'nin kaldırılmasıyla başlanır.

Hazır puanlar (17 Aralık 2026): deepseek-v4.1-flash-free 41, muse-ember-1.1-free 41, mimo-v2.6-flash-free 27, hy4-flash-free 24, nemotron-3.5-super-vl-free 14, nemotron-3.5-lightning-free 6.
Big Pickle, Tidepool, Iceman, Flint, Jev ve SubQ için puan yok. Liste sık değişir, uygulamadan önce https://opencode.ai/docs/zen adresinden doğrula.

## Açık sorular
- Gemini CLI ve Antigravity rehberi Termux'ta kaldı (Gemini CLI saf Node.js, Termux'ta genelde kurulur). Daemon bu araçları çalıştırmıyor.

## Günlük (en yeni üstte)
- 2026-12-19: Uygulama tek "Geliştir" akışına sadeleşti (alan + güç + seviye + sıklık); plan JSON'u hatası düzeltildi.
- 2026-12-19: "Ortamı geliştir" playbook'u: her gece son isteklere göre depoyu geliştirir (`{{son_istekler}}`).
- 2026-12-19: OpenCode hesapları Ocder MCP'ye bağlandı: OpenCode'daki yapay zekâ plan ve playbook yükleyebiliyor.
- 2026-12-19: Model sırası: OpenCode hesabında yedek modeller, kotaya takılan model dinlenir, iş sıradakiyle sürer; koordinatör `set_model_order` ile sıralar.
- 2026-12-19: Otonom mod: soru yok, yalnızca izinli depolar, web'den bilgi okuma. Sıradaki: sağlayıcıları kota bitene kadar sırayla kullanma,
  OpenCode'un plan yükleyebilmesi (MCP), promptlardan öğrenip ortamı geliştiren döngü (kullanıcı istedi, ayrı PR'lar).
- 2026-12-17: Ücretsiz OpenCode modelleriyle koordinasyon araştırıldı; plan "Yapılacaklar" bölümünde, kod yazılmadı.
- 2026-12-17: Yapay zekâya playbook yazdırma (Otomasyon > Yazdır / Değiştir) ve MCP ile playbook oluşturma/güncelleme.
- 2026-12-17: Görev ve hedef iptali; platforma özel model seçme ekranı (OpenCode, Claude Code, Gemini, OpenAI, Anthropic).
- 2026-12-17: Gemini AI Studio anahtarı: hesap açarken ekleme, anahtarı deneme ve modelleri listeleme; OpenCode'a Gemini anahtarı bağlama.
- 2026-12-17: Ortak kurallar: bütün yapay zekâlara ve projelere, haritalı (her zaman / anahtar kelime / yalnızca harita); Ayarlar'da düzenlenir.
