# Ocder yol haritası ve uygulama planı

> Bu dosya Ocder'da yapılacak **her şeyin** tek kaynağıdır: fazlar, özellikler, görevler, kabul ölçütleri ve sıralama. Tasarımın gerekçeleri [docs/superpowers/specs/2026-12-16-ocder-design.md](docs/superpowers/specs/2026-12-16-ocder-design.md) içindedir. Bir madde bittiğinde kutusu işaretlenir (`- [x]`).
>
> Son güncelleme: 2026-12-17 · Durum: Faz 3 tamamlandı (cihazda kabul testi bekliyor)

---

## İçindekiler

1. [Ocder nedir](#1-ocder-nedir)
2. [Temel ilkeler](#2-temel-ilkeler)
3. [Kullanıcının istekleri (tam liste)](#3-kullanıcının-istekleri-tam-liste)
4. [Mimari özet](#4-mimari-özet)
5. [Repo yapısı](#5-repo-yapısı)
6. [Teknoloji ve sürümler](#6-teknoloji-ve-sürümler)
7. [Faz 0: Mevcut kodun temizliği ve güvenlik düzeltmeleri](#7-faz-0-mevcut-kodun-temizliği-ve-güvenlik-düzeltmeleri)
8. [Faz 1: Temel (daemon, kuyruk, OpenCode, GitHub, panel)](#8-faz-1-temel)
9. [Faz 2: Sağlayıcılar, yönlendirme, playbook'lar](#9-faz-2-sağlayıcılar-yönlendirme-playbooklar)
10. [Faz 3: Baş yönetici Claude, Claude Code, PR otomasyonu](#10-faz-3-baş-yönetici-claude-claude-code-pr-otomasyonu)
11. [Güvenlik kontrol listesi (her fazda geçerli)](#11-güvenlik-kontrol-listesi)
12. [Test stratejisi](#12-test-stratejisi)
13. [CI, release ve teslim](#13-ci-release-ve-teslim)
14. [Kullanıcının bir kez yapacakları](#14-kullanıcının-bir-kez-yapacakları)
15. [Açık sorular ve riskler](#15-açık-sorular-ve-riskler)
16. [Karar günlüğü](#16-karar-günlüğü)

---

## 1. Ocder nedir

Ocder, birden çok yapay zekâ ajanını tek bir telefondan yöneten bir sistemdir:

- **Termux'ta istediğin kadar OpenCode hesabı** aynı anda çalışır (ör. farklı OpenCode API anahtarlarına bağlı DeepSeek modelleri).
- **Gemini, ChatGPT ve Claude** da aynı sisteme bağlanır.
- En tepede **baş yönetici Claude** hedefleri böler, işçilere dağıtır, sadece zor işleri kendi ajanlarıyla yapar.
- Tekrar eden her iş (sıra, takip, yeniden deneme, zamanlama, PR birleştirme) **uygulamanın otomasyonu** ile yapılır; yapay zekâya yük bırakılmaz.
- Android uygulaması (Kotlin) bunların hepsinin **tek kumanda paneli**dir.

## 2. Temel ilkeler

1. **Kararları kod verir, yapay zekâ değil.** Kim hangi işi alacak, ne zaman tekrar denenecek, hangi prompt ne zaman gidecek, PR ne zaman birleşecek: deterministik kurallar. Modeller sadece asıl işi yapar.
2. **Ajanlar birbiriyle sohbet etmez.** Hepsi ortak bir görev kuyruğuna yapılandırılmış görev alır, sonuç yazar.
3. **Dışarıya sadece giriş için.** Tarayıcıya ya da başka bir siteye yalnızca hesaba giriş yapmak / anahtar almak için gidilir. Sonrasında depolar, PR'lar, CI, release'ler, ajanlar, anahtarlar, ayarlar dahil her şey Ocder'ın içinden yapılır.
4. **Tek beyin, ince kumanda.** Bütün mantık Termux'ta çalışan tek `ocder-daemon`'dadır. Android uygulaması paneldir. Claude da sisteme bu tek noktadan bağlanır.
5. **Güvenlik açığı yok.** Sırlar tek yerde durur, hiçbir port dışarı açılmaz, her uç nokta kimlik doğrulamalıdır, her ajan kendi alanına kapalıdır.
6. **Token israfı yok.** Büyük modele ham log ya da tüm repo değil, kısa özet ve diff gider; aynı soru iki kez sorulmaz.

## 3. Kullanıcının istekleri (tam liste)

Şu ana kadar istenen her şey ve hangi fazda karşılandığı:

| # | İstek | Faz |
|---|-------|-----|
| 1 | Kotlin ile yazılmış Android uygulaması "Ocder" | 1 |
| 2 | Birden çok OpenCode hesabını kontrol etme | 1 |
| 3 | Her hesapta aynı arayüz; sol üstten hesap seçme; "yeni hesap aç" seçeneği | 1 |
| 4 | Hepsi Termux ile çalışır; istenen sayıda hesap aynı anda çalışır | 1 |
| 5 | İkinci hesap oluşturulurken "Hesaplarınız tehlikede olabilir" uyarısı + "Bir daha gösterme" | 1 |
| 6 | Termux benzeri bir yerden her şeyi kontrol etme | 1 |
| 7 | Downloads klasöründeki bir projede birçok OpenCode/DeepSeek ajanının, uygulamanın belirlediği bir yolla haberleşerek çalışması | 1 |
| 8 | GitHub Actions ile derleme, son sürümün debug imzalı release olarak paylaşılması | 0-1 |
| 9 | Uygulamanın ZIP'i | 1 (her faz sonunda) |
| 10 | İstenen sayıda Gemini API ajanı | 2 |
| 11 | Projeyle ilgilenen Claude Code'un uygulamadan kontrolü | 3 |
| 12 | Hepsinin uygulama içinden haberleşmesi | 1 (kuyruk), 2-3 (yeni sağlayıcılar) |
| 13 | Çok sayıda ajan ve koordinatör; en tepede baş yönetici Claude; zor işleri kendi ajanlarıyla yapar | 3 |
| 14 | Token israfı olmaması; her şeyin uygulama içi otomasyonla yapılması | 1-3 |
| 15 | PR çalışmaları ve merge beklemelerinin yönetimi | 3 |
| 16 | Hiçbir güvenlik açığı olmaması | Her faz |
| 17 | Sınırlara (rate limit) takılmama | 2 |
| 18 | Kolay yönetim; tek uygulama üzerinden Claude'a bağlanma | 1 (panel), 3 (MCP) |
| 19 | Önceden yazılmış, sıralı, istenen sayıda prompt; zamanlama ("şu saatte şunu çalıştır", "şu biterse şunu yolla") | 2 |
| 20 | ChatGPT bağlama | 2 |
| 21 | Tüm sağlayıcıları sıralama, hangisinin nerede kullanılacağını belirleme | 2 |
| 22 | Her ajanın hangi GitHub reposunda ya da hangi klasörde çalışacağını belirleme | 1 |
| 23 | Telefondaki Claude uygulamalarına doğrudan yönlendirme; devir gerektiğinde bildirim | 1 (temel), 3 (otomatik) |
| 24 | Birden çok GitHub hesabı bağlama, tüm depoları tek yerden yönetme | 1 (bağlama + depolar), 3 (PR) |
| 25 | Dış sitelere sadece giriş için gitme, sonrasında her şeyi uygulama içinden yapma | Her faz |

## 4. Mimari özet

```
┌──────── Android: Ocder paneli (Kotlin/Compose) ────────┐
│ Ajan seçici · Pano · Ajan sohbeti · Terminal · Depolar │
│ Playbook'lar · Ayarlar · Bildirimler · Kurulum sihirb. │
└───────────────┬────────────────────────────────────────┘
   RUN_COMMAND  │  HTTP + SSE · 127.0.0.1:7420 · Bearer token
 (kur/başlat/   │
  eşleştir/giriş)
┌───────────────▼──────── Termux ─────────────────────────────┐
│ ocder-daemon (Kotlin/JVM, tek süreç)                        │
│  ├─ H2 (gömülü, saf Java)                                             │
│  ├─ Görev kuyruğu + durum makinesi + zamanlayıcı             │
│  ├─ İzin politikası                                          │
│  ├─ Çalışma alanları (klasör/repo) + git worktree            │
│  ├─ GitHub hesapları (her biri ayrı GH_CONFIG_DIR)           │
│  ├─ Sağlayıcılar ─┬─ OpenCode: hesap başına `opencode serve` │
│  │                │   (127.0.0.1, rastgele port, Basic auth)  │
│  │                ├─ Gemini · OpenAI · Anthropic (Faz 2)      │
│  ├─ Hız sınırı · anahtar geçişi · önbellek · bütçe (Faz 2)   │
│  └─ MCP sunucusu → baş yönetici Claude / Claude Code (Faz 3) │
└─────────────────────────────────────────────────────────────┘
```

Doğrulanan teknik gerçekler (2026-12-16, OpenCode 1.19.6):
- `opencode serve --hostname 127.0.0.1 --port <p>` başsız HTTP sunucusu açar.
- `OPENCODE_SERVER_PASSWORD` (ve isteğe bağlı `OPENCODE_SERVER_USERNAME`, varsayılan `opencode`) ortam değişkeniyle HTTP Basic kimlik doğrulaması desteklenir.
- Oturum: `POST /session`, mesaj: `POST /session/{id}/message` (yanıt tamamlanınca döner), iptal: `POST /session/{id}/abort`, olay akışı: `GET /event` (SSE), izin yanıtı: `POST /permission/{requestID}/reply` (`once` / `always` / `reject`).
- `opencode.json` içindeki `permission` bloğu: `edit`, `bash` (desen → `ask|allow|deny`), `webfetch`, `external_directory`, `doom_loop`.
- Uç noktalar sürümler arasında değişebildiği için daemon, OpenCode sürümünü başlangıçta kontrol eder ve desteklenen aralık dışındaysa uyarır.

## 5. Repo yapısı

```
ocder/
├─ YOL_HARITASI.md                 ← bu dosya
├─ README.md                       ← kurulum ve kullanım
├─ settings.gradle.kts             ← :shared, :daemon, :app
├─ gradle/libs.versions.toml       ← tüm sürümler tek yerde
├─ gradlew, gradle/wrapper/        ← doğrulanmış wrapper
├─ shared/                         ← panel ve daemon ortak (saf Kotlin/JVM)
│  └─ src/main/kotlin/dev/ocder/shared/
│     ├─ Api.kt                    ← DTO'lar (kotlinx.serialization)
│     ├─ StatusLine.kt             ← OCDER-STATUS ayrıştırıcı
│     └─ Mask.kt                   ← sır maskeleme
├─ daemon/                         ← Termux'ta çalışan orkestratör
│  └─ src/main/kotlin/dev/ocder/daemon/
│     ├─ Main.kt                   ← CLI: serve | pair | version | doctor
│     ├─ Paths.kt                  ← ~/.ocder düzeni
│     ├─ Db.kt                     ← H2 şema + göçler + DAO
│     ├─ Auth.kt                   ← token üretimi/doğrulama
│     ├─ Proc.kt                   ← argüman listesiyle süreç çalıştırma (kabuk yok)
│     ├─ Events.kt                 ← olay yolu (SSE'ye akar)
│     ├─ opencode/Accounts.kt      ← OpenCode hesapları ve sunucu yaşam döngüsü
│     ├─ opencode/Client.kt        ← OpenCode HTTP/SSE istemcisi
│     ├─ github/GithubAccounts.kt  ← çoklu GitHub hesabı, cihaz girişi, depolar
│     ├─ workspace/Workspaces.kt   ← klasör/repo, worktree, birleştirme
│     ├─ board/Board.kt            ← durum makinesi ve dağıtıcı
│     ├─ board/Planner.kt          ← hedefi görevlere bölme (JSON şeması)
│     ├─ policy/Permissions.kt     ← izin kuralları
│     ├─ handoff/Handoff.kt        ← Claude devir paketi
│     └─ api/Routes.kt             ← HTTP + SSE uç noktaları
├─ app/                            ← Android paneli
│  └─ src/main/java/dev/ocder/app/
│     ├─ MainActivity.kt
│     ├─ termux/Termux.kt          ← RUN_COMMAND köprüsü (mevcut koddan)
│     ├─ termux/Installer.kt       ← daemon kurulumu, başlatma, eşleştirme
│     ├─ data/DaemonClient.kt      ← OkHttp + SSE
│     ├─ data/TokenVault.kt        ← Android Keystore
│     ├─ handoff/ClaudeHandoff.kt  ← ACTION_SEND ile Claude uygulamalarına devir
│     └─ ui/                       ← ekranlar (Pano, Ajan, Terminal, Depolar, Ayarlar, Kurulum)
├─ termux/                         ← Termux tarafı betikler (APK assets'e kopyalanır)
│  ├─ install.sh                   ← bağımlılık + daemon JAR kurulumu (SHA-256 doğrulamalı)
│  └─ start.sh                     ← daemon başlatma (wake-lock)
├─ docs/superpowers/specs/         ← tasarım dokümanları
└─ .github/workflows/
   ├─ build.yml                    ← main: test + APK + JAR + release
   └─ pr.yml                       ← PR: sadece test + derleme
```

## 6. Teknoloji ve sürümler

Sürümler uygulama sırasında `gradle/libs.versions.toml` içinde sabitlenir; yazım anındaki güncel kararlı sürümler kullanılır.

| Alan | Seçim |
|------|-------|
| Dil | Kotlin (panel ve daemon) |
| Android | AGP 9.x (dahili Kotlin desteği), compileSdk/targetSdk güncel, minSdk 26 |
| UI | Jetpack Compose + Material 3 |
| Daemon HTTP | Ktor 3.x (CIO sunucu, SSE) |
| Veritabanı | H2 (gömülü, saf Java; Termux bionic ortamında yerel kütüphane gerektirmez) |
| JSON | kotlinx.serialization |
| HTTP istemcisi | Ktor client (daemon), OkHttp 5 (panel) |
| Paketleme | Shadow ile tek JAR (`ocder-daemon.jar`) |
| Termux bağımlılıkları | `openjdk-21`, `git`, `gh`, `nodejs` (OpenCode için), `termux-api` (isteğe bağlı) |
| Test | JUnit 5, kotlin.test, Ktor test host, MockWebServer, geçici git depoları; gerçek `opencode` ikilisiyle entegrasyon testi |

---

## 7. Faz 0: Mevcut kodun temizliği ve güvenlik düzeltmeleri

Amaç: repodaki ilk kodu (commit `86d94cf`) güvenli ve derlenebilir bir temele çekmek. Faz 1'in ilk işidir.

- [ ] **0.1 İmza anahtarını repodan çıkar.** `app/debug.keystore` silinir, `.gitignore`'a `*.keystore`, `*.jks` eklenir. Not: anahtar git geçmişinde kalır; bu yüzden **yeni** bir anahtar üretilir ve eskisi hiçbir yerde kullanılmaz (eski anahtarla imzalı bir sürüm hiç yayınlanmadı).
- [ ] **0.2 İmzalamayı secret'lara taşı.** `app/build.gradle.kts` imzayı `OCDER_KEYSTORE_PATH`, `OCDER_KEYSTORE_PASSWORD`, `OCDER_KEY_ALIAS`, `OCDER_KEY_PASSWORD` ortam değişkenlerinden okur; yoksa standart debug imzasına düşer (yerel geliştirme).
- [ ] **0.3 Araç zincirini güncelle.** Gradle wrapper eklenir (`gradlew`), AGP 9.x, Kotlin 2.x, Compose BOM güncel, `gradle/libs.versions.toml`. Eski Kotlin 1.9.23 bağımlılık hatası (ilk CI hatası) bununla kapanır.
- [ ] **0.4 Çok modüllü yapı.** `:shared`, `:daemon`, `:app` modülleri.
- [ ] **0.5 Eski çekirdeği kaldır.** `Store.kt` (JSON durum dosyası), `env.sh`, uygulamadaki API anahtarı alanı, `@ocder->` blok yönlendirmesi, ViewModel içindeki iş yürütme kaldırılır. Arayüz iskeleti (hesap seçici, uyarı diyaloğu, sekmeler) korunur.
- [ ] **0.6 CI'ı sertleştir.** Tüm `uses:` satırları tam commit SHA'sına sabitlenir; `permissions` iş bazında en aza indirilir; PR iş akışı ayrı ve `contents: read`; Gradle wrapper doğrulaması.

**Kabul:** CI yeşil; repoda keystore yok; uygulama açılıyor (henüz daemon'a bağlanmadan).

---

## 8. Faz 1: Temel

Amaç: telefonda birden çok OpenCode hesabı, atanmış bir klasörde ya da GitHub reposunda, ortak görev kuyruğundan iş alıp paralel çalışır; her şey panelden yönetilir; uygulama kapansa da işler sürer.

### 8.1 Ortak modül (`:shared`)

- [ ] **1.1 API sözleşmesi (`Api.kt`).** DTO'lar:
  - `AgentDto(id, name, kind: OPENCODE|GEMINI|OPENAI|ANTHROPIC|CLAUDE_CODE, model, workspaceId?, githubAccountId?, state: STOPPED|STARTING|IDLE|BUSY|ERROR, lastError?)`
  - `WorkspaceDto(id, name, type: LOCAL|GITHUB, path, repo?, branch, githubAccountId?)`
  - `GithubAccountDto(id, login, state: PENDING|ACTIVE|ERROR)`, `RepoDto(fullName, private, defaultBranch, updatedAt, accountId)`
  - `GoalDto(id, title, text, workspaceId, leadAgentId, state: DRAFT|PLANNING|AWAITING_APPROVAL|RUNNING|DONE|STOPPED)`
  - `TaskDto(id, goalId, title, body, type, deps: List<String>, files: List<String>, state, agentId?, branch?, attempts, lastStatus?, updatedAt)`
  - `ApprovalDto(id, agentId, taskId?, kind, detail, createdAt)`
  - `EventDto(seq, ts, type, payload: JsonObject)` (SSE ile akar)
  - `HandoffDto(title, body)` (Claude devir paketi)
- [ ] **1.2 Durum satırı ayrıştırıcı (`StatusLine.kt`).** `parseStatus(text: String): AgentStatus?` → `Done`, `Blocked(reason)`, `Question(text)`. Kurallar: metindeki **son** `OCDER-STATUS:` satırı geçerlidir; büyük/küçük harf duyarsız; satır yoksa `null`.
  - Testler: tek satır DONE; nedenli BLOCKED; çok satırlı yanıtın sonundaki QUESTION; birden çok satırda sonuncunun seçilmesi; kod bloğu içindeki örnek satırın **yok sayılması** (```` ``` ```` içi); satır yoksa `null`.
- [ ] **1.3 Sır maskeleme (`Mask.kt`).** `mask(s: String): String` — `sk-…`, `sk-ant-…`, `AIza…`, `ghp_…`, `gho_…`, `github_pat_…`, `Bearer …`, `Basic …`, 32+ karakterlik hex/base64 dizileri `***` + son 4 karakter olur. Her log ve SSE yükü buradan geçer.

### 8.2 Daemon çekirdeği (`:daemon`)

- [ ] **1.4 Dizin düzeni (`Paths.kt`).** Kök `~/.ocder/` (mod 700): `daemon.db`, `daemon.token` (600), `accounts/<id>/{data,config,state,cache}`, `github/<id>/`, `repos/<owner>/<repo>/`, `worktrees/<task-id>/`, `logs/`. Oluşturulurken izinler zorlanır.
- [ ] **1.5 Veritabanı (`Db.kt`).** Gömülü H2 (saf Java), sürümlü göçler (`schema_version`). Tablolar: `agents`, `workspaces`, `github_accounts`, `goals`, `tasks`, `task_events`, `approvals`, `permission_rules`, `settings`, `events`.
  - Testler: boş veritabanında göçler; yeniden açınca göçün tekrar çalışmaması; yarıda kalan yazmanın veriyi bozmaması (işlem içinde).
- [ ] **1.6 Kimlik doğrulama (`Auth.kt`).** İlk `serve`'de 256 bit rastgele token `daemon.token`'a (600). Her HTTP isteği `Authorization: Bearer <token>` ister, karşılaştırma sabit zamanlıdır. Eksik/yanlış → 401, gövde yok.
  - Testler: token yok → 401; yanlış token → 401; doğru → 200; `/health` dahil hiçbir uç nokta açık değil (sadece `/health` sürüm bilgisi döner, o da token ister).
- [ ] **1.7 Süreç çalıştırıcı (`Proc.kt`).** `run(argv: List<String>, env: Map<String,String>, cwd: File, timeout: Duration): ProcResult(exit, stdout, stderr)`; asla `sh -c` kullanmaz; çıktılar 2 MB ile sınırlanır; zaman aşımında süreç ağacı öldürülür. Uzun süreçler için `spawn(...)`: `ManagedProcess`.
- [ ] **1.8 Olay yolu (`Events.kt`).** Her olay veritabanına `seq` ile yazılır, `SharedFlow`'a yayınlanır. SSE istemcisi `Last-Event-ID` ile kaldığı yerden devam eder. Son 10.000 olay tutulur.
- [ ] **1.9 HTTP sunucusu (`api/Routes.kt`).** Sadece `127.0.0.1:7420` (yapılandırılabilir port, adres değil). Uç noktalar:
  - `GET /health` · `GET /events` (SSE)
  - `GET/POST /agents`, `PATCH/DELETE /agents/{id}`, `POST /agents/{id}/start|stop`, `POST /agents/{id}/chat`, `POST /agents/{id}/abort`, `POST /agents/{id}/exec` (terminal)
  - `GET/POST /workspaces`, `DELETE /workspaces/{id}`
  - `GET/POST /github/accounts`, `DELETE /github/accounts/{id}`, `GET /github/repos`, `POST /github/repos` (yeni depo), `POST /github/repos/clone`, `GET /github/repos/{owner}/{repo}/runs`, `GET .../releases`
  - `GET/POST /goals`, `POST /goals/{id}/plan|approve|stop`, `GET/POST /tasks`, `PATCH /tasks/{id}`, `POST /tasks/{id}/retry|cancel`
  - `GET /approvals`, `POST /approvals/{id}` (`allow|deny`)
  - `GET/PUT /permissions` (kurallar)
  - `GET /handoff/{taskId}` (Claude devir paketi)
  - Testler: her uç noktada 401; geçersiz gövde → 400 (ayrıntı sızdırmadan); bilinmeyen id → 404.
- [ ] **1.10 CLI (`Main.kt`).** `ocder-daemon serve` · `pair` (token'ı stdout'a yazar; sadece Termux içinden çağrılır) · `version` · `doctor` (java, git, gh, opencode sürümleri ve izinler).

### 8.3 OpenCode hesapları

- [ ] **1.11 Hesap oluşturma/silme (`opencode/Accounts.kt`).** Her hesap: id (`[a-z0-9]{8}`), ad, varsayılan model, çalışma alanı. Dizinler `accounts/<id>/` altında; silme dizini kaldırır (onaylı).
- [ ] **1.12 Sunucu yaşam döngüsü.** `start(id)`: boş port seçer (4100-4999), 256 bit rastgele parola üretir, `opencode serve --hostname 127.0.0.1 --port <p>` başlatır; ortam: `XDG_DATA_HOME`, `XDG_CONFIG_HOME`, `XDG_STATE_HOME`, `XDG_CACHE_HOME` hesap dizinleri, `OPENCODE_SERVER_PASSWORD=<parola>`. Parola sadece bellekte ve süreç ortamında, diske yazılmaz. Sağlık kontrolü 15 sn'de bir; çökerse üstel geri çekilmeyle yeniden başlatma, 3 başarısızlıkta `ERROR` ve bildirim. Daemon kapanırken tüm sunucular kapatılır.
  - Testler (gerçek `opencode` ikilisiyle): sunucu sadece 127.0.0.1'de dinliyor; parolasız istek 401; parolalı istek 200; iki hesap farklı port ve farklı XDG dizinleri.
- [ ] **1.13 İzin yapılandırması.** Her hesabın `config/opencode/opencode.json`'una `permission` bloğu yazılır: `edit: allow`, `external_directory: deny`, `webfetch: ask`, `bash`: izin listesi `allow`, geri kalan `ask` (bkz. 1.20). Kullanıcının kendi ayarları korunur (birleştirme, üzerine yazma değil).
- [ ] **1.14 OpenCode istemcisi (`opencode/Client.kt`).** `createSession(dir)`, `prompt(sessionId, text, model?)` (yanıtı ve token/maliyet bilgisini döner), `abort(sessionId)`, `events(): Flow<OcEvent>` (SSE, yeniden bağlanmalı), `replyPermission(requestId, once|always|reject)`, `version()`.
  - Testler: MockWebServer ile her çağrının yolu, gövdesi ve Basic başlığı; SSE kopunca yeniden bağlanma.
- [ ] **1.15 Giriş.** OpenCode anahtarları **sadece** Termux'ta, OpenCode'un kendi `auth.json`'ında. Panelde "Giriş" düğmesi Termux'ta o hesabın ortamıyla `opencode auth login` oturumu açar (RUN_COMMAND, görünür oturum). Ocder anahtarı hiç görmez.
- [ ] **1.16 Doğrudan sohbet.** `POST /agents/{id}/chat`: hesabın kalıcı oturumuna mesaj; parça güncellemeleri SSE ile panele akar; "Durdur" → `abort`; "Yeni oturum" → yeni `session`.

### 8.4 GitHub hesapları ve depolar

- [ ] **1.17 Çoklu GitHub hesabı (`github/GithubAccounts.kt`).** Her hesap `GH_CONFIG_DIR=~/.ocder/github/<id>/`. Ekleme: daemon `gh auth login --hostname github.com --git-protocol https --web` başlatır, çıktıdan tek seferlik kodu ve URL'yi ayrıştırıp olay olarak yayınlar; panel kodu gösterir ve "Tarayıcıda aç" der. Bitince `gh api user` ile login alınır, durum `ACTIVE`. Token `gh`'nin kendi deposunda kalır, daemon onu okumaz/saklamaz.
  - Testler: sahte `gh` betiğiyle kod ayrıştırma; zaman aşımı; iptal.
- [ ] **1.18 Tek yerden depolar.** `GET /github/repos`: tüm hesapların depoları (`gh api /user/repos --paginate`, sayfa sayfa), hesap etiketiyle, 5 dk önbellek. Depo işlemleri: klonla (`~/.ocder/repos/owner/repo`, o hesabın kimliğiyle), güncelle (`git fetch`), çalışma alanı olarak ata, son commit'ler, Actions çalışmaları ve logları, release'ler ve indirme, yeni (varsayılan özel) depo oluşturma.
- [ ] **1.19 Hesap–depo kimliği.** Her çalışma alanı bir GitHub hesabına bağlıdır; git komutları o hesabın `GH_CONFIG_DIR`'i ve `gh auth git-credential` yardımcısıyla çalışır, böylece hesaplar karışmaz.

### 8.5 Çalışma alanları, kuyruk, izinler

- [ ] **1.20 İzin politikası (`policy/Permissions.kt`).** `decide(req: PermissionRequest, ctx: TaskContext): Allow | Deny | Ask`.
  - Varsayılan kurallar:
    - Dosya düzenleme: görevin worktree'si içindeyse `Allow`, değilse `Deny`.
    - Worktree dışı dizin: `Deny`.
    - Komut izin listesi (`Allow`): `git status|diff|log|add|commit|checkout|switch|branch|stash|show|rev-parse|merge-base`, `./gradlew *`, `gradle *`, `npm test`, `npm run *`, `pnpm test`, `pytest *`, `ls`, `cat`, `head`, `tail`, `grep`, `rg`, `find`, `wc`, `echo`, `mkdir`, `touch`, `cp`, `mv` (worktree içi yollarla).
    - Her zaman `Ask`: `rm` (her biçimi), `git push`, `git reset --hard`, `git clean`, `curl`, `wget`, `pkg`, `apt`, `pip install`, `npm install`, `su`, `sudo`, `chmod`, `chown`, izin listesinde olmayan her şey; `webfetch`.
    - Kabuk zincirleri (`;`, `&&`, `||`, `|`, `$(…)`, `` `…` ``, `>`): her parça ayrı değerlendirilir, biri `Ask` ise tamamı `Ask`, biri `Deny` ise `Deny`.
  - `Ask` → `approvals` tablosuna düşer, panele bildirim; 15 dk içinde yanıt yoksa `Deny`.
  - Testler: her kural; zincir ayrıştırma; `../` ile worktree dışına çıkma denemesi `Deny`; sembolik bağ üzerinden kaçış `Deny` (gerçek yol kontrolü).
- [ ] **1.21 Çalışma alanları (`workspace/Workspaces.kt`).** Tür `LOCAL` (ör. `/storage/emulated/0/Download/<proje>`) ya da `GITHUB` (klonlanmış depo). Git deposu değilse panel `git init` önerir (onaylı). Görev başına `git worktree add ~/.ocder/worktrees/<task-id> -b ocder/<task-id>`; birleştirme `git merge --no-ff`; çakışmada `git merge --abort`; görev bitince worktree silinir, dal kalır.
  - Testler: geçici depoyla worktree oluşturma; temiz birleştirme; çakışmanın tespiti ve geri alma; aynı anda iki görevin ayrı worktree'leri.
- [ ] **1.22 Hedefi görevlere bölme (`board/Planner.kt`).** Lider hesaba hedef + dosya ağacı özeti (en fazla 300 satır, `.gitignore`'a uyan) + sıkı JSON şeması gönderilir: `{"tasks":[{"id","title","body","type","deps":[],"files":[]}]}`. Doğrulama: benzersiz id, var olan bağımlılık, döngü yok, en fazla 30 görev. Geçersizse bir kez hata mesajıyla düzeltme istenir; yine geçersizse ham yanıt kullanıcıya gösterilir. Sonuç `AWAITING_APPROVAL`; kullanıcı düzenleyip onaylar. Elle görev eklemek her zaman mümkün.
  - Testler: geçerli JSON; kod bloğu içinde JSON; döngülü bağımlılık reddi; bilinmeyen bağımlılık reddi; düzeltme turu.
- [ ] **1.23 Durum makinesi ve dağıtıcı (`board/Board.kt`).** Durumlar `QUEUED → ASSIGNED → RUNNING → DONE | BLOCKED | QUESTION | FAILED → MERGING → MERGED`. Kurallar:
  - Bağımlılıkları `MERGED` olan `QUEUED` görev, aynı çalışma alanına bağlı **boştaki** hesaba atanır (hesap başına aynı anda 1 görev).
  - Ajana giden mesaj: görev başlığı + gövde + ilgili dosyalar + sabit kısa talimat ("işi bu dalda yap, commit at, son satıra `OCDER-STATUS: DONE|BLOCKED: neden|QUESTION: soru` yaz").
  - Yanıtta durum satırı yoksa bir kez kısa hatırlatma; yine yoksa `QUESTION` ("inceleme gerekli").
  - `DONE` → `MERGING`: isteğe bağlı test komutu worktree'de çalışır; geçerse birleştirme kuyruğuna (çalışma alanı başına tek sıra); çakışma ya da kırık test → görev aynı ajana nedeniyle `QUEUED` (deneme +1); 2 denemeden sonra `FAILED` ve bildirim.
  - Görev zaman aşımı (varsayılan 45 dk) → `abort` + `FAILED`.
  - Hedef "Durdur" → yeni atama yok, çalışanlara `abort`.
  - Daemon yeniden başlarsa `RUNNING` görevler `QUEUED`'a döner (worktree korunur).
  - Testler (sahte saat ve sahte ajan): bağımlılık sırası; paralel dağıtım; hatırlatma turu; yeniden deneme sınırı; zaman aşımı; birleştirme sırası; yeniden başlatma kurtarması.
- [ ] **1.24 Terminal (`POST /agents/{id}/exec`).** Hesabın ortamında ve çalışma alanında tek komut; argüman listesi olarak `bash -lc <komut>` (kullanıcının kendi yazdığı komut olduğu için kabuk bilinçli olarak burada açık), 10 dk zaman aşımı, çıktı SSE ile akar. Etkileşimli işler için panelde "Termux'ta aç".

### 8.6 Claude'a devretme (temel)

- [ ] **1.25 Devir paketi (`handoff/Handoff.kt`).** `GET /handoff/{taskId}`: hedef, görev, durum, soru/hata, dal ve repo bağlantısı, son diff istatistiği, en fazla 4.000 karakter; `Mask.mask` uygulanmış.
- [ ] **1.26 Panelde "Claude'a sor".** `QUESTION`/`BLOCKED` kartlarında ve her görevde düğme; önizleme diyaloğu; `ACTION_SEND` (text/plain) ile kullanıcının Ayarlar'da seçtiği uygulamaya; kabul etmezse panoya kopyala + uygulamayı aç. Hedef uygulama listesi: metin paylaşımını kabul eden yüklü uygulamalar (manifest'te yalnızca `ACTION_SEND` için `<queries>`). Bildirimde "Claude'da aç" eylemi. Claude'un yanıtı göreve yapıştırılınca görev kuyruğa döner.

### 8.7 Android paneli (`:app`)

- [ ] **1.27 Termux köprüsü ve kurulum (`termux/`).** Mevcut `Termux.kt` korunur, sonuç `PendingIntent`'ine tek kullanımlık rastgele nonce eklenir. `Installer`:
  1. Termux kurulu mu, `allow-external-apps` açık mı, `RUN_COMMAND` izni var mı kontrol eder; eksikleri adım adım anlatır.
  2. `install.sh` (APK assets): `pkg install -y openjdk-21 git gh nodejs`, OpenCode yoksa kurulum önerisi, `ocder-daemon.jar`'ı APK sürümüyle eşleşen GitHub Release'ten indirir, **APK'ya gömülü SHA-256** ile doğrular, `~/.ocder/bin/`'e koyar.
  3. `start.sh`: `termux-wake-lock`, daemon'u arka planda başlatır.
  4. Eşleştirme: `ocder-daemon pair` çıktısındaki token alınır, `TokenVault`'a yazılır.
- [ ] **1.28 Token kasası (`TokenVault.kt`).** Android Keystore'da AES-256-GCM anahtar; token şifreli `SharedPreferences` yerine dosyada; yedekten hariç.
- [ ] **1.29 Daemon istemcisi (`DaemonClient.kt`).** OkHttp 5; temel adres sabit `http://127.0.0.1:7420`; Bearer başlığı; SSE ile olaylar ve yeniden bağlanma; `networkSecurityConfig` ile açık metin sadece `127.0.0.1`.
- [ ] **1.30 Ekranlar.**
  - **Üst çubuk:** sol üstte ajan/hesap seçici (durum noktası), "+ Yeni hesap". İkinci ve sonraki hesapta uyarı: "Birden fazla OpenCode hesabı kullanmak hesaplarınızı tehlikeye atabilir (sağlayıcı kullanım koşulları, kota kısıtları, hesabın askıya alınması). Sorumluluk size aittir." + "Bir daha gösterme".
  - **Pano:** hedefler; görev kartları (Bekliyor / Çalışıyor / Bitti / Takıldı / Soru / Başarısız); onay bekleyen izinler; hedef oluştur → planla → düzenle → onayla.
  - **Ajan:** seçili ajanla sohbet, canlı akış, Durdur, Yeni oturum, Giriş.
  - **Terminal:** komut çalıştırıcı, Termux'ta aç, Kurulum kontrolü (`doctor`).
  - **Depolar:** tüm GitHub hesaplarının depoları tek listede (hesap etiketi, arama, filtre); klonla, çalışma alanı yap, Actions çalışmaları ve logları, release'ler; "+ GitHub hesabı" (cihaz kodu ekranı).
  - **Ayarlar:** ajanlar, çalışma alanları, izin kuralları, test komutu, sınırlar, Claude devir hedefleri, daemon durumu ve güncelleme.
  - **Kurulum sihirbazı:** ilk açılışta 1.27 adımları.
- [ ] **1.31 Bildirimler.** Onay isteği (İzin ver / Reddet eylemleriyle), soru, başarısız görev, Claude'a devir önerisi, GitHub giriş kodu, daemon düştü.
- [ ] **1.32 Android güvenliği.** Dışa açık tek bileşen launcher etkinliği; tüm receiver/servisler `exported=false`; `allowBackup=false` + `dataExtractionRules` hepsi hariç; ekran görüntüsü serbest (kullanıcı tercihi ayarı ile `FLAG_SECURE`).

### 8.8 Faz 1 teslimi

- [ ] **1.33 README.** Kurulum (Termux, ayarlar, ilk açılış), kullanım, güvenlik modeli, sorun giderme.
- [ ] **1.34 CI release.** `main`'e push: testler + `assembleDebug` + `:daemon:shadowJar`; Release `v1.<faz>.<run>`: `Ocder-<sürüm>-debug.apk`, `ocder-daemon.jar`, `SHA256SUMS`; `make_latest: true`.
- [ ] **1.35 ZIP.** Kaynak kodun ZIP'i (`git archive`) proje dosyalarına ve Release'e.
- [ ] **1.36 Cihazda kabul testi** (kullanıcıyla): kurulum sihirbazı; iki OpenCode hesabı paralel; Downloads'taki bir projede 3 görevlik hedef; panel kapatılınca işlerin sürmesi; GitHub hesabı ekleme ve depo klonlama; Claude'a devir.

**Faz 1 kabul ölçütleri:**
- İki ya da daha fazla OpenCode hesabı aynı anda, ayrı worktree'lerde görev çalıştırıp ana dala çakışmasız birleştirir.
- Panel kapatılıp açıldığında durum aynen görünür, işler kesilmez.
- Hiçbir port 127.0.0.1 dışında dinlemez; her uç nokta kimlik doğrulamalıdır.
- Repoda, loglarda ve panelde hiçbir sır görünmez.

---

## 9. Faz 2: Sağlayıcılar, yönlendirme, playbook'lar

Amaç: Gemini, ChatGPT ve Claude API ajanları eklenir; hangi modelin nerede kullanılacağı tek tablodan yönetilir; limitlere takılmadan çalışılır; kullanıcı önceden yazdığı prompt dizilerini zamanlar.

### 9.1 Sağlayıcılar

- [x] **2.1 Sağlayıcı arayüzü.** `Provider { suspend fun complete(req): Result; suspend fun runAgentTask(task, workspace): TaskResult }`. Araç kullanımı olan sağlayıcılar (Gemini/OpenAI/Anthropic) için daemon kendi araç seti sunar (dosya oku/yaz, komut çalıştır, ara) ve her araç çağrısını 1.20 izin politikasından geçirir.
- [x] **2.2 Gemini.** API anahtarıyla; sınırsız sayıda profil; model seçimi.
- [x] **2.3 OpenAI (ChatGPT).** OpenAI API anahtarıyla (ChatGPT aboneliği API vermez; ayrı faturalanır).
- [x] **2.4 Anthropic (Claude API).** API anahtarıyla; prompt önbellekleme için sabit talimatlar başta.
- [x] **2.5 Anahtar saklama.** `~/.ocder/secrets/` (700), dosyalar 600, AES-GCM ile şifreli (ana anahtar ilk kurulumda üretilir, ayrı dosyada 600). Panel anahtarı bir kez gönderir, geri okunamaz; panelde son 4 hane görünür. Anahtarı almak için sağlayıcının sitesine gidilir (ilke 3), gerisi uygulamadan.

### 9.2 Yönlendirme tablosu

- [x] **2.6 Roller ve görev türleri.** Varsayılan roller: Planlama, Zor iş, Rutin kodlama, Test düzeltme, Doküman/özet, İnceleme. Kullanıcı yeni rol ekleyebilir.
- [x] **2.7 Tablo.** Her rol için sıralı sağlayıcı/model/ajan listesi; panelde sürükle-bırak. Görev bir role düşünce listedeki ilk **müsait** seçenek (sınırda değil, bütçesi var, ajan boşta) kullanılır.
- [x] **2.8 Geçersiz kılma.** Görev ya da playbook adımı tabloyu tek seferlik geçersiz kılabilir.

### 9.3 Sınırlara takılmamak

- [x] **2.9 Hız sınırı sayacı.** Anahtar başına istek/dk ve token/dk için token bucket; sağlayıcı yanıt başlıklarından güncellenir.
- [x] **2.10 429 / kota.** Üstel geri çekilme; tablodaki sıradaki seçeneğe otomatik geçiş; görev kaybolmaz.
- [x] **2.11 Yanıt önbelleği.** (model, sistem prompt'u, girdi) özeti → yanıt; planlama ve özet işleri için; kod yazan oturumlar önbelleğe alınmaz; süre ve boyut sınırlı.
- [x] **2.12 Bütçe.** Sağlayıcı/anahtar başına günlük token ve maliyet sınırı; dolunca o seçenek "müsait değil" olur, hiçbir seçenek kalmazsa kuyruk durur ve bildirim gider. Panelde günlük kullanım grafiği.
- [x] **2.13 Bağlam disiplini.** Büyük modellere tam repo yerine özet + diff; özetler daemon tarafından deterministik üretilir (dosya ağacı, diff istatistiği, son hatalar).

Not: Birden çok hesabı sadece ücretsiz kotayı aşmak için açmak bazı sağlayıcıların kullanım koşullarına aykırı olabilir. Ocder anahtar havuzunu ve geçişi destekler; kullanılan anahtarların koşullara uygunluğu kullanıcının sorumluluğundadır.

### 9.4 Playbook'lar (zamanlanmış ve koşullu prompt dizileri)

- [x] **2.14 Veri modeli.** `Playbook(id, ad, açıklama, etkin)`, `Step(sıra, prompt, hedef: ajan|rol|"hedefe dönüştür"|bildirim, çalışma alanı, tetikleyici, koşul, hata politikası)`, `Run(id, playbookId, başlangıç, durum, adım sonuçları)`.
- [x] **2.15 Tetikleyiciler.** Saat (tek seferlik ya da cron ifadesi, telefonun saat dilimi), önceki adım bitince, başka bir görev/playbook bitince, durum şuysa (DONE / FAILED), elle.
- [x] **2.16 Koşullar.** Önceki sonuçta şu metin geçerse/geçmezse, test geçtiyse, (Faz 3'te) CI yeşilse.
- [x] **2.17 Değişkenler.** `{{önceki.özet}}`, `{{adım.N.sonuç}}`, `{{görev.dal}}`, `{{tarih}}`, `{{çalışma_alanı}}`.
- [x] **2.18 Hata politikası.** Dur / atla / N kez tekrar dene.
- [x] **2.19 Zamanlayıcı.** Daemon içinde; adımlar görev olarak kuyruğa girer, bütün kuyruk kuralları (izin, sınır, bütçe) geçerli. Telefon uykudayken kaçan tetikler uyanınca bir kez çalışır (yapılandırılabilir).
- [x] **2.20 Panel.** Playbook listesi, düzenleyici (adım ekle/sırala/sürükle), zamanlama, çalıştırma geçmişi, elle başlat/durdur.

Örnek:
```
Playbook: Gece bakımı
1. 02:00 · rol: Rutin kodlama · repo: owner/app · "Bağımlılıkları güncelle, testleri çalıştır."
2. 1 bitince ve DONE ise · rol: İnceleme · "{{adım.1.dal}} dalındaki değişiklikleri incele, riskleri listele."
3. 2 bitince · bildirim · "{{adım.2.sonuç}}"
```

**Faz 2 kabul ölçütleri:** her sağlayıcıdan en az bir ajan kuyruktan görev alıp tamamlar; 429 durumunda görev otomatik başka seçeneğe geçer; bir playbook belirlenen saatte ve koşullara göre uçtan uca çalışır; bütçe sınırı aşılınca kuyruk durur.

---

## 10. Faz 3: Baş yönetici Claude, Claude Code, PR otomasyonu

Amaç: en tepede Claude hedefleri yönetir; Claude Code panelden kontrol edilir; PR'lar insansız ve yapay zekâsız birleşir.

### 10.1 MCP sunucusu ve baş yönetici

- [x] **3.1 MCP sunucusu.** Daemon yerel, token korumalı bir MCP sunucusu açar (Streamable HTTP, 127.0.0.1). Araçlar: `get_summary`, `list_goals`, `create_goal`, `split_goal`, `approve_plan`, `list_tasks`, `assign_task`, `get_task_result`, `answer_question`, `retry_task`, `run_playbook`, `list_repos` (+ `list_agents`, `list_workspaces`, `list_playbooks`).
  - Uygulama: `POST /mcp` (JSON-RPC, JSON yanıt; `GET` 405), panel token'ından **ayrı** `~/.ocder/mcp.token` (600); yabancı `Origin` 403. Bağlama komutu: `ocder-daemon mcp-config` ya da panelde `GET /mcp-info`.
- [x] **3.2 Baş yönetici rolü.** Claude Code Termux'ta (ya da başka bir makinede) çalışır ve bu MCP sunucusuna bağlanır. Sadece şunlar için çağrılır: hedefi bölme, `QUESTION`/`BLOCKED` görevleri çözme, "Zor iş" rolündeki görevler. Rutin dağıtım ve takip kodda kalır.
- [x] **3.3 Özet.** `get_summary`: hedef başlıkları, görev durumları, son hatalar, diff istatistiği; ham log yok; boyut sınırlı.
- [x] **3.4 Claude Code kontrolü.** Claude Code oturumları panelde ajan olarak: başlat (seçilen çalışma alanında), durum, son çıktı, mesaj gönder, durdur. İzinler 1.20 politikasıyla.
  - Uygulama: `CLAUDE_CODE` türü ajan; her iş başsız `claude -p --output-format stream-json` (istem stdin'den), hesap başına `CLAUDE_CONFIG_DIR`, çalıştırmaya özel kısa ömürlü MCP token'ı, izinler `--permission-prompt-tool mcp__ocder__permission_check` ile 1.20 politikasına. Giriş Termux'ta (`account.sh claude-login`).
- [x] **3.5 Otomatik devir.** Kural tabanlı: zor iş rolü, 2 başarısız deneme, bütçe dışı büyük iş → Claude'a devir (MCP üzerinden ya da 1.26 ile telefondaki Claude uygulamasına bildirimle).
  - Uygulama: Ayarlar'da seçilen baş yönetici ajan (`managerAgentId`). "Zor iş" satırı boşsa `hard` türü ve 10+ dosyaya dokunan görevler ona gider; QUESTION/BLOCKED görevde önce ona danışılır (salt okunur, görev başına en fazla 2), karar veremezse kullanıcıya "Claude'a devredilmeli" bildirimi; 2 başarısız denemeden sonra görev bir kez ona devredilir. Yönetici yoksa devir doğrudan telefondaki Claude uygulamasına bildirimle.

### 10.2 PR ve merge yönetimi

- [x] **3.6 Görev başına PR.** `GITHUB` çalışma alanında `DONE` görevin dalı push edilir (o hesabın kimliğiyle; push izin politikasında bu akış için özel olarak izinli), küçük bir PR açılır; başlık/gövde şablondan.
  - Uygulama: `board/PrPipeline.publish`. Görev dalı `ocder/<görev>` `origin/<ana dal>`dan açılır; bekleyen değişiklik commit'lenir, test komutu koşar, sonra `git push --force-with-lease` (yalnızca `ocder/` dalları, hesabın `gh auth git-credential` yardımcısıyla). PR REST `gh api` ile açılır (gövde stdin'den JSON, görev kimliği ve diff istatistiği şablonda, metin maskelenir); açık PR varsa yeniden kullanılır. Yeni durum `PR_OPEN`. Çalışma alanı başına `pullRequests` (açık/kapalı) ve `mergeMethod`; kapalıysa eski yerel birleştirme sürer.
- [x] **3.7 CI takibi.** Daemon PR kontrollerini izler (GitHub API, olay başına sorgu aralığı artan).
  - Uygulama: `PrPipeline.poll`; check run'lar ve commit durumları birleştirilir (kırmızı > sürüyor > yeşil). Aralık 30 sn → 1 → 2 → 4 → 8 → 10 dk (tavan); kontroller değişince başa döner. Daemon yeniden başlayınca `PR_OPEN` görevler hemen sorgulanır. Değişiklikte `task.checks` olayı.
- [x] **3.8 Auto-merge ve merge queue.** Depoda etkinse auto-merge açılır / merge queue'ya eklenir; değilse daemon kontroller yeşil olunca kendisi birleştirir (kullanıcının seçtiği yöntemle: squash/merge/rebase).
  - Uygulama: depoda `allow_auto_merge` ya da ana dal kurallarında merge queue varsa `gh pr merge --auto` (kuyruk varsa PR kuyruğa girer). Yoksa yeşil ve birleştirilebilir olunca `PUT pulls/N/merge` (seçili yöntem, baş SHA'sı sabitlenmiş). Birleşince yerel ana dal `--ff-only` güncellenir, worktree silinir, görev `MERGED`.
- [x] **3.9 Sorun çözme.** Çakışma → görev "ana dalı al, çakışmayı çöz" talimatıyla aynı ajana; kırmızı CI → başarısız iş logunun özeti ile "Test düzeltme" rolüne; 2 denemeden sonra Claude'a devir.
  - Uygulama: çakışmada görev `git merge origin/<ana dal>` talimatıyla aynı ajana döner; kırmızıda en fazla 3 başarısız işin logu çekilir, zaman damgası/renk kodu atılır, hata satırları ve son 25 satır maskelenip 3000 karakterle sınırlanır, görev `test_fix` rolüne gider. Aynı dal aynı PR'ı günceller. Deneme sayımı ve devir 3.5'teki `retryOrFail` ile. PR birleştirilmeden kapatılırsa görev `FAILED`.
- [x] **3.10 Panelde PR'lar.** Depolar sekmesinde PR listesi, durum, kontroller, diff özeti, birleştir/kapat, inceleme yorumları (dış siteye gitmeden).
  - Uygulama: `GET/POST /github/repos/{sahip}/{depo}/pulls[/{n}[/merge|/close|/comments|/failed-log]]?account=`. Depolar sekmesinde depo ve çalışma alanı kartlarında "PR'lar": liste (kontroller, +/−, dosya sayısı, bağlı görev), ayrıntı (kontroller, dosyalar, açıklama, yorumlar ve inceleme yorumları, yorum yazma, hata özeti, yöntem seçerek onaylı birleştir/kapat). Çalışma alanı ayarları (`PATCH /workspaces/{id}`): PR modu, birleştirme yöntemi, test komutu. Pano satırında PR numarası ve kontrol durumu. Ayarlar'da Claude Code bölümü: `claudeCmd`, baş yönetici seçimi, MCP ekleme komutunu kopyalama; hesap ekleme penceresinde "Claude Code" türü ve Termux girişi.

**Faz 3 kabul ölçütleri:** Claude bir hedefi MCP üzerinden böler ve işçilere dağıtır; en az bir görev PR olarak açılıp CI yeşilken otomatik birleşir; çakışan bir PR otomatik olarak yeniden kuyruğa girip çözülür.

---

## 11. Güvenlik kontrol listesi

Her fazın sonunda gözden geçirilir.

- [ ] Hiçbir sunucu `127.0.0.1` dışında dinlemiyor (daemon, OpenCode sunucuları, MCP).
- [ ] Daemon'un her uç noktası Bearer token istiyor; karşılaştırma sabit zamanlı.
- [ ] Her OpenCode sunucusu ayrı rastgele parolayla Basic auth istiyor; parola diske yazılmıyor.
- [ ] Sırlar hiçbir zaman komut satırı argümanı, log satırı, SSE yükü ya da hata mesajı olmuyor (maskeleme testleri).
- [ ] OpenCode anahtarları sadece OpenCode'un `auth.json`'unda; GitHub token'ları sadece `gh`'nin deposunda; Faz 2 anahtarları şifreli `secrets/` altında.
- [ ] `~/.ocder` 700, sır dosyaları 600.
- [ ] Ajanlar sadece kendi worktree'lerinde yazabiliyor; yol kaçışları (`..`, sembolik bağ) reddediliyor.
- [ ] Tehlikeli komutlar kullanıcı onayı olmadan çalışmıyor; onay zaman aşımında ret.
- [ ] Ajan çıktısı başka bir ajana komut olarak gitmiyor (prompt injection yüzeyi: sadece görev metinleri, kullanıcı onaylı plan üzerinden).
- [ ] Repoda keystore, token, anahtar yok (CI'da gizli tarama adımı: `gitleaks`).
- [ ] Android: tek dışa açık bileşen; yedekleme kapalı; açık metin sadece 127.0.0.1.
- [ ] Daemon JAR'ı SHA-256 ile doğrulanarak kuruluyor.
- [ ] CI eylemleri SHA'ya sabitli; PR iş akışında secret yok.
- [ ] Bağımlılık güncellemeleri: Dependabot (Gradle + Actions).

## 12. Test stratejisi

- **Birim (shared + daemon):** durum satırı, maskeleme, izin politikası, planlayıcı doğrulaması, durum makinesi (sahte saat, sahte ajan), zamanlayıcı ve playbook tetikleyicileri, token bucket, yönlendirme seçimi.
- **Entegrasyon (daemon):** Ktor test host ile tüm uç noktalar; MockWebServer ile sağlayıcılar; geçici git depolarıyla worktree/birleştirme; **gerçek `opencode` ikilisiyle** sunucu başlatma, parola ve izin yapılandırması; sahte OpenAI uyumlu sağlayıcı ile uçtan uca bir görev (OpenCode'un özel sağlayıcı desteğiyle).
- **Panel:** DaemonClient ve SSE ayrıştırma birim testleri; ViewModel testleri; Compose ekran testleri (CI'da).
- **Cihaz:** her faz sonunda kullanıcıyla kabul testi listesi.
- Kural: her hata düzeltmesi önce onu yakalayan bir testle başlar.

## 13. CI, release ve teslim

- `build.yml` (main push + elle): `./gradlew test :daemon:shadowJar :app:assembleDebug` → Release `v1.<faz>.<run_number>` (APK, JAR, `SHA256SUMS`, kaynak ZIP), `make_latest: true`, otomatik sürüm notları.
- `pr.yml` (PR): test + derleme; secret yok; `contents: read`.
- APK, `DEBUG_KEYSTORE_B64` + `DEBUG_KEYSTORE_PASSWORD` secret'larıyla imzalanır; secret yoksa (fork PR) imzasız derlenir, release atlanır.
- Daemon JAR'ı derleme sırasında APK'nın assets'ine gömülür; panel kurulumda onu Termux'a yalnızca 127.0.0.1 üzerinden verir, betik SHA-256 ile doğrular.
- Her faz sonunda kaynak ZIP'i proje dosyalarına da konur.

## 14. Kullanıcının bir kez yapacakları

1. Termux'u F-Droid ya da GitHub'dan kur (Play Store sürümü eski).
2. Termux'ta: `mkdir -p ~/.termux && echo "allow-external-apps=true" >> ~/.termux/termux.properties` ve `termux-setup-storage`.
3. Ocder'a "Termux: komut çalıştır" iznini ver (kurulum sihirbazı yönlendirir).
4. İmza anahtarı (bir kez, bilgisayarda ya da Termux'ta):
   ```sh
   keytool -genkeypair -v -keystore ocder.jks -alias ocder -keyalg RSA -keysize 4096 -validity 10000
   base64 -w0 ocder.jks > ocder.jks.b64
   ```
   GitHub → repo → Settings → Secrets → Actions: `DEBUG_KEYSTORE_B64` (dosya içeriği), `DEBUG_KEYSTORE_PASSWORD`. Anahtar dosyasını güvenli bir yerde sakla; kaybolursa yeni sürümler eskisinin üstüne kurulamaz.
5. OpenCode hesapları için giriş (panelde "Giriş" düğmesi), GitHub hesapları için cihaz kodu girişi.

## 15. Açık sorular ve riskler

| # | Konu | Durum / plan |
|---|------|--------------|
| A1 | "OpenCode hesabı" tanımı | **Kapandı (2026-12-16, kullanıcı: "ikisi birden")**: her hesap ayrı bir OpenCode örneğidir (kendi girişi, birden çok API anahtarı/sağlayıcısı, ayarları); her hesabın altında birden çok proje oturumu (görev ve sohbet) açılabilir. |
| A2 | GitHub bağlantısı ayrıntıları (hangi hesaplar, kuruluş depoları) | Kullanıcıya soruldu. |
| R1 | OpenCode API'si sürümler arasında değişiyor | Daemon sürüm kontrolü; istemci tek dosyada; entegrasyon testi gerçek ikiliyle. |
| R2 | Termux'ta OpenCode'un çalışması (Android/Bionic uyumu) | Kurulum sihirbazı `doctor` ile kontrol eder; resmi kurulum yolu README'de. |
| R3 | Android'in arka plan kısıtlamaları | Daemon Termux'ta + `termux-wake-lock`; panel sadece izler. Pil optimizasyonundan Termux'u hariç tutma adımı sihirbazda. |
| R4 | JVM bellek kullanımı (~150-250 MB) | `-Xmx256m` ile başlat; ölçüm sonrası gerekirse ayar. |
| R5 | Sağlayıcı kullanım koşulları (çoklu hesap) | İkinci hesap uyarısı; sorumluluk kullanıcıda; geçiş özelliği kötüye kullanım için tasarlanmaz. |

## 16. Karar günlüğü

| Tarih | Karar | Seçilen | Karar veren |
|-------|-------|---------|-------------|
| 2026-12-15 | İlk sürüm kapsamı | OpenCode hesap yöneticisi önce | Kullanıcı |
| 2026-12-15 | Repoya gelen kod | Temel al, çekirdeği yenile | Kullanıcı |
| 2026-12-15 | Ajan iletişimi | Görev panosu, uygulama yönetir | Kullanıcı |
| 2026-12-15 | OpenCode ile konuşma | Kalıcı sunucu (`opencode serve`) | Kullanıcı |
| 2026-12-15 | İzinler | Kurallar karar versin | Kullanıcı |
| 2026-12-15 | OpenCode anahtarları | Sadece Termux'ta | Kullanıcı |
| 2026-12-15 | Dosya çakışması | Görev başına git dalı (worktree) | Kullanıcı |
| 2026-12-15 | Görev bölme (Faz 1) | Lider hesap bir kez böler, kullanıcı onaylar | Kullanıcı |
| 2026-12-15 | Terminal | Komut çalıştırıcı + Termux'a geçiş | Kullanıcı |
| 2026-12-16 | Mimari | İnce Android paneli + Termux'ta tek daemon | Kullanıcı |
| 2026-12-17 | Faz 3'ün kalanı (3.6-3.10) | Tek PR'da, birleştirmeyi kullanıcı yapar, CI yeşil olmalı | Kullanıcı |
| 2026-12-17 | Görünüm | Yeni logo (beyaz zeminli), AMOLED uyumlu saf siyah koyu tema varsayılan, sade ekranlar ve ölçülü animasyonlar | Kullanıcı |
| 2026-12-17 | Kurulum | Her adımda tek ana düğme; release sürümünde "Kur ve bağla" her şeyi yapar | Claude |
| 2026-12-17 | Gezinme | Alt çubukta 5 sekme (Özet, Pano, Hesap, Depolar, Otomasyon); Terminal, Ayarlar, Yardım üst menüde | Claude |
| 2026-12-16 | Ek özellikler | Playbook, ChatGPT, yönlendirme tablosu, çalışma alanı ataması, Claude uygulamasına devir, çoklu GitHub hesabı, "dışarıya sadece giriş" | Kullanıcı |
| 2026-12-16 | Tasarım | Onaylandı | Kullanıcı |
| 2026-12-16 | Hesap tanımı | Ayrı OpenCode örneği + birden çok anahtar + birden çok proje oturumu | Kullanıcı |
| 2026-12-16 | Daemon dili | Kotlin/JVM | Claude |
| 2026-12-16 | Claude bağlantısı | Daemon'da MCP sunucusu | Claude |
| 2026-12-16 | Playbook fazı | Faz 2 | Claude |
| 2026-12-16 | Claude uygulamasına devir yöntemi | `ACTION_SEND` + kullanıcının seçtiği paketler | Claude |
