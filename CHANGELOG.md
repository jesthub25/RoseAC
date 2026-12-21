# Değişiklikler

## 1.2.0

### Yeni

- **İhlal kayıtlarının ömrü:** `config.yml` içindeki `kayit.ihlal-suresi` (ör. `3d`, `12h`, `30m`, `1w`). Her ihlal kendi zamanından itibaren sayılır: 12.10.2026 18:30'daki ihlal 15.10.2026 18:30'da kalıcı silinir
- Silinen kayıtların yeri diske geri verilir (SQLite dosyası gerçekten küçülür) ve içeriği dosyadan geri getirilemez. Günlük `.log` dosyalarındaki eski satırlar da silinir
- Ceza kayıtları için ayrı süre: `kayit.ceza-suresi`
- `/roseac kayit`: süre, kayıt sayısı, kapladığı yer ve sıradaki silinme zamanı. `/roseac gecmis` her ihlalin silineceği anı da gösterir
- Hiç değiştirmediğin `config.yml`, `messages.yml` ve `yardim.yml` yeni sürümde kendiliğinden güncellenir

### Düzeltilen hatalar

- Eski kayıtlar yalnızca sunucu açılırken siliniyordu; açık kalan sunucuda birikiyordu
- Kayıtlar silinse de veritabanı dosyası küçülmüyordu
- Veritabanı hatasından sonra ceza kayıtları yazılmayabiliyordu
- Gece yarısı yazılan son satırlar ertesi günün dosyasına düşüyordu

### Yükseltme

`saklama-gun: 30` satırı kendiliğinden `ihlal-suresi: 30d` olur. Eski veritabanı ilk açılışta bir kez dönüştürülür, kayıtlar korunur.

## 1.1.0

### Yeni

- **Üç hazır koruma düzeyi:** basit, orta, zor. 60 korumanın her biri için hassaslık, ceza VL'si, bildirim eşiği ve puan azalması ayrı dosyada (`duzeyler/`). `/roseac duzey` ya da menüden tek tıkla değişir
- Kendi düzeyini ekleme (`duzeyler/benim.yml`) ve fabrika ayarına dönme (`/roseac duzey sifirla orta`)
- **`/roseac help` öğretici menüsü:** 12 konu, renkli dalga geçişleri, ilerleme çubuğuyla eşit açılan adımlar, tıklayınca menüyü açma ya da komutu sohbete getirme, ekranda yazıyla canlı anlatım. Metinler `yardim.yml` içinde
- Ayar menüsünde düzey seçimi ve yardım düğmesi

### Düzeltilen hatalar

- Çıkıp giren oyuncunun ihlal puanı, dondurması ve muafiyeti sıfırlanıyordu
- Bekleyen ban dalgası sunucu yeniden başlayınca kayboluyordu; sıradaki oyuncu için ceza tekrar tekrar duyuruluyordu
- Fly A: patlamayla havaya fırlayan oyuncu nadiren işaretlenebiliyordu (1.21.9+ hız paketinin yuvarlanması ve o an değişen bloklar)
- KillAura G: araçta ya da yaratıcı modda envantere tıklayan oyuncu sonradan vurunca işaretlenebiliyordu
- KillAura A: takılan bağlantıda ayrı tiklerdeki vuruşlar aynı an sayılabiliyordu
- XRay: yüksekte zümrüt kazan oyuncuya yanlış uyarı
- BadPackets C: eldeki yuvayı başka bir eklenti değiştirince ya da yeniden doğunca yanlış uyarı
- Transaction: yükleme ekranında ya da bilgisayarı donmuş oyuncu atılabiliyordu
- Boyutu değiştirilen (scale) oyuncularda Reach ve Hitbox göz yüksekliği yanlıştı
- Havada dondurulan oyuncuyu sunucu "uçuyor" diye atabiliyordu
- Kazarken başka dünyaya geçen oyuncu uzaktaki parçayı yükletiyordu
- Sunucu kapanırken açık menüden simge alınabiliyordu
- Yalnızca bildiren kontrollerde puan sınırsız büyüyordu

### Hız

- Gecikme ölçüm paketi ağ iş parçacığını oyuncu başına değil bir kez uyandırıyor
- Oyuncunun çevresindeki bloklar kısa süreli önbellekten okunuyor
- Kalabalıkta uzaktaki oyuncuların ara konumları hesaplanmıyor

### Yükseltme

Eski `kontroller.yml` dosyanı değiştirdiysen `duzeyler/ozel.yml` olarak taşınır ve kullanılmaya devam eder. Değiştirmediysen `orta` düzeyi geçerli olur. `en-yuksek-cps`, `saniyede-blok` ve `bildirim.aralik-ms` artık düzey dosyalarındadır.

## 1.0.0

- İlk sürüm: fizik simülasyonu, gecikme telafisi ve kontroller (hareket, savaş, blok, envanter, paket, şüphe)
- Sohbetteki bildirimin üstüne gelince oyuncu bilgileri (ping, can, dünya, koordinat, sürüm), tıklayınca yanına ışınlanma
- Kontrol başına seviye, engelleme, ceza ve bildirim ayarı; menüden veya komutla değiştirme
- Kick, süreli/süresiz ban, konsol komutu, kademeli ceza ve ban dalgası
- Günlük dosya, SQLite/MySQL kaydı ve Discord webhook (uyarı ve cezalar için ayrı kanal)
- 1.16 – 1.21.x tek jar
