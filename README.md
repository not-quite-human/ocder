# Ocder

Birden fazla **OpenCode** hesabını tek Android uygulamasından, **Termux** üzerinden yönetmek için Kotlin + Jetpack Compose uygulaması.

## Özellikler
- **Hesap değiştirici (sol üst):** her hesapta aynı arayüz; listeden hesap seç veya **+ Yeni hesap** aç.
- **İkinci hesap uyarısı:** "Hesaplarınız tehlikede olabilir" + *Bir daha gösterme*.
- **Tam izolasyon:** her hesabın kendi OpenCode ortamı vardır (`~/.ocder/accounts/<id>/` altında ayrı `XDG_*` dizinleri → ayrı giriş, ayrı oturumlar).
- **Aynı anda sınırsız hesap:** her hesabın kendi kuyruğu vardır, hesaplar birbirinden bağımsız paralel çalışır.
- **Sohbet:** her hesaba `opencode run` ile mesaj gönderir; oturum `-c` ile sürdürülür.
- **Terminal:** hesabın ortamında komut çalıştır; **Giriş** (`opencode auth login`) ve **Termux'ta aç** (hesabın ortamıyla etkileşimli kabuk) düğmeleri.
- **Ekip / ajanlar arası iletişim:** ortak bir görev ver; ajanlar yanıtlarında şu bloğu yazarak birbirine mesaj atar, Ocder yönlendirir:
  ```
  @ocder->HESAP_ADI
  mesaj
  @end
  ```
  (`all` = herkese). Döngüye karşı "en fazla atlama" sınırı vardır. Örnek: Download klasöründeki bir projede, farklı OpenCode API anahtarlarına bağlı DeepSeek modelleri olan hesaplar birlikte çalışır.

## Termux kurulumu
```sh
mkdir -p ~/.termux && echo "allow-external-apps=true" >> ~/.termux/termux.properties
termux-setup-storage
```
Termux'u kapatıp aç, Ocder'a "Termux: komut çalıştır" iznini ver, OpenCode'u kur ve Terminal sekmesinden **Kurulum** ile kontrol et.
Proje klasörü Download ise: `/storage/emulated/0/Download/<proje>`.

> Aynı klasörde birden fazla ajan aynı anda dosya düzenler; çakışmayı azaltmak için ekip görevinde işi dosya/klasör bazında bölmelerini iste ya da `git worktree` kullan.

## Derleme (GitHub Actions)
`main`'e her push'ta `.github/workflows/build.yml` debug APK derler ve **Releases**'e `v1.0.<run>` olarak yükler (son sürüm = latest).
APK, repoda duran sabit `app/debug.keystore` ile **debug imzalıdır**; böylece yeni sürümler eskisinin üstüne güncelleme olarak kurulur.

Yerelde: `gradle assembleDebug` (JDK 17, Android SDK 34).
