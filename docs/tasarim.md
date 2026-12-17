# Ocder tasarımı (v2): ince Android paneli + Termux'ta tek orkestratör

Tarih: 2026-12-16 · Durum: onaylandı (2026-12-16) · Önceki sürüm: v1 (2026-12-15, uygulama içi orkestrasyon)

## 1. Amaç ve neden

Ocder, birden çok yapay zekâ ajanını (OpenCode hesapları, Gemini, ChatGPT, Claude) tek yerden yöneten bir sistemdir. Kullanıcı telefondaki tek bir uygulamadan her şeyi görür ve yönetir; en tepede bir baş yönetici Claude görev dağıtır.

Dört temel ilke:

1. **Kararları kod verir, yapay zekâ değil.** Kim hangi işi alacak, ne zaman tekrar denenecek, hangi prompt ne zaman gidecek, PR ne zaman birleşecek: hepsi deterministik otomasyon. Modeller sadece asıl işi (kod yazma, analiz, planlama) yapar. Token israfını asıl bu önler.
2. **Ajanlar birbiriyle sohbet etmez.** Hepsi ortak bir görev kuyruğuna yapılandırılmış görev alır ve sonuç yazar.
3. **Dışarıya sadece giriş için.** Kullanıcı tarayıcıya ya da başka bir siteye yalnızca bir hesaba giriş yapmak için gider (GitHub, OpenCode, sağlayıcı anahtarı alma). Girişten sonra depolar, PR'lar, CI, release'ler, ajanlar, anahtarlar ve ayarlar dahil her şey Ocder'ın içinden yapılır.
4. **Tek beyin, ince kumanda.** Bütün mantık Termux'ta çalışan tek bir `ocder-daemon`'dadır. Android uygulaması sadece paneldir. Claude da sisteme bu tek noktadan bağlanır.

## 2. Fazlar

| Faz | Kapsam | Çıktı |
|-----|--------|-------|
| **1. Temel** | `ocder-daemon` (Termux), H2 görev kuyruğu, çoklu OpenCode hesabı (`opencode serve`), çoklu GitHub hesabı ve tek yerden depo yönetimi (§5.6), çalışma alanı ataması (yerel klasör / GitHub reposu), görev başına git dalı, izin kuralları, Android paneli, telefondaki Claude uygulamalarına devretme (§12.1), CI ile debug APK release | Telefonda birden çok OpenCode hesabı bir projede kuyruktan iş alıp çalışır |
| **2. Sağlayıcılar ve otomasyon** | Gemini, ChatGPT (OpenAI API), Claude API sağlayıcıları; yönlendirme tablosu (hangi model hangi rolde); anahtar başına hız sınırı ve otomatik geçiş; yanıt önbelleği; **playbook'lar** (sıralı, zamanlanmış, koşullu prompt kuyrukları) | Kullanıcı "şu saatte şunu, o bitince bunu" diye önceden kurar, sistem kendi yürütür |
| **3. Yönetici ve GitHub** | Baş yönetici Claude (daemon'un MCP sunucusu üzerinden bağlanır), Claude Code kontrolü, PR akışı (görev başına küçük PR, CI, auto-merge, merge queue, çakışmada yeniden kuyruk) | Claude hedefi böler, işçilere dağıtır, zor işleri kendi yapar; PR'lar insansız birleşir |

Her faz çalışan bir sürümle biter. Faz 1'deki kuyruk, "ajan" ve "sağlayıcı" arayüzleri Faz 2 ve 3'ün eklenti gibi takılabileceği şekilde tasarlanır.

## 3. Hedefler, hedef olmayanlar, anti-hedefler

**Hedefler**
- Sınırsız sayıda yalıtılmış OpenCode hesabı, aynı anda paralel çalışma.
- Sol üstte hesap/ajan seçici, "+ Yeni hesap"; ikinci hesapta "Hesaplarınız tehlikede olabilir" uyarısı ve "Bir daha gösterme".
- Her ajanın hangi yerel klasörde veya hangi GitHub reposunda çalışacağını kullanıcı belirler.
- Telefon uygulaması kapansa bile işler sürer (daemon Termux'ta bağımsız yaşar).
- Kullanıcının önceden yazdığı prompt dizilerinin zamanlanmış/koşullu yürütülmesi (Faz 2).
- Hangi modelin hangi rolde ve görev türünde kullanılacağının tek tablodan belirlenmesi (Faz 2).
- `main`'e her push'ta debug imzalı APK'nın Releases'e "latest" olarak yüklenmesi.
- Kaynak kodun ZIP'i proje dosyalarında.

**Hedef olmayanlar**
- Uygulama içinde tam terminal emülatörü (etkileşimli işler Termux'a devredilir).
- Play Store dağıtımı.
- Sağlayıcıların kullanım koşullarını aşmaya yönelik özellikler (bkz. §9 not).

**Anti-hedefler (çalışsa bile başarısızlık)**
- Ajanlar arası serbest sohbetin token'ı katlanarak yemesi; aynı sorunun iki kez sorulması.
- Telefondaki başka bir uygulamanın daemon'a ya da OpenCode sunucularına erişebilmesi.
- API anahtarlarının loglarda, süreç argümanlarında, Android uygulamasında veya repoda görünmesi.
- Verinin sessizce kaybolması.

## 4. Mevcut kod (commit 86d94cf) ne olacak

Karar: **temel alınır, çekirdek yenilenir.** Yeni mimaride bu şu anlama geliyor:

- **Korunur (Android paneline dönüşür):** Compose iskeleti, sekmeler, hesap seçici, ikinci hesap uyarısı, "Termux'ta aç" / "Giriş" akışları, CI iş akışının iskeleti.
- **Daemon'a taşınır:** hesap ortamı kurulumu (`env.sh` mantığı), OpenCode çağrıları, ekip/yönlendirme mantığı (pano olarak yeniden yazılır).
- **Kaldırılır:** uygulamadaki API anahtarı alanı, `@ocder->` blok yönlendirmesi, JSON durum dosyası, repodaki `debug.keystore`.

Bulunan sorunlar ve yeni mimarideki karşılıkları:

| # | Sorun | Çözüm |
|---|-------|-------|
| G1 | İmza anahtarı ve şifresi açık repoda | Repodan ve geçmişten çıkarılır; yeni anahtar GitHub Secrets'ta |
| G2 | API anahtarı komut satırı argümanıyla gidiyor, `auth.json` üzerine yazılıp diğer girişler siliniyor | Anahtar alanı kaldırılır; OpenCode girişi Termux'ta `opencode auth login` ile |
| G3 | Ajan çıktısı diğer ajana doğrudan komut olarak gidiyor, izin katmanı yok | Serbest mesajlaşma yerine kuyruk; izinler kurallarla (§10) |
| G4 | Actions eylemleri SHA'ya sabitli değil | Tam SHA sabitleme, iş başına en az izin |
| H1 | İşler ekrandaki ViewModel'de, uygulama kaydırılınca iptal | Tüm iş daemon'da; uygulama sadece izler |
| H2 | Durum dosyası atomik değil, bozulursa hesaplar gider | Daemon'da H2 (gömülü); uygulamada kalıcı iş verisi yok |
| H3 | Termux sonuç çıktısı kesiliyor | Veri artık HTTP/SSE ile akar; `RUN_COMMAND` sadece daemon'u başlatmak için |
| H4 | `all` hedefi mesajı katlanarak çoğaltıyor | Kaldırılır |
| H5 | İlk CI derlemesi başarısız (Kotlin 1.9.23 çözülemedi), araç zinciri eski | Güncel AGP/Kotlin/SDK, Gradle wrapper + doğrulama |

## 5. Mimari

```
┌──────── Android: Ocder paneli (Kotlin/Compose) ────────┐
│ Hesap/ajan seçici · Pano · Canlı log · Terminal ·      │
│ Onaylar · Playbook'lar · Ayarlar · Bildirimler         │
└───────────────┬────────────────────────────────────────┘
   RUN_COMMAND  │  HTTP + SSE, 127.0.0.1:7420, Bearer token
 (sadece daemon │
  başlat/durdur)│
┌───────────────▼──────── Termux ─────────────────────────────┐
│ ocder-daemon (Kotlin/JVM)                                   │
│  ├─ H2 (gömülü): görevler, olaylar, hesaplar, playbook'lar  │
│  ├─ Zamanlayıcı + durum makinesi (deterministik)             │
│  ├─ İzin politikası                                          │
│  ├─ Çalışma alanı yöneticisi (klasör / repo, git worktree)   │
│  ├─ Sağlayıcı adaptörleri ─┬─ OpenCode (opencode serve ×N)   │
│  │                         ├─ Gemini      (Faz 2)            │
│  │                         ├─ OpenAI      (Faz 2)            │
│  │                         └─ Claude API  (Faz 2/3)          │
│  ├─ Hız sınırı + anahtar geçişi + önbellek (Faz 2)           │
│  └─ MCP sunucusu: baş yönetici Claude buradan bağlanır (Faz 3)│
└─────────────────────────────────────────────────────────────┘
```

### 5.1 Neden daemon Termux'ta

- OpenCode, git, Node, proje dosyaları ve anahtarlar zaten Termux'ta. Daemon aynı yerde olunca Android ile Termux arasında taşınan şey sadece görüntü verisi olur.
- Android'in arka plan kısıtlamaları uygulamayı öldürse bile daemon yaşar (Termux'un kendi ön plan servisi ve `termux-wake-lock` ile).
- İleride aynı daemon bir VPS'e veya bilgisayara taşınabilir; panel aynı API'ye bağlanır.

### 5.2 Daemon dili: Kotlin/JVM (benim kararım)

Uygulama Kotlin olduğu için daemon da Kotlin olur, veri modelleri ve API sözleşmesi ortak bir `:shared` modülde durur. Termux'ta `openjdk-21` paketiyle çalışır (bellek ~150-250 MB). Daha hafif seçenek Go'ydu; tek dil ve ortak modeller daha ağır bastı. Ktor (HTTP + SSE), H2 (saf Java, yerel kütüphane yok), kotlinx.serialization.

### 5.3 Panel ile daemon iletişimi

- Daemon sadece `127.0.0.1:7420`'ye bağlanır.
- Kimlik doğrulama: ilk kurulumda daemon 256 bit rastgele bir token üretir. Eşleştirme: panel `RUN_COMMAND` ile `ocder pair` çağırır, daemon token'ı tek seferlik olarak yanıt kanalıyla döner; panel onu Android Keystore ile şifreli saklar. Her istek `Authorization: Bearer`. Token olmadan hiçbir uç nokta yanıt vermez.
- Canlı veriler (log akışı, görev durumu, onay istekleri) SSE ile.
- `RUN_COMMAND` sadece: daemon'u kur/başlat/durdur, eşleştir, "Termux'ta aç" ve "Giriş" oturumları.

### 5.4 Hesap ve sağlayıcı modeli

- **OpenCode hesabı:** kendi girişi, API anahtarları ve oturumları olan yalıtılmış ortam (`~/.ocder/accounts/<id>/` altında ayrı XDG dizinleri), kendi `opencode serve` süreci (127.0.0.1, rastgele port, sunucu şifresi). *("Hesap ne demek" kararı bekleniyor; bu varsayımdır.)*
- **Sağlayıcı profili (Faz 2):** bir API anahtarı + sağlayıcı + varsayılan model + hız sınırları. Gemini, OpenAI, Anthropic.
- **Ajan:** bir hesap/profil + model + rol + çalışma alanı. Panelde sol üstteki seçici ajanları listeler.

### 5.5 Çalışma alanı ataması

Her ajana (ya da her hedefe/playbook'a) bir çalışma alanı atanır:

- **Yerel klasör:** örn. `/storage/emulated/0/Download/<proje>`. Git deposu değilse daemon önerir: `git init` yapılsın mı.
- **GitHub reposu:** `owner/repo` + dal. Daemon `~/.ocder/repos/owner/repo` altına klonlar. GitHub erişimi Termux'ta `gh auth login` ile (token Termux'ta kalır).

Her görev, çalışma alanının içinde kendi git worktree'sinde ve `ocder/<görev-id>` dalında çalışır. Ajanın dosya izinleri o worktree ile sınırlıdır.

### 5.6 Çoklu GitHub hesabı ve depo yönetimi

- **Bağlama:** her GitHub hesabı Termux'ta kendi yalıtılmış `gh` yapılandırmasıyla tutulur (`GH_CONFIG_DIR=~/.ocder/github/<id>/`). Giriş GitHub cihaz akışıyla yapılır: daemon `gh auth login --web` başlatır, tek seferlik kodu panele iletir; panel kodu gösterir ve "Tarayıcıda aç" der. Kullanıcı tarayıcıda sadece kodu girip onaylar, sonra Ocder'a döner. Token Termux'ta `gh`'nin kendi deposunda kalır, panele hiç gelmez.
- **Tek yerden depolar:** panelin **Depolar** sekmesi bağlı tüm hesapların depolarını tek listede gösterir (hesap etiketiyle, filtre ve arama). Her depo için: klonla / güncelle, çalışma alanı olarak ata, dalları gör, son commit'ler, Actions çalışmaları ve logları, release'ler. Faz 3'te PR'lar, inceleme ve birleştirme de buradan.
- **Hangi hesap hangi depoda:** her çalışma alanı bir GitHub hesabına bağlanır; git işlemleri o hesabın kimliğiyle yapılır (worktree başına `GH_CONFIG_DIR` ve `credential.helper` ayarı). Böylece farklı hesapların depoları karışmaz.
- **Yeni depo:** panelden seçilen hesapta yeni (varsayılan özel) depo oluşturulabilir.

### 5.7 "Dışarıya sadece giriş için" ilkesinin karşılıkları

| İş | Nerede |
|----|--------|
| GitHub girişi | Tarayıcı (sadece cihaz kodu girişi) |
| OpenCode girişi / anahtar | Termux'ta `opencode auth login` (panelden tek tuşla açılır) |
| Gemini / OpenAI / Anthropic anahtarını almak | Sağlayıcının sitesi (sadece anahtar üretmek için); anahtar panele yapıştırılır |
| Depo listesi, klonlama, dal, commit geçmişi, Actions logları, release indirme | Ocder |
| PR açma, inceleme, birleştirme, merge queue durumu | Ocder (Faz 3) |
| Ajan, playbook, yönlendirme, bütçe, izin ayarları | Ocder |
| Kendi APK güncellemesi | Ocder (Release'den indirip kurulumu başlatır) |

## 6. Görev kuyruğu ve durum makinesi

Tablolar: `goals`, `tasks`, `task_events`, `agents`, `workspaces`, `routes`, `playbooks`, `playbook_steps`, `runs`, `approvals`, `cache`.

Görev durumları: `QUEUED → ASSIGNED → RUNNING → (DONE | BLOCKED | QUESTION | FAILED) → MERGING → MERGED`.

Akış:
1. **Hedef → görevler:** Faz 1'de seçilen lider OpenCode hesabı hedefi bir kez, sıkı bir JSON şemasıyla görev listesine böler (`id, başlık, açıklama, bağımlılıklar, tür, tahmini_dosyalar`). Kullanıcı düzenler ve onaylar. Faz 3'te bu rolü baş yönetici Claude üstlenir. Elle görev eklemek her zaman mümkün.
2. **Dağıtım (kod):** bağımlılıkları bitmiş görevler, türüne uyan boştaki ajana atanır (Faz 2'de yönlendirme tablosuna göre).
3. **Çalışma:** ajana görev metni + kısa sabit talimat gider. Bağlam olarak tüm repo değil, görev açıklaması ve ilgili dosya listesi verilir; ajan gerisini kendi araçlarıyla okur.
4. **Sonuç:** ajan son satıra tek satır durum yazar: `OCDER-STATUS: DONE` / `BLOCKED: <neden>` / `QUESTION: <soru>`. Satır yoksa bir kez kısa hatırlatma, yine yoksa `QUESTION` (inceleme gerekli).
5. **Birleştirme (Faz 1, yerel):** `DONE` görevin dalı sırayla ana dala birleşir; isteğe bağlı test komutu önce çalışır. Çakışma veya kırık test olursa görev aynı ajana nedeniyle geri döner (en fazla 2 kez, sonra kullanıcıya).
6. **Birleştirme (Faz 3, GitHub):** görev başına küçük PR, Actions CI, auto-merge + merge queue. Çakışma ya da kırmızı CI olursa daemon görevi yeniden kuyruğa atar. "Merge bekleme" işini ne insan ne yapay zekâ yapar.

Sınırlar: ajan başına aynı anda 1 görev, görev başına zaman aşımı, yeniden deneme sayısı, günlük token/maliyet bütçesi (Faz 2, aşılırsa kuyruk durur ve bildirim gider).

## 7. Playbook'lar (Faz 2)

Kullanıcının önceden yazdığı, sırayla ya da koşula bağlı çalışan prompt dizileri.

Bir playbook adımları içerir; her adım:
- **Prompt** (değişkenlerle: `{{önceki.özet}}`, `{{görev.dal}}`, `{{tarih}}`)
- **Hedef:** belirli ajan, rol (yönlendirme tablosundan seçilir) ya da "hedefe dönüştür" (görevlere bölünsün)
- **Çalışma alanı**
- **Tetikleyici:** `saat` (tek seferlik ya da cron), `önceki adım bitince`, `şu görev/playbook bitince`, `durum şuysa` (DONE / FAILED), `elle`
- **Koşul:** önceki sonuçta şu metin geçerse / geçmezse, test geçtiyse, CI yeşilse (Faz 3)
- **Hata politikası:** dur / atla / tekrar dene (N kez)

Örnek:
```
Playbook: Gece bakımı
1. 02:00  [rol: işçi, repo: owner/app]  "Bağımlılıkları güncelle, testleri çalıştır."
2. 1 bitince ve DONE ise  [rol: incelemeci]  "{{1.dal}} dalındaki değişiklikleri incele, riskleri listele."
3. 2 bitince  [bildirim]  Sonucu bana gönder.
```

Zamanlayıcı daemon'dadır, playbook adımlarını görev olarak kuyruğa koyar; yani tüm kuyruk kuralları (izin, sınır, bütçe) burada da geçerlidir. Panelde playbook'lar sürükle-bırak ile sıralanır, her çalıştırmanın geçmişi görülür.

## 8. Yönlendirme tablosu (Faz 2)

Hangi modelin nerede kullanılacağını tek tablodan belirler. Satırlar **rol** ya da **görev türü**, sütunlar sıralı sağlayıcı/model listesidir:

| Rol / görev türü | 1. tercih | 2. tercih | 3. tercih |
|------------------|-----------|-----------|-----------|
| Planlama, görev bölme | Claude | ChatGPT | - |
| Zor iş / mimari | Claude | - | - |
| Rutin kodlama | OpenCode/DeepSeek (hesap havuzu) | Gemini | - |
| Test düzeltme | OpenCode/DeepSeek | Gemini | - |
| Doküman, özet | Gemini | ChatGPT | - |
| İnceleme | ChatGPT | Gemini | - |

Görev bir role düşünce daemon listedeki ilk **müsait** seçeneği kullanır (hız sınırına takılmamış, bütçesi olan). Panelde satırlar sürükle-bırak ile sıralanır. Playbook adımı ya da görev bu tabloyu tek seferlik geçersiz kılabilir.

## 9. Sınırlara takılmamak (Faz 2)

- **Anahtar başına sayaç:** istek/dakika ve token/dakika için token bucket; sağlayıcının döndürdüğü sınır başlıklarını okuyarak güncellenir.
- **429 / kota hatası:** üstel geri çekilme; yönlendirme tablosundaki sıradaki seçeneğe otomatik geçiş; görev kaybolmaz, kuyrukta bekler.
- **Önbellek:** aynı (model, sistem prompt'u, girdi) özeti için yanıt önbellekten gelir (planlama ve özet işleri için; kod yazan ajan oturumları önbelleğe alınmaz). Anthropic/OpenAI/Gemini'nin kendi prompt önbellekleme özellikleri, sabit talimatlar başta tutularak kullanılır.
- **Bağlam disiplini:** büyük modele (Claude) tam repo değil, kısa özet + diff gider.

**Not:** birden çok hesabı sadece ücretsiz kotayı aşmak için açmak bazı sağlayıcıların kullanım koşullarına aykırı olabilir. Ocder anahtar havuzunu ve geçişi destekler; hangi anahtarların kullanılacağı ve koşullara uygunluğu kullanıcının sorumluluğundadır. İkinci hesap uyarısı bunu söyler.

## 10. İzin kuralları

OpenCode izin istekleri sunucu API'sinden gelir, daemon kurallarla yanıtlar; diğer sağlayıcılarda araçları daemon kendisi çalıştırdığı için aynı kurallar uygulanır.

| İstek | Varsayılan |
|-------|------------|
| Görevin worktree'si içinde dosya okuma/yazma | Otomatik izin |
| Worktree dışı dosya erişimi | Ret |
| İzin listesindeki komutlar (`git` push hariç, `./gradlew`, test komutları, `ls`, `cat`, `grep`...) | Otomatik izin |
| `rm -rf`, `git push`, `curl`/`wget`, paket kurulumu, `su`, liste dışı her şey | Panelde onay (bildirim), zaman aşımında ret |
| Ağ erişimi | Onay |

Her OpenCode hesabının `opencode.json`'una aynı politikayı yansıtan `permission` bloğu da yazılır; daemon'a ulaşılamazsa varsayılan "sor/ret" olur.

## 11. Sırlar

- OpenCode anahtarları sadece Termux'ta, OpenCode'un kendi `auth.json`'unda.
- Faz 2 sağlayıcı anahtarları (Gemini, OpenAI, Anthropic): daemon'un `~/.ocder/secrets/` altında, mod 600, bir ana anahtarla şifreli (ana anahtar ilk kurulumda üretilir). Panel anahtarı sadece bir kez gönderir (HTTPS gerekmez, 127.0.0.1 + Bearer), sonra asla geri okuyamaz; panelde sadece son 4 hane görünür.
- `gh` ve git kimlikleri Termux'ta, her GitHub hesabı için ayrı `GH_CONFIG_DIR` altında.
- Sırlar asla komut satırı argümanı ya da log satırı olmaz; log yazıcısı bilinen anahtar biçimlerini maskeler.
- Panel ile daemon token'ı Android Keystore'da (AES-GCM).

**ChatGPT notu:** ChatGPT aboneliği bir API anahtarı vermez; bağlantı OpenAI API anahtarıyla yapılır (ayrı faturalanır).

## 12. Baş yönetici Claude ve Claude Code (Faz 3)

- Daemon bir **MCP sunucusu** sunar (yerel, token korumalı). Araçlar: `list_goals`, `create_goal`, `split_goal`, `list_tasks`, `assign_task`, `get_task_result`, `answer_question`, `run_playbook`, `get_summary`.
- Baş yönetici Claude, Claude Code olarak Termux'ta (ya da başka bir makinede) çalışır ve bu MCP sunucusuna bağlanır. Böylece "tek uygulama üzerinden Claude'a bağlanma" tek noktadan olur.
- Claude sadece şunlar için çağrılır: hedefi bölme, `QUESTION`/`BLOCKED` görevlerini çözme, zor görevler (yönlendirme tablosunda "zor iş" rolü). Rutin dağıtım ve takip yine kodda.
- Claude'a giden bağlam `get_summary` ile özetlenmiş durumdur (görev başlıkları, durumlar, son hatalar, diff istatistiği), ham log değil.
- Claude Code'un kendi oturumları da panelde bir ajan olarak görünür (durum, son çıktı, durdur).

### 12.1 Telefondaki Claude uygulamalarına devretme (Faz 1'de temel, Faz 3'te otomatik)

Telefonda Claude uygulamaları (Claude, ya da kullanıcının eklediği başka Claude istemcileri) yüklüyse Ocder kullanıcıyı doğrudan oraya yönlendirebilir:

- **Ne zaman:** bir görev `QUESTION` ya da `BLOCKED` olduğunda, kullanıcı bir görev ya da hedef kartında "Claude'a sor" dediğinde, Faz 3'te ise kural "bu iş Claude'a devredilmeli" dediğinde (zor iş rolü, tekrarlanan başarısızlık, bütçe dışı büyük iş).
- **Nasıl:** daemon bir **devir paketi** hazırlar: hedef, görev, son durum, hata/soru, ilgili dal ve repo bağlantısı, kısa özet (ham log değil). Panel bunu Android `ACTION_SEND` (metin) intent'iyle hedef uygulamaya gönderir. Hedef uygulama paylaşımı kabul etmiyorsa metin panoya kopyalanır ve uygulama açılır.
- **Hangi uygulamalar:** panel, yüklü uygulamalar arasından metin paylaşımını kabul eden ve kullanıcının Ayarlar'da "Claude hedefleri" olarak işaretlediği paketleri listeler. Paket adları sabit kodlanmaz, kullanıcı seçer. Manifest'e sadece `ACTION_SEND` için `<queries>` eklenir (tüm uygulamaları listeleme izni istenmez).
- **Bildirim:** devir gerektiğinde bildirim gelir: "X görevi Claude'a devredilmeli" + "Claude'da aç" ve "Panelde göster" düğmeleri.
- **Dönüş:** kullanıcı Claude'dan aldığı yanıtı panelde göreve yapıştırır (ya da Faz 3'te Claude Code MCP üzerinden doğrudan yanıtlar); görev kuyruğa geri döner.
- **Güvenlik:** devir paketi sır içermez (log maskesi uygulanır); gönderilmeden önce kullanıcıya önizleme gösterilir.

## 13. Android paneli

Üst çubuk: sol üstte ajan/hesap seçici (durum noktası), "+ Yeni hesap" (ikinci hesapta uyarı + "Bir daha gösterme").

Sekmeler:
- **Depolar:** tüm GitHub hesaplarının depoları tek listede, klonla, çalışma alanı ata, Actions ve release'ler.
- **Pano:** hedefler, görev kartları ve durumları, onay bekleyenler.
- **Ajan:** seçili ajanla doğrudan sohbet, canlı akış, durdur, yeni oturum.
- **Terminal:** seçili ajanın ortamında komut çalıştırıcı + "Termux'ta aç", "Giriş", "Kurulum kontrolü".
- **Playbook'lar** (Faz 2): liste, düzenleyici, zamanlama, geçmiş.
- **Ayarlar:** ajanlar, çalışma alanları, yönlendirme tablosu (Faz 2), izin kuralları, bütçeler, daemon durumu.

Bildirimler: onay isteği, soru, başarısız görev, Claude'a devir önerisi, playbook bitti, bütçe doldu.

İlk açılış sihirbazı: Termux kurulu mu → `allow-external-apps` ayarı → izin → daemon kurulumu (`pkg install openjdk-21 git` + daemon JAR'ı) → eşleştirme → ilk hesap.

## 14. Dağıtım ve CI

- Tek repo, modüller: `:app` (Android panel), `:daemon` (JVM), `:shared`.
- `main`'e push: test + `assembleDebug` + daemon JAR. Release'e APK ve `ocder-daemon.jar` birlikte, `make_latest: true`. Panel daemon'u Release'den indirip SHA-256 ile doğrulayarak kurar/günceller.
- İmza: `DEBUG_KEYSTORE_B64` + `DEBUG_KEYSTORE_PASSWORD` secret'ları; repoda keystore yok. PR'larda release yok, `contents: read`.
- Eylemler SHA'ya sabitli, Gradle wrapper doğrulanır.
- Kullanıcının bir kez yapacağı: keystore üretip iki secret eklemek (README'de adım adım).

## 15. Test

- Daemon birim: durum makinesi, dağıtım, playbook tetikleyicileri (sahte saat), yönlendirme seçimi, token bucket, izin kuralları, durum satırı ayrıştırıcı, görev JSON şeması.
- Daemon entegrasyon: sahte OpenCode sunucusu ve sahte sağlayıcılar (MockWebServer), geçici git deposuyla worktree/birleştirme.
- Panel: API istemcisi ve SSE ayrıştırma birim testleri; ekranlar için Compose önizleme testleri.
- Cihazda elle: kurulum sihirbazı, iki hesap paralel, panel kapatılınca işlerin sürmesi.

## 16. Açık kalanlar

1. "Hesap" tanımı (şu an tam yalıtım varsayımı).
2. OpenCode sunucu şifresinin tam biçimi (telefonda doğrulanacak; yoksa daemon sunucuyu dışarıya açmadan Unix soketi ya da yerel vekil ile korur).

## 17. Yaklaşımlar ve seçimler

| Konu | Değerlendirilenler | Seçilen | Kim |
|------|--------------------|---------|-----|
| Başlangıç | Hesap yöneticisi önce / iletişim omurgası önce / hepsi | Hesap yöneticisi önce | Kullanıcı |
| Mevcut kod | Temel al + çekirdek yenile / yamala / sıfırdan | Temel al + çekirdek yenile | Kullanıcı |
| Orkestrasyonun yeri | Android uygulaması içinde (v1) / Termux'ta daemon | Termux'ta daemon, panel ince | Kullanıcı (v2 isteği) |
| Ajan iletişimi | Görev panosu / dosya posta kutusu / `@ocder` blokları | Görev kuyruğu, ajanlar sohbet etmez | Kullanıcı |
| OpenCode ile konuşma | `opencode serve` / `opencode run` | `opencode serve` | Kullanıcı |
| İzinler | Kurallar / her şeyi sor / hepsine izin | Kurallar | Kullanıcı |
| OpenCode anahtarları | Sadece Termux / uygulamada kasa | Sadece Termux | Kullanıcı |
| Çakışma | Görev başına git dalı / dosya kilidi | Git dalı (worktree) | Kullanıcı |
| Görev bölme (Faz 1) | Lider hesap bir kez / elle | Lider hesap, kullanıcı onaylı | Kullanıcı |
| Terminal | Komut çalıştırıcı + Termux / gömülü terminal | Komut çalıştırıcı + Termux | Kullanıcı |
| Daemon dili | Kotlin/JVM / Go / Node | Kotlin/JVM | Claude |
| Claude bağlantısı | Daemon'da MCP sunucusu / doğrudan API | MCP sunucusu (+ API yönlendirme tablosunda) | Claude |
| Faz sırası | Playbook Faz 1'de / Faz 2'de | Faz 2 (önce temel kuyruk) | Claude |
| Claude uygulamasına devir | Paylaşım intent'i / sabit deep link | `ACTION_SEND` + kullanıcının seçtiği paketler, panoya kopyalama yedeği | Claude (deep link biçimleri belgelenmediği için) |
