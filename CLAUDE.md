# Ocder: Claude için çalışma notları

Ocder, telefonda birden çok yapay zekâ hesabını (OpenCode, Claude Code, Gemini, ChatGPT ve Claude API) tek yerden yöneten bir Android uygulamasıdır.
Bütün mantık Termux'ta çalışan tek bir daemon'dadır; Android uygulaması bu daemon'un ince panelidir.
Ayrıntı: [README.md](README.md), plan: [YOL_HARITASI.md](YOL_HARITASI.md), görsel kimlik: [docs/marka/serit.md](docs/marka/serit.md).

## Yapı
- `app/`: Jetpack Compose panel (`dev.ocder.app`).
  - `ui/`: ekranlar. Ortak bileşenler `Components.kt`, tema `Theme.kt`, simgeler `OcderIcons.kt`.
  - `ui/UiLogic.kt`: ekran dışı kurallar, birim testli. Yeni mantığı ekrana değil buraya koy.
  - `ui/InstallGuides.kt`: yapay zekâ araçlarının Termux kurulum rehberi (veri); ekranı `InstallGuideUi.kt`, testi `InstallGuidesTest`.
  - `data/DaemonClient.kt` daemon istemcisi, `termux/` Termux kurulumu ve güncellemesi, `notify/` bildirimler.
- `daemon/`: Termux'ta çalışan Kotlin/Ktor sunucusu (`dev.ocder.daemon`). Yalnızca `127.0.0.1:7420`'yi dinler, Bearer token ister.
  Pano, OpenCode/Claude Code/API sağlayıcıları, yönlendirme, bütçe, playbook'lar, onay kuralları, GitHub, MCP ve sistem kontrolü (`Doctor.kt`) burada.
- `shared/`: iki tarafın ortak DTO'ları (`Api.kt`) ve anahtar maskeleme (`Mask.kt`).
- `termux/`: `install.sh`, `upgrade.sh`, `start.sh`, `stop.sh`, `pair.sh`, `account.sh`. APK'nın assets'ine girer; uygulama bunları Termux'ta `RUN_COMMAND` ile çalıştırır.
- `scripts/`: `test-termux.sh` (Termux betiklerinin davranış testi), `imza-anahtari.sh` (isteğe bağlı gizli anahtar).

## Daemon APK'nın içinde
- `app/build.gradle.kts`'teki `bundleDaemon` her derlemede taze `:daemon:fatJar` çıktısını APK'nın assets'ine koyar. Daemon ayrıca indirilmez.
- Kurulumda uygulama JAR'ı kısa süreliğine yalnızca `127.0.0.1`'de sunar; `install.sh` onu SHA-256 ile doğrulayıp `~/.ocder/bin`'e koyar.
- Otomatik güncelleme: uygulama güncellenip Termux'ta eski sürüm daemon çalışıyorsa panel bunu fark eder, `upgrade.sh` ile APK'daki yeni JAR'ı yerleştirir ve daemon'u yeniden başlatır.
  Veritabanı, anahtarlar ve ayarlar (`~/.ocder`) olduğu gibi kalır. Bu zinciri bozma; daemon ile panel aynı sürümle derlenir.

## Derleme ve test
JDK 21 ve Android SDK gerekir. PR denetiminin (`.github/workflows/pr.yml`) çalıştırdığı komutlar:

```
./gradlew --no-daemon :shared:test :daemon:test :daemon:fatJar :app:testDebugUnitTest :app:assembleDebug
bash scripts/test-termux.sh
```

Android SDK'sı olmayan ortamda yalnızca daemon ve shared için:

```
./gradlew --no-daemon -Pocder.skipAndroid=true :shared:test :daemon:test :daemon:fatJar
```

PR denetimi ayrıca APK imzasının sabit debug anahtarıyla yapıldığını ve repoya anahtar ya da sır girmediğini kontrol eder.

## CI ve sürüm
- `main`'e her push (`.github/workflows/build.yml`): testler, Termux betik testi, `ocder-daemon.jar`, daemon gömülü debug APK ve `v1.1.<n>` sürümüyle "latest" release.
- Yani birleştirilen her PR telefona yeni bir sürüm olarak gider. Kullanıcıya görünen değişiklikleri `CHANGELOG.md`'de "Yayınlanmamış" altına yaz.

## İmza
- Debug APK'lar repodaki sabit `app/debug.keystore` ile imzalanır (sertifika SHA-256 `15ffb2a5…d51a`, PR denetiminde sabit).
- Bu dosyaya ve `app/build.gradle.kts`'teki imza ayarına dokunma: imza değişirse yeni APK telefondaki sürümün üzerine kurulmaz.
- Başka anahtar dosyası (`.jks`, `.keystore`, `.p12`, `.pem`) ya da API anahtarı ekleme.

## Tasarım: "Şerit"
Ayrıntılar [docs/marka/serit.md](docs/marka/serit.md)'de; logoya, renge ya da yazıya dokunmadan önce oku.

- **Renk:** koyu tema AMOLED saf siyah (`#000000`) zemin ve kâğıt beyazı yazı. Tek vurgu sinyal yeşili (ana eylem, seçili, "çalışıyor").
  Kırmızı yalnızca hata. Amber ve mavi yalnızca küçük durum noktaları ve çiplerde. Gölge ve degrade yok.
  Renkler `ui/Theme.kt`'deki `Brand` ve `StatusColors`'ta; yeni renk ekleme, bunları kullan.
- **Yazı:** arayüz `OcderSans`/`OcderDisplay` (Instrument Sans), komut, terminal ve kayıt metni `OcderMono` (JetBrains Mono). `FontFamily.Monospace` kullanma.
- **Bileşenler:** sade ve az. Yeni ekranlar `Components.kt`'dekilerle kurulur: `OcderCard` (ince çizgili liste öğesi), `Panel`, `ExpandableSection`,
  `PickerField`, `StatusChip`, `InfoButton`, `TitleWithInfo`, `BrandMark`. Kutu yerine ince çizgi.
- **Açıklamalar:** ekranda yalnızca kısa etiket ve tek cümle. "Nasıl" ve "neden" anlatan her metin `InfoButton`'ın ("i") arkasına konur.
- **Simgeler:** `ui/OcderIcons.kt`'den. Material simge paketinden yeni simge ekleme; gerekirse aynı çizgi dilinde oraya çiz.
- **Hareket:** animasyonlar kısa (150-260 ms).

## Kurulum rehberi
- Yardım > Kurulum rehberi ve yeni hesap penceresindeki sağlayıcının "i" düğmesi `InstallGuides.kt`'deki verileri gösterir.
- Komutları yalnızca üreticinin resmî belgesinden ya da Termux'un paket deposundan al; uydurma. Resmî Android/Termux desteği yoksa rehberde açıkça yaz.
- Claude Code adımı, sistem kontrolünün (`Doctor.kt`) önerdiği npm komutuyla aynı kalmalı; test bunu denetler.

## Kurallar
- **Termux betikleri:** değiştirirsen `scripts/test-termux.sh`'i çalıştır, gerekiyorsa testi genişlet.
- **Güvenlik:** daemon yalnızca 127.0.0.1'i dinler; komutlar argv ile çalışır (kabuk dizesi yok); log ve olaylar maskelemeden geçer. Bunları gevşetme.
- **Dil:** arayüz metinleri Türkçe ve doğrudan Kotlin'de yazılı (strings.xml yok). Kod yorumları, commit mesajları, PR açıklamaları ve belgeler Türkçe.
  Commit mesajları `Alan: ne değişti` biçiminde (ör. `Daemon: ...`, `Panel: ...`, `Kurulum: ...`, `Belgeler: ...`).
- **İş akışı:** her görev için tek dal ve tek PR. CI yeşil olmadan "bitti" deme. PR'ı birleştirme; birleştirmeyi kullanıcı yapar.
