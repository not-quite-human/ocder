# Ocder

Telefonda birden fazla **OpenCode** hesabını (ve ileride Gemini, ChatGPT, Claude Code ajanlarını) tek yerden yöneten Android uygulaması.
Ajanlar **Termux**'ta çalışan tek bir yönetici süreçte (daemon) koşar; Ocder uygulaması bu daemon'un ince panelidir.

Ayrıntılı plan: [YOL_HARITASI.md](YOL_HARITASI.md) · Tasarım: [docs/tasarim.md](docs/tasarim.md)

## Ne yapar (Faz 1)
- **Hesap seçici (sol üst):** her OpenCode hesabı ayrı bir `opencode serve` örneğidir; aynı arayüz, **+ Yeni hesap**.
  İkinci hesapta "Hesaplarınız tehlikede olabilir" uyarısı ve *Bir daha gösterme*.
- **Pano:** bir hedef yazarsın, seçtiğin koordinatör yapay zekâ akışı kurar (görevler ve roller: yönetici, görevli, inceleyici), sen düzenleyip onaylarsın.
  Sonrasını uygulama yürütür: boştaki hesaplara dağıtma, her göreve ayrı git dalı/worktree, test, birleştirme, yeniden deneme.
  Yapay zekâlar birbirine serbestçe mesaj atmaz; tüm koordinasyon uygulamanın kurallarıyla yapılır (token israfı yok).
- **Onaylar:** riskli komutlar (silme, push, ağ, Ocder dışı klasör) bildirime "İzin ver / Reddet" olarak düşer.
- **Otonom mod (Ayarlar):** açıkken hiçbir şey sorulmaz; planlar kendiliğinden onaylanır, takılan görevi yönetici ya da görevli kendisi çözer.
  Ajanlar yalnızca seçtiğin depolarda çalışır; başka her yerde her işlem reddedilir.
- **Claude'a devir:** takılan görev, telefondaki Claude uygulamasına hazır metinle gönderilir.
- **GitHub:** birden çok hesap, tüm depolar tek listede, klonlama, derleme durumları. Siteye sadece giriş kodunu girmek için gidilir.
- **Terminal:** hesabın çalışma alanında komut çalıştırma; etkileşimli iş için Termux oturumu.

## Faz 2: API sağlayıcıları ve otomasyon
- **API hesapları:** OpenCode hesaplarının yanında Gemini, ChatGPT (OpenAI API anahtarı) ve Claude API hesapları açılabilir.
  Her hesaba birden çok anahtar bağlanır; anahtarlar Ayarlar > *API anahtarları*'ndan eklenir, şifreli saklanır ve panele bir daha gösterilmez.
- **Hız sınırı:** her anahtarın dakikalık istek/token kotası vardır; 429 gelince sıradaki anahtara, hepsi doluysa yönlendirmedeki sonraki hesaba geçilir. Görev kaybolmaz.
- **Yönlendirme tablosu:** planlama, zor iş, rutin, test düzeltme, belge, inceleme gibi rollere sıralı hesap listesi atanır; ilk uygun hesap seçilir.
- **Bütçe ve önbellek:** hesap ve anahtar başına günlük token/maliyet sınırı; salt okunur sorular için 24 saatlik yanıt önbelleği. Kullanım Ayarlar'da 14 günlük grafikle görünür.
- **Playbook'lar (Otomasyon sekmesi):** sıralı istemler; cron, belirli saat, "X bitince" tetikleyicileri; koşullar, hata durumunda yeniden dene/atla/dur; `{{tarih}}`, `{{çalışma_alanı}}` gibi değişkenler. Çalıştırma geçmişi ve elle başlat/durdur.

## Görünüm ve kolaylıklar
- **Logo ve renkler ("Şerit"):** dört yatay şeride bölünmüş kalın bir `O`; her şerit bir ajan, sağdaki yeşil parça çalışan iş.
  Saf siyah zemin, kâğıt beyazı yazı, sinyal yeşili vurgu; kırmızı yalnızca hata. Uyarlanabilir simge (Android 13+ tek renkli tema simgesi dahil),
  açılış ekranı, bildirim simgesi ve uygulama içi logo aynı çizimden. Ölçüler ve kullanım: [docs/marka/serit.md](docs/marka/serit.md).
- **AMOLED uyumlu tema:** koyu tema saf siyah (`#000000`) zemin ve ince çizgiyle ayrılmış listelerle gelir, varsayılan budur. Ayarlar > *Görünüm*'den Sistem / Açık / Koyu seçilir;
  Android 12+ cihazlarda istersen renkler duvar kâğıdından alınır (zemin yine siyah kalır).
- **Özet sekmesi:** selamlama, daemon durumu, dört sayaç (çalışan hesap, açık görev, karar bekleyen, etkin otomasyon), kararını bekleyen onay ve görevler,
  hızlı işlemler ve son hareketler. İlk günlerde "Başlarken" rehberi kendiliğinden işaretlenen dört adım gösterir.
- **Sade gezinme:** alt çubukta beş sekme; Terminal, Ayarlar ve Yardım üst menüde. Sekmeler arasında kısa, yumuşak geçişler; Geri tuşu Özet'e döner.
- **Tanıtım:** ilk açılışta üç sayfalık kısa tanıtım (Yardım'dan tekrar açılır).
- **Tek düğmeli kurulum:** her durumda tek bir ana düğme (Termux'u indir → komutu kopyala → izin ver ve kur → başlat), ilerleme çubuğu, pil tasarrufu ipucu,
  kurulum kaydını kopyalama/paylaşma (anahtarlar maskelenir).
- **Yardım ve sistem kontrolü:** daemon'daki `GET /doctor` Java, git, gh, OpenCode, Claude Code, `~/.ocder` izinleri ve depolama erişimini denetler; eksikler için
  ne yazılacağını gösterir. Termux'ta `ocder doctor` aynı kontrolü yazar. Sık sorulanlar da burada.
- **Depolarda arama:** depo adı, açıklaması ya da hesap adıyla arama, hesaba göre süzme; GitHub bağlıysa liste kendiliğinden gelir.
- **Sohbet:** baloncuklar, hesap çalışırken "yazıyor" göstergesi, kutuya dolan hazır istemler (göndermek yine senin elinde). Terminalde salt okunur hazır komutlar.
- **Ekran görüntüsü engeli:** Ayarlar > *Görünüm*'den açılır (FLAG_SECURE).

## Kurulum
1. Termux'u **F-Droid**'den kur (Play Store sürümü çalışmaz).
2. Ocder'ı Releases'ten kur, aç; sihirbaz şunları yaptırır:
   - Termux'ta `allow-external-apps=true` (komut uygulamada kopyalanır),
   - Ocder'a "Termux: komut çalıştır" izni,
   - **Kur**: Termux'a `openjdk-21 git gh termux-api proot-distro` ve Termux'un içine Ubuntu 24.04 kurulur, daemon APK'nın içinden alınır (internetten indirilmez) ve **SHA-256** ile doğrulanır,
   - eşleştirme: daemon token'ı Android Keystore ile şifreli saklanır.
3. **OpenCode ve Claude Code Ubuntu'da:** ikisinin resmî Linux ikilisi glibc ister, Termux ise bionic kullanır. Kurulum bu yüzden
   Termux'un içine Ubuntu'yu (proot-distro) kurar. OpenCode'un sabit sürümü npm'den indirilip **SHA-512** ile doğrulanır; Claude Code
   Anthropic'in resmî komutuyla (`curl -fsSL https://claude.ai/install.sh | bash`) Ubuntu'ya kurulur. Daemon Termux'ta kalır ve araçları
   `~/.ocder/bin/opencode` ve `~/.ocder/bin/claude` başlatıcılarıyla Ubuntu'da çalıştırır; hesabın ortam değişkenleri 600 izinli bir dosyayla geçer.
4. Hesap oluştur → **Termux'ta giriş yap**: OpenCode hesaplarında API anahtarı doğrudan OpenCode'a girilir, Ocder'dan hiç geçmez. Gemini/ChatGPT/Claude API hesaplarında anahtar Ayarlar'dan eklenir.
5. İndirilenler'deki bir proje için Termux'ta bir kez `termux-setup-storage`, sonra Depolar > *Yerel klasör*: `~/storage/downloads/<proje>`.

## Güvenlik modeli
- Daemon sadece `127.0.0.1:7420`'i dinler; her istek Bearer token ister (sabit zamanlı karşılaştırma).
- Panelin ağ ayarı sadece 127.0.0.1'e düz HTTP'ye izin verir; yedekleme kapalı.
- Her OpenCode sunucusu rastgele port + rastgele parola ile açılır; izinler varsayılan "sor", kurallar karar verir.
- Otonom modda kural "sor" dediğinde kullanıcıya gitmez: komut yalnızca izinli deponun çalışma dizininde kalıyorsa çalışır.
  Push, ağ komutları (curl, wget, ssh), paket kurma, sudo, `bash -c`, komut ikamesi ve depo dışına yazma reddedilir; web'den bilgi okuma (webfetch) serbesttir.
  Not: depoda çalıştırılan bir betik (ör. `python x.py`) yine her şeyi yapabilir; otonom modu yalnızca güvendiğin depolarda aç.
- Komutlar argv ile çalışır (kabuk enjeksiyonu yok); loglar ve olaylar anahtar maskelemesinden geçer.
- Repoda gizli imza anahtarı yoktur. Debug APK'lar herkese açık sabit debug anahtarıyla (`app/debug.keystore`) imzalanır; PR denetimi
  bu dosya dışında repoya anahtar/sır girmesini engeller.

## Derleme (GitHub Actions)
`main`'e her push: testler → `ocder-daemon.jar` → daemon JAR'ı gömülü debug APK → `v1.1.<n>` "latest" release (APK, JAR, kaynak ZIP, SHA256SUMS).

Yeni APK'nın telefondaki sürümün üzerine kurulabilmesi için her sürüm **aynı** anahtarla imzalanmalı. Şimdilik bunu
repodaki sabit debug anahtarı sağlar: `app/debug.keystore` (alias `androiddebugkey`, parolalar `android`). CI'da ve yerelde
her debug APK bununla imzalanır, kurulum gerekmez. Sertifika SHA-256'sı
`15ffb2a5f81295395d5d0308b6e7b662940fe0f15d2583be34226e52c832d51a`; Actions özetinde ve `SIGNING-CERT-SHA256.txt`'de görünür,
PR denetimi değişirse durur. Bu anahtar herkese açıktır: aynı imzayla başkası da APK üretebilir, bu yüzden Ocder'i yalnızca bu
reponun Releases sayfasından kur. Bu anahtarı değiştirmek ya da silmek, telefondaki uygulamanın bir kez kaldırılıp yeniden
kurulmasını gerektirir.

İleride gizli bir anahtara geçmek için (isteğe bağlı) `scripts/imza-anahtari.sh` anahtar üretip `DEBUG_KEYSTORE_B64`,
`DEBUG_KEYSTORE_PASSWORD`, `DEBUG_KEY_ALIAS` secret'larını yazar; secret'lar tanımlıysa CI onları kullanır. Bu da imzayı
değiştirir, yani bir kez kaldır-kur gerekir.

Yerelde: `./gradlew :shared:test :daemon:test :daemon:fatJar :app:testDebugUnitTest :app:assembleDebug` (JDK 21, Android SDK 36).
Panelin ekran dışı kuralları (`UiLogic.kt`) birim testlidir ve PR denetiminde çalışır.

Sürüm notları: [CHANGELOG.md](CHANGELOG.md)
