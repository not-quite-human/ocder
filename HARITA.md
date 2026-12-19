# Ocder dosya haritası

Bir dosyayı aramadan önce buraya bak, sonra yalnızca ilgili dosyayı aç. Dosya eklersen, silersen ya da taşırsan bu haritayı aynı PR'da güncelle.
Kısaltmalar: `app/…` = `app/src/main/java/dev/ocder/app/`, `daemon/…` = `daemon/src/main/kotlin/dev/ocder/daemon/`.

## Kök
| Dosya | Ne için |
|---|---|
| `CLAUDE.md` | Claude için kurallar (her oturumda yüklenir) |
| `ILERLEME.md` | Nerede kaldık, sıradaki işler, açık sorular |
| `YOL_HARITASI.md` | Fazlar, görevler ve kabul ölçütleri (uzun, gerektiğinde ilgili bölümü oku) |
| `README.md` | Kullanıcıya yönelik tanıtım, kurulum ve güvenlik modeli |
| `CHANGELOG.md` | Sürüm notları ("Yayınlanmamış" başlığı) |
| `docs/tasarim.md` | Onaylı mimari tasarım ve gerekçeleri |
| `docs/marka/serit.md` | Görsel kimlik: logo, renk, yazı, bileşen kuralları |
| `build.gradle.kts`, `settings.gradle.kts`, `gradle/libs.versions.toml` | Derleme ve sürümler (`-Pocder.skipAndroid=true` Android'i atlar) |

## Panel: `app/` (Jetpack Compose, `dev.ocder.app`)
| Dosya | Ne için |
|---|---|
| `app/build.gradle.kts` | `bundleDaemon` (daemon JAR'ını APK'ya gömer) ve imza ayarı (dokunma) |
| `app/…/MainActivity.kt`, `OcderApp.kt` | Giriş noktası ve uygulama genelinde tek örnekler |
| `app/…/data/DaemonClient.kt` | Daemon HTTP/SSE istemcisi (127.0.0.1, Bearer token) |
| `app/…/data/TokenVault.kt` | Daemon token'ı, Android Keystore ile şifreli |
| `app/…/termux/Termux.kt` | Termux'ta `RUN_COMMAND` ile betik çalıştırma |
| `app/…/termux/Installer.kt`, `JarServer.kt` | Kurulum ve güncelleme: gömülü JAR'ı 127.0.0.1'de sunar |
| `app/…/notify/` | Bildirimler, onay düğmeleri, daemon bekçisi (`WatchService`) |
| `app/…/handoff/ClaudeHandoff.kt` | Görevi telefondaki Claude uygulamasına devretme |
| `app/…/ui/App.kt` | Gezinme: alt çubuk ve üst menü |
| `app/…/ui/OcderViewModel.kt` | Ekranların tek ViewModel'i, daemon çağrıları |
| `app/…/ui/UiLogic.kt` | Ekran dışı kurallar (birim testli) |
| `app/…/ui/Theme.kt`, `Components.kt`, `OcderIcons.kt` | Tema ve renkler, ortak bileşenler, simgeler |
| `app/…/ui/InstallGuides.kt`, `InstallGuideUi.kt` | Yapay zekâ araçlarının kurulum rehberi (veri ve ekran) |
| `app/…/ui/SetupScreen.kt`, `WelcomeScreen.kt` | İlk kurulum ve tanıtım |
| `app/…/ui/DevelopScreen.kt` | Ana ekran: tek düğmeli Geliştir (alan gücü, seviye, hesap, depo, zamanlama) |
| `app/…/ui/HomeScreen.kt` | Özet sekmesi (Akışı gör) |
| `app/…/ui/BoardScreen.kt` | Pano: plan, görevler, onay |
| `app/…/ui/ModelPicker.kt` | Platforma özel model seçme ekranı |
| `app/…/ui/AgentScreen.kt` | Seçili hesap: başlat/durdur, giriş, sohbet ekranı (kayıt, araç adımları, Markdown) |
| `app/…/ui/ReposScreen.kt`, `PullsUi.kt` | GitHub hesapları, depolar, çalışma alanları, PR'lar |
| `app/…/ui/PlaybooksScreen.kt` | Otomasyon (playbook) |
| `app/…/ui/SettingsScreen.kt`, `ProvidersSection.kt`, `RulesSection.kt` | Ayarlar, API anahtarları, ortak kurallar |
| `app/…/ui/TerminalScreen.kt`, `HelpScreen.kt` | Terminal; yardım ve sistem kontrolü |
| `app/src/test/…` | `UiLogicTest`, `InstallGuidesTest`, `JarServerTest` |

## Daemon: `daemon/` (Kotlin/Ktor, Termux'ta çalışır)
| Dosya | Ne için |
|---|---|
| `daemon/…/Main.kt` | Komut satırı: `serve`, `doctor`, eşleştirme |
| `daemon/…/Daemon.kt` | Bütün servislerin bağlandığı yer, komut ayarları (`opencodeCmd`, `claudeCmd`) |
| `daemon/…/api/Routes.kt` | Bütün HTTP uçları ve MCP ucu |
| `daemon/…/Auth.kt`, `Paths.kt` | Token; `~/.ocder` dizin düzeni ve izinleri |
| `daemon/…/Db.kt`, `Events.kt`, `Log.kt` | H2 veritabanı, olaylar (SSE), maskeli log |
| `daemon/…/ChatSession.kt` | Doğrudan sohbet oturumunu açıldığı klasöre bağlar |
| `daemon/…/Proc.kt` | Süreç çalıştırma (argv) |
| `daemon/…/Doctor.kt` | Sistem kontrolü (`GET /doctor`, `ocder doctor`) |
| `daemon/…/opencode/` | OpenCode sunucularını yönetme ve istemcisi; `ModelChain.kt` model sırası ve kota dinlenmesi |
| `daemon/…/claude/` | Claude Code çalıştırma, baş yönetici, izin aracı |
| `daemon/…/provider/` | API sağlayıcıları (Gemini, OpenAI, Anthropic), anahtarlar, hız sınırı |
| `daemon/…/board/` | Pano: planlama, görev kuyruğu, PR hattı |
| `daemon/…/routing/Router.kt`, `budget/` | Yönlendirme tablosu; bütçe ve yanıt önbelleği |
| `daemon/…/playbook/` | Playbook'lar, cron, adım değişkenleri; `PlaybookWriter.kt` yapay zekâya playbook yazdırır; `SelfImprove.kt` "Ortamı geliştir" hazır playbook'u; `Develop.kt` ana ekrandaki Geliştir ayarını yönetilen playbook'a çevirir |
| `daemon/…/policy/` | İzin kuralları, kullanıcı onayları; `Autonomy.kt` otonom mod (soru yok, yalnızca izinli depolar) |
| `daemon/…/github/`, `workspace/` | GitHub hesapları ve PR'lar; git ve çalışma alanları |
| `daemon/…/mcp/` | Baş yöneticinin bağlandığı MCP sunucusu ve araçları |
| `daemon/…/handoff/Handoff.kt` | Claude uygulamasına devir paketi |
| `daemon/…/rules/Rules.kt` | Ortak kurallar: seçim (her zaman / anahtar kelime), kural haritası, `~/.ocder/kurallar/` |
| `daemon/…/chat/Transcript.kt` | Hesapların sohbet kaydı: sohbet, pano işleri, araç adımları (`GET /agents/{id}/transcript`) |
| `daemon/src/test/…` | Testler; aynı paket adıyla (ör. `board/BoardTest.kt`) |

## Ortak: `shared/`
| Dosya | Ne için |
|---|---|
| `shared/…/Api.kt` | Panel ile daemon arasındaki bütün DTO'lar |
| `shared/…/Mask.kt` | Anahtar ve sır maskeleme |
| `shared/…/StatusLine.kt` | Ajanın tek satırlık durum satırı |

## Termux ve betikler
| Dosya | Ne için |
|---|---|
| `termux/install.sh` | Paketler, Ubuntu (proot-distro), OpenCode, Claude Code ve Codex, Ubuntu başlatıcıları (`~/.ocder/bin/ocder-ubuntu`), daemon JAR'ı |
| `termux/upgrade.sh` | Eski daemon'u APK'daki yenisiyle değiştirir |
| `termux/start.sh`, `stop.sh` | Daemon'u başlatma ve durdurma |
| `termux/pair.sh` | Panel ile eşleştirme |
| `termux/account.sh` | Hesap ortamında giriş ya da kabuk |
| `scripts/test-termux.sh` | Termux betiklerinin davranış testi (CI'da çalışır) |
| `scripts/imza-anahtari.sh` | İsteğe bağlı gizli imza anahtarı üretimi |

## CI ve Claude
| Dosya | Ne için |
|---|---|
| `.github/workflows/pr.yml` | PR denetimi: testler, derleme, imza ve sır kontrolü |
| `.github/workflows/build.yml` | `main`'e push: release `v1.1.<n>` |
| `.claude/settings.json` | Oturum başında `ILERLEME.md` ve son commit'leri gösteren hook |
| `.claude/skills/` | Skill'ler; `pr-akisi` projenin PR akışı (bkz. `CLAUDE.md`) |
