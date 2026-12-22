// Eski istemcilerin tanimadigi bloklar: ViaVersion bunlari baska bir blokla gosterir, sekli farkli olabilir.
// Kullanim: node tools/yeni-bloklar.js <minecraft-data klasoru> > src/main/resources/yeni-bloklar.txt
'use strict'
const data = require(require('path').resolve(process.argv[2]))
const versions = ['1.13.2', '1.14.4', '1.15.2', '1.16.1', '1.16.2', '1.17.1', '1.18.2', '1.19', '1.19.3', '1.19.4', '1.20.1', '1.20.4', '1.20.6', '1.21.1', '1.21.3', '1.21.4', '1.21.5', '1.21.6', '1.21.9', '1.21.11']
// Surumun ilk protokolu (1.14.4 -> 1.14) ve yalnizca adi degisen, sekli ayni kalan bloklar
const first = { 498: 477, 578: 573, 736: 735, 756: 755, 758: 757 }
const renamed = new Set(['dirt_path', 'short_grass', 'iron_chain', 'water_cauldron', 'oak_sign', 'oak_wall_sign'])
let known = null
for (const v of versions) {
  const d = data(v)
  const names = d.blocksArray.map(b => b.name)
  const fresh = known ? names.filter(n => !known.has(n) && !renamed.has(n)) : []
  if (fresh.length) console.log(`${first[d.version.version] || d.version.version} ${fresh.join(',')}`)
  known = new Set([...(known || []), ...names])
}
