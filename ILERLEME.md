# İlerleme

Her oturumun başında oku. İş bitince aynı PR'da güncelle: "Şu an"ı düzelt, biten adımı işaretle, günlüğün en üstüne bir satır ekle.
Günlükte yalnızca son 10 satır tutulur.

## Şu an
- PR akışı `pr-akisi` skill'inde. CI yeşil olunca GitHub auto-merge birleştirir (repo ayarı açıksa).
- **Bilinen hata:** Claude Code, Gemini CLI ve Codex Termux'ta doğrudan çalıştırılıyor. Claude Code'un güncel sürümleri glibc ister ve Termux'ta (bionic) çalışmaz
  (anthropics/claude-code #50270). Kurulum rehberi ve `Doctor.kt` hâlâ Termux'ta `npm install -g @anthropic-ai/claude-code` öneriyor.

## Sıradaki adımlar
- [x] 1. İnceleme ve araştırma (skill'ler, Ubuntu yolu, PR akışı)
- [x] 2. Temizlik, CLAUDE.md, HARITA.md, ILERLEME.md, skill'ler, oturum başı hook'u
- [x] 3. PR akışı: `pr-akisi` skill'i, CLAUDE.md'ye akış, GitHub auto-merge ve `main` kuralı (repo ayarı kullanıcı onayıyla)
- [ ] 4. Ubuntu kurulumu: `install.sh`/`upgrade.sh` proot-distro ve Ubuntu kurar, araçlar Ubuntu'ya resmî komutla kurulur.
      `Doctor.kt`, kurulum rehberi ve `test-termux.sh` buna göre güncellenir.
- [ ] 5. Araçları Ubuntu'da çalıştırma: daemon `proot-distro login ubuntu ... -- <araç>` ile (argv) çalıştırır; `account.sh` girişi de oradan yapar.
- [ ] 6. Telefonda deneme: kurulum, giriş, bir görev. Ubuntu'daki araç daemon'a (127.0.0.1:7420, MCP) ulaşıyor mu, kontrol et.

## Açık sorular
- OpenCode da Ubuntu'ya taşınsın mı? (Öneri: evet. Böylece glibc-runner hilesi kalkar.) 4. adımda kullanıcıya sorulacak.

## Günlük (en yeni üstte)
- 2026-12-17: `pr-akisi` skill'i eklendi. CLAUDE.md'deki PR kuralı auto-merge'e göre yazıldı.
- 2026-12-17: Skill'ler eklendi (skill-creator, systematic-debugging, verification-before-completion, jetpack-compose-performance).
  CLAUDE.md baştan yazıldı. HARITA.md, ILERLEME.md ve oturum başı hook'u eklendi. Tasarım belgesi `docs/tasarim.md`'ye taşındı.
  "Claude Code adımı Doctor'daki npm komutuyla aynı kalmalı" kuralı ve testi kaldırıldı.
