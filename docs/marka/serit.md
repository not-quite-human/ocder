# Ocder görsel kimliği: "Şerit"

![Şerit: logo, yapı ızgarası, palet ve yazı](serit.png)

## Fikir

Ocder, telefonda tek bir daemon'un içinde yan yana koşan ajanların panelidir. Logo bunu tek şekilde söyler:
kalın bir **O**, yatay boşluklarla dört şeride bölünmüş. Her şerit bir ajan; sağdaki tek yeşil parça o an çalışan iş.
Başka süs yok. Aynı şerit dili arayüzde tekrar eder: alt çubukta seçili sekmenin üstündeki kısa yeşil çizgi,
tanıtım sayfalarının göstergesi, sohbetteki yanıt çizgisi ve "yazıyor" göstergesi.

Görünüm bilerek sessiz: saf siyah zemin, kâğıt beyazı yazı, tek vurgu rengi. Renk bir şey anlatmıyorsa kullanılmaz.
Kutular yerine ince çizgiler, gölge ve degrade yok. Uzun açıklamalar ekranda değil, "i" düğmelerinin arkasında.

## Logo ölçüleri

108'lik tuval (uyarlanabilir simge), merkez 54,54.

| Ölçü | Değer |
|---|---|
| Dış yarıçap | 30 (güvenli alan 33'ün içinde) |
| İç yarıçap | 17 (delik kenarları boşluklara denk gelir) |
| Şeritler | y 24-36, 40-52, 56-68, 72-84 (12 kalın, 4 boşluk) |
| Yeşil parça | üçüncü şeridin sağ yarısı |

Parçalar altı ayrı yoldur (üst, ikinci şerit sol/sağ, üçüncü sol/sağ, alt). Aynı yollar şu dosyalarda:

- `app/src/main/res/drawable/ic_launcher_foreground.xml`: uygulama simgesi, siyah zemin (`@color/ic_bg`).
- `app/src/main/res/drawable/ic_launcher_monochrome.xml`: Android 13+ temalı simge.
- `app/src/main/res/drawable/splash_logo.xml`: Android 12+ açılış; şeritler 0, 90, 180, 270 ms'de belirir, yeşil parça 380 ms'de.
- `app/src/main/java/dev/ocder/app/ui/Components.kt` > `BrandMark`: uygulama içi logo, renkleri temadan alır.

Bildirim simgesi (`ic_notification.xml`) 24dp'de okunsun diye üç şeritli sade sürümdür: R 10, r 4.5.

Kullanım: logo en az 16dp. Çevresinde en az bir şerit kalınlığı (logo boyunun 1/5'i) boşluk. Şeritler döndürülmez,
renkleri değiştirilmez; yeşil parça hep aynı yerde durur. Açık zeminde şeritler mürekkep (`#0B0D0C`), yeşil `#127A44`.

Yazı logosu: küçük harf `ocder`, Instrument Sans Bold, %84 genişlik (`Wordmark`).

## Renk

Renkler `ui/Theme.kt`'de (`Brand`, `StatusColors`). Yeni renk eklemek yerine bunları kullan.

| Ad | Koyu | Açık | Rol |
|---|---|---|---|
| Zemin | `#000000` | `#F6F7F4` | arka plan, yüzey |
| Yazı | `#ECEFEA` | `#0B0D0C` | metin, logo şeritleri |
| İkincil | `#8C928D` | `#5A605C` | açıklama, pasif simge |
| Çizgi | `#23272A` | `#DDE0DB` | ayırıcı (yalnızca yapı) |
| Kenarlık | `#5E6460` | `#7E8480` | metin kutusu kenarı (zemine karşı 3:1) |
| Sinyal | `#3CCB7F` | `#127A44` | ana eylem, seçili, "çalışıyor" |
| Hata | `#F0524A` | `#C4302B` | yalnızca hata |

Amber (`#E8A33D`) ve mavi (`#6AA6F0`) yalnızca küçük durum noktalarında ve çiplerde: bekleyen ve çalışan işler.

## Yazı

- **Instrument Sans** (değişken, OFL): arayüzün tamamı. Başlıklar ve büyük sayılar %84 genişlikte (`OcderDisplay`).
- **JetBrains Mono** (değişken, OFL): yalnızca terminal, komut, kod ve kayıt metni (`OcderMono`).

Ölçek 1.2 oranlı: 12 · 14 · 16 · 20 · 24 · 28 · 34 · 40. Gövde satır aralığı 1.5. Büyük harfli etiket yok.
Lisans metinleri: [lisanslar/](lisanslar/).

## Biçim ve hareket

- Köşeler hiyerarşiye göre: çip 6, alan ve düğme 10, iç yüzey 14, pencere 20.
- Listeler kutusuz; öğeler üstlerindeki ince çizgiyle ayrılır (`OcderCard`). İç içe gruplar dolgulu `Panel`.
- Simgeler `ui/OcderIcons.kt`: 24'lük ızgara, 1.75 çizgi, yuvarlak uç, dolgu yok.
- Geçişler 150-260 ms. Sürekli hareket yalnızca "meşgul" durum noktası ve "yazıyor" göstergesinde.
- Dokunma alanı en az 48dp.
