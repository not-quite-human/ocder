---
name: pr-akisi
description: Ocder'da bir işi daldan PR'a ve birleşmeye götürme akışı. Kod ya da belge değişikliğini commit'lemeden, PR açmadan, CI kırmızı olunca ya da PR birleşince kullan.
---

# Ocder PR akışı

Kural: her görev tek dal ve tek PR'dır. PR'ı elle birleştirme. Birleştirmeyi GitHub'ın auto-merge'ü ya da kullanıcı yapar.

## 1. Dal
- Güncel `main`'den dal aç. Oturum sana bir dal adı verdiyse onu kullan.
- Önceki PR'ın dalı birleştiyse aynı dalı güncel `main`'den yeniden başlat. Birleşmiş PR'ı yeniden kullanma.

## 2. Değişiklik
- Yalnızca `HARITA.md`'nin gösterdiği dosyaları aç.
- Aynı PR'da şunları güncelle:
  - `ILERLEME.md`: "Şu an" bölümü, adım kutuları ve günlüğün en üstüne bir satır.
  - `CHANGELOG.md` > "Yayınlanmamış": yalnızca kullanıcıya görünen değişiklikler.
  - `HARITA.md`: dosya eklediysen, sildiysen ya da taşıdıysan.
- Commit mesajı `Alan: ne değişti` biçiminde ve Türkçe olur (`Daemon:`, `Panel:`, `Kurulum:`, `Belgeler:`, `CI:`).

## 3. Denetim (push'tan önce)
- Yalnızca değişen kısmın testini çalıştır (`CLAUDE.md` > Komutlar). Termux betiği değiştiyse `bash scripts/test-termux.sh`.
- Sır taraması `pr.yml`'deki `git grep` ile aynıdır. Anahtar dosyası ekleme.
- Android SDK yoksa uygulama testleri CI'da çalışır. PR açıklamasında bunu söyle.

## 4. PR
- Başlık commit biçimindedir. Açıklama Türkçedir ve şu sırayı izler:
  - **Önce:** ne eksikti ya da ne yanlıştı.
  - **Sonra:** şimdi ne oluyor.
  - Gerekirse ayrıntı başlıkları.
  - **Denetim:** neyi nasıl doğruladın.
- Repoda auto-merge açıksa PR'ı açtıktan hemen sonra auto-merge'ü de aç. `allow_auto_merge` değerine `gh api repos/{owner}/{repo}` ile bakılır. Birleştirme yöntemi `merge` olur (geçmiş merge commit'leriyle aynı).
  CI yeşil olunca GitHub birleştirir ve `main`'e push release'i (`build.yml`) tetikler.
- Repo ayarı: `main` kuralı ("main: PR denetimi zorunlu") `check` kontrolünü (GitHub Actions, `pr.yml` işi) zorunlu tutar. İşin adını değiştirirsen kuraldaki adı da kullanıcıya güncellet.
- PR'a yeni bir push auto-merge'ü kapatır. Her push'tan sonra auto-merge'ü yeniden aç.
- Bir Actions botuyla (`GITHUB_TOKEN`) birleştirme yapma. Öyle yapılırsa `main`'e push iş akışları tetiklenmez ve release çıkmaz.

## 5. CI
- **Yeşil:** kullanıcıya PR bağlantısıyla tek satır yaz. Auto-merge kapalıysa birleştirmenin kullanıcıda olduğunu söyle.
- **Kırmızı:** önce `systematic-debugging` ile kök nedeni bul. Düzeltmeyi aynı dala push'la. Kullanıcıya ne bozulduğunu ve ne yaptığını tek satırla yaz.
  - Testi atlama ya da kapatma, boş commit atma, PR'ı kapatıp açma.
  - Hata `main`'de de varsa bu PR'ın hatası değildir. Bunu açıkça söyle.
- "Bitti" demeden önce `verification-before-completion` kullan.

## 6. Birleşince
- `ILERLEME.md` zaten güncel olmalı. Sıradaki iş için yeni dal ve yeni PR aç.

## Kullanıcıya soru
Yalnızca geri alınamayan ya da hedefi değiştiren bir karar için sor. Repo ayarı, silme ve sürüm imzası bu türdendir. Tek soru sor ve önerini de yaz.
Geri kalan her şeye kendin karar ver ve ne yaptığını söyle.
