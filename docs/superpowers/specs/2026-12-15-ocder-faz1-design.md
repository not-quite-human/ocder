# Ocder Faz 1: OpenCode hesap yöneticisi ve görev panosu

Tarih: 2026-12-15 · Durum: onay bekliyor

## 1. Amaç ve neden

Ocder, telefonda çalışan Kotlin bir kontrol merkezidir. Termux üzerinde aynı anda istenen sayıda OpenCode hesabını çalıştırır, sol üstteki seçiciyle hesaplar arasında geçilir ve hepsi aynı arayüzü kullanır. Uzun vadede Gemini ajanları, Claude Code ve en tepede görev dağıtan bir baş yönetici Claude da bağlanacak.

Temel ilke: **tekrar eden ve kurala dökülebilen her iş uygulamanın kodu tarafından yapılır, yapay zekâya bırakılmaz.** Sıra kimde, görev bitti mi, kim bekliyor, çakışma var mı gibi kararlar deterministik koddadır; modeller sadece asıl işi (kod yazma, analiz) yapar. Böylece token israfı önlenir.

Faz 1, bu yapının temelidir: güvenli Termux köprüsü, yalıtılmış çoklu OpenCode hesabı, görev panosu ve otomatik debug release.

## 2. Fazlar

| Faz | Kapsam |
|-----|--------|
| **1 (bu doküman)** | Hesap yöneticisi, Termux köprüsü, `opencode serve` ile iletişim, görev panosu, git dalı yalıtımı, izin kuralları, CI release |
| 2 | Gemini API ajanları (sınırsız sayıda, panoya takılır) |
| 3 | Claude Code kontrolü + baş yönetici Claude (panoyu doldurur, zor işleri kendi ajanlarıyla yapar) |
| 4 | PR / merge bekleme yönetimi (GitHub tarafı) |

Her faz kendi tasarım dokümanını alır. Faz 1'deki pano ve "ajan" arayüzü, sonraki fazların aynı panoya takılabileceği şekilde tasarlanır.

## 3. Hedefler, hedef olmayanlar, anti-hedefler

**Hedefler**
- Sınırsız sayıda, birbirinden tamamen yalıtılmış OpenCode hesabı; aynı anda paralel çalışma.
- Sol üstte hesap seçici, "+ Yeni hesap"; ikinci hesapta "Hesaplarınız tehlikede olabilir" uyarısı ve "Bir daha gösterme".
- Uygulama kapatılsa (son uygulamalardan kaydırılsa) bile çalışan işler sürer.
- Downloads altındaki bir projede birden çok hesabın görev panosu üzerinden birlikte çalışması.
- `main`'e her push'ta GitHub Actions ile derlenen, Releases'e "latest" olarak yüklenen debug imzalı APK.
- Kaynak kodun ZIP'i proje dosyalarında.

**Hedef olmayanlar (Faz 1)**
- Gemini, Claude Code, baş yönetici, GitHub PR yönetimi (sonraki fazlar).
- Uygulama içinde tam terminal emülatörü (etkileşimli işler Termux'a devredilir).
- Play Store dağıtımı.

**Anti-hedefler (çalışsa bile başarısızlık sayılır)**
- Ajanlar arası serbest sohbetin token'ı katlanarak yemesi.
- Herhangi bir başka uygulamanın Ocder üzerinden ya da OpenCode sunucuları üzerinden komut çalıştırabilmesi.
- API anahtarlarının Ocder'da, loglarda, süreç argümanlarında veya repoda görünmesi.
- Uygulama verisinin sessizce kaybolması.

## 4. Mevcut kodun durumu (commit 86d94cf)

Karar: **temel alınır, çekirdek yenilenir.** Arayüz iskeleti (Compose, sekmeler, hesap seçici, uyarı diyaloğu), Termux `RUN_COMMAND` köprüsü ve CI iş akışı korunur.

Düzeltilecek sorunlar:

| # | Sorun | Çözüm |
|---|-------|-------|
| G1 | `app/debug.keystore` ve şifresi açık repoda; herkes Ocder'ın üstüne kurulabilen sahte APK imzalayabilir | Keystore repodan ve git geçmişinden çıkarılır, yeni anahtar üretilip GitHub Secrets'ta (base64) tutulur. Eski anahtarla imzalı sürüm yayınlanmadığı için geçiş sorunu yok. |
| G2 | API anahtarı Termux'a komut satırı argümanı olarak gidiyor; `auth.json` baştan yazılıp diğer sağlayıcı girişleri siliniyor | Anahtar alanı kaldırılır. Giriş sadece Termux'ta `opencode auth login` ile yapılır (bkz. §7). |
| G3 | Ajan çıktısı doğrudan diğer ajana komut olarak gidiyor (prompt injection), izin katmanı yok | Serbest ajan-ajan mesajlaşma kaldırılır, yerini görev panosu alır (§6). İzinler kurallarla (§8). |
| G4 | Actions eylemleri SHA'ya sabitlenmemiş | Tüm `uses:` satırları tam commit SHA'ya sabitlenir; izinler iş bazında en aza indirilir. |
| H1 | İşler ViewModel'de koşuyor; uygulama kaydırılınca tüm ajanlar iptal | Tüm orkestrasyon ön plan servisine (`OrchestratorService`) taşınır, UI sadece gözlemler. |
| H2 | Kayıt dosyası atomik yazılmıyor; bozulursa tüm hesaplar silinir | Room (SQLite) veritabanı; şema göçleri; okuma hatasında veri silinmez, kullanıcı uyarılır. |
| H3 | Termux sonuç çıktısı belli boyutta kesiliyor | Uzun çıktılar artık sunucu API'sinden gelir; `RUN_COMMAND` sadece kısa yönetim komutları için. |
| H4 | `all` hedefi mesaj sayısını katlanarak artırıyor | Kaldırılır (pano modeli). |
| H5 | İlk CI derlemesi başarısız (Kotlin 1.9.23 bağımlılığı çözülemedi), araç zinciri eski | Güncel AGP, Kotlin (K2 + Compose derleyici eklentisi), compileSdk/targetSdk güncel; Gradle wrapper repoya eklenir ve doğrulanır. |

## 5. Mimari

```
┌──────────────────────── Ocder (Android) ────────────────────────┐
│  UI (Compose)  ──gözlem──▶  Room DB  ◀──yazar──  OrchestratorService │
│                                              │  (ön plan servis)  │
│                                              ├─ AccountManager     │
│                                              ├─ TaskBoard (kurallar)│
│                                              ├─ PermissionPolicy   │
│                                              └─ OpenCodeClient ×N  │
└──────────────┬─────────────────────────────────────┬────────────┘
     RUN_COMMAND (sadece yönetim:                HTTP 127.0.0.1:<port>
     sunucu başlat/durdur, worktree,             + hesap başına şifre
     kısa komutlar)                                  │
┌──────────────▼─────────────────────────────────────▼────────────┐
│ Termux                                                           │
│  ~/.ocder/accounts/<id>/{data,config,state,cache}  (XDG yalıtımı)│
│  opencode serve  (hesap başına 1 süreç, 127.0.0.1, şifreli)      │
│  <proje>/.ocder-worktrees/<görev>  (görev başına git worktree)   │
└──────────────────────────────────────────────────────────────────┘
```

### 5.1 Hesap

Bir hesap = kendi OpenCode girişi, API anahtarları, ayarları ve oturumları olan tamamen yalıtılmış bir ortam. Termux'ta `~/.ocder/accounts/<id>/` altında ayrı `XDG_DATA_HOME`, `XDG_CONFIG_HOME`, `XDG_STATE_HOME`, `XDG_CACHE_HOME`. (Mevcut kodun yaklaşımı; kullanıcının "hesap ne demek" sorusuna vereceği yanıtla kesinleşecek.)

Hesap kaydı (Ocder tarafında): id, ad, varsayılan model, proje klasörü, port, durum. Anahtar yok.

### 5.2 Termux köprüsü

- `RUN_COMMAND` sadece sabit, sürümlenmiş bir yardımcı betiği (`ocder-helper.sh`) belirli alt komutlarla çağırır: `start-server`, `stop-server`, `status`, `worktree-add`, `worktree-merge`, `worktree-remove`, `exec` (terminal ekranı için), `login` / `shell` (Termux'ta görünür oturum), `wipe`.
- Betik her çağrıda gömülü gönderilmez; ilk kurulumda `~/.ocder/bin/` altına yazılır, SHA-256 özeti uygulamada tutulur, her çağrıdan önce `status` ile doğrulanır.
- Argümanlar betikte doğrulanır: hesap id `^[a-z0-9]{8}$`, yollar proje kökü altında olmalı, `..` reddedilir.
- Sırlar asla argümanla gitmez (§7).

### 5.3 OpenCode sunucusu

- Her hesap için `opencode serve --hostname 127.0.0.1 --port <p>` (port Ocder tarafından 4100+ aralığından atanır).
- Sunucu şifresi: hesap başına rastgele 256 bit. Ocder üretir, Android Keystore ile şifreli saklar; Termux tarafına ilk başlatmada tek seferlik bir dosyayla (`~/.ocder/accounts/<id>/server.pw`, mod 600) aktarılır ve sunucu bu dosyadan okuyarak başlar. **Doğrulanacak:** OpenCode'un sunucu şifresi desteğinin tam biçimi (ortam değişkeni adı, kimlik doğrulama şeması). Destek yoksa yerel bir ters vekil (Termux'ta küçük bir betik) kimlik doğrulaması yapar; şifresiz port açılmaz.
- Ocder tarafında OkHttp + SSE ile canlı akış; oturum oluşturma, mesaj gönderme, iptal, izin isteklerine yanıt API üzerinden.
- Sağlık kontrolü: servis 15 sn'de bir; düşen sunucu üstel geri çekilmeyle yeniden başlatılır, 3 başarısızlıkta kullanıcıya bildirim.

### 5.4 OrchestratorService

- `foregroundServiceType="dataSync"` (Android 15+ için süre sınırları kontrol edilir; gerekirse `specialUse`).
- Tüm iş mantığı burada: sunucu yaşam döngüsü, pano kuralları, izin kararları, git birleştirme sırası.
- Aktif iş yoksa kendini durdurur.

## 6. Görev panosu

Kullanıcı bir **hedef** ve bir **proje klasörü** (ör. `/storage/emulated/0/Download/<proje>`, git deposu olmalı) seçer, hesapları ekibe ekler.

1. **Bölme (tek LLM çağrısı):** Seçilen lider hesaba hedef + proje dosya ağacı özeti gönderilir, sıkı bir JSON şemasıyla görev listesi istenir: `[{id, başlık, açıklama, bağımlılıklar[], tahmini_dosyalar[]}]`. Yanıt şemaya uymazsa bir kez düzeltme istenir, yine olmazsa kullanıcıya gösterilir. Kullanıcı listeyi düzenler ve onaylar. Elle görev eklemek her zaman mümkündür.
2. **Dağıtım (kod):** Bağımlılıkları bitmiş ve boşta hesabı olan görevler sırayla atanır. Her göreve `ocder/<görev-id>` dalında yeni bir git worktree açılır; ajanın oturumu o worktree'de başlar.
3. **Çalışma:** Ajana görev metni + sabit kısa bir talimat gider: işi yap, commit at, bitince son satıra durum yaz. Durum biçimi tek satır: `OCDER-STATUS: DONE` / `BLOCKED: <neden>` / `QUESTION: <soru>`.
4. **Durum (kod):** Ocder bu satırı ayrıştırır. Satır yoksa ajan bir kez kısa bir hatırlatma alır; yine yoksa görev "inceleme gerekli" olur.
5. **Birleştirme (kod):** `DONE` olan görevin dalı, sıra kuyruğuyla ana dala `git merge --no-ff` edilir. Çakışma olursa birleştirme geri alınır, görev aynı ajana "şu dosyalarda çakışma var, ana dalı al ve çöz" diye geri döner. İsteğe bağlı: birleştirme öncesi kullanıcının tanımladığı test komutu (ör. `./gradlew test`) çalışır, kırılırsa görev geri döner.
6. **Soru / takılma:** `QUESTION` ve `BLOCKED` kullanıcıya bildirim olarak gider; Faz 3'te bunları baş yönetici Claude yanıtlar.

Ajanlar birbirine doğrudan mesaj atmaz. Bilgi paylaşımı ana dal üzerinden (birleştirilmiş kod) ve görev açıklamaları üzerinden olur.

Sınırlar: görev başına en fazla N yeniden deneme (varsayılan 2), görev başına zaman aşımı, hesap başına aynı anda 1 görev.

## 7. Sırlar ve kimlik bilgileri

- OpenCode API anahtarları **sadece Termux'ta, OpenCode'un kendi `auth.json` dosyasında** durur. Ocder anahtar alanı içermez, anahtar görmez, saklamaz.
- Giriş: hesap ekranındaki "Giriş" düğmesi Termux'ta o hesabın ortamıyla `opencode auth login` açar.
- Ocder'ın kendi sırları (sunucu şifreleri) Android Keystore ile şifrelenir (AES-GCM, donanım destekli anahtar).
- Termux'a sır aktarımı yalnızca mod 600 dosyalarla, asla argüman ya da ortam değişkeniyle değil.
- Hiçbir log satırı sır içermez; log yazıcısı bilinen anahtar biçimlerini (`sk-...` vb.) maskeleyen bir filtreden geçer.

## 8. İzin kuralları

OpenCode'un izin istekleri sunucu API'sinden gelir, Ocder kurallarla yanıtlar:

| İstek | Varsayılan |
|-------|------------|
| Görevin worktree'si içinde dosya okuma/yazma | Otomatik izin |
| Worktree dışı dosya erişimi | Ret |
| Komut: izin listesinde (`git` alt komutları push hariç, `gradle`/`./gradlew`, `npm test`, `ls`, `cat`, `grep`...) | Otomatik izin |
| Komut: `rm -rf`, `git push`, `curl`/`wget`, paket kurulumu, `sudo`/`su`, izin listesi dışı her şey | Kullanıcıya bildirimle sor (zaman aşımında ret) |
| Ağ erişimi | Sor |

Kurallar Ayarlar'dan düzenlenebilir. Ayrıca her hesabın OpenCode yapılandırmasına (`opencode.json`) aynı politikayı yansıtan `permission` bloğu yazılır; böylece Ocder'a ulaşılamazsa bile varsayılan "sor/ret" olur.

## 9. Arayüz

Üst çubuk: sol üstte hesap seçici (durum noktası: çalışıyor / boşta / hata), "+ Yeni hesap".
Alt sekmeler:

- **Sohbet:** seçili hesapla doğrudan konuşma, canlı akış, "Durdur", "Yeni oturum".
- **Pano:** hedef, görev kartları (Bekliyor / Çalışıyor / Bitti / Takıldı / Soru), her kartta atanan hesap, dal, son durum; onay bekleyen izin istekleri.
- **Terminal:** seçili hesabın ortamında komut çalıştırıcı (çıktı ekranda), "Termux'ta aç", "Giriş", "Kurulum kontrolü".
- **Ayarlar:** hesaplar, izin kuralları, test komutu, sınırlar.

İkinci hesap açılırken uyarı diyaloğu ve "Bir daha gösterme" korunur.

## 10. Kalıcılık

Room: `accounts`, `goals`, `tasks`, `task_events`, `messages`, `permission_rules`, `settings`. Sohbet geçmişi hesap başına son 1000 satırla sınırlanır. `allowBackup=false`, `dataExtractionRules` ile tüm veriler yedekten hariç.

## 11. Android güvenliği

- Dışa açık bileşen sadece `MainActivity` (launcher). Tüm receiver ve servisler `exported=false`.
- Termux sonuç `PendingIntent`'i açık bileşenli, `FLAG_MUTABLE` (Termux doldurmak zorunda), her istek için tekil istek kodu ve rastgele bir nonce; nonce eşleşmeyen sonuç yok sayılır.
- Ağ: `usesCleartextTraffic` sadece `127.0.0.1` için `networkSecurityConfig` ile açılır.
- R8 debug'da kapalı; debug derlemede `android:debuggable` normal (debug imzalı istendiği için).

## 12. CI ve release

- `main`'e push ve elle tetikleme: test + `assembleDebug`, APK `Ocder-<sürüm>-debug.apk` adıyla Releases'e, `make_latest: true`.
- İmza: `DEBUG_KEYSTORE_B64`, `DEBUG_KEYSTORE_PASSWORD` secret'larından CI'da dosyaya açılır; repoda keystore yok. Secret yoksa (fork PR) derleme imzasız yapılır, release adımı atlanır.
- PR'larda sadece derleme ve test (release yok, `contents: read`).
- Gradle wrapper repoda, `gradle/actions/wrapper-validation` ile doğrulanır.
- Kullanıcının bir kez yapacağı: keystore üretmek ve iki secret'ı eklemek (README'de adım adım).

## 13. Test

- Birim: pano kuralları (dağıtım, bağımlılık, yeniden deneme), durum satırı ayrıştırıcı, izin kuralları, yardımcı betik argüman doğrulaması (bats ya da betik testleri), JSON görev şeması doğrulaması.
- Entegrasyon: sahte OpenCode sunucusu (MockWebServer) ile istemci + SSE.
- Cihazda elle: Termux kurulumu, iki hesap paralel, uygulama kaydırılınca işlerin sürmesi.

## 14. Açık kalanlar

- "Hesap" tanımının kullanıcı tarafından kesinleşmesi (şu an tam yalıtım varsayılıyor).
- OpenCode sunucu kimlik doğrulamasının tam biçimi (telefonda doğrulanacak).
- Android 15+ ön plan servis süre sınırlarının `dataSync` için uzun ajan işlerini etkileyip etkilemediği.

## 15. Yaklaşımlar ve seçimler

| Konu | Değerlendirilenler | Seçilen | Neden |
|------|--------------------|---------|-------|
| Başlangıç kapsamı | Hesap yöneticisi önce / iletişim omurgası önce / hepsi birden | Hesap yöneticisi önce | Her şey Termux + OpenCode üstünde duruyor; hızlı çalışan APK |
| Mevcut kod | Temel al + çekirdek yenile / sadece yamala / sıfırdan | Temel al + çekirdek yenile | Arayüz ve köprü kullanılabilir, sorunlar çekirdekte |
| Ajan iletişimi | Görev panosu / dosya posta kutusu / `@ocder` blokları | Görev panosu | Kararlar kodda, en az token |
| OpenCode ile konuşma | `opencode serve` / her mesajda `opencode run` | `opencode serve` | Canlı akış, iptal, izin API'si; pano için şart |
| İzinler | Kurallar / her şeyi sor / hepsine izin | Kurallar | Bağımsız çalışma + tehlikeli işler kapıda |
| API anahtarları | Sadece Termux / Ocder'da şifreli kasa | Sadece Termux | Tek konum, taşınmaz |
| Çakışma | Ajan başına git dalı / pano dosya kilidi | Git dalı (worktree) | Kesin çakışma tespiti, Faz 4 ile uyumlu |
| Görev bölme | Lider hesap bir kez böler / elle | Lider hesap, kullanıcı onaylı | Az token, Faz 3'e hazır arayüz |
| Terminal | Komut çalıştırıcı + Termux'a geçiş / gömülü tam terminal | Komut çalıştırıcı + Termux | Ek açık kanal yok |
