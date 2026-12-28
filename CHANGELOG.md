# Değişiklikler

## 1.15.1

- Sol ele havai fişek almak yasak: F tuşu, envanterden koyma, sayı tuşu ve sürükleme engellenir. Girişte elinde olan ya da başka bir eklentinin sol ele koyduğu fişek çantaya geçer
- Hile sol ele fişek almayı denerse alamaz, denemesi `ElytraTarget-B` olarak yine kayda geçer
- Kapatmak için: `config.yml` > `sol-el` > `fisek-yasak: false`. Ayar eski `config.yml` dosyasına kendiliğinden eklenir
- Değiştirilmemiş yardım menüsü ve ayar dosyaları eski sürümden gelenlerde yenilenmiyordu, düzeltildi

## 1.15.0

ElytraTarget koruması: elinde kılıç görünürken gizlice fişek basıp oyuncu kovalayan hile (Nursultan ve benzerleri).

- Yeni `ElytraTarget-A`: ana elde gizli fişek. Hem slot paketiyle (slot spam) hem envanter tıklaması paketiyle (ClickSlot) yapılanı yakalar
- Yeni `ElytraTarget-B`: aynı koruma sol el için; envanter tıklaması ve F tuşu paketi dahil
- Yeni `ElytraTarget-C` (Şüphe): slotu bir tik sonra geri alıp gizlenen hile. Yalnızca bildirir (`ceza: yok`)
- Yakalanınca sonraki fişekler 3 saniye çalışmaz, hedefe yapışamaz. Sürerse `ceza-vl` değerinde ceza gelir
- Karar süreye değil paket sırasına bakar: oyunun kendisi fişeği bastığı tikte slotu geri alamaz. Lag, düşük FPS ve hızlı slot değiştirme uyarı üretmez
- Fişek elytra ile süzülürken kullanılmadıysa hiçbir şey sayılmaz
- Yeni ayarlar var olan düzey dosyalarının sonuna kendiliğinden eklenir

## 1.14.0

Savaş korumaları yenilendi, yanlış uyarılar milyonlarca yasal harekette tarandı.

### Savaş

- Reach ve Hitbox: koşan hedefin eski yerleri hesaptan çıkmıyordu, hareketli hedefe karşı ölçü çok gevşekti. Hedefin oyuncunun ekranındaki yeri artık adım adım izleniyor (ortalama belirsizlik 0.14 blok)
- Yeni `Aim-D` (KillAura, AimAssist): hedef yön değiştirince farenin kaç tikte uyduğunu ölçer. İnsan en erken 2-3 tikte uyar, hile aynı tikte. Varsayılan olarak yalnızca bildirir (`ceza: yok`)
- Yeni `KillAura-H`: durgun bakıştan tek tikte hedefin üstüne dönüp aynı anda vurma
- Hitbox: vuruşlarının küçük bir bölümü kutu dışında olan hile de birikerek yakalanıyor
- Eşyanın kendi vuruş menzili (1.21.11 `attack_range`, Paper ve türevleri) tanınıyor

### Yanlış uyarı düzeltmeleri

- AutoClicker B: sağ tıkı basılı tutup blok koymak ya da XP şişesi atmak "düzenli tıklama" sayılıyordu
- TriggerBot: bekleme süresini iyi tutturan oyuncu işaretlenebiliyordu; erken vuruşlar artık insan belirtisi sayılıyor
- Aim A: sinematik kamera ve yakınlaştırma modları tek başına uyarı üretmiyor
- Aim B: tek seferlik bakış değişimi işaretlenmiyor
- Reach ve Hitbox: 1 blokluk boşlukta sürünen oyuncunun göz yüksekliği
- Fly ve Speed: basamağa sürterek zıplama, merdivende eğilme, bal ve slime üstünde zıplama iksiri, yavaş düşüş, havalanma, sudan karaya adım, kenarda geri tepme
- ElytraFly: roketle yere inip koşmaya geçen oyuncu geri çekiliyordu
- NoFall: kenardan inerken istemcinin bir tik geç "yerdeyim" demesi

## 1.13.1

Elytra ve `/spawn` düzeltmesi: yasal oyuncuda yanlış uyarı ve geri ışınlanma.

- `/spawn`, `/hub`, `/home` gibi komutlarla aynı dünyada ışınlanan oyuncu, varışta tek bir yanlış uyarıyla eski yerine geri dönebiliyordu. Artık güvenli yer varış noktası sayılıyor
- Phase: varışta zemini daha yüklenmemiş oyuncu "bloktan geçti" sayılıyordu. Artık işaretlenmiyor
- Phase: istemcide eksik kalan (hayalet) blok yeniden gönderiliyor, oyuncu sessizce yerine alınıyor; uyarı yalnız tekrarlarsa çıkıyor
- Hiçbir uyarı oyuncuyu 20 bloktan uzağa çekemez
- Varışta yükleme ekranında bekleyen oyuncu Fly ya da Blink uyarısı almıyor

- Roketle süzülürken vurunca, yerden sekerken ve roket iterken yere inince hareket yanlış hesaplanıyordu; oyuncu hile yapıyor sanılıp geri çekiliyordu
- Tam aşağı ya da yukarı bakarken, blok kenarına sürterken ve aynı anda birden çok roket varken de aynı hata vardı
- Süzülen ya da hızlı koşan oyuncu geri çekilecekse artık 20 bloğa kadar uzaktaki son bastığı zemine değil, sapmadan hemen önceki yerine çekiliyor
- Yavaş düşüş etkisi yeni bitmişken süzülmek yanlış ölçülebiliyordu
- TriggerBot kontrolü canavara vuranı ve uçarken vuranı "anında tepki verdi" sayabiliyordu
- Eklentilerin verdiği roket itmesi (eşya kullanılmadan) tanınıyor

## 1.13.0

### Savaş, combat log (yeni)
- Oyuncu oyuncuya vurunca ikisi de 15 saniye savaşa girer. Ok, TNT, kristal, canlanma çapası, zararlı iksir, kurt ve kılıç efektinin çıkardığı mermi, mob da vuruş sayılır
- Savaştayken çıkan ölür, eşyaları yere düşer, öldürme rakibine yazılır. Bağlantısını koparan ya da aynı adla ikinci kez bağlanıp kendini attıran da kurtulamaz; yetkilinin attığı ölmez
- **ClanSwordPlugin**: aynı klandan ve dost klandan oyuncular savaşa girmez
- **WorldGuard**: savaştaki oyuncu pvp'ye kapalı bölgeye giremez
- 1v1Arena, DuelSira ve Event maçlarına karışmaz
- Savaştayken `/home`, `/spawn`, `/tpa` gibi komutlar (takma adlarıyla), elytra açma, uçuş ve geçitler kapalı. Hepsi `savas.yml` dosyasından ayarlanır
- Kaçışlar sicile işlenir, Discord'a kart düşer; "7 günde 3. kaçışında şu komut" gibi artan ceza yazılabilir
- `/savas`, `/savas liste`, `bak`, `bitir`; aynıları Discord'da. Eklentiler için `RoseCombatEvent` ve `fights().in(uuid)`

### Ölünce düşen eşyalar (yeni)
- `savas.yml` > `esya-yaricapi`: ölen oyuncunun eşyaları en çok kaç blok uzağa saçılsın. Varsayılan 2 (oyunun kendisi 5-6 bloğa kadar saçar). `0` öldüğü yere, `kapali` eski hâli
- Eşya duvarın içine ya da arkasına, uçurumdan aşağı, lava ve kaktüse gitmez. Duvarın içinde ölenin eşyaları yanındaki boşluğa düşer
- Dünyanın dışına düşerek ölenin eşyaları son bastığı yere düşer (`bosluktan-kurtar`)

### Düzeltmeler
- Hile yakalanan oyuncu tam o anda başka bir eklentiyle ya da komutla ışınlanırsa eski yerine geri çekilip ışınlanma bozulabiliyordu
- Paper 1.20.6'da gizli yetkilinin adı, sunucu listesinde oyuncu sayısının üstüne gelince görünebiliyordu
- Elytra açması başka bir eklentice iptal edilen yüksek pingli oyuncu, cevap gelene kadar süzüldüğü için geri çekilebiliyordu
- Destek talebi kapanırken Discord geçici hata verirse döküm yarım kalıp kanal siliniyordu, yazışma kayboluyordu. Artık döküm tamamlanana kadar kanal durur
- Discord'un kabul etmediği tek bir kart (örneğin `discord-gorunum.yml` içinde geçersiz bir ayar) uyarı kanalını 5 dakikada bir durduruyordu; artık yalnızca o kart atlanır
- Canlı konsol kanalında ban ve mute webhook adresleri, VPN ve yapay zekâ anahtarları da gizlenir

## 1.12.1

### Hız
- Sunucudan oyuncuya giden paketler daha ucuza eleniyor: canlıların hareketi ve başkasının geri tepmesi için artık hiç nesne oluşturulmuyor. Paket başına işlem süresi yaklaşık üçte bire, bellek 152 bayttan 16 bayta indi
- Discord'dan beyaz listeye ad eklerken oyuncu sorgusu oyunu bekletmiyor
- Gizli yetkili yokken sunucu listesi isteklerinde oyuncular tek tek gezilmiyor

## 1.12.0

### Botun görünümü ayarlanabiliyor (yeni)
- `config.yml` > `discord` > `isim`: Discord'da "RoseAC" yazan her yer bu ad olur; `/roseac` komutu da o adı alır (Loca için `/loca`). Baştaki simge: `simge`
- `discord-gorunum.yml`: kart başlıkları, metinleri, renkleri, alanları, resimleri; düğmelerin yazısı, simgesi, rengi; Discord'da görünen her yazı. `/roseac yenile` yeter
- Yanlış yazılan ayar botu susturmaz: konsola yazılır, kart kendi hâliyle gider

### Destek talepleri
- Talep kapanınca yazışmanın dökümüyle birlikte bütün dosyalar da açan kişiye özel mesajla gider (`destek.yml` > `ozel-mesaj-dosyalar`)
- Yazışma sayfa sayfa okunur, dosyalar indirilirken yüklenir: hiçbiri bellekte toplanmaz. Aktarma hızı oyunun ağını doldurmayacak kadar sınırlı

### Bot bağlantısı
- İlk kurulum yarıda kalınca bot çevrimiçi görünüp çalışmıyordu; artık kendiliğinden yeniden dener
- Bağlanamayınca nedeni ilk seferde konsola anlaşılır yazılır: DNS, zaman aşımı, kesilen bağlantı, yanlış sertifika, geçersiz token
- Bot, eklentinin açılışı bitince bağlanır; açılışta "vanish() is null" hatası giderildi

### Hız
- Canlı konsol kanalına giden satırlar sunucunun ana iş parçacığında değil arka planda hazırlanır
- `/konsol` yazarken tamamlama her tuşta değil, duraksayınca sorulur ve kısa süre saklanır
- Botun iş parçacıkları düşük öncelikli: işlemci doluysa önce oyun

## 1.11.0

### Destek talepleri (yeni)
- Discord'da listeden konu seçilir (Genel, Hile Şikayeti, İade, Sohbet Şikayeti, Şikayet, Bug ve Açık, Reklam / İşbirliği), form açılır: oyuncu adı, açıklama, dosya. Yalnızca açanın ve yetkili rollerin gördüğü bir kanal açılır
- Kurulum Discord'dan: `/destek panel`, `/destek rol`, `/destek kanal`. Konuya özel rol verilebilir
- Oyundan `/destek`: menüden konu seç, sohbete yaz. Yetkilinin cevabı oyunda görünür, çevrimdışıysa girince gösterilir. Susturulmuş oyuncu da açabilir
- Discord'dan yazılan oyuncu adı oyunda tek tıkla doğrulanır
- Yetkili: Üstlen, Kapat, oyuncu dosyası, `/destek ekle`, `cikar`, `liste`, `puan`; oyunda `/destek talepler`
- Kapanınca döküm ve kanıt dosyaları kayıt kanalına, döküm açana özel mesajla gider; açan kişi 1-5 yıldız verir. Döküm kaydedilemezse kanal silinmez
- Ayarlar: `destek.yml`. Bot **Kanalları Yönet** ve **Rolleri Yönet** izni ister: `/roseac discord` içindeki bağlantıyla yeniden ekle

### Yetki sınırı (yeni)
- Bir yetkili belli sürede en çok kaç ban, mute, atma ve af yapabilir. Dolunca işlem durur, yöneticilere oyunda ve Discord'da haber gider
- Oyun, menüler, `/kontrol ban` ve Discord botu birlikte sayılır. Rütbeye göre ayrı sınır ve en uzun ceza süresi yazılabilir
- **Varsayılan açık**: 1 saatte 10 ban, 20 mute, 20 atma, 15 af. OP, konsol ve Discord yöneticileri takılmaz. Ayarlar: `yetki-siniri.yml`

### Değişen
- `/karne` artık `/yetkilikontrol` (Discord'da `/yonet yetkilikontrol`); yetkilinin sınır durumunu da gösterir. `roseac.karne` izni aynı kaldı
- Oyuncu dosyasında, günlük özette ve `/yonet bot` içinde destek talepleri

## 1.10.1
- Bot ayarları doluyken açılan sunucuda Discord'daki **İtiraz et** düğmesi ancak `/roseac yenile` yazınca geliyordu; artık açılışta gelir

Son yayından (1.9.0) bu yana: oyuncu dosyası menüsü (1.9.1), sunucuyu donduran kitap ve haksız mute düzeltmeleri (1.9.2), VPN engeli, Discord'dan ban itirazı ve güçlenen bot (1.10.0). Ayrıntılar: CHANGELOG.md

## 1.10.0

### VPN engeli (yeni)
- Yeni oyuncu girerken adresi sorulur: VPN, proxy ve Tor giremez, veri merkezi için yetkiliye haber verilir. Eski oyuncular ve yetkililer sorulmaz
- `/vpn` menüsü: mod, son yakalananlar, tıklayınca izin ver. `/vpn bak`, `izin`, `izinkaldir`, `mod`
- Discord'da kart ve **VPN izni ver** düğmesi; kartta IP yazmaz
- Servis çökerse kimse dışarıda kalmaz. IP iletmeyen vekil arkasındaki sunucu tanınır
- Ayarlar: `vpn.yml`. Oyuncu IP'leri proxycheck.io'ya gider, `mod: kapali` ile kapanır

### Ban itirazı (yeni)
- Ban ekranında kişiye özel itiraz kodu yazar; Discord'da `/itiraz` ya da düğmeyle form doldurulur
- Yetkili kartı: Kabul et, Süreyi kısalt, Reddet, Soru sor. Sonuç ve sorular özel mesajla gider, cevap karta düşer
- `/itirazlar` bekleyenleri listeler; günlük özette de yazar. Ayarlar: `config.yml` > `discord` > `itiraz`

### Discord botu
- `/roseac dosya`: ban, mute, sicil, ihlal, VPN ve itirazlar tek kartta, çevrimdışı oyuncuda da. Kişiye sağ tık > Uygulamalar > Oyuncu dosyası
- `/yonet bot`: her kanalın durumu, gecikme, kopmalar ve sorunlar
- `/roseac yardim` konulara ayrıldı, listeden seçilir
- Aynı anda çok sayıda istek gelince "uygulama yanıt vermedi" hatası giderildi
- Discord yoğunken kaybolan cevaplar yeniden gönderilir, reddedilenin nedeni yazılır

## 1.9.2

### Düzeltilen hatalar
- **Sunucuyu donduran kitap:** özel hazırlanmış bir kitap reklam filtresini dakikalarca kilitleyebiliyordu (1.9.0 ve 1.9.1). Güncellemen önerilir
- Türkçe karaktersiz "çok sık" ve İngilizce "I am" yazan oyuncu haksız yere susturulmaz. Değiştirilmemiş `sohbet.yml` kendiliğinden yenilenir
- Susturulan moderatör kendi mute'unu kaldıramaz (`roseac.admin` hariç)
- Yetkilinin geri aldığı ban ve mute, `/ceza` menüsünde önceki ceza sayılmaz
- Veritabanına kısa süre ulaşılamazsa ihlal ve sicil kayıtları kaybolmaz, bağlantı gelince yazılır. Açılışta ulaşılamayan MySQL dakikada bir yeniden denenir
- `durum.yml` diske yazılamazsa değişiklik unutulmaz
- `.Dede` gibi Bedrock adları IP adresi sanılmaz
- Ban ya da mute kaldırıp menüyü hemen kapatınca menü yeniden açılmaz

### Hız
- Sicil ve ihlal geçmişi sorguları artık dizinden okunur: 500 bin ihlalde yaklaşık 80 ms yerine 1 ms'nin altında
- Küfür filtresi yaklaşık iki kat hızlı

## 1.9.1

### Oyuncu dosyası menüsü
- `/roseac sicil`, `/roseac gecmis` ve `/bansorgu` artık sohbete yazmaz, menü açar. Sekmeler: sicil, ihlal geçmişi, banlar, muteler. Oyuncu çevrimdışı da olabilir
- **Sicil:** her kayıt türüne göre simgeli; sebep, süre, yetkili, tarih ve ne kadar önce olduğu yazar. Türüne göre süzülür
- **İhlal geçmişi:** ölçüm, ping, TPS, yer ve zaman. Sol tık ihlalin olduğu yere ışınlar, sağ tık yalnızca o hileyi gösterir. Huni, hangi hileden kaç kez yakalandığını toplar
- **Banlar ve muteler:** sürenler Shift + tıkla kaldırılır
- Profil menüsüne Sicil düğmesi eklendi; `/banlar`, `/ceza` ve rapor menüsünden de açılır
- `/karne` içinde yetkilinin son işlemleri de menüde; tıklayınca oyuncunun dosyası açılır
- Konsolda ve Discord'da eskisi gibi metin olarak durur

## 1.9.0

### Susturma (MutePlugin artık RoseAC'nin içinde)
- `/mute`, `/unmute`, `/mutesebep`, `/muteler`. Çevrimdışı oyuncu da susturulur, süresiz mute atılabilir
- Susturulan oyuncu `/msg`, `/me`, `/r`, tabela ve kitapla da yazamaz
- MutePlugin'in aktif muteleri, geçmişi ve kelime listesi, jar'ı silinince ilk açılışta kendiliğinden alınır. `/muteler gui <oyuncu>` yazımı da çalışır
- Kayıtlar RoseAC'nin veritabanında: MySQL kullanan sunucularda ortak
- Discord: kart, webhook ve botta `/mute`. Ayrı kanal: `config.yml` > `discord` > `mute`

### Sohbet kontrolü
- Küfür filtresi gizlenmiş yazımları da yakalar (`s.i.k`, `s1k`, `siiik`), tekrarlayanın süresi katlanır
- Yeni: reklam, spam ve büyük harf filtresi
- `/sohbet` menüsü: kilitle, yavaş mod, temizle, filtreleri aç kapat
- Yapay zekâ denetimi (isteğe bağlı) artık sohbeti bekletmez

### Ceza menüsü ve yetkili karnesi
- `/ceza <oyuncu>`: hazır sebep seç, onayla. Süre aynı sebepten önceki cezalara göre artar. Sebepler: `ceza-menusu.yml`
- `/karne`: her yetkilinin ban, mute, uyarı, atma, SS ve rapor sayıları, oyun süresi, son işlemleri. Botta `/yonet karne`
- Oyun süresi bu sürümden itibaren tutulur

## 1.8.0

- **Yeni: yetkili sohbeti.** `/ys <mesaj>` ya da mesajın başına `#`. Yalnızca `roseac.yetkilisohbet` izni olanlar görür
- `/ys` tek başına: yazdığın her şey yetkili sohbetine gider, tekrar yazınca kapanır. Açıkken çıkıp girersen hatırlatır
- Vanish'teyken ve hile kontrolü yaparken de çalışır. Adın geçerse ses çalar
- Discord: `discord.yetkili-sohbet.kanal` ile gizli bir kanala iki yönlü bağlanır. Genel sohbet, konsol ya da panel kanalı yazılırsa kapalı kalır
- **Yeni: `/yetkililer`**, oyundaki yetkililer. Vanish'tekileri yalnızca görebilenlere gösterir
- Ayarlar `config.yml` > `yetkili-sohbet`. Eski `config.yml` dosyasına yeni bölümler kendiliğinden eklenir

## 1.7.2

- **Yeni: `/v ayar` menüsü.** Vanish'te neyin yasak olduğu tek tıkla değişir: blok, kapı ve düğme, fırlatma, oyuncuya ve canavara vurma, eşya alma ve atma, hasar, sohbet. Uçuş, sessiz sandık, sahte giriş çıkış mesajı, oyuna gizli girme ve yetkililere haber de aynı menüde
- Yasaklar kırmızı, serbestler yeşil görünür. "Hepsini yasakla" ve "Hepsini serbest bırak" düğmeleri var
- Değişiklik hemen uygulanır, `vanish.yml`'e açıklamalar bozulmadan yazılır ve diğer vanish yetkililerine haber verilir
- `/roseac menu` içindeki vanish simgesine sağ tıklayınca da açılır. İzni: `roseac.vanish.ayar`
- Uçuş ayarı değişince o an gizli olan yetkililere de hemen işler

## 1.7.1

### Vanish'te iz bırakmama

- **Blok koymak ve kırmak yasak.** Kova, çakmak, kemik tozu, çapa, tablo, çerçeve, zırh askısı, tekne, end kristali ve araç kırma da buna dahil; buz yürüyüşü suyu dondurmaz
- Kapı, düğme, kol, yatak, binek ve köylü kullanılmaz. Kapı, düğme ve kolu eğilerek, elin boşken yine kullanabilirsin
- Ok, kartopu, inci, iksir ve olta atılmaz; hayvan ve canavarlara da vurulmaz
- Gizlenince bindiğin araçtan inersin, peşindeki canavarlar senden vazgeçer; köyde baskın başlatmazsın
- 1.16 ve yakın sürümlerde gizliyken `/give` ile alınan eşya bir fazla gelebiliyor, boşuna "eşya atamazsın" uyarısı çıkabiliyordu: düzeltildi
- Engellenen işin uyarısı tuşa basılı tutunca sohbeti doldurmaz
- Hepsi `vanish.yml` içinde ayrı ayrı açılabilir: `blok`, `etkilesim`, `firlat`, `canliya-vur`

### Yükseltme

Jar'ı değiştir, yeter. Yeni ayarlar `vanish.yml` dosyana kendiliğinden eklenir.

## 1.7.0

### Yeni: vanish

- `/v` ya da `/vanish`: `roseac.vanish.gor` izni olmayan kimse seni göremez, listede ve komut tamamlamada adını bulamaz, sana `/msg` ve `/r` atamaz. Olmayan bir oyuncuya yazmış gibi cevap alır
- Uçuş kendiliğinden açılır, çıkınca kapanır. Havada çıkarsan düşme hasarı almazsın
- Gizliyken oyundan çıkman ve girmen kimseye yazılmaz (sohbet ve Discord), girince de gizli kalırsın
- Yerden eşya almaz, eşya atmaz, hasar almaz, oyuncuya vuramazsın; canavarlar peşine düşmez, basınç plakaları çalışmaz, sandıklar sessiz açılır
- `/v <oyuncu>` başka yetkiliyi gizler, `/v liste` gizlileri gösterir. Ayarlar: `vanish.yml`

### Yeni: RoseAC'nin kendi ban sistemi

- `/ban`, `/unban`, `/banlar` (menü), `/bansorgu` (eski yasakları), `/banip`. Kendi veritabanında durur: `yasaklar.db` ya da MySQL
- Aynı MySQL'i kullanan sunucularda banlar ortak
- Ban ekranında kalan süre, tarih ve yasak numarası
- Yasaklının IP'sinden başka hesap girince haber verir, istersen engeller (`yan-hesap`)
- Sunucunun eski ban listesi kendiliğinden içeri alınır. LiteBans gibi bir ban eklentisi varsa komutlar ona bırakılır. Ayarlar: `yasak.yml`

### Yeni: her ban ve af Discord'da

- `config.yml` → `discord.ban.webhook`: nereden atılırsa atılsın her ban, her af ve süresi dolan her yasak bu adrese düşer. Etiketi ve hangilerinin gideceği ayrıca ayarlanır
- Bot: `/yasak ver, kaldir, liste, bilgi, ip` ve `/vanish liste, ac, kapat`. Banlara ayrı kanal, altında Affet ve Yasak geçmişi düğmeleri

### Güçlenen korumalar

- **Reach** artık end kristali, canavar ve diğer hedeflerde de çalışıyor (kristal aurası, uzaktan canavar kesme)
- **KillAura G** menü ya da sandık açıkken yapılan vuruşu da yakalıyor
- **Birleşik savaş cezası:** üç ve daha çok savaş koruması aynı oyuncuyu birlikte işaretlerse, hiçbiri tek başına sınıra varmasa da ceza uygulanır (`duzeyler/*.yml` → `birlesik-savas`; basit düzeyde kapalı)
- **Kontrol önerisi:** tek başına kesin olmayan üç ayrı belirti birikince yetkililere ve Discord'a "kontrole al" önerisi gider

### Düzeltilenler

- 1.20.4 ve öncesinde yaratıcı moddaki oyuncunun uzaktan vuruşu yanlışlıkla Reach sayılabiliyordu
- `roseac.admin` izni olmayan alt yetkili, sunucu yetkililerine işlem yapamaz

### Yükseltme

Jar'ı değiştir, yeter. Yeni dosyalar (`yasak.yml`, `vanish.yml`) ve `config.yml` içindeki `ban` bölümü kendiliğinden gelir. Artık `/ban` RoseAC'nindir; Essentials'ınki kalsın istersen `yasak.yml` → `komutlar: hayir`.

## 1.6.0

### Yeni: rapor ve hile kontrolü Discord'dan

- `/kontrol` (Discord): baslat, liste, mesaj, kod, sure, izin, temiz, ban, iptal, istatistik, alan. Oyunda olman gerekmez
- `/rapor` (Discord): liste, goster, ekle, ustlen, hakli, asilsiz. Rapor kartına **Kontrole al** düğmesi geldi
- Her hile kontrolü için canlı kart: durum, kalan süre, önceki kontroller ve düğmeler. Temiz ve İptal önce sorar
- Discord'dan yürütülen kontrolde oyuncunun yazdıkları kanala düşer, kod gelince etiketlenirsin. Kod kanala yazılmaz, yalnızca kontrolü yapana gizli gösterilir
- Oyundaki yetkili Discord'daki kontrolü `/kontrol <oyuncu>` ile devralabilir, tersi de olur

### Düzeltilenler

- Çok satırlı mesajlar (atılma ve ban ekranı, uyarı, bakım, kontrol bilgisi) tek satırda ve köşeli parantezle çıkıyordu, artık satır satır
- Üstünde yolcu ya da evcil hayvan taşıyan oyuncu kontrol alanına ışınlanamıyordu
- İzni olmayan biri `/ban` yazınca kontroldeki oyuncu yasaklanmış sayılabiliyordu
- Discord konsolundan ban eklentisiyle yasaklanan oyuncu kontrolden kaçmış sayılabiliyordu
- Kontrolü yapmayan biri `/temiz` yazınca sonucu görmüyordu

### Kaldırılan

- `/kontrolalani oda`. Alanı kendi yerine `/kontrolalani oyuncu` ve `yetkili` ile kurarsın

### Yükseltme

Jar'ı değiştir, yeter. `/yonet kontroller` yerine artık `/kontrol liste` var.

## 1.5.1

### Yeni

- **Kontrol geçmişi:** oyuncuyu çekince daha önce kaç kez kontrol edildiği ve son sonucu yazar; rapor sayfasında da görünür
- **Tekrar itiraf:** daha önce itiraf etmiş olanın itiraf cezası ayrı ayarlanır (`itiraf.tekrar-yasak`, varsayılan 30 gün)
- **Yalnızca çevrimiçi:** `/rapormenu` içindeki huniye sağ tıkla, şu an çekebileceklerin kalsın
- **Raporlu oyuncu girince haber:** en az 3 raporu olan girince yetkililere tıklanabilir satır düşer (`raporlu-giris`). Yetkili girince bekleyen raporlar söylenir
- Kontroldeki oyuncuya dışarıdan `/msg` atılamaz
- `/temiz <oyuncu> [not]`: not sicile yazılır
- `/kontrol istatistik`: son 30 günde hangi yetkili kaç kontrol yaptı
- `duyuru: true` ile kontrolde yasaklananlar sunucuya duyurulur (varsayılan kapalı)

### Optimizasyon

- Kontrol sisteminin olayları yalnızca bir kontrol sürerken dinlenir; kontrol yokken sunucuya yükü yoktur
- Rapor listesi oyuncu başına yalnızca son birkaç raporu okur, menü sayacı veritabanına gitmez

### Yükseltme

Jar'ı değiştir, yeter. Değiştirmediğin `kontrol.yml` ve `messages.yml` kendiliğinden yenilenir.

## 1.5.0

### Yeni: rapor menüsü

- Raporlar artık veritabanında, sen kapatana ya da oyuncu kontrol edilene kadar silinmez
- `/rapormenu`: raporlanan oyuncular kafalarıyla, en çok raporlanan en önde, eşitse en yeni. Tek tıkla "en yeni" sırasına geçer
- Oyuncuya tıklayınca ortadaki kağıtta bütün rapor sebepleri, iki solunda spawner ile **Kontrol çek**, ayrıca profil, ışınlanma, Haklı ve Asılsız
- Raporu görüp çıkan oyuncu yarım saat daha raporlanabilir
- Bir kişi aynı oyuncuyu 6 saatte bir raporlayabilir (`discord.rapor.ayni-oyuncu`)
- Discord'da oyuncu başına tek rapor kartı

### Yeni: hile kontrolü (SS)

- `/kontrol <oyuncu>` ya da rapor menüsündeki spawner: oyuncu ve yetkili ayarladığın yerlere ışınlanır
- `/kontrolalani`: birden çok alan, yetkili yeri, çıkış yeri, istersen hazır oda
- Ekranda 1 dakika `/kontrol & /itiraf`, ardından AnyDesk kodu için 2 dakika. Kod hanesinden tanınır, süre durur; gelmezse "Hile kontrolüne gelmeme" yasağı
- Kontrol sohbeti: ikisinin yazdığını yalnızca ikisi görür, oyuncu kontrol bitmeden çıkamaz
- `/temiz <oyuncu>`: ikisi de HubThat'te ayarlı spawn'a gider, oyuncunun bütün raporları silinir
- `/itiraf` (onaylı), kaçma yasağı, çıkış izni, süre uzatma, başka yetkilinin devralması, konuşma kaydı
- Süreler ve cezalar `kontrol.yml` içinde. `/roseac help kontrol` adım adım anlatır

### Yükseltme

Jar'ı değiştir, yeter. Açık raporların veritabanına taşınır. `/roseac raporlar hakli <no>` yerine artık oyuncu adı yazılır.

## 1.4.0

### Yeni: Discord'dan sunucu yönetimi

- **Konsol:** `/konsol komut` komutu gerçek konsolda çalıştırır ve çıktısını gösterir. Yazarken komutlar tamamlanır, uzun çıktı dosya olarak gelir, `stop` gibi komutlar onay ister. Yasaklı ve izinli komut listesi, kısayol düğmeleri, ayrı konsol rolü. Varsayılan olarak kapalıdır
- **Canlı konsol kanalı:** konsol Discord kanalına akar; istersen o kanala yazılanlar komut olur. IP adresleri ve şifreler gizlenir
- **Sohbet köprüsü:** oyun sohbeti ile Discord kanalı iki yönlü bağlanır; oyuncular kendi adı ve kafasıyla yazar
- **Canlı durum paneli** ve herkese açık `/sunucu` komutu
- **Grafik:** `/roseac grafik` son 1, 6 ya da 24 saatin oyuncu ve TPS grafiği. Günlük özete de eklenir
- **Raporlar:** oyunda `/rapor <oyuncu> <sebep>`; Discord'da Üstlen, Haklı, Asılsız düğmeli kart; sonuç raporlayana bildirilir
- **Sicil:** `uyar`, `not`, `sicil`. Uyarı oyuncunun ekranında çıkar
- `/roseac` altında: envanter, temiz, koruma (60 korumayı Discord'dan ayarla), duyuru, mesaj, yenile
- `/yonet` altında: bilgi, bakim, kapat (geri sayımlı), beyazliste, banlar, yenihesap
- **OP bekçisi:** birine OP verilince, gizlice bir eklentiyle verilmiş olsa bile haber gelir; tek tıkla geri alınır
- **TPS uyarısı** ve **giriş saldırısı uyarısı** (yeni hesapları tek tıkla durdur)
- Uyarı kartlarına ikinci düğme sırası: Temiz, Uyar, Envanter, Sicil. Profilde can, konum, toplam oynama süresi, ilk giriş
- Oyunda yeni komutlar: `/roseac uyar`, `not`, `sicil`, `temiz`, `raporlar`, `bakim`, `kapat`

### Yükseltme

Jar'ı değiştir, yeter. `config.yml` dosyana yeni `discord` bölümleri açıklamalarıyla eklenir, token ve ayarların kalır. Dosya ve webhook izinleri için botu `/roseac discord` içindeki davet bağlantısıyla bir kez daha ekle. Sohbetin Discord'dan oyuna gelmesi için Developer Portal'da **Message Content Intent** aç.

## 1.3.0

### Yeni

- **🌹 Gül logosu:** RoseAC adının geçtiği her yerde (sohbet logları, menü başlıkları, atılma ve ban ekranı, yardım, konsol açılışı, Discord). `/roseac hakkinda` pikselli gülü gösterir. Rengini ve simgesini `messages.yml` başındaki `gul`, `logo`, `baslik` satırlarından değiştirirsin
- **Discord botu:** eklentinin içinde çalışır, ayrı program gerekmez. Token'ı yaz, davet bağlantısına tıkla, kanalı seç
  - Oyuncu başına tek canlı uyarı kartı; altında Profil, Geçmiş, Dondur, At, Yasakla düğmeleri
  - Ceza mesajında Affet düğmesi
  - Discord'da `/roseac` komutları: durum, oyuncular, profil, gecmis, dondur, at, ban, af, sifirla, muaf, duzey, ozet
  - Hesap eşleme (`/roseac bagla`), eşleyene isteğe bağlı rol
  - Günlük özet, sunucu açıldı/kapandı haberi, botun altında oyuncu sayısı ve TPS
  - Yetkili ve izleyici rolleri; bot yazamazsa kayıtlar webhook'a düşer
- Yeni komutlar: `/roseac izle` (izleyici modunda takip et, sonra eski yerine dön), `at`, `ban`, `af`, `discord`, `bagla`, `hakkinda`
- Yönetim menüsü yenilendi: gül çerçevesi, Discord durumu, bildirim düğmesi; profil menüsünden onaylı atma ve ban
- Ban eklentileri için `cezalar.yml` içinde `yetkili` bölümü ve `{sure-kisa}` (7d)

### Düzeltilen hatalar

- 1.17+ sunucuya ViaBackwards ile giren 1.16 ve altı oyuncular ölçüm paketine cevap veremediği için hiç kontrol edilmiyor, "Bağlantı doğrulanamadı" diye atılabiliyordu
- ViaRewind ile giren 1.8 oyuncularda 1.2x hız ve havada durma çok geç yakalanıyordu; art arda ışınlanmadan sonra birkaç saniye hiç denetlenmeyebiliyordu
- 1.16 ve altı istemcinin göremediği yükseklikte (0'ın altı, 255'in üstü) bloklara takılan oyuncu artık yargılanmıyor
- Eski sürümle girenlerin tanımadığı yeni bloklar, sıvılar, iksirler ve oyuncu özellikleri artık onların gördüğü hâliyle hesaplanıyor
- Bungee/Velocity arkasında oyuncunun gerçek sürümü bilinmiyorsa kesin olmayan kontroller gevşiyor
- 1.21 ağ örme (Weaving) iksiri, 1.21.11 Nautilus ve deve hızı tanınıyor
- Dondurulan oyuncu eşya yiyebiliyor, envanterini kullanabiliyor ve varlıklarla etkileşebiliyordu
- Piston kolu gibi tam olmayan bloklara koymada yanlış uyarı ihtimali
- `/roseac kontrol` geçersiz seviye ve sayıları kabul ediyordu
- Yalnızca `roseac.bildirim` izni olanlar komutlarını tamamlayamıyordu

### Yükseltme

Jar'ı değiştir, yeter. Değiştirmediğin dosyalar yenilenir; değiştirdiğin `messages.yml` içindeki RoseAC yazıları güllü logoya çevrilir, kendi metinlerine dokunulmaz. `config.yml` dosyana `discord.bot` bölümü açıklamalarıyla eklenir (kapalı gelir).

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
