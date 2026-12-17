# Ocder: Claude için çalışma notları

## Önce bunlar (her oturumda, her işte)
1. **Okuma sırası:** önce `ILERLEME.md` (nerede kaldık), sonra `HARITA.md` (hangi dosya ne iş yapar).
   Yalnızca işin gerektirdiği dosyaları aç; projeyi baştan tarama, geniş arama yapma.
2. **PR akışı (`pr-akisi` skill'i):** her görev için tek dal ve tek PR. PR'ı açınca auto-merge'ü de aç; CI yeşil olunca GitHub birleştirir.
   PR'ı elle birleştirme. CI kırmızıysa kök nedeni bulup düzelt ve kullanıcıya tek satırla haber ver. CI yeşil olmadan "bitti" deme.
3. **Soru sorma:** kullanıcıya yalnızca geri alınamayan ya da hedefi değiştiren bir karar için sor. Tek soru sor ve önerini de yaz.
   Geri kalan her şeye kendin karar ver ve ne yaptığını tek cümleyle söyle. Gereksiz soru hem zaman hem token kaybıdır.
4. **İş bitince:** `ILERLEME.md`'yi aynı PR'da güncelle. Kullanıcıya görünen değişiklikleri `CHANGELOG.md`'de "Yayınlanmamış" başlığının altına yaz.
   Dosya ekler, siler ya da taşırsan `HARITA.md`'yi de güncelle.
5. **Dil:** arayüz metinleri, kod yorumları, commit mesajları, PR açıklamaları ve belgeler Türkçe.
   Commit mesajı `Alan: ne değişti` biçiminde yazılır, ör. `Daemon: ...`, `Panel: ...`, `Kurulum: ...`, `Belgeler: ...`.

## Komutlar
PR denetiminin (`.github/workflows/pr.yml`) çalıştırdıkları (JDK 21 ve Android SDK gerekir):
```
./gradlew --no-daemon :shared:test :daemon:test :daemon:fatJar :app:testDebugUnitTest :app:assembleDebug
bash scripts/test-termux.sh
```
Android SDK yoksa yalnızca daemon ve shared:
```
./gradlew --no-daemon -Pocder.skipAndroid=true :shared:test :daemon:test :daemon:fatJar
```
Tek test sınıfı: `./gradlew --no-daemon :daemon:test --tests 'dev.ocder.daemon.board.BoardTest'`

## Dokunma
- **İmza:** `app/debug.keystore` ve `app/build.gradle.kts`'teki imza ayarı değişmez. İmza değişirse yeni APK telefondaki sürümün üzerine kurulmaz.
  PR denetimi sertifikayı (SHA-256 `15ffb2a5…d51a`) kontrol eder. Başka anahtar dosyası (`.jks`, `.keystore`, `.p12`, `.pem`) ya da API anahtarı ekleme.
- **Güvenlik:** daemon yalnızca `127.0.0.1:7420`'yi dinler ve Bearer token ister. Komutlar argv ile çalışır, kabuk dizesi kullanılmaz.
  Log ve olaylar maskelemeden (`shared/Mask.kt`) geçer. Bunları gevşetme.
- **Daemon ile panel aynı sürümdür:** `bundleDaemon` her derlemede `:daemon:fatJar`'ı APK'ya gömer. `install.sh` JAR'ı SHA-256 ile doğrular.
  `upgrade.sh` eski daemon'u APK'daki yenisiyle değiştirir; `~/.ocder` olduğu gibi kalır. Bu zinciri bozma.

## Proje kısaca
Ocder, telefonda birden çok yapay zekâ hesabını tek yerden yöneten bir Android uygulaması. Bütün mantık Termux'taki tek daemon'dadır (`daemon/`).
Android uygulaması (`app/`) bu daemon'un ince panelidir. İki tarafın ortak modelleri `shared/` altındadır. Ayrıntı için: `HARITA.md`, `README.md`, `YOL_HARITASI.md`.
- `main`'e her push (`build.yml`) testleri çalıştırır ve `v1.1.<n>` "latest" release çıkarır. Yani birleştirilen her PR telefona yeni bir sürüm olarak gider.
- Termux betiklerini (`termux/`) değiştirirsen `scripts/test-termux.sh`'i çalıştır; gerekiyorsa testi genişlet.
- Ekran dışı kurallar `app/.../ui/UiLogic.kt`'ye yazılır ve birim testlidir. Yeni mantığı ekrana değil buraya koy.

## Arayüz
Logoya, renge ya da yazı tipine dokunmadan önce `docs/marka/serit.md`'yi oku. Kısaca:
- Renkler yalnızca `ui/Theme.kt`'deki `Brand` ve `StatusColors`'tan alınır. Kırmızı yalnızca hata için kullanılır. Gölge ve degrade yok.
- Yazı tipi olarak `OcderSans`, `OcderDisplay` ve `OcderMono` kullanılır, `FontFamily.Monospace` kullanılmaz. Simgeler `ui/OcderIcons.kt`'den gelir.
- Ekranlar `ui/Components.kt`'deki bileşenlerle kurulur. Ekranda kısa etiket ve tek cümle olur; "nasıl" ve "neden" anlatan metin `InfoButton`'ın arkasına konur.
- Metinler doğrudan Kotlin'de yazılır, `strings.xml` kullanılmaz.

## Kurulum rehberi (`ui/InstallGuides.kt`)
Komutları yalnızca üreticinin resmî belgesinden ya da Termux'un paket deposundan al, uydurma. Resmî Android/Termux desteği yoksa rehberde bunu açıkça yaz.

## Skill'ler (`.claude/skills/`)
- `pr-akisi`: commit, PR, CI ve birleştirme adımları.
- `systematic-debugging`: bir hata ya da başarısız test görünce, düzeltme önermeden önce.
- `verification-before-completion`: "bitti" ya da "düzeldi" demeden önce.
- `jetpack-compose-performance`: panelde yavaşlık ya da gereksiz recomposition varsa.
- `skill-creator`: yeni bir proje skill'i yazarken ya da var olanı düzeltirken.
