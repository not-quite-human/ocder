# Değişiklik notları

## Yayınlanmamış

### Görünüm
- Yeni sade renk düzeni: AMOLED siyah zemin, beyaz yazı, ana renk yeşil, marka ve hata rengi kırmızı. Mor/mavi geçişler kalktı;
  sarı, mavi gibi renkler yalnızca küçük durum noktalarında ve çiplerde.
- Yeni logo: siyah zemin üzerinde beyaz `>`, yeşil imleç `_` ve kırmızı nokta. Uyarlanabilir simge, tek renkli tema simgesi, açılış ekranı ve bildirim simgesi aynı çizimden;
  uygulama içinde imleç yavaşça yanıp söner.
- Özet ekranı sadeleşti: renkli üst kart yerine düz başlık, sayaçlar yalnızca sayı ve küçük bir nokta. Bağlantı yokken "Daemon çalışıyor" yazmıyor.
- Hesap ve API anahtarı formları düzenlendi: tüm kutular aynı genişlik ve boyda, seçimler açılır kutu; nasıl/neden açıklamaları ekranda değil, alanların yanındaki "i" düğmelerinde.
- AMOLED uyumlu koyu tema (saf siyah zemin) varsayılan; Sistem / Açık / Koyu seçimi ve Android 12+ için duvar kâğıdı renkleri.
- Tüm ekranlar ortak bileşenlerle yenilendi: ince çerçeveli kartlar, durum etiketleri, boş liste ekranları, yumuşak geçişler.

### Kurulum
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
