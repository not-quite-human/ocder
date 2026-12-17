# Ocder: Claude için çalışma notları

Ocder, telefonda birden çok OpenCode hesabını (ve Gemini, ChatGPT, Claude API hesaplarını) tek yerden yöneten bir Android uygulamasıdır.
Ajanlar Termux'ta çalışan tek bir daemon'da koşar; Android uygulaması bu daemon'un ince panelidir.
Ayrıntı: [README.md](README.md), plan: [YOL_HARITASI.md](YOL_HARITASI.md), tasarım: [docs/superpowers/specs](docs/superpowers/specs/).

## Modüller
- `app/`: Jetpack Compose panel (`dev.ocder.app`). Ekranlar `ui/`, daemon istemcisi `data/DaemonClient.kt`, Termux kurulumu `termux/`, bildirimler `notify/`.
  Ekran dışı kurallar `ui/UiLogic.kt`'de ve birim testli; yeni mantığı oraya koy ki test edilebilsin.
- `daemon/`: Termux'ta çalışan Kotlin/Ktor sunucusu (`dev.ocder.daemon`), yalnızca `127.0.0.1:7420`, Bearer token ister.
  Pano, OpenCode/Claude Code/API sağlayıcıları, yönlendirme, bütçe, playbook'lar, onay kuralları, GitHub ve MCP burada.
- `shared/`: iki tarafın ortak DTO'ları (`Api.kt`), anahtar maskeleme (`Mask.kt`).
- `termux/`: `install.sh`, `start.sh`, `stop.sh`, `upgrade.sh`, `pair.sh`, `account.sh`. APK'nın assets'ine girer, uygulama bunları Termux'ta `RUN_COMMAND` ile çalıştırır.
- `scripts/`: `test-termux.sh` (Termux betiklerinin davranış testi), `imza-anahtari.sh` (isteğe bağlı gizli anahtar).

## Derleme ve test
JDK 21 ve Android SDK gerekir. PR denetiminin (`.github/workflows/pr.yml`) çalıştırdığı komutlar:

```
./gradlew --no-daemon :shared:test :daemon:test :daemon:fatJar :app:testDebugUnitTest :app:assembleDebug
bash scripts/test-termux.sh
```

Android SDK'sı olmayan ortamda yalnızca daemon ve shared için `-Pocder.skipAndroid=true` ekle (`:app` dahil edilmez):

```
./gradlew --no-daemon -Pocder.skipAndroid=true :shared:test :daemon:test :daemon:fatJar
```

PR denetimi ayrıca APK imzasının sabit debug anahtarıyla yapıldığını ve repoya anahtar ya da sır girmediğini kontrol eder.

## Sürüm akışı
`main`'e her push (`.github/workflows/build.yml`): testler, `ocder-daemon.jar`, daemon JAR'ı gömülü debug APK ve `v1.1.<n>` "latest" release.
Yani birleştirilen her PR telefona yeni bir sürüm olarak gider. Kullanıcıya görünen değişiklikleri `CHANGELOG.md`'de "Yayınlanmamış" altına yaz.

## Kurallar
- **İmza:** debug APK'lar repodaki `app/debug.keystore` ile imzalanır (sertifika SHA-256 `15ffb2a5…d51a`, PR denetiminde sabit).
  Bu dosyayı ve `app/build.gradle.kts`'teki imza ayarını değiştirme: imza değişirse yeni APK telefondaki sürümün üzerine kurulmaz.
  Başka anahtar dosyası (`.jks`, `.keystore`, `.p12`, `.pem`) ya da API anahtarı ekleme.
- **Daemon JAR'ı APK'nın içindedir:** `app/build.gradle.kts`'teki `bundleDaemon` her derlemede taze `:daemon:fatJar` çıktısını assets'e koyar; kurulum internetten indirmez, SHA-256 ile doğrular. Bu zinciri bozma.
- **Termux betikleri:** kurulum, başlatma, durdurma ve güncelleme telefonda bunlarla yapılır. Değiştirirsen `scripts/test-termux.sh`'i çalıştır ve gerekiyorsa testi genişlet.
- **Güvenlik:** daemon yalnızca 127.0.0.1'i dinler; komutlar argv ile çalışır (kabuk dizesi yok); log ve olaylar maskelemeden geçer. Bunları gevşetme.
- **Dil:** arayüz metinleri Türkçe ve doğrudan Kotlin'de yazılı (strings.xml yok). Kod yorumları, commit mesajları, PR açıklamaları ve belgeler Türkçe.
  Commit mesajları `Alan: ne değişti` biçiminde (ör. `Daemon: ...`, `Panel: ...`, `Kurulum: ...`).
- **İş akışı:** her görev için tek dal ve tek PR. CI yeşil olmadan "bitti" deme. PR'ı birleştirme; birleştirmeyi kullanıcı yapar.

## Tasarım
- Görsel kimlik "Şerit": ölçüler, palet, yazı ve kurallar [docs/marka/serit.md](docs/marka/serit.md)'de. Logoya ya da renklere dokunmadan önce oku.
- Arayüz ya da görsel işte `.claude/skills` altındaki skill'leri kullan: `frontend-design` (ekranlar, bileşenler, tipografi), `canvas-design` (afiş, görsel, statik tasarım).
- Görünüm sade: AMOLED saf siyah (`#000000`) zemin, kâğıt beyazı yazı, tek vurgu sinyal yeşili; kırmızı yalnızca hata. Amber ve mavi yalnızca küçük durum işaretlerinde.
  Renkler `app/src/main/java/dev/ocder/app/ui/Theme.kt`'deki `Brand` ve `StatusColors`'ta; yeni renk eklemek yerine bunları kullan.
- Yazı: arayüz `OcderSans`/`OcderDisplay` (Instrument Sans), terminal ve kayıt metni `OcderMono` (JetBrains Mono). `FontFamily.Monospace` kullanma.
- Simgeler `ui/OcderIcons.kt`'den; Material simge paketinden yeni simge ekleme, gerekirse aynı çizgi dilinde oraya çiz.
- Ortak bileşenler `ui/Components.kt`'de (`OcderCard` çizgili liste öğesi, `Panel`, `InfoButton`, `BrandMark`...); yeni ekranlar bunlarla kurulur.
  Uzun açıklama ekrana yazılmaz, `InfoButton`'a konur. Animasyonlar kısa (150-260 ms).
