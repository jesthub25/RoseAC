<p align="center"><img src="docs/gul.png" width="160" alt="RoseAC gül logosu"></p>

# 🌹 RoseAC

Minecraft sunucuları için simülasyon tabanlı anticheat. Oyuncunun her hareketini oyunun kendi fiziğiyle yeniden hesaplar, mümkün olmayanı engeller.

- **Sürümler:** 1.16 – 1.21.x, tek jar (Spigot, Paper, Purpur, Folia)
- **Java:** Sunucunun kullandığı sürüm yeterli (Java 8+)
- **Bağımlılık:** Yok. ViaVersion, ViaBackwards, ViaRewind ve Floodgate varsa kendiliğinden tanır; 1.8 – 1.16 istemciler de denetlenir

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

Her düzeyin 65 koruması ayrı ayrı `duzeyler/basit.yml`, `orta.yml`, `zor.yml` içinde ayarlanır. Kendi düzeyin için birini kopyala (`duzeyler/benim.yml`), yenile ve `/roseac duzey benim` yaz.

## Neleri yakalar

| Kategori | Kontroller |
|---|---|
| Hareket | Fly, Speed, Strafe, HighJump, Step, Spider, FastClimb, Jesus, WaterSpeed, NoWeb, NoSlow, Sprint, NoFall, Phase, Timer, Blink, Velocity (AntiKB), ElytraFly, VehicleFly, VehicleSpeed |
| Savaş | Reach, Hitbox, KillAura (7 tür), Criticals, Aim (3 tür), AutoClicker (2 tür), ElytraTarget (ana el ve sol el gizli fişek) |
| Blok | Scaffold (3 tür), AirPlace, BlockReach, FastPlace, FastBreak, Nuker (2 tür) |
| Envanter | InventoryMove, AutoTotem, ChestStealer |
| Paket | BadPackets (3 tür), Transaction, PingSpoof, PacketFlood, Client (yasaklı marka/kanal) |
| Şüphe | TriggerBot, ElytraTarget C, XRay, AutoFish |

Reach, canavar ve end kristali gibi oyuncu olmayan hedeflerde de çalışır. Üç ve daha çok savaş kontrolü aynı oyuncuyu birlikte işaretlerse tek tek sınıra varmaları beklenmez (`birlesik-savas`). Kesin olmayan üç ayrı belirti birikince yetkililere hile kontrolü önerilir.

Sol ele havai fişek almak varsayılan olarak yasaktır (`config.yml` > `sol-el` > `fisek-yasak`).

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
| `/roseac gecmis <oyuncu>` | İhlal geçmişi menüsü: ölçüm, yer, zaman. Tıkla: olduğu yere ışınlan. Huni: hilelere göre topla. Konsolda metin |
| `/roseac git <oyuncu>` | Oyuncunun yanına ışınlan (çıkmışsa son işaretlendiği yere) |
| `/roseac izle <oyuncu>` | İzleyici modunda takip et. Tekrar `/roseac izle`: eski yerine ve moduna dön |
| `/roseac dondur <oyuncu>` | Kontrol için dondur / çöz |
| `/roseac at <oyuncu> [sebep]` | Sunucudan at |
| `/roseac ban`, `af`, `banlar`, `bansorgu`, `vanish` | Aşağıdaki kısa komutların aynısı; onlar başka eklentideyse bunları kullan |
| `/roseac uyar <oyuncu> [sebep]` | Ekranında uyar, siciline işle |
| `/roseac sicil <oyuncu>` | Oyuncu dosyası menüsü: sicil, ihlaller, banlar ve muteler sekmelerde. Konsolda metin |
| `/roseac not <oyuncu> <metin>` | Siciline yalnızca yetkililerin gördüğü not |
| `/roseac temiz <oyuncu>` | Yanlış uyarı: puanlarını sil, 10 dakika kontrol etme |
| `/roseac raporlar` | Raporlanan oyuncular. `ustlen`, `hakli`, `asilsiz <oyuncu>` |
| `/roseac muaf <oyuncu> <10m\|1h\|kapat>` | Geçici muafiyet |
| `/roseac sifirla <oyuncu>` | İhlalleri sıfırla |
| `/roseac kontrol <Fly-A> <ayar> <değer>` | Tek kontrolün ayarı |
| `/roseac discord` | Bot ve webhook durumu, sorunlar, davet bağlantısı. `dene`: deneme mesajı |
| `/roseac bagla` | Discord hesabını eşle. `kaldir`: eşlemeyi kaldır |
| `/roseac bandalgasi` | Bekleyen toplu banları hemen uygula |
| `/roseac durum` | TPS ve eklentinin yükü |
| `/roseac kayit` | Kayıtların süresi, sayısı ve kapladığı yer |
| `/roseac bakim <ac\|kapat> [sebep]` | Bakım modu: yalnızca `roseac.bakim` izni olanlar girer |
| `/roseac kapat <5m\|iptal> [yeniden] [sebep]` | Geri sayımla kapat ya da yeniden başlat |
| `/roseac yenile` | Dosyaları yeniden yükle |
| `/roseac hakkinda` | Sürüm bilgisi |
| `/roseac komutlar` | Komut listesi (metin) |

| Ban ve vanish | |
|---|---|
| `/ban <oyuncu> [süre] [sebep]` | Yasakla. Süre `7d`, `12h`, `1d12h`, `3 gün`; yazılmazsa süresiz |
| `/unban <oyuncu\|IP\|#numara> [sebep]` | Yasağı kaldır |
| `/banlar` | Yasaklılar menüsü: sebep, süre, kalan. Shift + tıkla: affet |
| `/bansorgu <oyuncu>` | Şu anki yasağı ve eski yasakları |
| `/banip <oyuncu\|IP> [süre] [sebep]` | IP yasağı |
| `/v`, `/vanish [oyuncu\|liste]` | Gizlen ya da görün; başkasını gizle, gizlileri listele |
| `/v ayar` | Menü: gizliyken neler yasak, neler serbest |

| Susturma, sohbet, ceza | |
|---|---|
| `/mute <oyuncu> [süre] [sebep]` | Sustur: `30s`, `10m`, `2h`, `7d`, `0` = süresiz. Çevrimdışı oyuncu da olur |
| `/unmute <oyuncu> [sebep]` | Susturmayı kaldır |
| `/mutesebep <oyuncu>` | Neden susturulduğu, kalan süresi, yazdığı mesaj |
| `/muteler [oyuncu]` | Susturulanların menüsü ya da oyuncunun bütün geçmişi |
| `/sohbet` | Sohbet menüsü. Kısası: `kilitle`, `ac`, `temizle`, `yavas <saniye>` |
| `/ceza <oyuncu>` | Hazır sebeplerle ceza menüsü; aynı suç tekrarlandıkça ceza artar |
| `/yetkilikontrol [yetkili]` | Yetkililerin ban, mute, uyarı, SS ve rapor sayıları, oyun süreleri, yetki sınırı |
| `/yetkilikontrol sifirla <yetkili>` | Yetki sınırını sıfırla |
| `/destek` | Oyuncu: konu seç, talep aç. `yaz <mesaj>`, `kapat [no]` |
| `/destek talepler` | Yetkili: açık talepler; tıkla, sohbete cevabını yaz. `cevap <no> <mesaj>`, `kapat <no> [sebep]` |

| VPN engeli | |
|---|---|
| `/vpn` | Menü: mod, son yakalananlar, tıklayınca izin ver |
| `/vpn bak <oyuncu>` | Bağlantısının türü, sağlayıcısı, ülkesi |
| `/vpn izin <oyuncu>`, `izinkaldir` | VPN ile girebilsin ya da izni geri al |
| `/vpn mod <engelle\|uyar\|kapali>` | Modu değiştir |

| Savaş (combat log) | |
|---|---|
| `/savas` | Herkes: kalan süresi ve rakipleri |
| `/savas liste` | Kimler savaşta |
| `/savas bak <oyuncu>` | Kaç kez savaştan kaçmış, şu an savaşta mı |
| `/savas bitir <oyuncu\|hepsi>` | Savaştan çıkar |

| Yetkili sohbeti | |
|---|---|
| `/ys <mesaj>` | Yalnızca yetkililerin gördüğü sohbet. Kısa yolu: mesajın başına `#` |
| `/ys` | Açık mod: yazdığın her şey yetkili sohbetine gider, tekrar yazınca kapanır |
| `/yetkililer` | Oyundaki yetkililer |

| Rapor ve hile kontrolü | |
|---|---|
| `/rapor <oyuncu> <sebep>` | Herkes: oyuncuyu bildir |
| `/rapormenu [oyuncu]` | Raporlanan oyuncular, en çok raporlanan en önde |
| `/kontrol <oyuncu>` | Oyuncuyu hile kontrolüne (SS) al |
| `/kontrol` | Süren kontrolünün menüsü. `ban [süre] [sebep]`, `iptal`, `sure`, `kod`, `izin`, `liste`, `istatistik` |
| `/temiz <oyuncu> [not]` | Oyuncu temiz: bırak, raporlarını sil |
| `/kontrolalani` | Alanı kur: `oyuncu`, `yetkili`, `cikis`, `git`, `sil`, `liste` |

## İzinler

| İzin | Varsayılan | Açıklama |
|---|---|---|
| `roseac.admin` | op | Her şey |
| `roseac.izle` | op | Menü, profil, geçmiş, ışınlanma |
| `roseac.bildirim` | op | Hile bildirimleri |
| `roseac.bakim` | op | Bakım modunda girebilir |
| `roseac.rapormenu` | op | Raporları görür ve kapatır |
| `roseac.kontrol` | op | Hile kontrolü yapar; bu izni olan kontrole çekilemez |
| `roseac.ban` | op | Yasaklar, affeder, yasaklıları görür. `roseac.admin`'i yoksa yetkilileri yasaklayamaz |
| `roseac.vanish` | op | Gizlenir ve gizlileri görür |
| `roseac.vanish.gor` | op | Yalnızca gizlileri görür |
| `roseac.vanish.ayar` | op | `/v ayar` menüsünden vanish ayarlarını değiştirir |
| `roseac.vanish.baskasi` | op | Başka bir yetkiliyi gizler |
| `roseac.mute` | op | Susturur, kaldırır, geçmişi görür |
| `roseac.sohbet` | op | Sohbeti kilitler, yavaşlatır, temizler, filtreleri ayarlar |
| `roseac.sohbet.muaf` | op | Filtreye, kilide ve yavaş moda takılmaz |
| `roseac.ceza` | op | `/ceza` menüsü, uyarı ve atma. Mute için `roseac.mute`, ban için `roseac.ban` da gerekir |
| `roseac.karne` | op | `/yetkilikontrol` |
| `roseac.sinir.muaf` | op | Yetki sınırına takılmaz, başkasınınkini sıfırlar, haber alır |
| `roseac.destek` | herkes | Oyundan destek talebi açar |
| `roseac.destek.yetkili` | op | Destek taleplerini görür, cevaplar, kapatır |
| `roseac.vpn` | op | VPN engelini yönetir, izin verir |
| `roseac.vpn.muaf` | kimse | VPN denetimine takılmaz |
| `roseac.savas` | op | Savaştakileri görür, savaştan çıkarır |
| `roseac.savas.muaf` | kimse | Savaşa girmez, ona vuran da girmez. `*` izni verilenlerde de geçerli olur |
| `roseac.yetkilisohbet` | op | Yetkili sohbetini görür ve yazar, `/yetkililer` |
| `roseac.rapor` | herkes | `/rapor` kullanabilir |
| `roseac.muaf` | kimse | Hiç kontrol edilmez. `*` izni verilenlerde de geçerli olur |

## Ayarlar

- `config.yml`: koruma düzeyi, genel ayarlar, kayıt, Discord
- `duzeyler/*.yml`: her kontrol için aktif, engelle, seviye (dusuk/orta/yuksek), ceza, ceza-vl, bildirim-vl; ayrıca CPS ve blok sınırı
- `cezalar.yml`: kick, süreli ban, süresiz ban, konsol komutu, kademeli ceza, ban dalgası
- `messages.yml`: bütün metinler (`&` ve `&#RRGGBB`). Gül ve RoseAC yazısı en üstte: `gul`, `logo`, `baslik`, `onek`
- `kontrol.yml`: hile kontrolünün süreleri ve cezaları
- `yasak.yml`: ban sistemi, yan hesap, komutların kime ait olduğu
- `vanish.yml`: gizliyken uçuş, eşya, sandık, sohbet
- `sohbet.yml`: mute, küfür, reklam, spam, büyük harf, yapay zekâ
- `ceza-menusu.yml`: `/ceza` menüsündeki sebepler ve basamakları
- `destek.yml`: destek talebi konuları, görecek roller, kanallar
- `discord-gorunum.yml`: botun kartları, düğmeleri, renkleri ve yazıları
- `yetki-siniri.yml`: yetkilinin belli sürede verebileceği ban, mute, atma, af
- `savas.yml`: savaş (combat log): süre, kaçana ceza, yasak komutlar, klan
- `vpn.yml`: VPN engeli: mod, proxycheck.io anahtarı, izinli adresler
- `yardim.yml`: `/roseac help` konuları

Ceza değiştirme örneği (`duzeyler/orta.yml`): Reach A yakalanınca 7 gün ban.

```yaml
Reach-A:
  ceza: gecici-ban
  ceza-vl: 12
```

Banlar RoseAC'nin kendi sisteminde durur (aşağıda). LiteBans gibi bir eklenti kullanmak istersen `cezalar.yml` içinde `komutlar` satırını doldur:

```yaml
  gecici-ban:
    komutlar: ["tempban {oyuncu} 7d {sebep} [{kontrol}]"]
```

`/roseac ban`, `at`, `af`, menü ve Discord düğmeleri için aynı dosyadaki `yetkili` bölümü kullanılır:

```yaml
yetkili:
  ban-komutlari: ["ban {oyuncu} {sure-kisa} {sebep}"]
  af-komutlari: ["unban {oyuncu}"]
```

### Savaş (combat log)

Bir oyuncu başka bir oyuncuya vurunca ikisi de 15 saniye savaşa girer, her vuruşta süre baştan başlar. Bu sürede çıkan ölür: eşyaları yere düşer, öldürme rakibine yazılır.

- Yetkilinin ya da eklentinin attığı oyuncu ölmez. Bağlantısını koparan, spam yapıp ya da aynı adla yeniden bağlanıp kendini attıran ölür
- Rakibin ölünce ya da kaçınca, başka rakibin yoksa savaşın hemen biter
- **[ClanSwordPlugin](https://github.com/jesthub25/Klan-KilicEfekt)** kuruluysa aynı klandan ve dost klandan oyuncular birbiriyle savaşa girmez (`klan: true`). Ayar gerekmez
- **WorldGuard** kuruluysa savaştaki oyuncu `pvp deny` olan bölgeye giremez
- **1v1Arena, DuelSira ve Event** maçındakilere karışmaz: çıkanı o eklentiler cezalandırır. Başka bir arena eklentisi için dünyasını `kapali-dunyalar` listesine ekle
- Yasak komutta adı ya da takma adı yazman yeter: `home`, `/ehome` ve `/essentials:home` yazımlarını da kapatır
- Kaçışlar oyuncunun siciline işlenir. Tekrarlayana ceza: `savas.yml` > `tekrar`

Ölünce düşen eşyaların saçılma yarıçapı da `savas.yml` içinde: `esya-yaricapi` (varsayılan 2 blok). Eşya duvarın arkasına, uçurumdan aşağı, lava ya da kaktüse gitmez; boşluğa düşerek ölenin eşyaları son bastığı yere düşer (`bosluktan-kurtar`).

### VPN engeli

Yeni oyuncu girerken adresi [proxycheck.io](https://proxycheck.io)'ya sorulur: VPN, proxy ya da Tor ise giremez, veri merkezi ise yetkiliye haber verilir. İlk girişinin üstünden 7 gün geçmiş oyuncular ve yetkililer sorulmaz.

- Anahtarsız günde 100, ücretsiz anahtarla 1000 adres. Anahtarı `vpn.yml` içine yaz. Aynı adres 7 gün yeniden sorulmaz
- Servis cevap vermezse oyuncu en çok 3 saniye bekler ve girer; cevap sonradan gelirse yine uygulanır
- Sunucunun önünde IP iletmeyen bir vekil varsa (herkes aynı adresten görünür) bunu tanır, oyuncuları engellemez ve konsola yazar
- Oyuncuların IP adresi bu servise gider; istemiyorsan `mod: kapali` yap

### Ban itirazı

Discord botu gerekir. Yasaklının ban ekranında bir itiraz kodu yazar; Discord'da `/itiraz` ile ya da itiraz kanalındaki düğmeyle kodu girip formu doldurur. Yetkili kanalına kart düşer: **Kabul et** (ban kalkar), **Süreyi kısalt**, **Reddet**, **Soru sor**. Sonuç özel mesajla gider, özel mesajları kapalıysa `/itiraz durum` gösterir.

- Kod yalnızca yasaklı hesapla girmeye çalışana görünür: başkası onun yerine itiraz edemez
- Aynı itiraza yalnızca bir karar verilir; ban oyundan kaldırılırsa kart kendiliğinden kapanır
- Kanallar, bekleme süresi ve itiraz sayısı: `config.yml` > `discord` > `itiraz`
- Banları LiteBans gibi başka bir eklenti tutuyorsa çalışmaz

### Destek talepleri

Discord botu gerekir. Kurulum, Discord'da yönetici olarak:

1. Botu `/roseac discord` içindeki bağlantıyla ekle (eskiden eklediysen yeniden: **Kanalları Yönet** ve **Rolleri Yönet** izinleri yeni)
2. Developer Portal > Bot > **Message Content Intent** aç
3. Oyuncuların gördüğü kanalda `/destek panel` yaz
4. `/destek rol rol:@Destek` ile talepleri görecek rolü ekle. `konu:` yazarsan o konuyu yalnızca o rol görür
5. `/destek kanal kayit:#destek-kayit` ile dökümlerin gideceği yetkili kanalını seç

- Yetkilinin kanala yazdığı, adı doğrulanmış oyuncuya oyunda da gider. Oyundan açılan talepte `//` ile başlayan yazı iletilmez
- Adı doğrulanmamış talep kartta ⚠️ ile görünür. İade gibi işlerde doğrulanmasını bekle
- Dosyalar bot tarafından yeniden yüklenir. 10 MB'tan büyüklerin yalnızca bağlantısı kalır, bir gün içinde geçersiz olur
- Roller etiketlenince bildirim gitmesi için rolün etiketlenebilir olması gerekir

### Botun adı ve görünümü

- Ad: `config.yml` > `discord` > `isim: "Loca"`. Kartlarda 🌹 Loca yazar, `/roseac` komutu Discord'da `/loca` olur. Simge için altına `simge: "🌹"`. Oyundaki komut `/roseac` kalır
- Botun üye listesindeki adı ve resmi: Developer Portal > Bot > Username
- Geri kalan her şey `discord-gorunum.yml` içinde. Örnek:

```yaml
yazilar:
  "Yasak geçmişi": "Eski banları"
kartlar:
  ban: { baslik: "🔨 {baslik}", metin: "**Sebep:** {Sebep}\n**Süre:** {Süre}", renk: "#ED4245", gizle: ["*"] }
dugmeler:
  destek-ustlen: { yazi: "Ben bakıyorum", simge: "👀", renk: mavi }
```

Kaydedip `/roseac yenile` yaz. Eskiden gönderilmiş kartlar değişmez.

### Yetki sınırı

Yetkisini kötüye kullanan ya da hesabı çalınan yetkili sunucuyu boşaltamasın diye: `yetki-siniri.yml` içinde `ban: ["10/1h", "30/1d"]` son 1 saatte 10, son 1 günde 30 demektir. Dolunca işlem yapılmaz, `roseac.sinir.muaf` izni olanlara ve Discord uyarı kanalına haber gider. Konsoldan verilen komutlar sayılmaz: botun konsol rolünü yalnızca güvendiğin kişilere ver.

### Ban sistemi

Banlar `plugins/RoseAC/yasaklar.db` dosyasında, kayıtlardan ayrı durur; `kayit.veritabani: mysql` ise MySQL'de durur ve aynı veritabanını kullanan sunucularda ortaktır (başka sunucuda atılan ban en geç 10 saniyede burada da geçerli olur). SQLite'tan MySQL'e geçince eski banlar taşınır. Sunucunun kendi ban listesi açılışta içeri alınır.

- Oyunda olmayan, hatta hiç girmemiş oyuncu da yasaklanabilir. Adının büyük küçük harfini değiştirerek giremez
- Kaldırılan ve süresi dolan banlar silinmez, `/bansorgu` ile görünür
- **Yan hesap:** yasaklının IP'sinden başka hesap girince haber verilir; `yan-hesap: engelle` yaparsan giremez, `kapali` yaparsan IP saklanmaz
- LiteBans, AdvancedBan gibi bir ban eklentisi varsa `/ban` ona bırakılır (`yasak.yml` → `komutlar`)

**Discord'a düşmesi:** `config.yml` → `discord.ban.webhook` satırına webhook adresini yaz. Komutla, menüden, hile korumasından, hile kontrolünden ya da Discord'dan atılan her ban, her af ve süresi dolan her yasak oraya düşer. Bot kullanıyorsan `discord.ban.kanal` ile ayrı kanal seç; mesajın altında **Affet** ve **Yasak geçmişi** düğmeleri olur. İkisi de boşsa cezaların gittiği yere düşer.

### Vanish

`/v` yazınca `roseac.vanish.gor` izni olmayan kimse seni göremez, oyuncu listesinde ve komut tamamlamada adını bulamaz, sana `/msg` atamaz (oyuncu yokmuş gibi cevap alır). Sunucu listesindeki sayıya ve Discord paneline girmezsin.

- Uçuş kendiliğinden açılır, çıkınca kapanır; havada çıkarsan düşme hasarı almazsın
- Gizliyken oyundan çıkıp girsen de gizli kalırsın, giriş ve çıkış mesajın kimseye görünmez
- Blok koyamaz, kıramazsın; kova, çakmak, tablo, tekne gibi dünyayı değiştiren şeyler de çalışmaz (`blok`)
- Kapı, düğme ve kol yalnızca eğilerek, elin boşken çalışır (`etkilesim`). Ok, inci, iksir atılmaz (`firlat`)
- Yerden eşya almaz, eşya atmaz, hasar almaz, kimseye vuramazsın. Sandıklar kapağı oynamadan açılır
- Sohbete yanlışlıkla yazmayasın diye mesaj gönderilmez; yazmak için başına `!` koy

### Mute ve sohbet

- Susturulan oyuncu sohbete, `/msg`, `/me`, `/r` gibi komutlara, tabelaya ve kitaba yazamaz. Süre çevrimdışıyken de işler.
- Yasaklı kelime yazan kendiliğinden susturulur; `s.i.k`, `s i k`, `s1k`, `siiik` gibi yazımlar da yakalanır, `sık sık`, `arabam`, `götür` yakalanmaz. Her tekrarda süre katlanır (`tekrar-kat`), yetkilinin kaldırdığı mute sayılmaz.
- Kendi sunucunun adresini `sohbet.yml` > `reklam` > `izinli` listesine ekle, yoksa oyuncular onu da yazamaz.
- `sohbet.yml` > `yapay-zeka`: listenin yakalayamadıkları Claude'a sorulur. Kapalı gelir; API anahtarı ister, her mesaj ücretlidir ve Anthropic'e gönderilir.
- **MutePlugin'den geçiş:** MutePlugin jar'ını sil, `plugins/MutePlugin` klasörünü bırak, sunucuyu yeniden başlat. Aktif muteler, geçmiş ve kelime listesi ilk açılışta alınır.

### Kayıtların süresi

```yaml
kayit:
  ihlal-suresi: 3d   # 30m, 12h, 3d, 1w; 0 = silinmez
  ceza-suresi: 0
```

Her ihlal kendi zamanından itibaren sayılır. `3d` ise 12.10.2026 18:30'daki ihlal 15.10.2026 18:30'da (en geç birkaç saniye sonra) veritabanından ve günlük dosyadan kalıcı silinir, kapladığı yer boşaltılır. Sunucu o an kapalıysa açılınca silinir. Süreyi değiştirip `/roseac yenile` yazınca eski kayıtlar da yeni süreye uyar. Durum: `/roseac kayit`.

MySQL'de boşalan yer yeni kayıtlara kullanılır; çok kayıt silindiğinde günde bir kez diske geri verilir.

### Raporlar ve hile kontrolü (SS)

**Kurulum**

1. Oyuncunun duracağı yere geç: `/kontrolalani oyuncu`
2. Yetkilinin duracağı yere geç: `/kontrolalani yetkili`

Aynı anda birkaç kontrol için sona ad ekle: `/kontrolalani oyuncu ikinci`.

**Raporlar:** `/rapor` ile gelenler veritabanında durur. `/rapormenu` oyuncuları kafalarıyla, en çok raporlanandan aza (eşitse en yeni önde) sıralar. Kafaya tıklayınca ortadaki kağıtta bütün sebepler, onun iki solundaki spawner'da **Kontrol çek** vardır; yalnızca oyuncu çevrimiçiyken çalışır. Bir kişi aynı oyuncuyu 6 saatte bir raporlayabilir, sıralamayı tek başına şişiremez. Üstteki huni sırayı değiştirir, sağ tık yalnızca çevrimiçi olanları gösterir. En az 3 raporu olan oyuncu girince yetkililere haber düşer.

**Kontrol nasıl ilerler**

1. Oyuncu ve yetkili alana ışınlanır. Oyuncunun ekranında 1 dakika `/kontrol & /itiraf` yazar.
2. `/kontrol` yazınca (ya da 1 dakika dolunca) AnyDesk kodunu göndermek için 2 dakikası başlar.
3. Kodu sohbete yazar. 9 ya da 10 haneli olduğu için kendiliğinden tanınır, süre durur, yetkiliye tıklayınca kopyalanan satır gelir.
4. Kod gelmezse "Hile kontrolüne gelmeme" sebebiyle yasaklanır. `/itiraf` yazıp onaylarsa `itiraf.yasak` süresi kadar yasaklanır (varsayılan 7 gün, daha önce de itiraf etmişse 30 gün).
5. Yetkili `/kontrol` menüsünden yasaklar ya da `/temiz <oyuncu>` yazar. İkisi de HubThat'te ayarlı spawn'a gider (`/kontrolalani cikis` ile başka yer seçebilirsin) ve oyuncunun bütün raporları silinir.

**Kontrol sohbeti:** oyuncu ile yetkilinin yazdıklarını yalnızca ikisi görür. Oyuncu kontrol bitene kadar başka yere yazamaz, genel sohbeti görmez, `/kontrol` ve `/itiraf` dışında komut kullanamaz, ona `/msg` da atılamaz. Yetkili her mesajı görür; genel sohbete yazmak için mesajın başına `!` koyar.

| Ne olursa | Ne olur |
|---|---|
| Oyuncu oyundan çıkarsa | Toplam 3 dakika içinde dönmezse "Hile kontrolünden kaçma" ile yasaklanır. Dönerse kaldığı yerden sürer |
| Yetkili çıkmasını isterse | Menüden **Çıkış izni** verir, kendiliğinden yasaklanmaz |
| Oyuncu atılırsa (zaman aşımı, kick) | Kendiliğinden yasaklanmaz, karar yetkilide |
| Yetkili çıkarsa | Oyuncunun süresi durur. Başka yetkili `/kontrol <oyuncu>` ile devralabilir; 5 dakikada kimse gelmezse cezasız biter |
| Sunucu kapanırsa | Kimse ceza almaz, girince alandan çıkarılır |

Süreler ve cezalar `kontrol.yml` içindedir. Konuşmalar `kontrol-kayitlari` klasörüne yazılır, 30 gün sonra silinir; AnyDesk kodu kayda, konsola ve Discord kanalına yazılmaz.

**Discord'dan:** bot bağlıysa oyunda olmadan da kontrol yapabilirsin. Rapor kartındaki **Kontrole al** düğmesine bas ya da `/kontrol baslat` yaz.

- Kontrolün canlı kartı rapor kanalına düşer: durum, kalan süre ve düğmeler (Mesaj yaz, Kodu göster, +1 dakika, Çıkış izni, Temiz, Yasakla, İptal)
- Oyuncunun yazdıkları kanala gelir, sen **Mesaj yaz** ya da `/kontrol mesaj` ile cevap verirsin
- AnyDesk kodu gelince etiketlenirsin; kod kanala yazılmaz, **Kodu göster** yalnızca kontrolü yapana gizli mesajla gösterir
- Hesabını eşlediysen ve oyundaysan sen de yetkili yerine ışınlanırsın
- Oyundaki bir yetkili `/kontrol <oyuncu>` ile senden devralabilir. 30 dakika hiçbir şey yapmazsan kontrol cezasız biter (`discord-bekleme`)

AnyDesk kişinin bilgisayarını gösterir. Sunucu kurallarına kontrolü ve ne yapılacağını yaz, yetkililer yalnızca hile arasın ve şifre istemesin.

### Discord

**Webhook** (kolay, yalnızca kayıt düşer): `config.yml` içinde `discord.aktif: true` yap, webhook adresini yaz, `/roseac yenile`. Uyarılar ile cezaları `uyari-webhook` ve `ceza-webhook` ile ayırabilirsin.

**Bot** (düğmeler ve komutlar):

1. [discord.com/developers/applications](https://discord.com/developers/applications) → **New Application** → **Bot** → **Reset Token** → kopyala.
2. `config.yml` içinde `discord.bot.token` satırına yapıştır, `discord.bot.aktif: true` yap, `/roseac yenile`.
3. `/roseac discord` davet bağlantısını verir; botu Discord sunucuna ekle.
4. Discord'da Geliştirici Modu'nu aç. Kanalın ID'sini `kanal`, yetkili rolün ID'sini `yetkili-roller` satırına yaz, `/roseac yenile`.
5. `/roseac discord dene`

Token şifre gibidir: kimseyle paylaşma, sızarsa **Reset Token** ile yenile. Bot ayrı bir program değildir, eklentinin içinde çalışır; bilgisayar ya da hosting gerekmez.

| Botta ne var | |
|---|---|
| Canlı uyarı kartı | Bir oyuncunun uyarıları tek mesajda güncellenir. Altında Profil, Geçmiş, Dondur, At, Yasakla düğmeleri |
| Ceza mesajı | Atılmalar: sebep, kontrol, ölçümler |
| Ban mesajı | Her ban, af ve süresi dolan yasak; altında Affet ve Yasak geçmişi |
| `/yasak` | ver, kaldir, liste, bilgi, ip |
| `/mute` | ver, kaldir, liste, bilgi |
| `/vanish` | liste, ac, kapat |
| `/roseac` | durum, oyuncular, profil, gecmis, sicil, envanter, ozet, grafik, raporlar, dondur, at, ban, af, uyar, not, temiz, sifirla, muaf, mesaj, duyuru, koruma, duzey, yenile, yardim |
| `/konsol` | Sunucu konsolunda komut çalıştırır, çıktısını gösterir. Yazarken tamamlar, tehlikeli komutta onay ister, kısayol düğmeleri vardır |
| Konsol kanalı | Konsol canlı akar; istersen o kanala yazılan mesaj komut olur. IP adresleri `***` görünür |
| Sohbet köprüsü | Oyun sohbeti ile Discord kanalı bağlanır. Oyuncular kendi adı ve kafasıyla yazar; giriş, çıkış ve ölümler de düşer |
| Yetkili sohbeti | `/ys` ile yazılanlar gizli bir Discord kanalına, oradan yazılanlar oyundaki yetkililere gider |
| Canlı panel | Açık/kapalı, oyuncular, TPS, son 24 saat; her dakika kendini günceller |
| `/kontrol` | baslat, liste, mesaj, kod, sure, izin, temiz, ban, iptal, istatistik, alan |
| `/rapor` | liste, goster, ekle, ustlen, hakli, asilsiz |
| `/yonet` | bilgi, bakim, kapat (geri sayımlı), kapatma-iptal, beyazliste, banlar, yenihesap, sohbet, yetkilikontrol |
| `/destek` | ac, kapat, liste, ekle, cikar, puan, panel, rol, kanal |
| `/sunucu` | Herkes için: sunucu açık mı, kimler oyunda, adres |
| Raporlar | Raporlanan her oyuncu için tek kart, altında bütün sebepler: Üstlen, Haklı, Asılsız, Kontrole al. Raporlayanlara sonuç bildirilir. Her hile kontrolü için canlı kart düşer |
| Uyarılar | Birine OP verilince (geri alma düğmesiyle), TPS uzun süre düşünce, kısa sürede çok sayıda yeni hesap girince |
| Hesap eşleme | Oyunda `/roseac bagla`, Discord'da `/bagla kod`. Oyundaki yetkin Discord'da da geçerli olur, istersen rol verilir |
| Günlük özet | Her gün seçtiğin saatte son 24 saat |
| Durum | Botun altında oyuncu sayısı ve TPS; sunucu açılınca ve kapanınca haber |

Yetki: Discord yöneticileri, `yetkili-roller` ve hesabını eşlemiş `roseac.admin` sahipleri işlem yapar; `izleyici-roller` yalnızca bakar. OP oyunculara yalnızca Discord yöneticileri işlem yapabilir. Discord'dan yapılan her işlem oyundaki yetkililere ve konsola yazılır.

#### Konsol

```yaml
discord:
  konsol:
    aktif: true
    roller: ["ROL_ID"]        # boş = yalnızca Discord yöneticileri
    yasakli: [op, deop]       # hiç çalışmaz, "execute ... run op" ile de olmaz
    izinli: []                # doluysa yalnızca bunlar çalışır
    onay: [stop, restart, "kick @a"]
    kanal: "KANAL_ID"         # canlı konsol
```

Konsol rolü olan kişi sunucuda neredeyse her şeyi yapabilir. Rolü yalnızca güvendiğin kişilere ver ve iki adımlı doğrulama iste. `yasakli` listesi kazaları ve basit kötüye kullanımı önler; başka eklentilerin yetki komutlarını (ör. `lp`) da istemiyorsan listeye ekle ya da `izinli` kullan. Her komut, yazanın adıyla sunucu kaydına ve Discord'a düşer.

#### Sohbet köprüsü ve kanaldan konsol

Botun Discord mesajlarını okuyabilmesi için bir izin gerekir: [Developer Portal](https://discord.com/developers/applications) → botun → **Bot** → **Message Content Intent** aç, sonra `/roseac yenile`. Açmazsan geri kalan her şey çalışır, yalnızca Discord'da yazılanlar oyuna gelmez.

Yetkili sohbeti için `discord.yetkili-sohbet.kanal` satırına ayrı bir kanalın ID'sini yaz. O kanalı yalnızca yetkili rolüne aç: kanalı gören herkes yazılanları okur, yazabilen herkes yetkililere yazar. Genel sohbet kanalıyla aynı kanal yazılırsa kapalı kalır.

1.3.0'da eklediğin bot, dosya ve webhook izinleri için `/roseac discord` içindeki davet bağlantısıyla bir kez daha eklenmeli (çıkarmana gerek yok).

Bot ve webhook birlikte ayarlıysa kayıtlar botun kanalına gider; bot yazamazsa webhook devreye girer.

## Geliştiriciler için

`org.jestron.roseac.api.RoseFlagEvent` ve `RosePunishEvent` olayları iptal edilebilir. `RoseCombatEvent` iki oyuncu savaşa girmeden önce bir kez çağrılır, iptal edilirse girmezler. Oyuncu savaşta mı: `((RoseAC) eklenti).fights().in(uuid)`.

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
