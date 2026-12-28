// Kullanim: node tools/duzeyler.js
// CheckType.java icindeki kontrollerden basit, orta ve zor koruma duzeylerini uretir: src/main/resources/duzeyler/*.yml
// Bir degeri kalici degistirmek icin once buradaki tabloyu duzenle.
'use strict'
const fs = require('fs')
const path = require('path')
const root = path.join(__dirname, '..')
const source = fs.readFileSync(path.join(root, 'src/main/java/org/jestron/roseac/check/CheckType.java'), 'utf8')
const category = fs.readFileSync(path.join(root, 'src/main/java/org/jestron/roseac/check/Category.java'), 'utf8')
const titles = Object.fromEntries([...category.matchAll(/([A-Z]+)\("([^"]+)", "/g)].map(m => [m[1], m[2]]))
const checks = [...source.matchAll(/\("([A-Za-z]+)", "([A-Z])", Category\.([A-Z]+), (true|false), "([a-z-]+)", ([\d.]+), ([\d.]+), ([\d.]+), "([^"]+)"\)/g)]
  .map(m => ({ key: `${m[1]}-${m[2]}`, cat: m[3], block: m[4], punish: m[5], vl: Number(m[6]), alert: Number(m[7]), decay: Number(m[8]), text: m[9] }))

// Kotu internette ya da ozel tiklama tarzinda yasal oyuncuya benzeyebilenler: hicbir duzeyde "yuksek" olmaz
const sensitive = new Set(['Timer-A', 'Blink-A', 'KillAura-E', 'InventoryMove-A', 'Transaction-A', 'PingSpoof-A', 'Aim-A', 'Aim-C',
  'AutoClicker-B', 'BadPackets-C', 'AutoTotem-A', 'ChestStealer-A', 'TriggerBot-A', 'ElytraTarget-C', 'XRay-A', 'AutoFish-A', 'Velocity-A'])
// VL: [basit, orta, zor]
const vl = {
  'BadPackets-A': [8, 5, 3], 'PacketFlood-A': [3, 3, 3], 'Client-A': [1, 1, 1], 'Scaffold-C': [15, 10, 6], 'Fly-B': [30, 20, 10],
  'Timer-A': [40, 25, 20], 'Blink-A': [32, 20, 16], 'InventoryMove-A': [35, 20, 15], 'KillAura-E': [25, 15, 12], 'Transaction-A': [16, 10, 8]
}
const punish = { 'Client-A': ['yok', 'yok', 'kick'] }

const levels = [
  {
    file: 'basit',
    title: 'BASİT',
    about: 'Yalnızca bariz hileler. En toleranslı düzey',
    notes: ['Kötü internetli oyuncusu çok olan ya da eğlence ağırlıklı sunucular için.', 'Hile yine engellenir ama ceza daha geç gelir.'],
    general: [28, 28, 3000],
    vl: v => Math.round(v * 1.6), alert: a => a + 2, decay: d => Math.max(0.2, d * 1.5), level: () => 'dusuk'
  },
  {
    file: 'orta',
    title: 'ORTA',
    about: 'Önerilen denge: yanlış işaret vermeden hızlı yakalar',
    notes: ['Çoğu sunucu için en iyi ayar. Emin değilsen bunu kullan.'],
    general: [22, 22, 1500],
    vl: v => v, alert: a => a, decay: d => d, level: () => 'orta'
  },
  {
    file: 'zor',
    title: 'ZOR',
    about: 'PvP ve yarışma sunucuları için sıkı koruma',
    notes: ['Küçük hileleri de yakalar, ceza çabuk gelir.', 'Kötü bağlantıya benzeyebilen kontroller bilerek orta seviyede bırakıldı.'],
    general: [18, 18, 1000],
    vl: v => Math.max(3, Math.round(v * 0.6)), alert: a => a > 2 ? a - 1 : a, decay: d => d * 0.7, level: k => sensitive.has(k) ? 'orta' : 'yuksek'
  }
]
const num = v => String(Math.round(v * 10) / 10)
levels.forEach((l, i) => {
  const out = [
    `# RoseAC koruma düzeyi: ${l.title}`,
    `# ${l.about}.`,
    ...l.notes.map(n => '# ' + n),
    '#',
    `# Bu düzeyi açmak için: /roseac duzey ${l.file}`,
    '# Buradaki her değeri değiştirebilirsin. Sonra: /roseac yenile (ya da /roseac menu ile oyun içinden)',
    `# Fabrika ayarına dönmek için: /roseac duzey sifirla ${l.file}`,
    '#',
    '# aktif:            kontrol çalışsın mı',
    '# engelle:          hile anında engellensin mi (geri çekme, vuruş veya blok iptali)',
    '# seviye:           dusuk, orta, yuksek. Yükseldikçe daha küçük sapmaları, daha çabuk yakalar',
    '# ceza:             yok, ya da cezalar.yml içindeki bir ad (kick, gecici-ban, ban ...)',
    '# ceza-vl:          bu ihlal puanına (VL) ulaşınca ceza uygulanır',
    '# bildirim-vl:      yetkililere bu puandan sonra bildirilir',
    '# dakikada-azalma:  puan her dakika bu kadar düşer',
    '',
    'genel:',
    `  aciklama: "${l.about}"`,
    '  # Bir saniyede izin verilen en fazla vuruş (AutoClicker-A). Fazlası iptal edilir',
    `  en-yuksek-cps: ${l.general[0]}`,
    '  # Bir saniyede konabilecek en fazla blok (FastPlace-A)',
    `  saniyede-blok: ${l.general[1]}`,
    '  # Üç ya da daha çok savaş koruması (Reach, KillAura, Hitbox...) aynı oyuncuyu birlikte işaretlerse, hiçbiri tek başına',
    "  # ceza-vl'ye varmasa da ceza uygulanır: hilesini her sınırın biraz altına ayarlayan da yakalanır",
    `  birlesik-savas: ${l.file !== 'basit'}`,
    '  # Aynı oyuncunun aynı kontrolü için iki bildirim arası en az süre (ms). Aradakiler "x5" olarak toplanır',
    `  bildirim-aralik-ms: ${l.general[2]}`
  ]
  let last = ''
  for (const c of checks) {
    if (c.cat !== last) {
      out.push('', `# ===== ${titles[c.cat]} =====`)
      last = c.cat
    }
    // Tek seferlik kucuk sapma yetkiliyi rahatsiz etmesin: simulasyon kontrolleri ikinci isaretten sonra bildirilir
    const alert = c.cat === 'HAREKET' && c.alert === 2 ? 3 : c.alert
    out.push('', '# ' + c.text, c.key + ':', '  aktif: true', '  engelle: ' + c.block, '  seviye: ' + l.level(c.key),
      '  ceza: ' + (punish[c.key] ? punish[c.key][i] : c.punish), '  ceza-vl: ' + num(vl[c.key] ? vl[c.key][i] : l.vl(c.vl)),
      '  bildirim-vl: ' + num(['PacketFlood-A', 'Client-A'].includes(c.key) ? alert : l.alert(alert)), '  dakikada-azalma: ' + num(l.decay(c.decay)))
  }
  fs.writeFileSync(path.join(root, 'src/main/resources/duzeyler', l.file + '.yml'), out.join('\n') + '\n')
})
console.log(`${checks.length} kontrol, ${levels.length} düzey yazıldı`)
