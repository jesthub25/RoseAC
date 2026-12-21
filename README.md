# RoseAC

Minecraft sunucuları için simülasyon tabanlı anticheat. Oyuncunun her hareketini oyunun kendi fiziğiyle yeniden hesaplar, mümkün olmayanı engeller.

- **Sürümler:** 1.16 – 1.21.x, tek jar (Spigot, Paper, Purpur, Folia)
- **Java:** Sunucunun kullandığı sürüm yeterli (Java 8+)
- **Bağımlılık:** Yok. ViaVersion ve Floodgate varsa kendiliğinden tanır

## Kurulum

1. [Releases](https://github.com/jesthub25/RoseAC/releases/latest) sayfasından `RoseAC-x.y.z.jar` dosyasını indir.
2. `plugins` klasörüne koy, sunucuyu yeniden başlat.
3. İlk günlerde `config.yml` içinde `sadece-bildirim: true` ile dene: hiçbir şeyi engellemez, yalnızca bildirir. Memnunsan `false` yap.

Aynı anda ikinci bir anticheat çalıştırma; ikisi de geri çekerse oyuncular takılır.

## Koruma düzeyi

`/roseac duzey` menüsünden ya da `config.yml` içindeki `koruma-duzeyi` satırından seçilir. Değişiklik anında geçerli olur.

| Düzey | Kimin için | Örnek ceza VL'si (Fly / Reach) | CPS sınırı |
|---|---|---|---|
| `basit` | Eğlence sunucuları, kötü internetli oyuncusu çok olanlar. Yalnızca bariz hileler | 40 / 19 | 28 |
| `orta` | Çoğu sunucu (önerilen) | 25 / 12 | 22 |
| `zor` | PvP ve yarışma. Küçük hileleri de yakalar, ceza çabuk gelir | 15 / 7 | 18 |

Her düzeyin 60 koruması ayrı ayrı `duzeyler/basit.yml`, `orta.yml`, `zor.yml` içinde ayarlanır. Kendi düzeyin için birini kopyala (`duzeyler/benim.yml`), yenile ve `/roseac duzey benim` yaz.

## Neleri yakalar

| Kategori | Kontroller |
|---|---|
| Hareket | Fly, Speed, Strafe, HighJump, Step, Spider, FastClimb, Jesus, WaterSpeed, NoWeb, NoSlow, Sprint, NoFall, Phase, Timer, Blink, Velocity (AntiKB), ElytraFly, VehicleFly, VehicleSpeed |
| Savaş | Reach, Hitbox, KillAura (7 tür), Criticals, Aim (3 tür), AutoClicker (2 tür) |
| Blok | Scaffold (3 tür), AirPlace, BlockReach, FastPlace, FastBreak, Nuker (2 tür) |
| Envanter | InventoryMove, AutoTotem, ChestStealer |
| Paket | BadPackets (3 tür), Transaction, PingSpoof, PacketFlood, Client (yasaklı marka/kanal) |
| Şüphe | TriggerBot, XRay, AutoFish |

**Şüphe** kategorisi, Aim A/C ve AutoClicker B kesin kanıt değildir. Varsayılan olarak yalnızca bildirir; ban için kanıt topla.

## Yasal oyuncuyu nasıl korur

- Sunucu her tik istemciye bir ölçüm paketi yollar. Geri tepme, blok değişimi, efekt gibi her şey istemcinin gerçekten gördüğü ana göre değerlendirilir, bu yüzden yüksek ping hile sayılmaz.
- Belirsiz olan her durumda (yeni konan blok, piston, yan yana duran oyuncular, tekne, dünya sınırı, sunucu takılması) oyuncunun lehine olan ihtimal geçerlidir.
- Tek bir küçük sapma ceza getirmez; ihlal seviyesi (VL) birikir ve zamanla düşer.

## Komutlar

`/roseac`, kısaca `/rac` veya `/rose`.

| Komut | Açıklama |
|---|---|
| `/roseac help [konu]` | Öğretici menü: her şeyi adım adım, geçişlerle anlatır |
| `/roseac duzey [basit\|orta\|zor]` | Koruma düzeyini seç. `sifirla <düzey>` fabrika ayarına döndürür |
| `/roseac menu` | Yönetim menüsü: kontroller, seviyeler, cezalar, oyuncular |
| `/roseac bildirim` | Bildirimleri aç/kapat. Bildirimin üstüne gelince oyuncunun adı, pingi, canı, dünyası ve koordinatı görünür; tıklayınca yanına ışınlanırsın |
| `/roseac ayrinti` | Her işareti anında göster |
| `/roseac profil <oyuncu>` | Oyuncunun ihlalleri, pingi, sürümü, CPS değeri |
| `/roseac gecmis <oyuncu> [sayfa]` | Kayıtlı ihlaller |
| `/roseac git <oyuncu>` | Oyuncunun yanına ışınlan (çıkmışsa son işaretlendiği yere) |
| `/roseac dondur <oyuncu>` | Kontrol için dondur / çöz |
| `/roseac muaf <oyuncu> <10m\|1h\|kapat>` | Geçici muafiyet |
| `/roseac sifirla <oyuncu>` | İhlalleri sıfırla |
| `/roseac kontrol <Fly-A> <ayar> <değer>` | Tek kontrolün ayarı |
| `/roseac webhook` | Discord'a deneme mesajı |
| `/roseac bandalgasi` | Bekleyen toplu banları hemen uygula |
| `/roseac durum` | TPS ve eklentinin yükü |
| `/roseac kayit` | Kayıtların süresi, sayısı ve kapladığı yer |
| `/roseac yenile` | Dosyaları yeniden yükle |
| `/roseac komutlar` | Komut listesi (metin) |

## İzinler

| İzin | Varsayılan | Açıklama |
|---|---|---|
| `roseac.admin` | op | Her şey |
| `roseac.izle` | op | Menü, profil, geçmiş, ışınlanma |
| `roseac.bildirim` | op | Hile bildirimleri |
| `roseac.muaf` | kimse | Hiç kontrol edilmez. `*` izni verilenlerde de geçerli olur |

## Ayarlar

- `config.yml`: koruma düzeyi, genel ayarlar, kayıt, Discord
- `duzeyler/*.yml`: her kontrol için aktif, engelle, seviye (dusuk/orta/yuksek), ceza, ceza-vl, bildirim-vl; ayrıca CPS ve blok sınırı
- `cezalar.yml`: kick, süreli ban, süresiz ban, konsol komutu, kademeli ceza, ban dalgası
- `messages.yml`: bütün metinler (`&` ve `&#RRGGBB`)
- `yardim.yml`: `/roseac help` konuları

Ceza değiştirme örneği (`duzeyler/orta.yml`): Reach A yakalanınca 7 gün ban.

```yaml
Reach-A:
  ceza: gecici-ban
  ceza-vl: 12
```

LiteBans gibi bir eklenti kullanıyorsan `cezalar.yml` içinde `komutlar` satırını doldur:

```yaml
  gecici-ban:
    komutlar: ["tempban {oyuncu} 7d {sebep} [{kontrol}]"]
```

### Kayıtların süresi

```yaml
kayit:
  ihlal-suresi: 3d   # 30m, 12h, 3d, 1w; 0 = silinmez
  ceza-suresi: 0
```

Her ihlal kendi zamanından itibaren sayılır. `3d` ise 12.10.2026 18:30'daki ihlal 15.10.2026 18:30'da (en geç birkaç saniye sonra) veritabanından ve günlük dosyadan kalıcı silinir, kapladığı yer boşaltılır. Sunucu o an kapalıysa açılınca silinir. Süreyi değiştirip `/roseac yenile` yazınca eski kayıtlar da yeni süreye uyar. Durum: `/roseac kayit`.

MySQL'de boşalan yer yeni kayıtlara kullanılır; çok kayıt silindiğinde günde bir kez diske geri verilir.

### Discord

`config.yml` içinde `discord.aktif: true` yap, webhook adresini yaz, `/roseac yenile` ve `/roseac webhook` ile dene. Uyarılar ile cezaları (atılma, ban) `uyari-webhook` ve `ceza-webhook` ile ayrı kanallara gönderebilirsin.

## Geliştiriciler için

`org.jestron.roseac.api.RoseFlagEvent` ve `RosePunishEvent` olayları iptal edilebilir.

## Derleme

```
mvn clean package
```

Düzey dosyaları `node tools/duzeyler.js` ile üretilir. Her gönderimde GitHub Actions eklentiyi gerçek sunucularda botlarla dener (`e2e/run.js`): yasal oyunda hiç işaret çıkmamalı, denenen her hile yakalanmalı. Bütün sürümler için: **Actions → Derleme ve test → Run workflow**.

### Yeni sürüm yayınlama

1. `pom.xml` sürümünü yükselt, `CHANGELOG.md` dosyasına aynı numarayla başlık ekle.
2. **Actions → Release yayınla → Run workflow**.

`e2e/fizik.js` ve `carpisma-1.16.txt`, PrismarineJS projelerinin (MIT) verilerinden türetilmiştir.

Geliştirici: Jestron
