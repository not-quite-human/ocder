# Değişiklik notları

## Yayınlanmamış

### Görünüm
- Yeni uygulama simgesi: beyaz zemin, mor yörünge, üç ajan ve `>_`. Uyarlanabilir simge, tek renkli tema simgesi, yuvarlak simge, açılış ekranı ve bildirim simgesi.
- AMOLED uyumlu koyu tema (saf siyah zemin) varsayılan; Sistem / Açık / Koyu seçimi ve Android 12+ için duvar kâğıdı renkleri.
- Tüm ekranlar ortak bileşenlerle yenilendi: ince çerçeveli kartlar, durum etiketleri, boş liste ekranları, yumuşak geçişler.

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
