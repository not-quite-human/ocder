# Değişiklik notları

## Yayınlanmamış

### Görünüm
- Yeni sade renk düzeni: AMOLED siyah zemin, beyaz yazı, ana renk yeşil, marka ve hata rengi kırmızı. Mor/mavi geçişler kalktı;
  sarı, mavi gibi renkler yalnızca küçük durum noktalarında ve çiplerde.
- Yeni logo: beyaz zemin üzerinde kalın, pürüzsüz siyah bir "O"; ardından yeşil terminal imleci "_" (O yazılmış, imleç bekliyor)
  ve sağ üstte kırmızı "canlı" noktası (arka planda çalışan daemon). Uyarlanabilir simge, tek renkli tema simgesi, açılış ekranı,
  bildirim simgesi ve uygulama içi işaret aynı çizimden; uygulama içinde imleç yanıp söner, nokta nabız atar.
- Özet ekranı sadeleşti: renkli üst kart yerine düz başlık, sayaçlar yalnızca sayı ve küçük bir nokta. Bağlantı yokken "Daemon çalışıyor" yazmıyor.
- Hesap ve API anahtarı formları düzenlendi: tüm kutular aynı genişlik ve boyda, seçimler açılır kutu; nasıl/neden açıklamaları ekranda değil, alanların yanındaki "i" düğmelerinde.
- AMOLED uyumlu koyu tema (saf siyah zemin) varsayılan; Sistem / Açık / Koyu seçimi ve Android 12+ için duvar kâğıdı renkleri.
- Tüm ekranlar ortak bileşenlerle yenilendi: ince çerçeveli kartlar, durum etiketleri, boş liste ekranları, yumuşak geçişler.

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
