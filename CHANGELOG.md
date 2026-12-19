# Değişiklik notları

## Yayınlanmamış

### Tek düğme: Geliştir
- Uygulama artık "Geliştir" ekranıyla açılıyor. Neyin geliştirileceğini seçiyorsun (Animasyon, Tema, Logo, Görseller, Testler,
  Hata ayıklama, Performans, Yeni özellik, Belgeler) ve her birine 1x-5x güç veriyorsun: 5x emeğin çoğu oraya gider, 1x az da olsa bakılır.
- Seviye: Low, Mid, High, XHigh, Max, Insane, Extreme (bir çalıştırmada 1'den 20'ye kadar görev).
- Hesap ve depoyu seç, "Geliştir"e bas. "Kendiliğinden geliştirsin" açıksa her gece, günde iki kez, 6 saatte bir ya da saatte bir kendisi geliştirir;
  soru sormaz, yalnızca o depoda çalışır.
- Pano, hesaplar, depolar ve otomasyon "Akışı gör" ile açılan ayrıntı ekranlarında. Ayarlar'daki "Her gece kendini geliştirsin" düğmesi kalktı.
- Düzeltme: yapay zekâ planı Markdown kaçışıyla (`\*`) ya da önüne başka JSON yazınca "Plan üretilemedi" hatası veriyordu; artık plan bulunup onarılıyor.

### Ortam kendini geliştiriyor
- Ayarlar > Otonom mod > "Her gece kendini geliştirsin": izinli her depo için "Ortamı geliştir" otomasyonu kuruluyor. Her gece 03.00'te
  koordinatör son mesajlarına bakıyor, depoda yapılacak en faydalı 1-3 geliştirmeyi planlıyor ve görevliler yapıyor; plan beklemeden onaylanıyor.
- Playbook istemlerinde yeni değişken: `{{son_istekler}}` (bütün hesaplarda yazdığın son 20 mesaj).

### OpenCode'daki yapay zekâ plan yükleyebiliyor
- Her OpenCode hesabı Ocder araçlarına (MCP) kendiliğinden bağlanıyor. OpenCode'daki yapay zekâ hedef açıp planını yükleyebiliyor
  (`create_goal`, `split_goal`), playbook yazabiliyor ve model sırasını kurabiliyor. Otonom modda yüklenen plan hemen çalışıyor.

### Model sırası: sağlayıcılar kota bitene kadar
- OpenCode hesabında (menü > Model sırası) birden çok model sıralanabiliyor: ilk model ana model, gerisi yedek. Model kotaya ya da hız
  sınırına takılınca bir süre dinleniyor ve iş sıradaki modelle sürüyor; hepsi dinlenirken görev başka hesaba geçiyor.
- Koordinatör ve baş yönetici sırayı Ocder araçlarıyla (`set_model_order`) değiştirebiliyor; planlayıcı her hesabın model sırasını görüyor.

### Otonom mod
- Ayarlar > Otonom mod: açıkken Ocder sana izin, plan onayı ya da soru sormuyor. Planlar kendiliğinden onaylanıyor; takılan görevi önce
  yönetici ya da koordinatör yanıtlıyor, o da yanıtlayamazsa görevli en makul seçeneği seçip devam ediyor.
- Yalnızca seçtiğin depolarda çalışıyor. Başka depoda hedef açılmıyor, başka her klasörde her işlem reddediliyor.
- Ajanlar bilgi için web'e (ör. Wikipedia) bakabiliyor. Push, curl/wget, paket kurma, sudo ve depo dışına yazma otonom modda hiç çalışmıyor.

### Yapay zekâya playbook yazdırma
- Otomasyon ekranında "Yazdır": ne istediğini yazıp bir hesap seçiyorsun, yapay zekâ adımları ve tetikleri kuruyor. Taslak
  düzenleyicide açılıyor; bakıp kaydediyorsun. Geçersiz taslağı yapay zekâ bir kez kendisi düzeltiyor. Dosyalara dokunmuyor.
- Var olan playbook'ta "Değiştir": ne değişsin, yaz; yapay zekâ playbook'u güncelliyor, kaydedince eskisinin yerine geçiyor.
- Ocder araçlarıyla çalışan yapay zekâlar (MCP) playbook'u okuyup (`get_playbook`), yeni playbook yazıp (`create_playbook`)
  ve değiştirip (`update_playbook`) kaydedebiliyor. Yapay zekânın açtığı playbook kapalı başlıyor; sen açınca çalışıyor.

### Görev ve hedef iptali
- Pano'da birleşmemiş her görevin altında "İptal et" var (sırada, çalışıyor, bitti, PR açık, başarısız...). Çalışan görevde yapay zekâ
  durdurulur; iptal edilen görev ajan sonradan bitse de iptal kalır ve bir daha alınmaz. Açık PR GitHub'da kalır, yalnızca izlenmez.
- Hedef kartında "İptal et": planlama ve çalışan görevler durur, birleşmemiş görevler iptal edilir; birleşmiş işler kalır.

### Model seçme ekranı
- Hesap ekranında modelin adına dokununca platforma özel model listesi açılıyor: arama, sağlayıcıya göre gruplar, "Varsayılan" ve elle yazma.
  - OpenCode: hesabın kullanabildiği modeller (`opencode models`; giriş yapılan sağlayıcılar, bağlı Gemini anahtarı, ücretsiz modeller).
  - Claude Code: takma adlar (opus, sonnet, haiku, fable, opusplan, [1m] olanlar...).
  - Gemini, OpenAI, Anthropic: bağlı anahtarın sağlayıcıdan aldığı model listesi.
- Yeni hesap penceresinde "Listeden seç". Ayarlar > API anahtarları'ndaki "Dene" artık OpenAI ve Anthropic anahtarlarında da çalışıyor.

### Gemini (Google AI Studio) anahtarı
- Yeni Gemini hesabı açarken AI Studio anahtarını aynı pencereden ekleyebiliyorsun. "Modelleri getir" anahtarı deniyor ve
  anahtarın erişebildiği modelleri listeliyor; dokununca model alanına yazılıyor. Elle model adı yazmak gerekmiyor.
- Ayarlar > API anahtarları'nda Gemini anahtarlarının yanında "Dene" düğmesi: anahtar çalışıyor mu, kaç model görüyor.
- OpenCode hesabına isteğe bağlı bir Gemini anahtarı bağlanabiliyor (yeni hesapta ya da Düzenle'de). OpenCode `google/…` modellerini
  bu anahtarla kullanıyor, OpenCode'da ayrıca giriş gerekmiyor. Anahtar `opencode.json`'a düz yazılmıyor; hesabın klasöründe
  yalnızca OpenCode'un okuduğu 600 izinli bir dosyadan okunuyor. Değişiklik hesap yeniden başlatılınca geçerli olur.

### Ortak kurallar
- Ayarlar > Ortak kurallar: yazdığın kurallar Ocder'ın çalıştırdığı bütün yapay zekâlara (OpenCode, Claude Code, Gemini, OpenAI,
  Anthropic) ve bütün projelere geçiyor: pano görevleri, planlar, yönetici soruları ve doğrudan sohbet.
- Her yapay zekâ hepsini okumasın diye kurallar haritalı: "Her işe ekle" açık kurallar her işe tam metniyle, diğerleri işin metninde
  anahtar kelimeleri geçince ekleniyor. Eklenmeyenler yapay zekâya yalnızca haritada tek satır olarak görünüyor.
- Doğrudan sohbette kurallar oturum başında ve kurallar değişince bir kez gönderiliyor. "Haritayı gör" yapay zekâya gidenin önizlemesi.
- Kurallar `~/.ocder/kurallar/` altında da duruyor (`HARITA.md` ve her kural için bir dosya). Claude Code için MCP'de `list_rules` ve `read_rule`.

### Sohbet ekranı
- Her hesabın (OpenCode, Claude Code, Gemini, OpenAI, Anthropic) sohbet ekranı artık o yapay zekânın **ne yaptığını** da gösteriyor:
  panonun ona verdiği işler (plan, görev, yönetici soruları), yanıtları ve çalıştırdığı araç adımları aynı akışta.
- Sohbet geçmişi daemon'da saklanıyor; uygulamayı kapatıp açınca kaybolmuyor. Hesap başına son 1000 satır tutulur, "Daha eski kayıtlar" ile geriye gidilir.
- Yanıtlar okunur biçimde: başlık, madde, alıntı, kod bloğu (yatay kayar), satır içi `kod` ve **kalın**. Uzun yanıtlar kısaltılır; her yanıtta "Kopyala".
- Art arda araç adımları tek satırda özetlenir ("4 adım · bash, edit"), dokununca açılır. Hata veren adım kırmızı.
- Süzgeç: Tümü, Sohbet, Pano işleri. Birden çok hesap varsa üstte hesaplar arası hızlı geçiş şeridi; çalışan hesabın o an ne yaptığı yazar.
- Hesap menüsünde "Sohbeti temizle".

### OpenCode projeni görüyor
- Depolar'dan bir proje eklediğinde (GitHub deposunu klonlama ya da klasör) çalışma alanı olmayan hesaplar bu projeye bağlanıyor.
  Önceden hesap çalışma alanı seçilmedikçe Termux'un ev klasöründe çalışıyordu ve klonladığın depoyu görmüyordu.
- Sohbet oturumu açıldığı klasöre bağlı. Hesabın çalışma alanı değişince sohbet yeni klasörde yeni oturumla başlıyor;
  eski klasördeki (ör. önceki projendeki) konuşma sürdürülmüyor. OpenCode ve Claude Code için geçerli.
- Kurulum rehberindeki OpenCode bölümüne hesap açma, giriş ve projeyi çalışma alanı yapma adımları eklendi.

### Yapay zekâ akışları ve roller
- Yeni hedefte "Lider hesap" yerine **Koordinatör** seçiliyor. Koordinatör herhangi bir yapay zekâ olabilir (OpenCode, Claude Code,
  Gemini, OpenAI, Anthropic). Akışı uygulama değil koordinatör kurar: hedefi görevlere böler ve işaretlediğin hesaplara rol verir.
- Roller: **Yönetici** (görevlilerin sorularını yanıtlar, iki kez başarısız olan görevi devralır), **Görevli** (işi yapar),
  **İnceleyici** (inceleme ve test görevleri). Koordinatör her role kısa bir tanım yazar; ajan görevini bu tanımla birlikte alır.
- Onay penceresinde roller ve her görevi kimin yapacağı görünüyor. Hedef kartında koordinatör ve roller yazıyor.
- Akışta yönetici varsa sorular ayarlardaki baş yöneticiye değil akışın yöneticisine gidiyor. Akışsız eski hedefler aynı çalışıyor.
- MCP: `split_goal` artık `flow` (roller) de alıyor; `list_goals` akışı gösteriyor.

### Codex
- Kurulum OpenAI Codex CLI'ı da OpenAI'nin resmî komutuyla Ubuntu'ya kendisi kuruyor; `~/.ocder/bin/codex` ile Termux'tan açılıyor.
- Sistem kontrolünde isteğe bağlı "codex" satırı; kurulum rehberinde Codex "Ocder kurar".

### Ubuntu ile kurulum
- OpenCode ve Claude Code artık Termux'ta değil, Ocder'ın Termux içine kurduğu Ubuntu 24.04'te (proot-distro) çalışıyor.
  İkisinin resmî Linux sürümü glibc ister; Termux'ta çalışmıyordu (Claude Code için anthropics/claude-code #50270).
- Kurulum Claude Code'u Anthropic'in resmî komutuyla Ubuntu'ya kendisi kuruyor. OpenCode yine sabit sürüm ve SHA-512 doğrulamasıyla geliyor, glibc-runner kalktı.
- Sistem kontrolünde yeni "ubuntu" satırı; Claude Code ve OpenCode ipuçları kuruluma yönlendiriyor.
- Kurulum rehberi güncellendi: Claude Code ve OpenCode "Ocder kurar", Codex Ubuntu'da resmî komutla kuruluyor.
- Daha önce kurduysan Ubuntu'yu almak için kurulumu bir kez yeniden çalıştır. İlk kurulum yaklaşık 1 GB indirir.

### Kurulum rehberi
- Yardım ekranında yeni "Kurulum rehberi": OpenCode, Claude Code, OpenAI Codex CLI, Gemini CLI ve Google Antigravity'nin
  Termux'a nasıl kurulduğu. Her komut kendi kutusunda, yanında Kopyala düğmesiyle. Komutlar üreticinin resmî belgesinden ya da
  Termux paket deposundan; resmî Android/Termux desteği olmayan araçlarda (Claude Code, Antigravity) bu açıkça yazıyor.
- Yeni hesap ve API anahtarı pencerelerinde sağlayıcının yanındaki "i" düğmesi seçili sağlayıcının kurulum adımlarını açıyor.

### Görünüm
- Görsel kimlik baştan yenilendi ("Şerit"). Yeni logo: dört yatay şeride bölünmüş kalın bir "O"; her şerit tek daemon'da
  yan yana çalışan bir ajan, sağdaki yeşil parça o an çalışan iş. Uygulama simgesi (siyah zemin), tek renkli tema simgesi,
  bildirim simgesi (üç şeritli sade sürüm), uygulama içi logo ve "ocder" yazı logosu aynı çizimden.
- Android 12+ açılış ekranında şeritler yukarıdan aşağı sırayla belirir; açılış zemini telefonun açık/koyu temasına uyar.
- Yeni palet: saf siyah zemin, kâğıt beyazı yazı (#ECEFEA), sinyal yeşili (#3CCB7F) ana renk; kırmızı yalnızca hata için.
- Yeni yazı tipleri (uygulamaya gömülü, OFL): arayüz Instrument Sans, büyük başlık ve sayılar onun dar kesimi;
  terminal, komut ve kayıtlar JetBrains Mono.
- Kendi simge takımı: alt çubuk, menüler ve düğmelerdeki simgeler tek çizgi kalınlığında yeniden çizildi.
- Kutulu kartlar kalktı: listeler ince çizgiyle ayrılıyor. Alt çubukta seçili sekmenin üstünde kısa yeşil bir şerit beliriyor.
- Sohbet sade: senin mesajın sağda dolgulu, hesabın yanıtı kutusuz ve solunda ince şeritle; "yazıyor" göstergesi üç kısa şerit.
- Ayarlar, kurulum, depolar ve otomasyondaki uzun açıklamalar ekrandan "i" düğmelerine taşındı.
- Animasyonlar kısaldı (150-260 ms); boş ekranlardaki süzülen simge ve logodaki sürekli yanıp sönme kalktı.
- Özet ekranı sadeleşti: renkli üst kart yerine düz başlık, sayaçlar yalnızca sayı ve küçük bir nokta. Bağlantı yokken "Daemon çalışıyor" yazmıyor.
- Hesap ve API anahtarı formları düzenlendi: tüm kutular aynı genişlik ve boyda, seçimler açılır kutu; nasıl/neden açıklamaları ekranda değil, alanların yanındaki "i" düğmelerinde.
- AMOLED uyumlu koyu tema (saf siyah zemin) varsayılan; Sistem / Açık / Koyu seçimi ve Android 12+ için duvar kâğıdı renkleri.

### Kurulum
- Bağlantı: kurulumdan sonra daemon her zaman yeniden başlatılıp eşleştirilir (eski sürüm çalışıyorsa yeni JAR açılır).
  Daemon anahtarı reddederse (401, ör. uygulama yeniden kurulunca) uygulama kendisi yeniden eşleştirir; olmazsa daemon'u
  yeniden başlatıp tekrar dener. Üst şerit "ulaşılamıyor" ile "çalışıyor ama tanımıyor"u ayırır ve sebebi yazar.
- Eski daemon sorunu: yeni kurulumdan sonra Termux'ta eski daemon (ör. 1.1.16) çalışmaya devam ediyor, `start.sh` "zaten çalışıyor"
  deyip yeni JAR'ı hiç açmıyordu; eski daemon yeni uç noktaları bilmediği için uygulama bağlanamıyordu. `start.sh` artık çalışan
  daemon'un hangi JAR'la açıldığını kaydeder, JAR değiştiyse eskisini kapatıp yenisini açar. Uygulama da daemon sürümünü kendi
  sürümüyle her açılışta ve bağlanmada karşılaştırır: daemon eskiyse APK'daki JAR'ı Termux'a kendisi verir (`upgrade.sh`,
  paket kurmaz; veritabanı, anahtarlar ve ayarlar kalır), eski süreci kapatıp yenisini açar ve yeniden eşleştirir. Bu da
  olmazsa üstte "Güncelle" düğmeli bir şerit gösterir.
- "Yeniden kontrol et" artık gerçekten kontrol eder: bağlantıyı baştan kurar, gerekirse eşleştirir ve sonucu söyler.
- Güncelleme düzeltmesi: yeni APK eski sürümün üzerine kurulmuyordu, çünkü CI her sürümü farklı, rastgele bir debug
  anahtarıyla imzalıyordu. Artık her debug APK repodaki sabit `app/debug.keystore` ile imzalanır, kurulum gerekmez; imza
  parmak izi Actions özetinde ve `SIGNING-CERT-SHA256.txt` dosyasında görünür, PR denetimi değişirse durur. GitHub Secrets ile
  gizli anahtar isteğe bağlıdır (`scripts/imza-anahtari.sh`).
- Daemon artık APK'nın içinde geliyor; "Kur" onu GitHub Releases'ten indirmiyor. Panel JAR'ı kurulum süresince yalnızca
  127.0.0.1'de, tahmin edilemeyen bir adresle Termux'a verir; betik SHA-256'yı doğrular. Depo gizli olsa da kurulum çalışır.

### Yeni ekranlar
- **Özet:** durum, sayaçlar, kararını bekleyenler, hızlı işlemler, son hareketler ve "Başlarken" rehberi.
- **Tanıtım:** ilk açılışta üç sayfa.
- **Yardım:** sistem kontrolü ve sık sorulanlar.

### Kolaylıklar
- Kurulum her adımda tek ana düğmeye indi; izin verilince kurulum kendiliğinden başlar. Pil tasarrufu ipucu ve kayıt paylaşma eklendi.
- Bağlantı kısa süre koparsa kurulum ekranına atlanmaz; üstte bir şerit gösterilir.
- Depolarda arama ve hesaba göre süzme; GitHub bağlıysa liste kendiliğinden yüklenir.
- Pano'da hedef ilerleme çubuğu, görevleri aç/kapa, onaylarda dokunsal geri bildirim, hedef için eksik olanı gösteren kart.
- Sohbette baloncuklar, "yazıyor" göstergesi ve hazır istemler; terminalde hazır komutlar.
- Playbook ve eşleşme silme artık onay soruyor.
- Ekran görüntüsü engeli (isteğe bağlı).

### Daemon
- `GET /doctor` ve `ocder doctor`: Java, git, gh, OpenCode, Claude Code, `~/.ocder` izinleri ve depolama erişimi denetimi.

### Geliştirme
- Panel için birim testleri (`:app:testDebugUnitTest`) PR denetiminde ve ana derlemede çalışır.
