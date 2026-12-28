// Kullanim: node run.js <minecraft surumu> <paper|purpur|folia> <RoseAC.jar>
// Gercek bir sunucu acar. Bot once yasal oynar (hic isaret olmamali), sonra tek tek hile dener (hepsi yakalanmali).
'use strict'
const fs = require('fs')
const http = require('http')
const net = require('net')
const path = require('path')
const { spawn, execFileSync } = require('child_process')
const { once } = require('events')
const { Vec3 } = require('vec3')
const D = require('./discord')

const [version, software, jar] = process.argv.slice(2)
const [, minor, patch = 0] = version.split('.').map(Number)
const atLeast = (m, p = 0) => minor > m || (minor === m && patch >= p)
const dir = path.resolve('sunucu')
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms))
const failures = []
// SADECE='duvar|reach' gibi: yalnizca adi uyan testler calisir
// DUZEY=basit|orta|zor: denenecek koruma duzeyi
const level = process.env.DUZEY || 'orta'
// VERITABANI=sqlite|mysql (mysql: 127.0.0.1, root/root, roseac)
const database = process.env.VERITABANI || 'sqlite'
// YUK=30: test yerine 30 botla yuk olcumu
const crowd = Number(process.env.YUK || 0)
// Is akisinda kaynagindan derlenen gercek HubThat; Folia'yi desteklemez
const hubJar = path.resolve('..', 'hubthat', 'HubThat.jar')
// Klan-KilicEfekt kaynagindan derlenir; WorldGuard surume uyani bulunursa eklenir
const clanJar = path.resolve('..', 'hubthat', 'ClanSword.jar')
const clanSword = software !== 'folia' && !crowd && fs.existsSync(clanJar)
let worldGuard = false
const hubThat = software !== 'folia' && fs.existsSync(hubJar)
// ISTEMCI='1.16.5 1.12.2 1.8.8': eski istemciler ViaBackwards/ViaRewind ile girer; yasal oyun ve temel hileler onlarla denenir
const old = (process.env.ISTEMCI || '').split(/\s+/).filter(x => x)
const only = process.env.SADECE ? new RegExp(process.env.SADECE) : null

async function until (what, check, timeout = 10000) {
  const end = Date.now() + timeout
  let last
  while (Date.now() < end) {
    last = await check()
    if (last) return last
    await sleep(100)
  }
  throw new Error('Zaman asimi: ' + what)
}

/** Cevrimdisi sunucuda adin kimligi. */
function offlineId (name) {
  const h = require('crypto').createHash('md5').update('OfflinePlayer:' + name).digest()
  h[6] = (h[6] & 0x0f) | 0x30
  h[8] = (h[8] & 0x3f) | 0x80
  return h.toString('hex').replace(/^(.{8})(.{4})(.{4})(.{4})(.{12})$/, '$1-$2-$3-$4-$5')
}

/** Oyuncunun yururlukteki yasagi, eklentinin kendi veritabanindan; yoksa null. */
function banOf (name) {
  const where = `ad='${name.toLowerCase()}' AND uuid<>'ip' AND kaldiran IS NULL AND (bitis=0 OR bitis>${Date.now()})`
  return banRows(`SELECT sebep AS reason, yetkili AS who, kaynak AS source, uuid, ip, bitis AS until, zaman AS time, id FROM roseac_yasak WHERE ${where}`)[0] || null
}

function banRows (sql) {
  try {
    if (database === 'mysql') {
      const [head, ...rows] = execFileSync('mysql', ['-uroot', '-proot', '-B', '--default-character-set=utf8mb4', 'roseac', '-e', sql], { encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] }).trim().split('\n').map(l => l.split('\t'))
      return rows.map(r => Object.fromEntries(head.map((h, i) => [h, r[i]])))
    }
    const { DatabaseSync } = require('node:sqlite')
    const db = new DatabaseSync(path.join(dir, 'plugins', 'RoseAC', 'yasaklar.db'))
    try { return db.prepare(sql).all() } finally { db.close() }
  } catch (x) {
    if (!/no such table|unable to open|locked/.test(x.message)) console.log('    yasak sorgusu: ' + x.message)
    return []
  }
}

function ok (condition, what) {
  console.log((condition ? '  [ok] ' : '  [HATA] ') + what)
  if (!condition) failures.push(what)
  return condition
}

// --- Sunucu ---

async function download () {
  const headers = { 'User-Agent': 'jesthub25-roseac-ci (https://github.com/jesthub25/RoseAC)' }
  let url
  if (software === 'spigot') {
    // Is akisinda BuildTools ile derlenir
    const built = path.resolve('..', 'spigot', 'cikti')
    fs.copyFileSync(path.join(built, fs.readdirSync(built).find(f => /^spigot-[\d.]+\.jar$/.test(f))), path.join(dir, 'server.jar'))
    return
  }
  if (software === 'purpur') {
    url = `https://api.purpurmc.org/v2/purpur/${version}/latest/download`
  } else {
    const res = await fetch(`https://fill.papermc.io/v3/projects/${software}/versions/${version}/builds/latest`, { headers })
    if (!res.ok) throw new Error('Sunucu surumu bulunamadi: HTTP ' + res.status)
    url = (await res.json()).downloads['server:default'].url
  }
  if (old.length) {
    for (const name of ['ViaVersion', 'ViaBackwards', 'ViaRewind']) {
      const h = process.env.GH_TOKEN ? { ...headers, Authorization: 'Bearer ' + process.env.GH_TOKEN } : headers
      const release = await (await fetch(`https://api.github.com/repos/ViaVersion/${name}/releases/latest`, { headers: h })).json()
      const asset = (release.assets || []).find(a => a.name.endsWith('.jar') && !/sources|javadoc|java8/i.test(a.name))
      if (!asset) throw new Error(name + ' bulunamadi: ' + JSON.stringify(release).slice(0, 200))
      fs.writeFileSync(path.join(dir, 'plugins', name + '.jar'), Buffer.from(await (await fetch(asset.browser_download_url, { headers })).arrayBuffer()))
      console.log('    ' + asset.name)
    }
  }
  const res = await fetch(url, { headers })
  if (!res.ok) throw new Error('Sunucu indirilemedi: HTTP ' + res.status)
  fs.writeFileSync(path.join(dir, 'server.jar'), Buffer.from(await res.arrayBuffer()))
}

/** Bu Java'da calisabilen en yeni WorldEdit ve WorldGuard. */
async function guard () {
  if (software === 'folia' || crowd || old.length) return
  const java = require('child_process').spawnSync('java', ['-XshowSettings:properties', '-version'], { encoding: 'utf8' })
  const max = Number(/java\.class\.version = (\d+)/.exec(java.stderr)[1])
  const got = {}
  for (const name of ['worldedit', 'worldguard']) {
    const list = await (await fetch(`https://api.modrinth.com/v2/project/${name}/version?game_versions=["${version}"]&loaders=["bukkit","paper","spigot"]`, { headers: { 'User-Agent': 'jesthub25-roseac-ci' } })).json()
    for (const v of list.sort((a, b) => (a.version_type !== 'release') - (b.version_type !== 'release')).slice(0, 10)) {
      const data = Buffer.from(await (await fetch(v.files[0].url)).arrayBuffer())
      fs.writeFileSync('aday.jar', data)
      const need = Number(execFileSync('python3', ['-I', '-c', 'import zipfile\nz=zipfile.ZipFile("aday.jar")\nm=0\nfor n in z.namelist():\n  if n.endswith(".class") and not n.startswith("META-INF/"):\n    b=z.read(n)[:8]; m=max(m,b[6]<<8|b[7])\nprint(m)'], { encoding: 'utf8' }))
      if (need <= max) { got[name] = data; console.log('    ' + v.files[0].filename); break }
    }
  }
  if (!got.worldedit || !got.worldguard) return
  for (const name in got) fs.writeFileSync(path.join(dir, 'plugins', name + '.jar'), got[name])
  worldGuard = true
}

class Server {
  constructor () { this.lines = [] }

  async start () {
    const args = ['-Xmx2G', '-Dfile.encoding=UTF-8', '-Dstdout.encoding=UTF-8', '-Dterminal.jline=false', '-Dterminal.ansi=false']
    if (process.env.TR_LOCALE === 'true') args.push('-Duser.language=tr', '-Duser.country=TR')
    args.push(crowd ? '-Droseac.olcum=true' : '-Droseac.iz=Bot,Uzak')
    if (crowd) args.push(`-XX:StartFlightRecording=filename=${path.join(dir, 'profil.jfr')},settings=profile`, '-XX:FlightRecorderOptions=stackdepth=96')
    args.push('-Droseac.discord=http://127.0.0.1:8198/api/v10')
    args.push('-jar', 'server.jar', 'nogui')
    this.proc = spawn('java', args, { cwd: dir })
    let rest = ''
    const read = data => {
      const parts = (rest + data).split(/\r?\n/)
      rest = parts.pop()
      for (const line of parts) {
        // eslint-disable-next-line no-control-regex
        const clean = line.replace(/\u001b\[[0-9;]*m/g, '').replace(/§./g, '')
        this.lines.push(clean)
        if (process.env.VERBOSE === 'true') console.log('    | ' + clean)
      }
    }
    this.proc.stdout.setEncoding('utf8').on('data', read)
    this.proc.stderr.setEncoding('utf8').on('data', read)
    await until('sunucu acilisi', () => {
      if (this.proc.exitCode !== null) throw new Error('Sunucu kapandi, kod ' + this.proc.exitCode)
      return this.lines.some(l => /Done \(/.test(l))
    }, 360000)
  }

  send (command) { this.proc.stdin.write(command + '\n') }

  async ask (command, pattern, timeout) {
    const from = this.lines.length
    this.send(command)
    return until(`"${command}" cevabi`, () => {
      for (const line of this.lines.slice(from)) {
        const match = line.match(pattern)
        if (match) return match
      }
    }, timeout)
  }

  async stop () {
    const closed = once(this.proc, 'exit')
    this.send('stop')
    await closed
  }

  /** Oyuncunun isaretlendigi kontroller: { 'Fly A': 3 } */
  async flags (name) {
    const from = this.lines.length
    await this.ask('roseac profil ' + name, new RegExp(name + ' \\| VL'))
    await sleep(250)
    const out = {}
    for (const line of this.lines.slice(from)) {
      const m = line.match(/(?:\]: |^)([A-Za-z]+ [A-Z]) - VL [\d.,]+ \((\d+)/)
      if (m) out[m[1]] = Number(m[2])
    }
    return out
  }

  details (name, from) {
    return this.lines.slice(from).filter(l => l.includes(name + ' -> ')).slice(-6).map(l => '      ' + l).join('\n')
  }
}

// --- Gecikmeli vekil: gercek internet baglantisi gibi ping ve dalgalanma ---

function laggyProxy (port, target, ping, jitter) {
  const server = net.createServer(a => {
    const b = net.connect(target, '127.0.0.1')
    for (const [from, to] of [[a, b], [b, a]]) {
      let last = 0
      const queue = [] // zamanlayicilar yer degistirse de veri sirasi bozulmaz
      from.on('data', data => {
        const at = Math.max(last, Date.now() + ping / 2 + Math.random() * jitter)
        last = at
        queue.push(data)
        setTimeout(() => { const next = queue.shift(); if (!to.destroyed) to.write(next) }, at - Date.now())
      })
      from.on('error', () => {})
      from.on('close', () => to.destroy())
      from.setNoDelay(true)
    }
  })
  server.listen(port, '127.0.0.1')
  return server
}

// --- Test ---

async function main () {
  fs.rmSync(dir, { recursive: true, force: true })
  fs.mkdirSync(path.join(dir, 'plugins', 'RoseAC'), { recursive: true })
  await download()
  fs.copyFileSync(jar, path.join(dir, 'plugins', 'RoseAC.jar'))
  fs.copyFileSync('fizik.js', require.resolve('prismarine-physics'))
  await guard().catch(x => console.log('    WorldGuard yok: ' + x.message))
  if (clanSword) fs.copyFileSync(clanJar, path.join(dir, 'plugins', 'ClanSword.jar'))
  const hooks = []
  const dressed = []
  const hook = http.createServer((req, res) => {
    let body = ''
    req.on('data', d => { body += d }).on('end', () => {
      if (req.method === 'POST') { hooks.push([req.url, body]); res.writeHead(204); return res.end() }
      dressed.push([req.method, req.url, body.slice(0, 60)])
      res.writeHead(200, { 'Content-Type': 'application/json' })
      res.end(JSON.stringify({ id: '1', token: 'x', avatar: null }))
    })
  }).listen(8199, '127.0.0.1')
  fs.writeFileSync(path.join(dir, 'plugins', 'RoseAC', 'config.yml'), [
    `koruma-duzeyi: ${level}`, 'bildirim:', '  konsol: true',
    'kayit:', `  veritabani: ${database}`, '  saklama-gun: 30', '  mysql:', '    adres: 127.0.0.1', '    sifre: root',
    'discord:', '  aktif: true', '  uyari-webhook: "http://127.0.0.1:8199/uyari"', '  ceza-webhook: "http://127.0.0.1:8199/ceza"', '  en-az-vl: 2', '  ceza-etiket: "@here"'
  ].join('\n') + '\n')
  if (hubThat) {
    fs.copyFileSync(hubJar, path.join(dir, 'plugins', 'HubThat.jar'))
    fs.mkdirSync(path.join(dir, 'plugins', 'HubThat'), { recursive: true })
    fs.writeFileSync(path.join(dir, 'plugins', 'HubThat', 'config.yml'), 'update-checker:\n  enable: false\ngamemode:\n  set-on-join: false\nteleportation:\n  teleport-to-hub-on-join: false\n  teleport-to-hub-on-respawn: false\n  respawn-handler: false\n')
    fs.mkdirSync(path.join(dir, 'plugins', 'bStats'), { recursive: true })
    fs.writeFileSync(path.join(dir, 'plugins', 'bStats', 'config.yml'), 'enabled: false\n')
  }
  // 1.4.0'dan kalan acik rapor
  fs.writeFileSync(path.join(dir, 'plugins', 'RoseAC', 'durum.yml'), "raporlar:\n- '7|1766000000000|ACIK|Eskici|00000000-0000-4000-8000-000000000001|EskiSupheli|||world 1 2 3|VL 1.0|eski surumden rapor'\n- '8|1766000000000|HAKLI|Eskici|00000000-0000-4000-8000-000000000001|Kapanmis|||world 1 2 3|VL 1.0|kapanmis'\n")
  // Sunucunun kendi listesinde onceden yasakli biri: acilista iceri alinmali
  fs.writeFileSync(path.join(dir, 'banned-players.json'), JSON.stringify([{ uuid: offlineId('EskiBanli'), name: 'EskiBanli', created: '2026-01-02 03:04:05 +0000', source: 'Sahip', expires: 'forever', reason: 'eski listeden' }]))
  fs.writeFileSync(path.join(dir, 'eula.txt'), 'eula=true\n')
  fs.writeFileSync(path.join(dir, 'server.properties'), [
    'online-mode=false', 'max-players=60', 'server-port=25565', 'level-type=flat', 'spawn-protection=0', 'view-distance=5',
    `allow-nether=${!crowd}`, 'spawn-monsters=true', 'spawn-animals=false', 'spawn-npcs=false', 'difficulty=easy', 'sync-chunk-writes=false',
    // Eski istemci 0'in altini gormez: zemin yukari alinir
    ...(old.length ? ['generator-settings={"biome":"minecraft:plains","layers":[{"block":"minecraft:stone","height":68},{"block":"minecraft:grass_block","height":1}]}'] : []),
    'enforce-secure-profile=false', 'max-tick-time=-1', 'gamemode=survival', 'generate-structures=false', 'allow-flight=true'
  ].join('\n') + '\n')
  fs.writeFileSync(path.join(dir, 'bukkit.yml'), 'settings:\n  allow-end: false\n  connection-throttle: -1\n')

  const server = new Server()
  const bots = []
  const connect = async (username, port, clientVersion = version, host = '127.0.0.1') => {
    const bot = require('mineflayer').createBot({ host, port, username, auth: 'offline', version: clientVersion })
    bots.push(bot)
    bot.on('error', e => console.log(`    ${username} hatasi: ${e.message}`))
    bot._client.on('abilities', p => { bot.flags = p.flags })
    connect.last = bot
    bot.on('end', r => { bot.gone = true; console.log(`    ${username} baglantisi bitti: ${r}`) })
    bot.on('kicked', r => { bot.wasKicked = typeof r === 'string' ? r : JSON.stringify(r) })
    if (atLeast(21, 9) && clientVersion === version) {
      // mineflayer 4.39 yeni hiz paketini de 8000'e boluyor; botun geri tepmeyi gercekten almasi icin duzeltilir
      bot._client.on('entity_velocity', p => { const x = bot.entities[p.entityId]; if (x) process.nextTick(() => x.velocity.set(p.velocity.x, p.velocity.y, p.velocity.z)) })
    }
    // Gercek istemci yaw degerini 360'a sarmaz; bot kutuphanesi sarar. Sunucu bakisi degistirince onun verdigi degerden devam edilir
    let turned = null
    const send = bot._client.write
    bot._client.on('position', () => { turned = null })
    bot._client.write = function (name, data) {
      if (data && typeof data.yaw === 'number' && /look|position/.test(name)) {
        if (turned !== null) data = { ...data, yaw: turned + ((data.yaw - turned) % 360 + 540) % 360 - 180 }
        turned = data.yaw
      }
      return send.call(this, name, data)
    }
    let joined = false
    const refused = new Promise((resolve, reject) => bot.once('end', () => { if (!joined) reject(new Error(username + ' alinmadi')) }))
    await Promise.race([refused, once(bot, 'spawn').then(() => { joined = true }), sleep(30000).then(() => {
      if (!joined) { bot.end(); throw new Error(username + ' baglanamadi') }
    })])
    return bot
  }

  try {
    console.log(`== ${software} ${version}: sunucu aciliyor`)
    await server.start()
    ok(server.lines.some(l => new RegExp(`RoseAC etkin: 65 kontrol, düzey ${level}`).test(l)), `eklenti acildi, duzey ${level}`)
    const configFile = path.join(dir, 'plugins', 'RoseAC', 'config.yml')
    ok(/ihlal-suresi: 30d/.test(fs.readFileSync(configFile, 'utf8')) && !/saklama-gun/.test(fs.readFileSync(configFile, 'utf8')), 'eski saklama-gun ayari ihlal-suresi oldu')
    const levelFile = path.join(dir, 'plugins', 'RoseAC', 'duzeyler', level + '.yml')
    for (const rule of atLeast(21, 11) ? ['minecraft:advance_time', 'minecraft:advance_weather', 'minecraft:spawn_monsters', 'minecraft:spawn_mobs'] : ['doMobSpawning', 'doDaylightCycle', 'doWeatherCycle']) server.send(`gamerule ${rule} false`)
    server.send('kill @e[type=!minecraft:player]')

    if (crowd) return await load(server, connect, configFile)
    const bot = await connect('Bot', 25565)
    const target = await connect('Hedef', 25565)
    await sleep(3000)
    const F = Math.floor(bot.entity.position.y) // yer seviyesi
    const run = c => server.send(c)
    const tp = async (b, x, y, z, yaw = 0) => {
      b.clearControlStates()
      run(`tp ${b.username} ${x} ${y} ${z} ${yaw} 0`)
      await until('isinlanma', () => b.entity.position.distanceTo(new Vec3(x, y, z)) < 1.5, 8000)
      await sleep(1200)
    }
    const face = (b, yaw, pitch = 0) => b.look(Math.PI - yaw * Math.PI / 180, -pitch * Math.PI / 180, true)
    const lookAt = (b, p) => b.lookAt(p, true)
    const ticks = async (b, n, fn) => {
      let i = 0
      await new Promise(resolve => {
        const h = () => { fn(i++); if (i >= n) { b.removeListener('physicsTick', h); resolve() } }
        b.on('physicsTick', h)
      })
    }

    /**
     * Kosan rakiple yakin dovus. Rakip saga sola kosar, ziplar. Vuran onu gercek istemci gibi gorur: gelen konuma 3 tikte
     * kayan yer. hand: 'insan' (gecikmeli, titrek, tahminli) ya da 'kilit' (hedefin yerini dogrudan okur).
     */
    const duel = async (b, t, seconds, { hand = 'insan', reach = 3, only = 0, speed = 0.55 } = {}) => {
      const deg = a => a * 180 / Math.PI, wrap = a => { a %= 360; return a > 180 ? a - 360 : a < -180 ? a + 360 : a }
      await tp(t, 3, F, 20.5)
      await tp(b, 0.5, F, 20.5, -90)
      const e = b.players[t.username].entity
      let see = e.position.clone(), goal = see.clone(), steps = 0, wait = 0, hits = 0, tried = 0, far = 0
      let seenFor = 0, slow = 3
      const old = []
      const moved = x => { if (x.id === e.id) { goal = e.position.clone(); steps = 3 } }
      b.on('entityMoved', moved)
      let yaw = -90, pitch = 0, noise = 0, noiseP = 0, last = b.entity.position.clone(), before = last.clone(), flick = 0, size = 0
      const angle = (p, q) => deg(Math.atan2(-(q.x - p.x), q.z - p.z))
      // Ekrandaki kutuya bakis isininin uzakligi
      const ray = (o, y, p) => {
        const ry = y * Math.PI / 180, rp = p * Math.PI / 180, d = [-Math.sin(ry) * Math.cos(rp), -Math.sin(rp), Math.cos(ry) * Math.cos(rp)]
        const lo = [see.x - 0.3, see.y, see.z - 0.3], hi = [see.x + 0.3, see.y + 1.8, see.z + 0.3], c = [o.x, o.y + 1.62, o.z]
        let a = 0, z = 99
        for (let i = 0; i < 3; i++) {
          const u = (lo[i] - c[i]) / d[i], v = (hi[i] - c[i]) / d[i]
          a = Math.max(a, Math.min(u, v)); z = Math.min(z, Math.max(u, v))
        }
        return a <= z ? a : -1
      }
      const tick = () => {
        const err = wrap(angle(last, see) - yaw), flat = Math.max(0.6, Math.hypot(see.x - last.x, see.z - last.z))
        const up = deg(-Math.atan2(see.y + 1.1 - last.y - 1.62, flat))
        const step = 0.15
        let turn, lift
        if (hand === 'kilit') { turn = err; lift = up - pitch } else {
          const p = old[Math.max(0, old.length - 4)] || see, q = old[Math.max(0, old.length - 6)] || p
          const rate = wrap(angle(last, p) - angle(last, q)) / 2, own = wrap(angle(last, see) - angle(before, see))
          noise = noise * 0.7 + (rnd() + rnd() + rnd() - 1.5) * 1.6
          noiseP = noiseP * 0.7 + (rnd() + rnd() + rnd() - 1.5)
          const off = wrap(angle(last, p) + rate * 2.5 - yaw)
          turn = own + rate * 0.8 + off * 0.3 + noise
          if (flick > 0) { turn += size / 3; flick-- } else if (Math.abs(off) > 15 && rnd() < 0.3) { flick = 3; size = off * (0.7 + rnd() * 0.4) }
          lift = (up - pitch) * 0.2 + noiseP * 0.6
        }
        turn = Math.round(turn / step) * step; lift = Math.round(lift / step) * step
        if (hand === 'kilit') turn = err
        yaw += turn; pitch = Math.max(-89, Math.min(89, pitch + lift))
        face(b, yaw, pitch)
        const d = ray(last, yaw, pitch)
        // Insan hedefi nisanda gorup sonra tiklar
        seenFor = d >= 0 && d < reach ? seenFor + 1 : 0
        if (--wait <= 0 && d >= 0 && d < reach && d >= only && (hand === 'kilit' || only || seenFor > slow)) {
          slow = 1 + Math.floor(rnd() * 5)
          b.attack(e)
          hits++; if (d > 3) far++
          // Insan bekleme suresini tam tutturamaz
          wait = 11 + Math.floor(rnd() * 7)
        } else if (wait <= 0 && hand !== 'kilit' && rnd() < 0.12) { b.swingArm('right'); tried++; wait = 4 + Math.floor(rnd() * 5) }
        b.setControlState('forward', flat > (only ? only + 0.45 : 2.5)); b.setControlState('back', flat < (only ? only + 0.1 : 1.6))
        // Tik biter: hedef ekranda bir adim kayar
        if (steps > 0) { see = see.plus(goal.minus(see).scaled(1 / steps)); steps-- }
        old.push(see.clone()); if (old.length > 20) old.shift()
        before = last
        last = b.entity.position.clone()
      }
      run(`effect give ${t.username} minecraft:resistance ${seconds + 10} 4`)
      run(`effect give ${t.username} minecraft:instant_health 1 3`)
      b.on('physicsTick', tick)
      try {
        const end = Date.now() + seconds * 1000
        while (Date.now() < end) {
          const left = rnd() < 0.5, me = b.entity.position
          face(t, deg(Math.atan2(-(me.x - t.entity.position.x), me.z - t.entity.position.z)), 0)
          t.setControlState('left', left); t.setControlState('right', !left)
          t.setControlState('back', rnd() < 0.3); t.setControlState('jump', rnd() < 0.15)
          await sleep(200 + rnd() * speed * 1000)
          // Alan disina cikmasinlar
          const p = t.entity.position
          if (Math.abs(p.x) > 24 || Math.abs(p.z) > 26) { await tp(t, 3, F, 20.5); await tp(b, 0.5, F, 20.5, -90); yaw = -90; pitch = 0; see = e.position.clone(); goal = see.clone(); steps = 0 }
        }
      } finally {
        b.removeListener('physicsTick', tick)
        b.removeListener('entityMoved', moved)
        b.clearControlStates(); t.clearControlStates()
      }
      console.log(`      ${hand}: ${hits} vurus (${far} tanesi 3 bloktan uzak), ${tried} bosa`)
      return hits
    }

    console.log('== Alan hazirlaniyor')
    // Zemin tas, etrafi acik. Alan: x 0..60, z -30..30
    for (let x = -30; x < 60; x += 15) run(`fill ${x} ${F - 1} -30 ${x + 14} ${F - 1} 30 stone`)
    for (let x = -30; x < 60; x += 15) run(`fill ${x} ${F} -30 ${x + 14} ${F + 8} 30 air`)
    const flat = atLeast(17) ? 'stone_slab[type=bottom]' : 'stone_slab[type=bottom]'
    for (let i = 0; i < 6; i++) {
      run(`fill ${-20 + i * 4} ${F} 10 ${-20 + i * 4} ${F} 16 ${['stone', flat, 'oak_stairs[facing=west]', 'white_carpet', 'snow[layers=4]', 'oak_fence'][i]}`)
    }
    run(`fill -20 ${F - 1} -20 -8 ${F - 1} -8 ice`)
    run(`fill -6 ${F - 1} -20 0 ${F - 1} -8 soul_sand`)
    run(`fill 2 ${F - 1} -20 8 ${F - 1} -8 slime_block`)
    run(`fill 12 ${F - 4} -20 24 ${F - 1} -8 water`)
    run(`fill 30 ${F} -10 30 ${F + 8} -10 stone`)
    run(`fill 30 ${F} -9 30 ${F + 8} -9 ladder[facing=south]`)
    run(`fill 36 ${F} -12 40 ${F + 4} -12 stone`)
    run(`fill 30 ${F} 5 34 ${F} 9 cobweb`)
    // Ceza bolumune kadar kimse atilmasin
    // Kucuk isaretler de konsola dussun
    fs.writeFileSync(levelFile, fs.readFileSync(levelFile, 'utf8').replace(/bildirim-aralik-ms: \d+/, 'bildirim-aralik-ms: 0').replace(/^( {2}ceza:) .*/gm, '$1 yok').replace(/^( {2}bildirim-vl:) .*/gm, '$1 0'))
    await server.ask('roseac yenile', /Ayarlar yenilendi/)
    run('gamemode survival Bot')
    run('gamemode survival Hedef')
    for (const n of ['Bot', 'Hedef']) run(`effect give ${n} minecraft:saturation 99999 0`)
    await tp(target, -28.5, F, 28.5)
    await tp(bot, 0.5, F, 0.5)
    for (const [x, y, z, name, fix] of [
      [-20, F, 13, 'stone', `fill -20 ${F} 10 -20 ${F} 16 stone`], [-12, F, 13, 'oak_stairs', `fill -12 ${F} 10 -12 ${F} 16 oak_stairs[facing=west]`],
      [-14, F - 1, -14, 'ice', `fill -20 ${F - 1} -20 -8 ${F - 1} -8 ice`], [-3, F - 1, -14, 'soul_sand', `fill -6 ${F - 1} -20 0 ${F - 1} -8 soul_sand`],
      [5, F - 1, -14, 'slime_block', `fill 2 ${F - 1} -20 8 ${F - 1} -8 slime_block`], [18, F - 1, -14, 'water', `fill 12 ${F - 4} -20 24 ${F - 1} -8 water`],
      [30, F + 3, -9, 'ladder', `fill 30 ${F} -9 30 ${F + 8} -9 ladder[facing=south]`], [38, F + 2, -12, 'stone', `fill 36 ${F} -12 40 ${F + 4} -12 stone`],
      [32, F, 7, 'cobweb', `fill 30 ${F} 5 34 ${F} 9 cobweb`], [0, F - 1, 0, 'stone', `fill -14 ${F - 1} -7 14 ${F - 1} 9 stone`]
    ]) {
      const there = () => { const b = bot.blockAt(new Vec3(x, y, z)); return b && b.name === name }
      for (let i = 0; i < 6 && !there(); i++) { run(fix); await sleep(900) }
      if (!there()) ok(false, `alan kurulamadi: ${name} yerine ${(bot.blockAt(new Vec3(x, y, z)) || {}).name}`)
    }
    run('roseac sifirla Bot')
    await sleep(500)

    // ------------------------------------------------------------------ yasal oyun
    const legit = async (name, fn, who = 'Bot') => {
      if (only && !only.test(name)) return
      const from = server.lines.length
      run('roseac sifirla ' + who)
      await sleep(150)
      const b = who === 'Bot' ? current : target
      try { await Promise.race([fn(), sleep(120000).then(() => { throw new Error('takildi') })]) } catch (e) { ok(false, `yasal: ${name}: test yurumedi: ${e.message}`); return }
      b.clearControlStates()
      await sleep(400)
      const f = await server.flags(who)
      if (!ok(Object.keys(f).length === 0, `yasal: ${name}` + (Object.keys(f).length ? ' -> ' + JSON.stringify(f) : ''))) console.log(server.details(who, from) + server.details('Uzak', from) + ('\n' + server.lines.slice(from).filter(l => / iz /.test(l)).filter((l, i, a) => a.slice(Math.max(0, i - 6), i + 4).some(k => !/yatay=0.000. dikey=0.000/.test(k))).slice(0, 60).join('\n')))
    }
    let current = bot
    let waveCheck = null
    let seed = 12345
    const rnd = () => { seed = (seed * 1103515245 + 12345) & 0x7fffffff; return seed / 0x7fffffff }
    const wander = async (b, ms, opt = {}) => {
      const end = Date.now() + ms
      let yaw = rnd() * 360
      while (Date.now() < end) {
        const p = b.entity.position
        const c = opt.center || new Vec3(0, F, 0)
        const far = Math.hypot(p.x - c.x, p.z - c.z) > (opt.radius || 18)
        yaw = far ? Math.atan2(-(c.x - p.x), c.z - p.z) * 180 / Math.PI : yaw + (rnd() - 0.5) * 120
        b.setControlState('sprint', false)
        face(b, yaw, (rnd() - 0.5) * 60)
        b.setControlState('forward', rnd() < 0.85)
        b.setControlState('left', rnd() < 0.2)
        b.setControlState('right', rnd() < 0.2)
        b.setControlState('jump', rnd() < (opt.jump ?? 0.5))
        const sneak = opt.sneak !== false && rnd() < 0.12
        b.setControlState('sneak', sneak)
        if (!sneak && b.getControlState('forward') && rnd() < 0.7) b.setControlState('sprint', true)
        await sleep(200 + rnd() * 500)
      }
      b.clearControlStates()
      await sleep(600)
    }

    /** Kilic 1., fisek 2. yuvada; yedek fisekler cantada; elytra giyili. */
    const rocketKit = async b => {
      run(`clear ${b.username}`)
      await sleep(300)
      run(`give ${b.username} minecraft:diamond_sword 1`)
      run(`give ${b.username} minecraft:firework_rocket 64`)
      run(`give ${b.username} minecraft:elytra 1`)
      run(`effect give ${b.username} minecraft:resistance 90 4`)
      const has = n => b.inventory.items().find(i => i.name === n)
      await until('elytra takimi', () => has('elytra') && has('firework_rocket') && has('diamond_sword'), 5000)
      await b.equip(has('elytra'), 'torso')
      if (has('diamond_sword').slot !== 36) await b.moveSlotItem(has('diamond_sword').slot, 36)
      if (has('firework_rocket').slot !== 37) await b.moveSlotItem(has('firework_rocket').slot, 37)
      b.setQuickBarSlot(0)
      await tp(b, 0.5, F, 0.5)
      run(`tp ${b.username} 0.5 ${F + 60} 0.5 0 10`)
      await sleep(700)
    }
    /** Suzulmuyorsa yeniden havalanir; genis daireler cizer. */
    const soar = async b => {
      if (b.entity.position.y < F + 12 || b.entity.onGround || Math.hypot(b.entity.position.x, b.entity.position.z) > 110) {
        run(`tp ${b.username} 0.5 ${F + 60} 0.5 0 10`)
        await sleep(700)
      }
      if (!b.entity.elytraFlying) { await b.elytraFly().catch(x => console.log('      elytra: ' + x.message)); await sleep(250) }
      face(b, (soar.turn = (soar.turn || 0) + 35), 8)
    }
    const landed = async b => {
      b.clearControlStates()
      run(`tp ${b.username} 0.5 ${F} 0.5`)
      run(`effect clear ${b.username} minecraft:resistance`)
      run(`clear ${b.username}`)
      await sleep(700)
      b.setQuickBarSlot(0)
      await sleep(200)
    }

    const legitSuite = async (b, label) => {
      current = b
      await legit(label + 'dur ve etrafa bak', async () => { for (let i = 0; i < 20; i++) { face(b, rnd() * 360, rnd() * 160 - 80); await sleep(100) } })
      await legit(label + 'yuru, kos, zipla, egil', async () => { await tp(b, 0.5, F, 0.5); await wander(b, 12000) })
      await legit(label + 'basamak, merdiven blok, cit, kar', async () => { await tp(b, -10.5, F, 13.5); await wander(b, 12000, { center: new Vec3(-10, F, 13), radius: 9 }) })
      await legit(label + 'buz', async () => { await tp(b, -14.5, F, -14.5); await wander(b, 7000, { center: new Vec3(-14, F, -14), radius: 5 }) })
      await legit(label + 'ruh kumu ve slime', async () => { await tp(b, 0.5, F, -14.5); await wander(b, 8000, { center: new Vec3(1, F, -14), radius: 6, sneak: false }) })
      await legit(label + 'yuzme', async () => { await tp(b, 18.5, F, -14.5); await wander(b, 9000, { center: new Vec3(18, F, -14), radius: 4, sneak: false, jump: 0.7 }) })
      await legit(label + 'merdiven tirmanma', async () => {
        await tp(b, 30.5, F, -7.5)
        face(b, 180)
        b.setControlState('forward', true)
        await sleep(4500)
        b.setControlState('forward', false)
        await sleep(1500)
      })
      await legit(label + 'orumcek agi', async () => { await tp(b, 28.5, F, 7.5); face(b, -90); b.setControlState('forward', true); b.setControlState('jump', true); await sleep(6000) })
      await legit(label + 'hiz ve ziplama iksiri acilip kapanirken', async () => {
        await tp(b, 0.5, F, 0.5)
        const w = wander(b, 9000)
        for (let i = 0; i < 4; i++) {
          run(`effect give ${b.username} minecraft:speed 1 ${i % 3 + 1}`)
          run(`effect give ${b.username} minecraft:jump_boost 1 ${i % 3}`)
          await sleep(2200)
        }
        await w
      })
      await legit(label + 'havada ucurma (levitasyon) ve yavas dusus', async () => {
        await tp(b, 0.5, F, 0.5)
        run(`effect give ${b.username} minecraft:levitation 2 1`)
        await sleep(2100)
        run(`effect give ${b.username} minecraft:slow_falling 3 0`)
        await sleep(6000)
      })
      await legit(label + 'yuksekten dusme', async () => { await tp(b, 0.5, F + 14, 0.5).catch(() => {}); await sleep(2500); run(`effect give ${b.username} minecraft:instant_health 1 3`) })
      await legit(label + 'kosarken surekli isinlanma', async () => {
        for (let i = 0; i < 8; i++) {
          face(b, rnd() * 360)
          b.setControlState('forward', true)
          b.setControlState('sprint', true)
          b.setControlState('jump', i % 2 === 0)
          await sleep(500)
          run(`tp ${b.username} ${(rnd() * 10 - 5).toFixed(2)} ${F + (i % 3)} ${(rnd() * 10 - 5).toFixed(2)}`)
          await sleep(500)
        }
      })
      await legit(label + 'patlama ve vurus geri tepmesi', async () => {
        await tp(b, 0.5, F, 0.5)
        run(`effect give ${b.username} minecraft:resistance 20 3`)
        for (let i = 0; i < 4; i++) {
          const p = b.entity.position
          run(`summon ${atLeast(20, 5) ? 'tnt' : 'tnt'} ${(p.x + 2).toFixed(1)} ${F} ${(p.z + 1).toFixed(1)} ${atLeast(20, 3) ? '{fuse:1}' : '{Fuse:1}'}`)
          await sleep(1300)
          await tp(target, b.entity.position.x + 1.6, F, b.entity.position.z).catch(() => {})
          for (let k = 0; k < 2; k++) {
            await lookAt(target, b.entity.position.offset(0, 1.2, 0))
            const e = target.players[b.username] && target.players[b.username].entity
            if (e && e.position.distanceTo(target.entity.position) < 2.9) target.attack(e)
            await sleep(700)
          }
        }
        run(`fill -30 ${F - 1} -7 29 ${F - 1} 9 stone replace air`)
        run(`effect give ${b.username} minecraft:instant_health 1 3`)
        await tp(target, -28.5, F, 28.5)
      })
      await legit(label + 'hedefe normal vurma', async () => {
        await tp(b, 0.5, F, 20.5)
        for (let i = 0; i < 12; i++) {
          if (i % 4 === 0) { await tp(target, b.entity.position.x + 2.2, F, b.entity.position.z).catch(() => {}) }
          const e = b.players.Hedef && b.players.Hedef.entity
          if (!e) continue
          await lookAt(b, e.position.offset(0, 1.1, 0))
          await sleep(120 + rnd() * 250)
          if (e.position.distanceTo(b.entity.position) < 2.8) b.attack(e)
          await sleep(550 + rnd() * 300)
        }
        run('effect give Hedef minecraft:instant_health 1 3')
        await tp(target, -28.5, F, 28.5)
      })
      if (b === bot || label) await legit(label + 'kosan rakiple dovus', async () => {
        ok(await duel(b, target, 30) > 8, label + 'kosan rakibe gercekten vuruldu')
        await tp(target, -28.5, F, 28.5)
      })
      if (!label && b === bot && atLeast(21, 11) && software !== 'spigot') await legit('eklentinin uzun menzilli silahi (attack_range)', async () => {
        run('clear Bot')
        await tp(target, 5, F, 20.5)
        await tp(b, 0.5, F, 20.5, -90)
        run('effect give Hedef minecraft:resistance 20 4')
        run('attribute Hedef minecraft:knockback_resistance base set 1')
        run('give Bot minecraft:iron_sword[minecraft:attack_range={max_reach:5.0f}]')
        await sleep(900)
        await b.equip(b.inventory.items().find(i => i.name === 'iron_sword'), 'hand')
        await sleep(400)
        const from = target.health
        for (let i = 0; i < 6; i++) { await lookAt(b, b.players.Hedef.entity.position.offset(0, 1.5, 0)); await sleep(80); b.attack(b.players.Hedef.entity); await sleep(700 + rnd() * 200) }
        console.log(`      saglik ${from} -> ${target.health}`)
        run('attribute Hedef minecraft:knockback_resistance base set 0')
        run('clear Bot')
        await tp(target, -28.5, F, 28.5)
      })
      await legit(label + 'sag tik basili: XP sisesi atma', async () => {
        await tp(b, 0.5, F, 20.5)
        run(`clear ${b.username}`)
        for (let i = 0; i < 4; i++) run(`give ${b.username} minecraft:experience_bottle 64`)
        await sleep(800)
        await b.equip(b.inventory.items().find(i => i.name === 'experience_bottle'), 'hand')
        face(b, 90, 40)
        // Istemci basili sag tikta tam 4 tikte bir kullanir ve kol sallar
        await ticks(b, 4 * 230, k => { if (k % 4 === 0) { b.activateItem(); b.swingArm('right') } })
        run(`clear ${b.username}`)
        run('kill @e[type=!minecraft:player]')
      })
      await legit(label + 'canavarla dovusme', async () => {
        await tp(b, 0.5, F, 20.5)
        run(`effect give ${b.username} minecraft:resistance 20 4`)
        run(`summon husk 5.5 ${F} 20.5 {PersistenceRequired:1b}`)
        let hits = 0
        for (const end = Date.now() + 10000; Date.now() < end;) {
          const mob = Object.values(b.entities).find(x => x.name === 'husk')
          if (!mob) { await sleep(100); continue }
          await lookAt(b, mob.position.offset(0, 1.2, 0))
          // Insan eli: tepki suresi her vurusta baska
          await sleep(60 + rnd() * 300)
          await lookAt(b, mob.position.offset(0, 1 + rnd() * 0.4, 0))
          if (mob.position.distanceTo(b.entity.position) < 3) { b.attack(mob); hits++; await sleep(500 + rnd() * 350) }
        }
        run('kill @e[type=husk]')
        if (!hits) console.log('      (canavara hic vurulamadi)')
      })
      await legit(label + 'blok kirma ve koyma', async () => {
        await tp(b, 0.5, F, 0.5)
        run(`clear ${b.username}`)
        run(`fill 2 ${F} 0 2 ${F + 1} 0 dirt`)
        run(`give ${b.username} minecraft:cobblestone 32`)
        run(`give ${b.username} minecraft:iron_pickaxe 1`)
        await sleep(900)
        for (const y of [1, 0]) {
          const block = b.blockAt(new Vec3(2, F + y, 0))
          if (block && block.name === 'dirt') await b.dig(block, true)
          await sleep(300)
        }
        const stone = b.inventory.items().find(i => i.name === 'cobblestone')
        await b.equip(stone, 'hand')
        for (let i = 0; i < 4; i++) {
          const floor = b.blockAt(new Vec3(2, F - 1, i - 1))
          await lookAt(b, floor.position.offset(0.5, 1, 0.5))
          await sleep(120)
          await b.placeBlock(floor, new Vec3(0, 1, 0)).catch(() => {})
          await sleep(250)
        }
        await b.equip(b.inventory.items().find(i => i.name === 'iron_pickaxe'), 'hand')
        for (let i = 0; i < 4; i++) {
          const block = b.blockAt(new Vec3(2, F, i - 1))
          if (block && block.name === 'cobblestone') await b.dig(block, true)
          await sleep(150)
        }
        ok(b.blockAt(new Vec3(2, F, 0)).name === 'air', label + 'kirilan blok gercekten kirildi')
      })
      await legit(label + 'yemek, sandik ve envanter', async () => {
        await tp(b, 0.5, F, 4.5)
        run(`give ${b.username} minecraft:golden_apple 2`)
        run(`setblock 2 ${F} 4 chest`)
        await sleep(900)
        await b.equip(b.inventory.items().find(i => i.name === 'golden_apple'), 'hand')
        await b.consume().catch(() => {})
        const chest = await b.openContainer(b.blockAt(new Vec3(2, F, 4)))
        for (let i = 0; i < 5; i++) { await b.clickWindow(27 + i, 0, 1).catch(() => {}); await sleep(120 + rnd() * 150) }
        chest.close()
        run(`setblock 2 ${F} 4 air`)
      })
      await legit(label + 'yaraticida ucup hayatta kalmaya donme', async () => {
        run(`gamemode creative ${b.username}`)
        await sleep(700)
        b.creative.startFlying()
        for (let i = 0; i < 20; i++) { b.entity.position.y += 0.3; b.entity.position.x += 0.3; await sleep(50) }
        b.creative.stopFlying()
        run(`gamemode survival ${b.username}`)
        await sleep(3000)
        run(`effect give ${b.username} minecraft:instant_health 1 3`)
      })
      await legit(label + 'elytra ile suzulme', async () => {
        run(atLeast(17) ? `item replace entity ${b.username} armor.chest with elytra` : `replaceitem entity ${b.username} armor.chest elytra`)
        await sleep(500)
        if (!b.inventory.slots[6]) {
          // Folia'da "item replace entity" calismiyor
          run(`give ${b.username} minecraft:elytra 1`)
          await sleep(700)
          await b.equip(b.inventory.items().find(i => i.name === 'elytra'), 'torso').catch(x => console.log('    elytra giyilemedi: ' + x.message))
          await sleep(300)
        }
        run(`tp ${b.username} 0.5 ${F + 45} 0.5 0 10`)
        await sleep(900)
        face(b, 45, 12)
        await b.elytraFly().catch(e => console.log('    elytra: ' + e.message))
        for (let i = 0; i < 12; i++) { face(b, 45 + i * 18, 5 + (i % 4) * 9); await sleep(400) }
        await until('inis', () => b.entity.onGround, 15000).catch(() => {})
        run(atLeast(17) ? `item replace entity ${b.username} armor.chest with air` : `replaceitem entity ${b.username} armor.chest air`)
        run(`effect give ${b.username} minecraft:instant_health 1 3`)
      })
      await legit(label + 'isinlanma varisi ve eksik zemin', async () => {
        const flat = (x, y, z, onGround) => b._client.write('position', { x, y, z, onGround, flags: { onGround, hasHorizontalCollision: false } })
        const places = [[180.5, 40.5], [-160.5, 90.5], [90.5, -170.5], [0.5, 0.5]]
        for (const [x, z] of places) run(`forceload add ${Math.floor(x)} ${Math.floor(z)}`)
        await tp(b, 0.5, F, 0.5)
        await sleep(800)
        let back = 0
        for (const [x, z] of places) {
          // Varista zemini daha yuklenmemis istemci: isinlanma onayindan sonra asagi suzulur
          const sink = () => {
            b.removeListener('forcedMove', sink)
            setTimeout(() => { flat(x, F - 0.098, z, false) }, 10)
            setTimeout(() => { flat(x, F - 0.29, z, false) }, 60)
          }
          b.on('forcedMove', sink)
          run(`tp ${b.username} ${x} ${F} ${z}`)
          await sleep(1800)
          b.removeListener('forcedMove', sink)
          const p = b.entity.position
          if (Math.hypot(p.x - x, p.z - z) > 3 || Math.abs(p.y - F) > 0.6) { back++; console.log(`      ${x} ${z} yerine ${p}`) }
          await wander(b, 900, { center: new Vec3(x, F, z), radius: 6 })
        }
        ok(back === 0, label + 'isinlanan oyuncu varis yerinde kaldi, geri donen: ' + back)
        for (const [x, z] of places) run(`forceload remove ${Math.floor(x)} ${Math.floor(z)}`)
        // Hayalet blok: istemci ayaginin altindaki blogu bos saniyor
        await tp(b, 0.5, F, 0.5)
        await sleep(700)
        const hole = new Vec3(0, F - 1, 0)
        const id = b.blockAt(hole).stateId
        await b.world.setBlockStateId(hole, 0)
        await sleep(2500)
        ok(b.blockAt(hole).stateId === id && Math.abs(b.entity.position.y - F) < 0.1, `${label}hayalet blok yeniden gonderildi (${b.blockAt(hole).name}, y=${b.entity.position.y.toFixed(2)})`)
      })
      await legit(label + 'elytra, hiz, roket ve vurus', async () => {
        run(`clear ${b.username}`)
        run(`give ${b.username} minecraft:elytra 1`)
        run(`give ${b.username} minecraft:firework_rocket 64`)
        run(`effect give ${b.username} minecraft:speed 60 2`)
        run(`effect give ${b.username} minecraft:resistance 60 4`)
        await tp(b, 0.5, F, 0.5)
        run(`summon minecraft:husk 0.5 ${F} 6.5 {NoAI:1b,Invulnerable:1b}`)
        const pig = await until('husk', () => Object.values(b.entities).find(e => e.name === 'husk'), 5000)
        await until('elytra ve fisek', () => b.inventory.items().find(i => i.name === 'elytra') && b.inventory.items().find(i => i.name === 'firework_rocket'), 5000)
        await b.equip(b.inventory.items().find(i => i.name === 'elytra'), 'torso')
        await b.equip(b.inventory.items().find(i => i.name === 'firework_rocket'), 'hand')
        run(`tp ${b.username} 0.5 ${F + 45} 0.5 0 10`)
        await sleep(700)
        const from = server.lines.length
        let pulls = 0, rockets = 0, hits = 0, fast = 0
        const pulled = () => pulls++
        b.on('forcedMove', pulled)
        b.setControlState('forward', true)
        b.setControlState('sprint', true)
        const hit = async () => {
          b.attack(pig)
          hits++
          // Istemci kosarken vurunca yatay hizini 0.6'ya indirir
          b.entity.velocity.x *= 0.6
          b.entity.velocity.z *= 0.6
        }
        try {
          for (let i = 0; i < 26; i++) {
            if (b.entity.onGround) {
              // Yere inince zipla, havada yeniden ac
              b.setControlState('jump', true)
              await sleep(250)
              b.setControlState('jump', false)
            }
            if (!b.entity.elytraFlying) { await b.elytraFly().catch(() => {}); await sleep(200) }
            face(b, i * 40, i % 5 === 4 ? 90 : i % 4 === 3 ? 35 : -12 + (i % 3) * 12)
            if (i % 3 === 0 && b.entity.elytraFlying) { b.activateItem(); rockets++ }
            await sleep(180)
            await hit()
            await sleep(120)
            await hit()
            fast = Math.max(fast, Math.hypot(b.entity.velocity.x, b.entity.velocity.z))
            await sleep(120)
          }
        } finally {
          b.removeListener('forcedMove', pulled)
          b.clearControlStates()
          run('kill @e[type=husk]')
        }
        console.log(`      fisek ${rockets}, vurus ${hits}, en hizli ${fast.toFixed(2)} blok/tik, geri cekme ${pulls}`)
        ok(rockets > 3 && hits > 10 && fast > 0.6, label + 'elytra gercekten hizlandi ve vurdu')
        // Oyunun kendi duzeltmeleri (botun govdesi suzulurken kuculmez) sayilmaz
        const ours = server.lines.slice(from).filter(l => l.includes('iz geri cekme ' + b.username))
        ok(ours.length === 0, label + 'elytrada RoseAC geri cekmedi: ' + ours.length)
        run(`tp ${b.username} 0.5 ${F} 0.5`)
        run(`effect clear ${b.username} minecraft:speed`)
        run(`effect clear ${b.username} minecraft:resistance`)
        run(`clear ${b.username}`)
        await sleep(600)
      })
      // Eski istemcide bot canta tiklamalarina cevap alamiyor; onlarin paket sirasi RocketSwapTest'te
      if (!old.length) await legit(label + 'elytrada hizli kilic - fisek degistirme', async () => {
        await rocketKit(b)
        let used = 0, left = 64
        try {
          for (let i = 0; i < 14; i++) {
            await soar(b)
            // Gercek istemci: yuva ve sag tik ayni tikte, geri donus en erken sonraki tikte. Arada bir cok hizli el
            await ticks(b, 1, () => {})
            b.setQuickBarSlot(1)
            b.activateItem()
            used++
            await ticks(b, i % 4 === 0 ? 1 : 2 + Math.floor(rnd() * 4), () => {})
            b.setQuickBarSlot(0)
            b.swingArm()
            await sleep(250 + rnd() * 300)
          }
          left = b.inventory.slots.reduce((n, i) => n + (i && i.name === 'firework_rocket' ? i.count : 0), 0)
        } finally { await landed(b) }
        ok(64 - left >= used * 0.6, `${label}fisekler gercekten ates aldi: ${64 - left}/${used}`)
      })
    }

    if (old.length) {
      bot.end()
      await sleep(1000)
      await oldClients({ server, run, connect, tp, F, face, ticks, lookAt, target, legitSuite, legit, wander })
      const bad = server.lines.filter(l => /Beklenmeyen hata|org\.jestron|Could not pass event|generated an exception/i.test(l))
      ok(bad.length === 0, 'konsolda eklenti hatasi yok' + (bad.length ? '\n' + bad.slice(0, 25).join('\n') : ''))
      for (const b of bots) b.end()
      await server.stop()
      if (failures.length) console.log(`\n== eski istemciler: ${failures.length} HATA\n - ` + failures.join('\n - '))
      else console.log('== eski istemciler: TUM TESTLER GECTI')
      process.exit(failures.length ? 1 : 0)
    }

    console.log('== Yasal oyun: hic isaret olmamali')
    await legit('olup yeniden dogma', async () => {
      await tp(bot, 0.5, F, 0.5)
      const w = wander(bot, 3000)
      await sleep(1000)
      const alive = once(bot, 'spawn')
      run('kill Bot')
      await alive
      await w
      await sleep(1500)
      await tp(bot, 0.5, F, 0.5)
      await wander(bot, 5000)
    })
    run('effect give Bot minecraft:saturation 99999 0')
    if (software !== 'folia') {
      await legit('dunya degistirme', async () => {
        run('execute in minecraft:the_nether run forceload add 0 0')
        await sleep(1500)
        run('execute in minecraft:the_nether run fill -7 99 -7 15 99 15 stone')
        run('execute in minecraft:the_nether run fill -7 100 -7 15 104 15 air')
        await sleep(500)
        bot.setControlState('forward', true)
        bot.setControlState('sprint', true)
        run('execute in minecraft:the_nether run tp Bot 4.5 100 4.5')
        await until('nether', () => /nether/.test(bot.game.dimension) && bot.entity.position.y > 98, 15000)
        await sleep(1000)
        await wander(bot, 5000, { center: new Vec3(4, 100, 4), radius: 5 })
        run(`execute in minecraft:overworld run tp Bot 0.5 ${F} 0.5`)
        await until('overworld', () => /overworld/.test(bot.game.dimension), 15000)
        await sleep(1500)
        await wander(bot, 3000)
      })
    }
    await legit('yaratici modda envanter, sonra vurma', async () => {
      for (let i = 0; i < 4; i++) {
        run('gamemode creative Bot')
        await sleep(500)
        bot.clickWindow(36 + i, 0, 0).catch(() => {})
        await sleep(150)
        bot._client.write('close_window', { windowId: 0 })
        run('gamemode survival Bot')
        await sleep(700)
        await tp(target, bot.entity.position.x + 2, F, bot.entity.position.z)
        const t = bot.players.Hedef.entity
        await lookAt(bot, t.position.offset(0, 1.1, 0))
        await sleep(150)
        bot.attack(t)
        await sleep(500)
      }
      run('effect give Hedef minecraft:instant_health 1 3')
      await tp(target, -28.5, F, 28.5)
    })
    await legitSuite(bot, '')
    if (only) { console.log('== Yalnizca secili testler: ' + process.env.SADECE) }
    if (['vanish', 'yetkili', 'sohbet', 'itiraz', 'savas'].includes(process.env.SADECE)) {
      // Kisa yol: yalniz vanish, yetkili sohbeti ya da susturma
      if (process.env.SADECE === 'vanish') await vanishTests({ server, run, connect, target, tp, F, discord: null }).catch(x => ok(false, 'Vanish: ' + (x.stack || x.message)))
      else if (process.env.SADECE === 'savas') await fightTests({ server, run, connect, target, tp, F, discord: null }).catch(x => ok(false, 'Savas: ' + (x.stack || x.message)))
      else if (process.env.SADECE === 'sohbet') await chatTests({ server, run, connect, target }).catch(x => ok(false, 'Sohbet: ' + (x.stack || x.message)))
      else if (process.env.SADECE === 'itiraz') await appealTests({ server, run, connect, target, configFile }).catch(x => ok(false, 'Itiraz: ' + (x.stack || x.message)))
      else await staffTests({ server, run, connect, target, configFile }).catch(x => ok(false, 'Yetkili sohbeti: ' + (x.stack || x.message)))
      const bad = server.lines.filter(l => /Beklenmeyen hata|Could not pass event|RoseAC.*Exception/.test(l))
      ok(!bad.length, 'konsolda eklenti hatasi yok' + (bad.length ? ': ' + bad[0] : ''))
      console.log(failures.length ? `\n== ${software} ${version}: ${failures.length} HATA\n - ` + failures.join('\n - ') : `== ${software} ${version}: TUM TESTLER GECTI`)
      server.proc.kill('SIGKILL')
      process.exit(failures.length ? 1 : 0)
    }

    // ------------------------------------------------------------------ hileler
    console.log('== Hileler: hepsi yakalanmali')
    current = bot
    const resist = n => run(`attribute Hedef minecraft:${atLeast(21, 2) ? '' : 'generic.'}knockback_resistance base set ${n}`)
    resist(1)
    const cheat = async (name, expected, fn) => {
      if (only && !only.test(name)) return
      const from = server.lines.length
      if (bot.wasKicked) throw new Error('bot beklenmedik sekilde atildi: ' + bot.wasKicked)
      run('roseac sifirla Bot')
      await sleep(150)
      let error = ''
      try { await fn() } catch (e) { error = ' (' + e.message + ')' }
      bot.clearControlStates()
      const at = bot.entity.position
      await sleep(400)
      const f = await server.flags('Bot')
      if (level === 'basit' && Object.keys(f).length === 0 && /^az /.test(name)) { console.log(`  [bilgi] basit duzey kucuk hileyi gormezden geldi: ${name}`); return }
      if (!ok(expected.some(k => f[k]), `hile: ${name} -> ${JSON.stringify(f)}${error}`)) console.log('      beklenen: ' + expected.join(' / ') + `, bot: ${at.x.toFixed(2)} ${(at.y - F).toFixed(2)} ${at.z.toFixed(2)}\n` + server.details('Bot', from) + '\n' + server.lines.slice(from).filter(l => only || !/ iz /.test(l)).slice(only ? -90 : -14).map(l => '      | ' + l).join('\n'))
      run('roseac sifirla Bot')
      run('effect give Bot minecraft:instant_health 1 3')
    }
    const e = () => bot.entity
    await cheat('havada asili kalma', ['Fly A'], async () => {
      await tp(bot, 0.5, F, 0.5)
      bot.setControlState('jump', true)
      await sleep(250)
      bot.setControlState('jump', false)
      const y = e().position.y
      await ticks(bot, 30, () => { e().position.y = y; e().velocity.y = 0; e().onGround = false })
    })
    await cheat('yeniden dogduktan sonra asili kalma', ['Fly A'], async () => {
      const alive = once(bot, 'spawn')
      run('kill Bot')
      await alive
      await sleep(3000)
      await tp(bot, 0.5, F, 0.5)
      bot.setControlState('jump', true)
      await sleep(250)
      bot.setControlState('jump', false)
      const y = e().position.y
      await ticks(bot, 30, () => { e().position.y = y; e().velocity.y = 0; e().onGround = false })
    })
    run('effect give Bot minecraft:saturation 99999 0')
    await cheat('yavas suzulme', ['Fly A'], async () => {
      await tp(bot, 0.5, F, 0.5)
      run(`tp Bot 0.5 ${F + 6} 0.5`)
      await ticks(bot, 45, i => { if (i > 5) { const v = e().velocity; if (v.y < -0.12) { e().position.y += -0.12 - v.y; v.y = -0.12 } } })
    })
    await cheat('hizli kosma (1.4x)', ['Speed A'], async () => {
      await tp(bot, -20.5, F, 0.5, -90)
      face(bot, -90)
      bot.setControlState('forward', true)
      bot.setControlState('sprint', true)
      await ticks(bot, 40, () => { e().position.x += 0.09 })
    })
    await cheat('az hizli kosma (1.1x)', ['Speed A'], async () => {
      await tp(bot, -20.5, F, 0.5, -90)
      face(bot, -90)
      bot.setControlState('forward', true)
      bot.setControlState('sprint', true)
      await ticks(bot, 70, () => { e().position.x += 0.028 })
    })
    await cheat('yuksek ziplama', ['HighJump A', 'Fly A'], async () => {
      await tp(bot, 0.5, F, 0.5)
      await ticks(bot, 30, i => { if (i === 5) { e().position.y += 0.75; e().velocity.y = 0.7; e().onGround = false } })
    })
    await cheat('adim (step)', ['Step A', 'HighJump A', 'Fly A'], async () => {
      let steps = 0
      console.log('      duvar: ' + bot.blockAt(new Vec3(-20, F, 13)).name)
      for (let r = 0; r < 3; r++) {
        await tp(bot, -21.5, F, 13.5, -90)
        face(bot, -90)
        bot.setControlState('forward', true)
        await ticks(bot, 25, () => { if (e().isCollidedHorizontally && e().onGround && e().position.y < F + 0.5) { steps++; e().position.y += 1; e().position.x += 0.1 } })
      }
      console.log('      cikilan: ' + steps)
    })
    await cheat('duvara tirmanma', ['Spider A', 'Fly A'], async () => {
      await tp(bot, 38.5, F, -9.5, 180)
      face(bot, 180)
      bot.setControlState('forward', true)
      const trace = []
      await ticks(bot, 50, i => { e().position.z = Math.max(e().position.z, -10.69); if (i > 12) { e().position.y += 0.2 - e().velocity.y; e().velocity.y = 0.2 } trace.push((e().position.y - F).toFixed(2)) })
      if (only) console.log('      iz: ' + trace.join(' '))
    })
    await cheat('havada yon degistirme (strafe)', ['Strafe A', 'Speed A'], async () => {
      await tp(bot, 0.5, F, 0.5)
      face(bot, -90)
      bot.setControlState('forward', true)
      bot.setControlState('sprint', true)
      bot.setControlState('jump', true)
      let a = 0
      await ticks(bot, 60, () => { if (!e().onGround) { a += 0.5; const s = 0.3; const v = e().velocity; e().position.x += Math.cos(a) * s - v.x; e().position.z += Math.sin(a) * s - v.z; v.x = Math.cos(a) * s; v.z = Math.sin(a) * s } })
    })
    await cheat('su ustunde yurume', ['Jesus A', 'Fly A'], async () => {
      await tp(bot, 11.2, F, -14.5, -90)
      face(bot, -90)
      bot.setControlState('forward', true)
      await ticks(bot, 70, () => { if (e().position.x > 12.32) { e().position.y = F - 0.04; e().velocity.y = 0; e().onGround = false } })
    })
    await cheat('dusus hasarini engelleme', ['NoFall A'], async () => {
      await tp(bot, 0.5, F, 0.5)
      run(`tp Bot 0.5 ${F + 16} 0.5`)
      await ticks(bot, 45, () => { e().onGround = true })
    })
    await cheat('yana kosma (omnisprint)', ['Sprint A'], async () => {
      await tp(bot, 20.5, F, 0.5, -90)
      face(bot, -90)
      bot.setControlState('back', true)
      bot.setControlState('sprint', true)
      await sleep(3000)
    })
    await cheat('oyunu hizlandirma (timer)', ['Timer A'], async () => {
      await tp(bot, 0.5, F, 0.5)
      await ticks(bot, 60, i => {
        const flags = { onGround: true, hasHorizontalCollision: undefined }
        bot._client.write('look', { yaw: i * 3.1, pitch: 5, onGround: true, flags })
        bot._client.write('look', { yaw: i * 3.1 + 1, pitch: 6, onGround: true, flags })
      })
    })
    await cheat('yerken yavaslamama', ['NoSlow A'], async () => {
      await tp(bot, -20.5, F, 0.5, -90)
      run('clear Bot')
      run('give Bot minecraft:golden_apple 8')
      await sleep(700)
      await bot.equip(bot.inventory.items().find(i => i.name === 'golden_apple'), 'hand')
      face(bot, -90)
      bot.activateItem()
      bot.setControlState('forward', true)
      await sleep(3200)
      bot.deactivateItem()
    })
    await cheat('izinsiz ucus paketi', ['Fly B'], async () => {
      await tp(bot, 0.5, F, 0.5)
      for (let i = 0; i < 4; i++) { bot._client.write('abilities', { flags: 2, flyingSpeed: 0.05, walkingSpeed: 0.1 }); await sleep(200) }
    })
    await cheat('duvardan gecme', ['Phase A', 'Speed A'], async () => {
      await tp(bot, 38.5, F, -10.9, 180)
      await sleep(500)
      for (let i = 0; i < 4; i++) { await ticks(bot, 6, k => { if (k === 1) e().position.z -= 0.9 }); await sleep(400) }
    })
    await cheat('envanter tiklarken kosma', ['InventoryMove A'], async () => {
      await tp(bot, -20.5, F, 0.5, -90)
      face(bot, -90)
      bot.setControlState('forward', true)
      bot.setControlState('sprint', true)
      for (let i = 0; i < 14; i++) { bot.clickWindow(36 + i % 9, 0, 0).catch(() => {}); await sleep(150) }
    })

    const near = async (distance, z = 20.5) => {
      await tp(bot, 0.5, F, z)
      await tp(target, 0.5 + distance, F, z)
      run('effect give Hedef minecraft:resistance 20 4')
      run('effect give Hedef minecraft:instant_health 1 3')
      await sleep(500)
      return bot.players.Hedef.entity
    }
    await cheat('uzaktan vurma (reach 4.4)', ['Reach A'], async () => {
      const t = await near(4.4)
      await lookAt(bot, t.position.offset(0, 1.2, 0))
      const h = target.health
      for (let i = 0; i < 6; i++) { bot.attack(t); await sleep(650) }
      ok(target.health >= h, `uzaktan vuruslar hasar vermedi (${h} -> ${target.health})`)
    })
    await cheat('az uzaktan vurma (reach 3.4)', ['Reach A'], async () => {
      const t = await near(3.75)
      await lookAt(bot, t.position.offset(0, 1.6, 0))
      for (let i = 0; i < 8; i++) { bot.attack(t); await sleep(650) }
    })
    await cheat('kosan hedefe uzaktan vurma (reach 3.2-3.6)', ['Reach A'], async () => {
      await duel(bot, target, 25, { reach: 3.6, only: 3.15 })
    })
    await cheat('killaura: kosan hedefe kilitli bakis', ['Aim D', 'Aim C'], async () => {
      await duel(bot, target, 45, { hand: 'kilit' })
    })
    await cheat('tek tikte donup vurma', ['KillAura H'], async () => {
      const t = await near(2.2)
      face(bot, -90)
      for (let i = 0; i < 9; i++) {
        face(bot, 20 + i * 9, 0)
        // Savasan oyuncu durmaz: her tik hareket paketi gider
        bot.setControlState('sneak', true)
        for (const c of ['left', 'right', 'right', 'left']) { bot.setControlState(c, true); await sleep(155); bot.setControlState(c, false) }
        bot.setControlState('left', i % 2 === 0)
        bot.setControlState('right', i % 2 === 1)
        await sleep(120)
        await ticks(bot, 1, () => { lookAt(bot, t.position.offset(0, 0.9 + (i % 3) * 0.1, 0)); bot.attack(t) })
        await sleep(180)
      }
    })
    await cheat('bakmadan vurma', ['Hitbox A'], async () => {
      const t = await near(2)
      face(bot, 90)
      await sleep(300)
      for (let i = 0; i < 12; i++) { bot.attack(t); await sleep(300); face(bot, 90 + i) }
    })
    await cheat('kol sallamadan vurma', ['KillAura B'], async () => {
      const t = await near(2)
      for (let i = 0; i < 8; i++) { await lookAt(bot, t.position.offset(0, 1 + (i % 3) * 0.1, 0)); bot.attack(t, false); await sleep(500) }
    })
    await cheat('iki hedefe ayni anda vurma', ['KillAura A'], async () => {
      const t = await near(2)
      run(`summon armor_stand 1.5 ${F} 21.5`)
      await sleep(900)
      const stand = Object.values(bot.entities).find(x => x !== bot.entity && !x.username && x.position.distanceTo(bot.entity.position) < 3)
      await lookAt(bot, t.position.offset(0, 1, 0))
      for (let i = 0; i < 8; i++) { bot.attack(t); bot.attack(stand); await sleep(500) }
      run('kill @e[type=armor_stand]')
    })
    // 1.20.5 - 1.21.1: oyun bu uzakligi kendisi reddeder, vurus hic islenmez
    if (!atLeast(20, 5) || atLeast(21, 2)) await cheat('end kristaline uzaktan vurma', ['Reach A'], async () => {
      await tp(bot, 0.5, F, 20.5)
      run(`summon end_crystal 6.2 ${F} 20.5`)
      await sleep(900)
      const crystal = Object.values(bot.entities).find(x => /crystal/.test(x.name || ''))
      await lookAt(bot, crystal.position.offset(0, 1, 0))
      for (let i = 0; i < 5; i++) { bot.attack(crystal); await sleep(600) }
      ok(Object.values(bot.entities).some(x => /crystal/.test(x.name || '')), 'uzaktan vurulan kristal patlamadi')
      run('kill @e[type=end_crystal]')
    })
    await cheat('menu acikken vurma', ['KillAura G'], async () => {
      const t = await near(2)
      run(`setblock 0 ${F} 22 chest`)
      await sleep(600)
      const opened = once(bot, 'windowOpen')
      bot.activateBlock(bot.blockAt(new Vec3(0, F, 22))).catch(() => {})
      await Promise.race([opened, sleep(5000).then(() => { throw new Error('sandik acilmadi') })])
      await sleep(600)
      for (let i = 0; i < 8; i++) { await lookAt(bot, t.position.offset(0, 1 + (i % 3) * 0.1, 0)); bot.attack(t); await sleep(500) }
      if (bot.currentWindow) bot.closeWindow(bot.currentWindow)
      run(`setblock 0 ${F} 22 air`)
    })
    await cheat('duvar arkasindan vurma', ['KillAura C'], async () => {
      const t = await near(2.6)
      run(`fill 1 ${F} 19 1 ${F + 2} 21 stone`)
      await sleep(900)
      for (let i = 0; i < 10; i++) { await lookAt(bot, t.position.offset(0, 1 + (i % 4) * 0.12, 0)); bot.attack(t); await sleep(500) }
      run(`fill 1 ${F} 19 1 ${F + 2} 21 air`)
    })
    await cheat('asiri tiklama (40 cps)', ['AutoClicker A'], async () => {
      const t = await near(2)
      await lookAt(bot, t.position.offset(0, 1, 0))
      for (let i = 0; i < 140; i++) { bot.attack(t); await sleep(22) }
    })
    await cheat('geri tepmeyi almama', ['Velocity A'], async () => {
      const t = await near(2)
      const old = bot._client.listeners('entity_velocity')
      bot._client.removeAllListeners('entity_velocity')
      run('effect give Bot minecraft:resistance 30 3')
      for (let i = 0; i < 9; i++) {
        const me = target.players.Bot.entity
        await lookAt(target, me.position.offset(0, 1.1, 0))
        target.attack(me)
        await sleep(750)
      }
      old.forEach(l => bot._client.on('entity_velocity', l))
      void t
    })
    await tp(target, -28.5, F, 28.5)

    // Blok
    const place = (x, y, z, face, cx = 0.5, cy = 1, cz = 0.5) => bot._client.write('block_place', {
      hand: 0, location: { x, y, z }, direction: face, cursorX: cx, cursorY: cy, cursorZ: cz, insideBlock: false, worldBorderHit: false, sequence: 0
    })
    const giveStone = async () => {
      run('clear Bot')
      run('give Bot minecraft:stone 64')
      await sleep(700)
      await bot.equip(bot.inventory.items().find(i => i.name === 'stone'), 'hand')
    }
    await cheat('bakmadan blok koyma', ['Scaffold A'], async () => {
      await tp(bot, 0.5, F, 0.5)
      await giveStone()
      for (let i = 0; i < 7; i++) { face(bot, i * 7, -70 + i); place(2, F - 1, i - 3, 1); await sleep(300) }
      await sleep(300)
      run(`fill 2 ${F} -3 2 ${F} 4 air`)
    })
    await cheat('gorunmeyen yuze koyma', ['Scaffold B'], async () => {
      await tp(bot, 0.5, F, 0.5)
      run(`fill 2 ${F + 2} -3 2 ${F + 2} 4 stone`)
      await giveStone()
      for (let i = 0; i < 6; i++) { await lookAt(bot, new Vec3(2.5, F + 2.5, i - 2.5)); place(2, F + 2, i - 3, 1); await sleep(300) }
      run(`fill 2 ${F + 2} -3 2 ${F + 3} 4 air`)
    })
    await cheat('gecersiz tiklama noktasi', ['Scaffold C'], async () => {
      await tp(bot, 0.5, F, 0.5)
      await giveStone()
      await lookAt(bot, new Vec3(2.5, F, 0.5))
      for (let i = 0; i < 3; i++) { place(2, F - 1, 0, 1, 0.5, 1.4, 0.5); await sleep(300) }
      run(`setblock 2 ${F} 0 air`)
    })
    await cheat('havaya blok koyma', ['AirPlace A'], async () => {
      await tp(bot, 0.5, F, 0.5)
      await giveStone()
      for (let i = 0; i < 5; i++) { await lookAt(bot, new Vec3(3.5, F + 2.5, i - 1.5)); place(3, F + 2, i - 2, 1); await sleep(300) }
      run(`fill 3 ${F + 2} -3 3 ${F + 3} 4 air`)
    })
    await cheat('uzaga blok koyma', ['BlockReach A'], async () => {
      await tp(bot, 0.5, F, 0.5)
      await giveStone()
      for (let i = 0; i < 5; i++) { await lookAt(bot, new Vec3(7.5, F, i - 1.5)); place(7, F - 1, i - 2, 1); await sleep(300) }
      run(`fill 7 ${F} -3 7 ${F} 4 air`)
    })
    const dig = (status, x, y, z) => bot._client.write('block_dig', { status, location: { x, y, z }, face: 1, sequence: 0 })
    await cheat('hizli kirma', ['FastBreak A'], async () => {
      await tp(bot, 0.5, F, 0.5)
      run('clear Bot')
      run(`fill 2 ${F} -3 2 ${F} 4 oak_log`)
      await sleep(700)
      for (let i = 0; i < 6; i++) { await lookAt(bot, new Vec3(2.5, F + 0.9, i - 2.5)); dig(0, 2, F, i - 3); await sleep(2250); dig(2, 2, F, i - 3); await sleep(500) }
      run(`fill 2 ${F} -3 2 ${F} 4 air`)
    })
    await cheat('ayni anda cok blok kirma', ['Nuker A', 'Nuker B'], async () => {
      await tp(bot, 0.5, F, 0.5)
      for (let r = 0; r < 4; r++) {
        run(`fill 2 ${F} -3 3 ${F} 4 dirt`)
        await sleep(600)
        for (let i = 0; i < 6; i++) dig(0, 2, F, i - 3)
        await sleep(400)
      }
      run(`fill 2 ${F} -3 3 ${F} 4 air`)
    })
    await cheat('paket biriktirme (blink)', ['Blink A', 'Fly A'], async () => {
      const real = bot._client.write.bind(bot._client)
      for (let r = 0; r < 4; r++) {
        await tp(bot, 0.5 + r, F, 0.5)
        const held = []
        bot.setControlState('jump', true)
        await sleep(150)
        bot.setControlState('jump', false)
        bot._client.write = (n, d) => { if (['position', 'position_look', 'look', 'flying'].includes(n)) held.push([n, { ...d }]); else real(n, d) }
        await sleep(700)
        bot._client.write = real
        for (const [n, d] of held) real(n, d)
        await sleep(500)
      }
    })
    await cheat('sandigi makine hiziyla bosaltma', ['ChestStealer A'], async () => {
      await tp(bot, 0.5, F, 4.5)
      run('clear Bot')
      run(`setblock 2 ${F} 4 chest`)
      await sleep(300)
      for (let i = 0; i < 27; i++) run(atLeast(17) ? `item replace block 2 ${F} 4 container.${i} with minecraft:stick 1` : `replaceitem block 2 ${F} 4 container.${i} minecraft:stick 1`)
      await sleep(900)
      const chest = await bot.openContainer(bot.blockAt(new Vec3(2, F, 4)))
      let next = Date.now()
      for (let i = 0; i < 27; i++) { bot.clickWindow(i, 0, 1).catch(() => {}); next += 50; while (Date.now() < next) await sleep(1) }
      await sleep(500)
      chest.close()
      run(`setblock 2 ${F} 4 air`)
    })
    // Gizli fisek: kilic elde gorunurken fisek basip ayni anda geri donme
    const hiddenRocket = async (n, fn) => {
      await rocketKit(bot)
      try { for (let i = 0; i < n; i++) { await soar(bot); await fn(i); await sleep(450) } } finally { await landed(bot) }
    }
    const pressed = (slot, button, mode) => { bot.clickWindow(slot, button, mode).catch(() => {}) }
    await cheat('gizli fisek, ana el, yuva paketi', ['ElytraTarget A'], () => hiddenRocket(7, () => {
      bot.setQuickBarSlot(1); bot.activateItem(); bot.setQuickBarSlot(0)
    }))
    await cheat('gizli fisek, ana el, ClickSlot', ['ElytraTarget A'], async () => {
      let ready = false
      await hiddenRocket(7, async () => {
        if (!ready) { await bot.moveSlotItem(37, 9); await sleep(300); ready = true; await soar(bot) }
        pressed(9, 0, 2); bot.activateItem(); pressed(9, 0, 2)
      })
    })
    await cheat('gizli fisek, sol el, F tusu paketi', ['ElytraTarget B'], () => hiddenRocket(7, () => {
      const hands = () => bot._client.write('block_dig', { status: 6, location: { x: 0, y: 0, z: 0 }, face: 0, sequence: 0 })
      const s = bot.inventory.slots, before = s[45]
      bot.setQuickBarSlot(1); hands()
      s[45] = s[37]
      bot.activateItem(true)
      s[45] = before
      hands(); bot.setQuickBarSlot(0)
    }))
    // 1.16 sunucusu, botun onay beklemeyen art arda tiklamalarini reddeder
    if (atLeast(17)) await cheat('gizli fisek, sol el, ClickSlot', ['ElytraTarget B'], async () => {
      let ready = false
      await hiddenRocket(7, async () => {
        if (!ready) { await bot.moveSlotItem(37, 9); await sleep(300); ready = true; await soar(bot) }
        pressed(9, 0, 0); pressed(45, 0, 0); bot.activateItem(true); pressed(45, 0, 0); pressed(9, 0, 0)
      })
    })
    await cheat('gizli fisek, bir tik sonra geri donme', ['ElytraTarget C', 'ElytraTarget A'], () => hiddenRocket(16, async () => {
      await ticks(bot, 1, () => {})
      bot.setQuickBarSlot(1); bot.activateItem()
      await ticks(bot, 0, () => {})
      bot.setQuickBarSlot(0)
    }))
    // Sol ele fisek yasagi: rakibin gordugu el esas alinir, botun kendi tahmini degil
    if (!only || only.test('sol ele fisek yasagi')) {
      const shown = () => { const p = target.players.Bot && target.players.Bot.entity; const i = p && p.equipment && p.equipment[1]; return i ? i.name : 'bos' }
      const fkey = () => bot._client.write('block_dig', { status: 6, location: { x: 0, y: 0, z: 0 }, face: 0, sequence: 0 })
      const count = () => bot.inventory.slots.reduce((n, i) => n + (i && i.name === 'firework_rocket' ? i.count : 0), 0)
      // 1.16 sunucusu iptal edilen tiklamaya onay yollamaz; bot onu sonradan kabul edilmis sayar, gercek istemci saymaz
      const denied = async (slot, button, mode) => {
        const send = bot._client.write
        let action
        bot._client.write = function (name, data) { if (name === 'window_click') action = data.action; return send.call(this, name, data) }
        pressed(slot, button, mode)
        bot._client.write = send
        await sleep(700)
        if (!atLeast(17) && action !== undefined) bot._client.emit('transaction', { windowId: 0, action, accepted: false })
      }
      const told = []
      const hear = m => { if (/Sol eline havai/.test(m)) told.push(m) }
      const setting = async on => {
        const text = fs.readFileSync(configFile, 'utf8')
        fs.writeFileSync(configFile, text.replace(/fisek-yasak: \w+/, 'fisek-yasak: ' + on))
        await server.ask('roseac yenile', /Ayarlar yenilendi/)
        await sleep(300)
      }
      bot.on('messagestr', hear)
      try {
        ok(/# Sol el[^\n]*\nsol-el:\n(  #[^\n]*\n)+  fisek-yasak: true/.test(fs.readFileSync(configFile, 'utf8')), 'sol el ayari eski config.yml dosyasina aciklamasiyla eklendi')
        await rocketKit(bot)
        run(`tp Bot 0.5 ${F} 0.5`)
        await tp(target, 3.5, F, 0.5)
        await sleep(500)
        fkey()
        await until('sol elde kilic', () => shown() === 'diamond_sword', 4000).then(() => ok(true, 'sol ele kilic alinabiliyor'), () => ok(false, 'sol ele kilic alinamadi: ' + shown()))
        fkey()
        await until('sol el bos', () => shown() === 'bos', 4000).catch(() => {})
        bot.setQuickBarSlot(1)
        await sleep(200)
        fkey()
        await sleep(700)
        ok(shown() === 'bos' && told.length === 1, `F ile sol ele fisek alinamadi: ${shown()}, uyari ${told.length}`)
        bot.setQuickBarSlot(0)
        await sleep(300)
        pressed(37, 0, 0)
        await sleep(400)
        await denied(45, 0, 0)
        ok(shown() === 'bos', 'tiklayarak sol ele fisek konamadi: ' + shown())
        // Imlecteki fisek eski yerine doner; 1.16 imlecteki esyayi envanter kapaninca yere atar
        pressed(37, 0, 0)
        await sleep(700)
        const rocketAt = bot.inventory.slots.findIndex(i => i && i.name === 'firework_rocket')
        ok(count() === 64 && rocketAt >= 0, `fisekler duruyor: ${count()}`)
        if (rocketAt !== 37 && rocketAt >= 0) await bot.moveSlotItem(rocketAt, 37)
        await sleep(300)
        await denied(45, 1, 2)
        ok(shown() === 'bos' && count() === 64, `sayi tusuyla sol ele fisek konamadi: ${shown()}, ${count()}`)
        if (software !== 'folia') {
          run(atLeast(17) ? 'item replace entity Bot weapon.offhand with firework_rocket 5' : 'replaceitem entity Bot weapon.offhand firework_rocket 5')
          await sleep(2000)
          ok(shown() === 'bos' && count() === 69, `komutla verilen fisek cantaya gecti: ${shown()}, ${count()}`)
        }
        await setting(false)
        bot.setQuickBarSlot(bot.inventory.slots.findIndex(i => i && i.name === 'firework_rocket') - 36)
        await sleep(300)
        fkey()
        await until('sol elde fisek', () => shown() === 'firework_rocket', 4000).then(() => ok(true, 'yasak kapaliyken sol ele fisek aliniyor'), () => ok(false, 'yasak kapaliyken alinamadi: ' + shown()))
        await sleep(300)
        await setting(true)
        await until('fisek cantada', () => shown() === 'bos', 4000).then(() => ok(true, 'yasak acilinca eldeki fisek cantaya gecti'), () => ok(false, 'fisek elde kaldi: ' + shown()))
        await setting(false)
        await legit('sol elde fisekle ucma (yasak kapali)', async () => {
          await rocketKit(bot)
          let used = 0
          const b = bot
          try {
            // Fisek sol elde, kilic sag elde: iki elin kullanma paketi arka arkaya gider
            await b.equip(b.inventory.items().find(i => i.name === 'firework_rocket'), 'off-hand')
            for (let i = 0; i < 8; i++) {
              await soar(b)
              await ticks(b, 1, () => {})
              b.activateItem()
              b.activateItem(true)
              used++
              await ticks(b, 2 + Math.floor(rnd() * 3), () => {})
              b.setQuickBarSlot(i % 2 ? 0 : 2)
              await sleep(250 + rnd() * 300)
            }
            ok(64 - count() >= used * 0.6, `sol elden fisek atildi: ${64 - count()}/${used}`)
          } finally { await landed(bot) }
        })
        await setting(true)
      } catch (x) { ok(false, 'sol el: ' + x.message) } finally {
        bot.removeListener('messagestr', hear)
        run('clear Bot')
        await tp(target, -28.5, F, 28.5)
      }
    }
    await cheat('imkansiz paketler', ['BadPackets A', 'BadPackets B'], async () => {
      bot._client.write('held_item_slot', { slotId: 12 })
      bot._client.write('look', { yaw: 10, pitch: 130, onGround: true, flags: { onGround: true, hasHorizontalCollision: undefined } })
      await sleep(400)
    })

    const cardOk = (json, name) => {
      const missing = [/hover_?event/i, /click_?event/i, /Ping: /, /Can: /, /Dünya: /, /X -?\d+\.\d/, /Y -?\d+\.\d/, /Z -?\d+\.\d/, /yanına ışınlan/].filter(r => !r.test(json))
      ok(missing.length === 0, name + (missing.length ? ' eksik: ' + missing.join(' ') + '\n' + json.slice(0, 1500) : ''))
    }
    console.log('== Yetkili araclari')
    {
      await tp(bot, 0.5, F, 0.5)
      run('op Bot')
      await sleep(500)
      const chat = []
      const raw = []
      bot.on('messagestr', m => chat.push(m))
      bot.on('message', m => raw.push(m))
      const menu = async (c, title) => {
        const opened = once(bot, 'windowOpen')
        bot.chat(c)
        const [w] = await Promise.race([opened, sleep(8000).then(() => { throw new Error('acilmadi: ' + c) })])
        await sleep(500)
        ok(JSON.stringify(w.title).includes(title), `menu acildi: ${title}`)
        return w
      }
      // Kapatma ve komut ayni anda giderse Spigot 1.21.9+ yeni acilan menuyu kapatabiliyor; insan bu kadar hizli yazamaz
      const shut = async () => { bot.closeWindow(bot.currentWindow); await sleep(300) }
      const click = async (slot, button = 0, mode = 0) => { await Promise.race([bot.clickWindow(slot, button, mode).catch(() => {}), sleep(1000)]); await sleep(700) }
      const file = levelFile
      const section = k => fs.readFileSync(file, 'utf8').split('\n' + k + ':')[1].split('\n').slice(1, 6).join(' ')
      try {
        await menu('/roseac menu', 'RoseAC')
        await click(10)
        ok(bot.currentWindow && JSON.stringify(bot.currentWindow.title).includes('Hareket'), 'kategori menusu')
        await click(0)
        ok(/aktif: false/.test(section('Fly-A')), 'sol tik kapatti')
        await click(0)
        ok(/aktif: true/.test(section('Fly-A')), 'sol tik yeniden acti')
        await click(0, 1)
        ok(new RegExp('seviye: ' + { basit: 'orta', orta: 'yuksek', zor: 'dusuk' }[level]).test(section('Fly-A')), 'sag tik seviyeyi degistirdi')
        await click(0, 1)
        await click(0, 1)
        ok(new RegExp('seviye: ' + { basit: 'dusuk', orta: 'orta', zor: 'yuksek' }[level]).test(section('Fly-A')), 'seviye eski degerine dondu')
        await click(0, 0, 1)
        ok(/ceza: kick/.test(section('Fly-A')), 'shift + sol ceza turunu degistirdi')
        const before = bot.inventory.items().length
        await click(3, 0, 6)
        ok(bot.inventory.items().length === before, 'menuden esya alinamiyor')
        await click(49)
        ok(bot.currentWindow && [4, 10, 11, 12, 14, 15, 16, 20, 22, 24, 29, 30, 31, 32, 33, 40].every(i => bot.currentWindow.slots[i]) && bot.currentWindow.slots[4].name === 'rose_bush', 'ana menu eksiksiz, basinda gul')
        await click(22)
        ok(bot.currentWindow && JSON.stringify(bot.currentWindow.title).includes('Oyuncular'), 'oyuncu menusu')
        await shut()
        await menu('/roseac profil Hedef', 'Hedef')
        await shut()
        // Duzey menusu
        const other = level === 'zor' ? 'basit' : 'zor'
        const config = () => fs.readFileSync(path.join(dir, 'plugins', 'RoseAC', 'config.yml'), 'utf8')
        await menu('/roseac duzey', 'Koruma düzeyi')
        const before2 = server.lines.length
        await click({ basit: 20, zor: 24 }[other])
        await sleep(1000)
        ok(new RegExp('koruma-duzeyi: ' + other).test(config()), 'menuden duzey degisti: ' + other)
        if (!ok(bot.currentWindow && bot.currentWindow.slots[20] && bot.currentWindow.slots[22] && bot.currentWindow.slots[24], 'gecisten sonra duzey menusu eksiksiz')) {
          console.log(bot.currentWindow ? bot.currentWindow.slots.slice(0, 45).map((i, n) => n + '=' + (i ? i.name : '-')).join(' ') : 'pencere kapali')
          console.log(server.lines.slice(before2).map(l => '      | ' + l).join('\n'))
        }
        await shut()
        await server.ask('roseac duzey ' + level, /Koruma düzeyi artık/)
        ok(new RegExp('koruma-duzeyi: ' + level).test(config()), 'komutla duzey geri alindi')
        await server.ask('roseac duzey yokboyle', /Böyle bir düzey yok/)
        await server.ask('roseac duzey sifirla ' + other, /fabrika ayarına döndü/)
        // Yardim menusu
        await menu('/roseac help', 'Yardım')
        await sleep(700)
        const names = () => bot.currentWindow.slots.slice(0, 54).map(i => i ? i.name : '-')
        ok(names()[10] === 'nether_star' && names().slice(9, 36).filter(n => n !== '-').length === 19, 'yardim konulari geldi')
        await click(10)
        await sleep(1700)
        ok(names().slice(18, 27).filter(n => n !== '-').length === 5, 'konunun adimlari sirayla acildi')
        ok(names().slice(36, 45).every(n => n === 'lime_stained_glass_pane'), 'ilerleme cubugu doldu: ' + names()[44])
        await click(51)
        await sleep(1900)
        ok(names()[4] === 'shield' && names().slice(36, 45).every(n => n === 'yellow_stained_glass_pane'), 'sonraki konuya gecildi')
        await click(45)
        await sleep(900)
        ok(names()[10] === 'nether_star', 'konu listesine donuldu')
        await shut()
        await menu('/roseac help yardim-hareket', 'Yardım')
        await sleep(2200)
        ok(names().slice(9, 32).filter(n => n !== '-').length === 23, 'hareket korumalari listelendi')
        await shut()
        await menu('/roseac help log', 'Yardım')
        await sleep(2000)
        await click(names().indexOf('observer'))
        await sleep(400)
        ok(!bot.currentWindow && raw.some(m => /suggest_command/.test(JSON.stringify(m.json)) && /\/roseac ayrinti/.test(JSON.stringify(m.json))), 'komut sohbete yazilmaya hazir geldi')
        const titles = []
        const onTitle = t => titles.push(typeof t === 'string' ? t : JSON.stringify(t))
        bot.on('title', onTitle)
        await menu('/roseac help vl', 'Yardım')
        await sleep(2000)
        await click(49)
        await sleep(2500)
        ok(!bot.currentWindow && titles.length > 5, `canli anlatim ekrana yaziyor (${titles.length} kare)`)
        bot.setControlState('sneak', true)
        // mineflayer 1.21.2-1.21.5'te yalnizca tus paketini yolluyor; gercek istemci egilmeyi ayrica bildirir
        if (atLeast(21, 2) && !atLeast(21, 6)) bot._client.write('entity_action', { entityId: bot.entity.id, actionId: 0, jumpBoost: 0 })
        await until('anlatimin durmasi', () => titles.some(t => /durduruldu/.test(t)), 6000).catch(() => {})
        bot.setControlState('sneak', false)
        if (atLeast(21, 2) && !atLeast(21, 6)) bot._client.write('entity_action', { entityId: bot.entity.id, actionId: 1, jumpBoost: 0 })
        await sleep(300)
        const stopped = titles.length
        await sleep(4500)
        ok(titles.some(t => /durduruldu/.test(t)) && titles.length === stopped, `egilince anlatim durdu (${stopped} -> ${titles.length})`)
        bot.removeListener('title', onTitle)
      } catch (x) { ok(false, 'menuler: ' + x.message) }
      bot.chat('/roseac ayrinti')
      await sleep(400)
      run('roseac dondur Hedef')
      await sleep(400)
      const p = target.entity.position.clone()
      target.setControlState('forward', true)
      await sleep(1500)
      target.setControlState('forward', false)
      await sleep(400)
      ok(target.entity.position.distanceTo(p) < 0.8, 'dondurulan oyuncu yuruyemiyor')
      run('roseac dondur Hedef')
      run('roseac kontrol Fly-A ceza yok')
      // Puan ve dondurma cikip girince silinmez
      const guest = await connect('Misafir', 25565)
      await sleep(6500) // girisin ilk saniyeleri muaf
      for (let i = 0; i < 5; i++) { guest._client.write('abilities', { flags: 2, flyingSpeed: 0.05, walkingSpeed: 0.1 }); await sleep(150) }
      const had = await server.flags('Misafir')
      run('roseac dondur Misafir')
      await sleep(500)
      guest.end()
      await sleep(1500)
      const again = await connect('Misafir', 25565)
      await sleep(3000)
      ok(had['Fly B'] > 0 && (await server.flags('Misafir'))['Fly B'] === had['Fly B'], 'puanlar cikip girince silinmiyor: ' + JSON.stringify(had))
      const stand = again.entity.position.clone()
      again.setControlState('forward', true)
      await sleep(1500)
      again.setControlState('forward', false)
      ok(again.entity.position.distanceTo(stand) < 0.8, 'dondurulan oyuncu cikip girince de donuk')
      run('roseac dondur Misafir')
      again.end()
      await sleep(500)
      await server.ask('roseac webhook', /Deneme mesajı gönderildi/).then(() => ok(true, '/roseac webhook'), x => ok(false, x.message))
      run('roseac muaf Bot 1m')
      run('roseac sifirla Bot')
      await sleep(400)
      const y = bot.entity.position.y
      await ticks(bot, 30, i => { if (i > 2) { bot.entity.position.y = y + 1.5 + (i % 2) * 0.01; bot.entity.velocity.y = 0; bot.entity.onGround = false } })
      ok(Object.keys(await server.flags('Bot')).length === 0, 'muaf oyuncu isaretlenmedi')
      run('roseac muaf Bot kapat')
      await sleep(1500)
      run('roseac kontrol Fly-A ceza yok')
      await ticks(bot, 40, i => { if (i > 5) { bot.entity.position.y = y + 1.5 + (i % 2) * 0.01; bot.entity.velocity.y = 0; bot.entity.onGround = false } })
      await sleep(500)
      ok(chat.some(m => /Bot şüpheli: Fly A/.test(m)), 'oyun ici bildirim geldi')
      const alert = raw.filter(m => /şüpheli/.test(m.toString())).map(m => JSON.stringify(m.json)).pop() || ''
      cardOk(alert, 'bildirimin ustune gelince oyuncu bilgileri gorunuyor')
      await tp(target, 60.5, F, 60.5)
      const link = (alert.match(/"(\/roseac git [^"]+)"/) || [])[1]
      ok(link === '/roseac git Bot', 'bildirime tiklayinca calisan komut: ' + link)
      bot.chat('/roseac git Hedef')
      await sleep(1500)
      ok(bot.entity.position.distanceTo(target.entity.position) < 1.5, 'tiklayinca oyuncunun yanina gidiliyor')
      ok(chat.some(m => /Hedef yanına ışınlandın/.test(m)), 'isinlanma mesaji geldi')
      bot.chat('/roseac ayrinti')
      run('deop Bot')
    }

    console.log('== Ceza, kayit ve Discord')
    {
      await tp(target, 60.5, F, 60.5)
      const seen = []
      target.on('message', m => seen.push(m))
      run('op Hedef')
      await sleep(500)
      target.chat('/roseac bildirim')
      await tp(bot, 0.5, F, 0.5)
      run('roseac kontrol Fly-A ceza kick')
      run('roseac kontrol Fly-A ceza-vl 6')
      bot.setControlState('jump', true)
      await sleep(250)
      bot.setControlState('jump', false)
      const end = Date.now() + 25000
      const h = () => { bot.entity.position.y += 0.1; bot.entity.velocity.y = 0; bot.entity.onGround = false }
      bot.on('physicsTick', h)
      await until('atilma', () => bot.wasKicked || Date.now() > end, 26000)
      bot.removeListener('physicsTick', h)
      ok(!!bot.wasKicked && /\u2740|\\u2740/.test(bot.wasKicked) && /Kontrol/.test(bot.wasKicked), 'hileci atildi, ekranda gul logosu: ' + String(bot.wasKicked).slice(0, 90))
      await sleep(1000)
      cardOk(seen.filter(m => /cezalandırıldı/.test(m.toString())).map(m => JSON.stringify(m.json)).pop() || '', 'ceza bildiriminin ustune gelince bilgiler gorunuyor')
      target.chat('/roseac git Bot')
      await sleep(3500)
      ok(target.entity.position.distanceTo(new Vec3(0.5, F, 0.5)) < 8 && seen.some(m => /son işaretlendiği yere/.test(m.toString())), 'cikmis oyuncunun son yerine gidiliyor')
      target.chat('/roseac bildirim')
      run('deop Hedef')
      ok(hooks.some(([u, b]) => u === '/uyari' && /Bot \| Fly A/.test(b)), `Discord uyari kanalina dustu (${hooks.filter(x => x[0] === '/uyari').length} istek)`)
      ok(hooks.some(([u, b]) => u === '/ceza' && /Bot \| kick/.test(b) && /@here/.test(b)), 'atilma Discord ceza kanalina dustu')
      ok(hooks.every(([, b]) => { try { return Array.isArray(JSON.parse(b).embeds) } catch (x) { return false } }), 'Discord govdeleri gecerli JSON')
      ok(dressed.some(([m, u, b]) => m === 'PATCH' && u === '/uyari' && /data:image\/png;base64,/.test(b)) && hooks.every(([, b]) => JSON.parse(b).username === '🌹 RoseAC'), 'webhook gul resmini ve adini aldi')
      const logs = path.join(dir, 'plugins', 'RoseAC', 'kayitlar')
      const text = fs.existsSync(logs) ? fs.readdirSync(logs).map(f => fs.readFileSync(path.join(logs, f), 'utf8')).join('') : ''
      ok(/Bot \| Fly A \| VL/.test(text) && />>> CEZA Bot \| kick/.test(text), 'dosya kaydi yazildi')
      await server.ask('roseac gecmis Bot', /ihlal geçmişi/).then(() => ok(true, 'veritabani gecmisi okunuyor'), x => ok(false, x.message))
      ok(/ceza-vl: 6/.test(fs.readFileSync(levelFile, 'utf8')), 'komutla degisen ayar dosyaya yazildi')
      run('roseac kontrol Fly-A ceza-vl 25')
      // Ban: once dogrudan, sonra ban dalgasi sirasinda sunucu kapanirken
      const banned = () => !!banOf('Banli')
      const hack = async () => {
        const b = await connect('Banli', 25565)
        await sleep(6500)
        for (let i = 0; i < 8 && !b.wasKicked; i++) { b._client.write('abilities', { flags: 2, flyingSpeed: 0.05, walkingSpeed: 0.1 }); await sleep(500) }
        await sleep(1500)
        return b
      }
      run('roseac kontrol Fly-B ceza gecici-ban')
      run('roseac kontrol Fly-B ceza-vl 4')
      const first = await hack()
      ok((first.wasKicked ? /yasaklandın/.test(first.wasKicked) : first.gone) && banned(), 'gecici ban uygulandi: ' + String(first.wasKicked).slice(0, 80))
      run('pardon Banli')
      const punishFile = path.join(dir, 'plugins', 'RoseAC', 'cezalar.yml')
      fs.writeFileSync(punishFile, fs.readFileSync(punishFile, 'utf8').replace(/ban-dalgasi:\n {2}aktif: false/, 'ban-dalgasi:\n  aktif: true'))
      await server.ask('roseac yenile', /Ayarlar yenilendi/)
      const second = await hack()
      ok(!second.wasKicked && !banned(), 'ban dalgasinda ban bekletiliyor')
      waveCheck = banned
      second.end()
      await server.ask('roseac yenile', /Ayarlar yenilendi/).then(() => ok(true, '/roseac yenile'), x => ok(false, x.message))
    }

    const discord = new D.FakeDiscord(8198)
    await botTests({ server, run, connect, target, tp, F, configFile, hooks, discord }).catch(x => ok(false, 'Discord botu: ' + x.message))
    await serverTests({ server, run, connect, target, tp, F, configFile, discord }).catch(x => ok(false, 'Sunucu yonetimi: ' + (x.stack || x.message)))

    await vanishTests({ server, run, connect, target, tp, F, discord }).catch(x => ok(false, 'Vanish: ' + (x.stack || x.message)))
    await banTests({ server, run, connect, target, configFile, hooks, discord }).catch(x => ok(false, 'Ban sistemi: ' + (x.stack || x.message)))

    await chatTests({ server, run, connect, target }).catch(x => ok(false, 'Sohbet: ' + (x.stack || x.message)))

    await fightTests({ server, run, connect, target, tp, F, discord }).catch(x => ok(false, 'Savas: ' + (x.stack || x.message)))

    await controlTests({ server, run, connect, target, tp, F, discord }).catch(x => ok(false, 'Hile kontrolu: ' + (x.stack || x.message)))

    console.log('== Yasal oyun, 120 ms gecikmeli baglantiyla')
    laggyProxy(25570, 25565, 120, 35)
    await sleep(1500)
    // Bot kutuphanesi yavas baglantida arada bir dunyadan once fizik calistirip dusuyor; yeniden baglanilir
    let far = null
    for (let i = 0; i < 4 && !far; i++) far = await connect('Uzak', 25570).catch(async x => { console.log('    ' + x.message); await sleep(5000); return null })
    if (!far) throw new Error('gecikmeli bot baglanamadi')
    await sleep(3000)
    run('gamemode survival Uzak')
    run('effect give Uzak minecraft:saturation 99999 0')
    const realLegit = server.flags.bind(server)
    server.flags = n => realLegit(n === 'Bot' ? 'Uzak' : n)
    const realSend = server.send.bind(server)
    server.send = c => realSend(c.replace(/^roseac sifirla Bot$/, 'roseac sifirla Uzak'))
    for (let i = 0; i < (only ? 2 : 1); i++) await legitSuite(far, 'gecikmeli: ')

    console.log('== Kayitlarin omru (' + database + ')')
    if (!only) {
      try {
        const info = async () => {
          const from = server.lines.length
          await server.ask('roseac kayit', /Sıradaki ihlal silinecek/)
          const m = server.lines.slice(from).map(l => l.match(/Kayıtlı ihlal: (\d+) \| Kayıtlı ceza: (\d+) \| Yer: ([\d.]+) KB/)).find(x => x)
          return { count: Number(m[1]), punished: Number(m[2]), size: Number(m[3]) }
        }
        const had = await info()
        ok(had.count > 0, `sure dolmadan kayitlar duruyor: ${had.count} ihlal, ${had.size} KB`)
        run('roseac kontrol Fly-B ceza yok')
        const soon = new Date(Date.now() + 65000)
        const clock = soon.toTimeString().slice(0, 5)
        fs.writeFileSync(configFile, fs.readFileSync(configFile, 'utf8').replace(/gunluk-ozet: .*/, `gunluk-ozet: "${clock}"`))
        await server.ask('roseac yenile', /Ayarlar yenilendi/)
        fs.writeFileSync(configFile, fs.readFileSync(configFile, 'utf8').replace('ihlal-suresi: 30d', 'ihlal-suresi: 60s'))
        const last = await connect('Sureli', 25565)
        await sleep(65000) // oncekilerin hepsi 60 saniyeyi gecsin
        await server.ask('roseac yenile', /Ayarlar yenilendi/)
        await sleep(3000)
        const cleaned = await info()
        ok(cleaned.count === 0, `sure kisalinca eskiler hemen silindi: ${had.count} -> ${cleaned.count}`)
        ok(cleaned.punished === had.punished && had.punished > 0, 'ceza kayitlari ayri sureyle duruyor: ' + cleaned.punished)
        for (let i = 0; i < 500; i++) { last._client.write('abilities', { flags: 2, flyingSpeed: 0.05, walkingSpeed: 0.1 }); if (i % 5 === 4) await sleep(20) }
        const born = Date.now()
        const day = discord.messages.filter(m => m.channel === D.ALERTS && /📊 Son 24 saat/.test(JSON.stringify(m.body)))
        ok(discord.messages.some(m => /TPS düzeldi/.test(JSON.stringify(m.body))), 'TPS duzelince uyari guncellendi')
        ok(discord.messages.find(m => m.channel === D.PANEL).edits > 1, 'panel kendini guncelliyor')
        ok(day.length === 1 && day[0].file && day[0].file.name === 'grafik.png', 'gunluk ozet saatinde bir kez geldi: ' + clock)
        await sleep(2500)
        const full = await info()
        ok(full.count >= 300, `yeni ihlaller kaydedildi: ${full.count}, ${full.size} KB`)
        await server.ask('roseac gecmis Sureli', /silinecek: \d\d\.\d\d \d\d:\d\d/).then(() => ok(true, 'gecmiste silinecegi an yaziyor'), x => ok(false, x.message))
        await sleep(Math.max(0, born + 45000 - Date.now()))
        ok((await info()).count >= full.count, 'suresi dolmadan silinmedi')
        await sleep(Math.max(0, born + 86000 - Date.now()))
        const empty = await info()
        ok(empty.count === 0, 'suresi dolunca silindi: ' + empty.count)
        if (database === 'sqlite') ok(empty.size < full.size / 2, `yer geri verildi: ${full.size} -> ${empty.size} KB`)
        await server.ask('roseac gecmis Sureli', /Kayıt yok/).then(() => ok(true, 'gecmiste artik yok'), x => ok(false, x.message))
        const logs = path.join(dir, 'plugins', 'RoseAC', 'kayitlar')
        ok(!fs.readdirSync(logs).some(f => /Sureli/.test(fs.readFileSync(path.join(logs, f), 'utf8'))), 'gunluk dosyadan da silindi')
        last.end()
      } catch (x) { ok(false, 'kayitlarin omru: ' + x.message) }
    }

    const status = await server.ask('roseac durum', /yükü: ([\d.]+) ms/).catch(() => null)
    console.log('== Eklenti yuku: ' + (status ? status[1] + ' ms/tik' : '?'))
    const bad = server.lines.filter(l => /Kayıt yazılamadı|Veritabanı açılamadı|Eski günlük temizlenemedi|Beklenmeyen hata|org\.jestron|Could not pass event|generated an exception|Error occurred while (en|dis)abling RoseAC|Gecikme paketi bu/i.test(l))
    ok(bad.length === 0, 'konsolda eklenti hatasi yok' + (bad.length ? '\n' + bad.slice(0, 25).join('\n') : ''))
    for (const b of bots) b.end()
    await server.stop()
    ok(discord.messages.filter(m => m.channel === D.PANEL).length === 1 && /Kapalı/.test(JSON.stringify(discord.messages.find(m => m.channel === D.PANEL).body)), 'panel tek ileti ve kapaninca kirmizi')
    ok(discord.messages.some(m => /Sunucu kapandı/.test(JSON.stringify(m.body))) && discord.closes.includes(1000), 'bot kapanisi bildirdi ve duzgun ayrildi')
    ok(discord.errors.length === 0, 'Discord kurallarina aykiri istek yok' + (discord.errors.length ? '\n' + [...new Set(discord.errors)].slice(0, 20).join('\n') : ''))
    ok(!server.lines.some(l => l.includes(D.TOKEN)), 'token konsola hic yazilmadi')
    discord.close()
    if (waveCheck) ok(waveCheck(), 'bekleyen ban sunucu kapanirken uygulandi')
    hook.close()
    if (failures.length) {
      console.log(`\n== ${software} ${version}: ${failures.length} HATA\n - ` + failures.join('\n - '))
      const errorAt = server.lines.findIndex(l => /Beklenmeyen hata/.test(l))
      if (errorAt >= 0) console.log(server.lines.slice(errorAt, errorAt + 40).join('\n'))
      process.exit(1)
    }
    console.log(`== ${software} ${version}: TUM TESTLER GECTI`)
    process.exit(0)
  } catch (error) {
    console.log('\n' + (error.stack || error))
    if (failures.length) console.log('Onceki hatalar:\n - ' + failures.join('\n - '))
    console.log('\n--- Sunucu konsolu (son 60 satir) ---\n' + server.lines.filter(l => !/ iz /.test(l)).slice(-60).join('\n'))
    if (server.proc) server.proc.kill('SIGKILL')
    process.exit(1)
  }
}

/** Konsol, sohbet, panel, rapor, sicil, bakim, kapatma, OP bekcisi, giris saldirisi. */
async function serverTests ({ server, run, connect, target, tp, F, configFile, discord }) {
  console.log('== Discord ile sunucu yonetimi')
  const read = () => fs.readFileSync(configFile, 'utf8')
  const set = async sections => {
    let text = read()
    for (const [s, values] of Object.entries(sections)) {
      const at = text.search(new RegExp('^  ' + s + ':$', 'm'))
      if (at < 0) throw new Error('bolum yok: ' + s)
      let tail = text.slice(at)
      for (const [k, v] of Object.entries(values)) {
        if (!new RegExp('^    ' + k + ': .*$', 'm').test(tail)) throw new Error('ayar yok: ' + s + '.' + k)
        tail = tail.replace(new RegExp('^    ' + k + ': .*$', 'm'), '    ' + k + ': ' + v)
      }
      text = text.slice(0, at) + tail
    }
    fs.writeFileSync(configFile, text)
    await server.ask('roseac yenile', /Ayarlar yenilendi/)
  }
  const status = async pattern => {
    const end = Date.now() + 30000
    let seen
    do {
      const from = server.lines.length
      server.send('roseac discord')
      await sleep(700)
      seen = server.lines.slice(from).join('\n')
      if (pattern.test(seen)) return seen
    } while (Date.now() < end)
    throw new Error('durum ' + pattern + ' olmadi:\n' + seen)
  }
  const text = m => JSON.stringify(m.body)
  const admin = { id: '1001', name: 'gulyetkili', shown: 'Gül Yetkili', roles: [D.ADMIN_ROLE] }
  const viewer = { id: '1002', name: 'bakici', roles: [D.VIEW_ROLE] }
  const nobody = { id: '1005', name: 'gecerken' }
  const owner = { id: '1004', name: 'sahip', admin: true }
  const operator = { id: '1006', name: 'konsolcu', roles: [D.CONSOLE_ROLE] }
  const button = D.FakeDiscord.button
  const inChannel = (c, r, from = 0) => discord.messages.slice(from).find(m => m.channel === c && r.test(text(m)))
  const chat = []
  const onChat = m => chat.push(m)
  target.on('messagestr', onChat)
  const said = (r, what) => until(what || String(r), () => chat.some(m => r.test(m)))
  let r

  ok(/Konsol kapalı/.test((await discord.command(owner, 'konsol', { komut: 'list' })).text), 'konsol ayarla acilana kadar kapali')
  discord.denyIntents = true
  await set({ konsol: { aktif: 'true', roller: `["${D.CONSOLE_ROLE}"]`, kanal: `"${D.CONSOLE}"`, 'kanaldan-komut': 'true' }, sohbet: { kanal: `"${D.CHAT}"` }, panel: { kanal: `"${D.PANEL}"`, ad: '"Gül Sunucusu"', adres: '"oyna.gul.net"' }, rapor: { kanal: `"${D.REPORT}"`, bekleme: '5' }, izleme: { 'dusuk-tps': '21', 'giris-saldirisi': '3' } })
  await status(/Message Content Intent/)
  ok(/TPS/.test((await discord.command(viewer, 'durum')).text), 'mesaj izni verilmemisse bot onsuz calisiyor ve nedenini yaziyor')
  discord.denyIntents = false
  await set({})
  await until('mesaj izniyle baglanti', () => discord.intents === 33280, 20000)
  const all = await status(/Sohbet: #sohbet[\s\S]*Panel: #durum[\s\S]*Konsol: #konsol/)
  ok(/Rapor kanalı: #raporlar/.test(all) && !/Message Content/.test(all), 'butun kanallar bulundu')

  // Konsol
  r = await discord.command(admin, 'konsol', { komut: 'list' })
  ok(r.hidden && /Konsol yetkin yok/.test(r.text), 'yetkili rolu konsola yetmiyor')
  r = await discord.command(operator, 'konsol', { komut: '/list' })
  ok(r.hidden && /Hedef/.test(r.text), 'konsol komutunun ciktisi geldi: ' + r.text.slice(80, 230))
  ok(server.lines.some(l => /Discord konsol: konsolcu \(1006\) -> list/.test(l)), 'kimin yazdigi sunucu kaydinda')
  r = await discord.command(operator, 'konsol', { komut: 'roseac durum' })
  ok(/Eklenti yükü/.test(r.text) && !/§/.test(r.text), 'eklenti komutunun ciktisi renksiz geldi')
  ok(/Böyle bir komut yok|Unknown/.test((await discord.command(operator, 'konsol', { komut: 'yokboylekomut' })).text), 'olmayan komut soyleniyor')
  for (const c of ['op konsolcu', 'minecraft:op konsolcu', 'execute as @a run op konsolcu', 'deop Hedef']) ok(/Discord'dan çalıştırılamaz/.test((await discord.command(operator, 'konsol', { komut: c })).text), 'yasakli: ' + c)
  r = await discord.command(operator, 'konsol', { komut: 'say adresim 10.20.30.40 tamam' })
  ok(/adresim \*\*\* tamam/.test(r.text), 'IP adresi gizlendi')
  // Yeni surumlerde say uzun metin kabul etmiyor
  r = atLeast(19) ? null : await discord.command(operator, 'konsol', { komut: 'say ' + 'gul '.repeat(950) })
  if (r) ok(r.file && r.file.name === 'cikti.txt' && r.file.data.length > 3500, 'uzun cikti dosya olarak geldi')
  r = await discord.command(operator, 'konsol', { komut: 'stop' })
  const yes = button(r.data, 'Evet, yap')
  ok(/Emin misin/.test(r.text) && yes, 'stop once onay istiyor')
  ok(/senin değil/.test((await discord.press(owner, yes)).text), 'baskasinin onayina basilamiyor')
  ok(/Vazgeçildi/.test((await discord.press(operator, button(r.data, 'Vazgeç'))).text) && /Süresi geçti/.test((await discord.press(operator, yes)).text), 'vazgecince onay gecersiz')
  r = await discord.command(operator, 'konsol', { komut: 'kill Yokboyle' })
  r = await discord.press(operator, button(r.data, 'Evet, yap'))
  ok(r.type === 7 && /kill Yokboyle/.test(r.text), 'onaylaninca calisti')
  r = await discord.complete(operator, 'konsol', 'komut', 'time set d')
  ok(r.data.choices.some(c => c.value === 'time set day'), 'konsol komutu tamamlaniyor: ' + r.data.choices.map(c => c.value).join(', '))
  ok((await discord.complete(admin, 'konsol', 'komut', 'time')).data.choices.length === 0, 'yetkisize komut listesi verilmiyor')
  r = await discord.command(operator, 'konsol')
  const quick = button(r.data, '/list')
  ok(quick && button(r.data, 'Komut yaz'), 'kisayollar')
  ok(/Hedef/.test((await discord.press(operator, quick)).text), 'kisayol calisti')
  r = await discord.press(operator, button(r.data, 'Komut yaz'))
  ok(r.type === 9 && /Hedef/.test((await discord.submit(operator, r.data.custom_id, { komut: 'list' })).text), 'komut yazma penceresi')
  run('say canli-konsol-denemesi')
  await until('konsol akisi', () => inChannel(D.CONSOLE, /canli-konsol-denemesi/))
  ok(discord.messages.filter(m => m.channel === D.CONSOLE).every(m => m.body.content.length <= 2000), 'konsol kanala canli akiyor')
  let id = discord.write(operator, D.CONSOLE, 'say kanaldan-yazildi')
  await until('kanaldan komut', () => server.lines.some(l => /\] ?kanaldan-yazildi/.test(l)) && discord.reactions.some(x => x[0] === id && x[1] === '✅'))
  id = discord.write(nobody, D.CONSOLE, 'say olmamali')
  await until('yetkisiz yazar', () => discord.reactions.some(x => x[0] === id && x[1] === '⛔'))
  id = discord.write(owner, D.CONSOLE, 'stop')
  await until('kanaldan stop', () => discord.reactions.some(x => x[0] === id && x[1] === '⛔') && inChannel(D.CONSOLE, /onay istiyor/))
  ok(!server.lines.some(l => /\] ?olmamali/.test(l)), 'konsol kanali: yetkili yaziyor, yetkisiz yazamiyor, stop onaysiz calismiyor')
  r = await discord.command(operator, 'konsol', { komut: 'roseac yenile' })
  ok(/Ayarlar yenilendi/.test(r.text) && r.took < 8000, 'Discord konsolundan yenileme sunucuyu kilitlemiyor (' + r.took + ' ms)')
  await status(/Sohbet: #sohbet/)

  // Sohbet
  target.chat('selam **gul** @everyone https://a.b/c_d')
  const line = await until('oyundan Discord', () => inChannel(D.CHAT, /selam/))
  ok(line.hook && line.body.username === 'Hedef' && line.body.content.includes('\\*\\*gul') && line.body.content.includes('https://a.b/c_d') && line.body.allowed_mentions.parse.length === 0, 'oyun sohbeti oyuncunun adiyla Discord\'da: ' + line.body.content)
  discord.write(admin, D.CHAT, 'naber §c<@1002> <:gul:5>', { mentions: [{ id: '1002', username: 'bakici' }] })
  await said(/\[Discord\] Gül Yetkili: naber c@bakici :gul:/, 'Discord -> oyun')
  discord.write({ id: '5', name: 'baskabot', bot: true }, D.CHAT, 'bot-mesaji')
  const guest = await connect('Konuk_1', 25565)
  await until('giris haberi', () => inChannel(D.CHAT, /Konuk.*ilk kez girdi/))
  ok(!chat.some(m => /bot-mesaji/.test(m)), 'sohbet koprusu iki yonde calisiyor, botlar yansimiyor')

  // Panel ve herkese acik komut
  await until('panel', () => inChannel(D.PANEL, /Gül Sunucusu/))
  ok(/Konuk|Hedef/.test(text(inChannel(D.PANEL, /oyna.gul.net/))), 'canli panel')
  r = await discord.command(nobody, 'sunucu')
  ok(!r.hidden && /Açık/.test(r.text) && /oyna.gul.net/.test(r.text), '/sunucu herkese acik')
  r = await discord.command(viewer, 'grafik', { saat: '1' })
  ok(r.file && r.file.data.subarray(1, 4).toString() === 'PNG' && /attachment:\/\/grafik.png/.test(r.text), 'grafik resmi: ' + (r.file ? r.file.data.length : r.text.slice(0, 200)) + ' bayt')

  // Rapor
  r = await discord.command(viewer, 'raporlar')
  ok(/EskiSupheli/.test(r.text) && /eski surumden rapor/.test(r.text) && !/Kapanmis/.test(r.text), '1.4.0 raporu veritabanina tasindi')
  await server.ask('roseac raporlar asilsiz EskiSupheli', /EskiSupheli için 1 rapor kapatıldı/)
  target.chat('/rapor Konuk_1 ucuyor galiba')
  await said(/Raporun alındı/)
  const card = await until('rapor karti', () => inChannel(D.REPORT, /Rapor: Konuk/))
  target.chat('/rapor Konuk_1 yine')
  await said(/saniye bekle/)
  ok(/ucuyor galiba/.test(text(card)) && /Hedef/.test(text(card)) && /1 rapor \(1 kişi\)/.test(text(card)), 'rapor Discord\'a dustu, bekleme suresi calisiyor')
  await sleep(5500)
  target.chat('/rapor Konuk_1 yine')
  await said(/raporun zaten kayıtlı/)
  r = await discord.command(viewer, 'raporlar')
  ok(/ucuyor/.test(r.text) && /Raporlanan oyuncular: 1/.test(r.text), 'raporlanan oyuncular listesi')
  ok(/ucuyor galiba/.test((await discord.press(viewer, button(r.data, 'Konuk_1'))).text), 'listeden rapor aciliyor')
  ok(/Yetkin yok/.test((await discord.press(viewer, button(card.body, 'Üstlen'))).text), 'izleyici rapor kapatamiyor')
  await discord.press(admin, button(card.body, 'Üstlen'))
  await until('ustlenme', () => /İnceleyen: Gül Yetkili/.test(text(card)))
  guest.chat('/rapor Hedef o da hileci')
  await until('ikinci rapor', () => inChannel(D.REPORT, /Rapor: Hedef/))
  await discord.press(admin, button(card.body, 'Haklı'))
  await said(/raporun haklı bulundu/)
  await until('kapanma', () => /Haklı bulundu/.test(text(card)) && !card.body.components.length)
  ok(/zaten kapanmış/.test((await discord.press(admin, 'rac|rapor|' + '0'.repeat(32) + '|hakli')).text) && !/Konuk/.test((await discord.command(viewer, 'raporlar')).text), 'raporlar ustlenildi, kapandi, silindi, raporlayana haber gitti')
  await discord.press(admin, button(inChannel(D.REPORT, /Rapor: Hedef/).body, 'Asılsız'))

  // Oyuncu araclari
  const seen = []
  guest.on('messagestr', m => seen.push(m))
  run('give Konuk_1 minecraft:diamond 5')
  await sleep(500)
  ok(/diamond ×5/.test((await discord.command(viewer, 'envanter', { oyuncu: 'Konuk_1' })).text), 'envanter goruluyor')
  r = await discord.command(admin, 'uyar', { oyuncu: 'Konuk_1', sebep: 'reklam yapma' })
  await until('uyari', () => seen.some(m => /seni uyardı: reklam yapma/.test(m)))
  await discord.command(admin, 'not', { oyuncu: 'Konuk_1', metin: 'ikinci hesap olabilir' })
  await sleep(700)
  r = await discord.command(viewer, 'sicil', { oyuncu: 'konuk_1' })
  ok(/reklam yapma/.test(r.text) && /ikinci hesap/.test(r.text) && /0 ceza, 1 uyarı/.test(r.text), 'uyari ve not sicilde')
  ok(/temiz işaretlendi/.test((await discord.command(admin, 'temiz', { oyuncu: 'Konuk_1' })).text), 'temiz')
  r = await discord.press(admin, 'rac|uyar|Konuk_1')
  ok(r.type === 9 && /uyarıldı/.test((await discord.submit(admin, r.data.custom_id, { sebep: 'dugmeden' })).text), 'Uyar dugmesi sebep soruyor')
  ok(/dugmeden|reklam/.test((await discord.press(viewer, 'rac|sicil|Konuk_1')).text) && /temiz/.test((await discord.press(admin, 'rac|temiz|Konuk_1')).text), 'kartin ikinci sira dugmeleri')
  await discord.command(admin, 'mesaj', { oyuncu: 'Konuk_1', metin: 'gel bakalim' })
  await until('ozel mesaj', () => seen.some(m => /Gül Yetkili sana yazdı: gel bakalim/.test(m)))
  await discord.command(admin, 'duyuru', { metin: '&cYarisma basliyor', ekranda: true })
  await said(/DUYURU » Yarisma basliyor/)
  ok(!seen.some(m => /ikinci hesap/.test(m)), 'mesaj ve duyuru gitti, not oyuncuya gorunmedi')
  r = await discord.command(viewer, 'profil', { oyuncu: 'Konuk_1' })
  ok(/Toplam oynama/.test(r.text) && /İlk giriş/.test(r.text), 'profilde oyun bilgileri')
  ok(/Fly-A/.test((await discord.command(viewer, 'koruma')).text), 'koruma listesi')
  ok(/Yetkin yok/.test((await discord.command(viewer, 'koruma', { ad: 'Fly-A', ayar: 'ceza', deger: 'ban' })).text), 'izleyici koruma degistiremiyor')
  r = await discord.command(admin, 'koruma', { ad: 'NoWeb-A', ayar: 'ceza-vl', deger: '33' })
  ok(/33/.test(r.text) && /NoWeb-A:[\s\S]{0,200}ceza-vl: 33/.test(fs.readFileSync(path.join(dir, 'plugins', 'RoseAC', 'duzeyler', level + '.yml'), 'utf8')), 'koruma Discord\'dan degisti')
  ok(/Geçersiz/.test((await discord.command(admin, 'koruma', { ad: 'NoWeb-A', ayar: 'ceza', deger: 'ucur' })).text), 'gecersiz deger reddedildi')

  // Yonetim
  r = await discord.command(viewer, 'yonet bilgi')
  ok(/RoseAC/.test(r.text) && /Bellek/.test(r.text) && /oyuncu/.test(r.text), 'sunucu bilgisi')
  await discord.command(admin, 'yonet beyazliste', { islem: 'ekle', oyuncu: 'Konuk_1' })
  ok(/Konuk/.test((await discord.command(admin, 'yonet beyazliste', { islem: 'liste' })).text), 'beyaz listeye eklendi')
  ok(/çıkarıldı/.test((await discord.command(admin, 'yonet beyazliste', { islem: 'cikar', oyuncu: 'Konuk_1' })).text), 'beyaz listeden cikarildi')
  run('ban Yasakli_1 deneme')
  await sleep(1200)
  ok(/Yasakli/.test((await discord.command(viewer, 'yonet banlar')).text), 'yasaklilar listesi')
  r = await discord.command(admin, 'yonet kapat', { dakika: 5, sebep: 'guncelleme' })
  await discord.press(admin, button(r.data, 'Evet, yap'))
  await said(/Sunucu 5 dakika sonra kapanacak \(guncelleme\)/)
  await discord.command(admin, 'yonet kapatma-iptal')
  await said(/kapanması iptal edildi/)
  ok(true, 'geri sayim basladi ve iptal edildi')

  // OP bekcisi
  let at = discord.messages.length
  run('op Konuk_1')
  const alarm = await until('OP uyarisi', () => inChannel(D.ALERTS, /OP verildi: Konuk/, at), 15000)
  ok(/Konsol: \/op konuk/.test(text(alarm)), 'OP verilince nasil verildigi yaziyor')
  ok(/Yetkin yok/.test((await discord.press(admin, button(alarm.body, "OP'u geri al"))).text), 'OP geri alma yalniz yoneticide')
  await discord.press(owner, button(alarm.body, "OP'u geri al"))
  const ops = () => { try { return fs.readFileSync(path.join(dir, 'ops.json'), 'utf8') } catch (x) { return '' } }
  await until('OP geri alma', () => !/Konuk_1/.test(ops()))
  ok(true, 'OP Discord\'dan geri alindi')

  // Bakim modu
  run('op Hedef')
  await sleep(800)
  r = await discord.command(admin, 'yonet bakim', { durum: 'ac', sebep: 'harita degisiyor' })
  ok(!guest.gone, 'bakim once onay istiyor')
  await discord.press(admin, button(r.data, 'Evet, yap'))
  await until('bakimda atilma', () => guest.gone)
  ok(!target.gone, 'bakim acilinca yetkili olmayan atildi, yetkili kaldi')
  const refused = await connect('Konuk_1', 25565).then(b => { b.end(); return false }, () => true)
  ok(refused, 'bakimda girilemiyor')
  ok(/Bakımda/.test((await discord.command(nobody, 'sunucu')).text), '/sunucu bakimi soyluyor')
  await discord.command(admin, 'yonet bakim', { durum: 'kapat' })
  await sleep(500)

  // Giris saldirisi
  at = discord.messages.length
  const crowd = []
  for (let i = 0; i < 3; i++) crowd.push(connect('Yeni_' + i, 25565).catch(() => null))
  for (const b of await Promise.all(crowd)) if (b) b.end()
  const flood = await until('saldiri uyarisi', () => inChannel(D.ALERTS, /Giriş saldırısı/, at), 15000)
  await discord.press(admin, button(flood.body, 'Yeni hesapları 10 dk durdur'))
  ok(await connect('Yeni_9', 25565).then(b => { b.end(); return false }, () => true), 'yeni hesap giremiyor')
  const back = await connect('Konuk_1', 25565)
  ok(!back.gone, 'eski oyuncu girebiliyor')
  back.end()
  await discord.command(admin, 'yonet yenihesap', { sure: '0' })

  await until('TPS uyarisi', () => inChannel(D.ALERTS, /TPS düştü/), 40000)
  ok(/varlık|oyuncu/.test(text(inChannel(D.ALERTS, /TPS düştü/))), 'TPS uyarisi dunyalarla geldi')
  await set({ izleme: { 'dusuk-tps': '15', 'giris-saldirisi': '0' } })
  target.removeListener('messagestr', onChat)
  run('deop Hedef')
}

/** ViaBackwards/ViaRewind ile giren eski istemciler: denetleniyorlar mi, yasal oyunda temiz mi, temel hileler yakalaniyor mu. */
/** Rapor menusu ve SS: alan, sohbet, sureler, AnyDesk kodu, itiraf, kacma, /temiz ve HubThat'e donus. */
/** Sohbeti kaydeden bot. */
function listener () {
  const heard = new Map()
  return {
    listen: b => { const l = []; heard.set(b, l); b.on('messagestr', m => l.push(m)); return b },
    mark: b => heard.get(b).length,
    since: (b, from = 0) => heard.get(b).slice(from),
    said: (b, r, from = 0, ms) => until(b.username + ' <- ' + r, () => heard.get(b).slice(from).find(m => r.test(m)), ms).catch(x => { throw new Error(x.message + '\n      duyulan: ' + heard.get(b).slice(from).join(' | ').slice(0, 600)) }),
    silent: (b, r, from = 0) => !heard.get(b).slice(from).some(m => r.test(m))
  }
}

/** Susturma, sohbet filtresi, sohbet kontrolu, ceza menusu ve yetkili kontrolu. */
async function chatTests ({ server, run, connect, target }) {
  console.log('== Susturma ve sohbet')
  const { listen, mark, said, silent } = listener()
  // Bir parca bozulsa da digerleri denensin
  const part = (what, fn) => fn().catch(x => ok(false, what + ': ' + x.message))
  const file = path.join(dir, 'plugins', 'RoseAC', 'sohbet.yml')
  run('op Hedef')
  listen(target)
  const civil = listen(await connect('Sessiz', 25565))
  const rude = listen(await connect('Kaba', 25565))
  await sleep(1500)
  const names = w => w.slots.slice(0, w.inventoryStart).map(i => i ? JSON.stringify(i) : '')
  const menu = async (command, title) => {
    if (target.currentWindow) {
      target.closeWindow(target.currentWindow)
      // Spigot 1.21.9+ komutu ayni anda gelen kapatmadan once isler, kapatma yeni menuye denk gelir; insan bu kadar hizli olamaz
      await sleep(300)
    }
    target.chat(command)
    await until('menu ' + command, () => target.currentWindow && title.test(JSON.stringify(target.currentWindow.title)))
    await sleep(500)
  }
  const press = async (slot, button = 0, mode = 0) => { await Promise.race([target.clickWindow(slot, button, mode).catch(() => {}), sleep(1000)]); await sleep(700) }

  await part('mute', async () => {
    let t = mark(target), c = mark(civil)
    target.chat('/mute Sessiz 1h Deneme sebebi')
    await said(target, /Sessiz susturuldu: 1 saat .Deneme sebebi/, t)
    await said(civil, /Susturuldun. Sebep: Deneme sebebi/, c)
    t = mark(target)
    c = mark(civil)
    civil.chat('duyan var mi')
    await said(civil, /Susturuldun/, c)
    c = mark(civil)
    civil.chat('/msg Hedef ozelden')
    await said(civil, /Susturuldun/, c)
    c = mark(civil)
    civil.chat('/me kendinden bahsediyor')
    await said(civil, /Susturuldun/, c)
    ok(silent(target, /duyan var|ozelden|kendinden/, t), 'susturulan sohbete, /msg ve /me ile yazamiyor')
    target.chat('/mutesebep Sessiz')
    await said(target, /Yetkili: Hedef/, t)
    await menu('/muteler', /Susturulanlar/)
    ok(names(target.currentWindow).some(n => /Sessiz/.test(n)), '/muteler menusu')
    target.chat('/unmute Sessiz')
    await said(civil, /Susturman bitti/, c)
    await sleep(300)
    civil.chat('yeniden buradayim')
    await said(target, /yeniden buradayim/, t)
    run('mute Sessiz 3s kisa')
    await said(civil, /Sebep: kisa/, c)
    c = mark(civil)
    await said(civil, /Susturman bitti/, c, 12000)
    ok(true, 'kaldirma ve suresi dolunca kendiliginden acilma')
  })
  await part('filtre', async () => {
    let t = mark(target), k = mark(rude)
    rude.chat('sık sık geliyorum buraya')
    await said(target, /sık sık geliyorum/, t)
    await sleep(1200)
    rude.chat('gelin oyna.baskasunucu.com')
    await said(rude, /Başka adres paylaşamazsın/, k)
    await said(target, /Reklam engellendi, Kaba/, t)
    t = mark(target)
    await sleep(1200)
    rude.chat('sen bir p.i.ç sin')
    await said(target, /Kaba kendiliğinden susturuldu: Hakaret/, t)
    await said(target, /Filtre, Kaba: sen bir p.i.ç sin/, t)
    ok(silent(civil, /p\.i\.ç/), 'gizlenmis kufur kimseye gitmedi, yazan susturuldu, reklam engellendi')
  })
  await part('sohbet kontrolu', async () => {
    let t = mark(target), c = mark(civil)
    target.chat('/sohbet kilitle')
    await said(civil, /Sohbet kilitlendi/, c)
    civil.chat('kilitliyken yazi')
    await said(civil, /Sohbet şu an kilitli/, c)
    target.chat('/sohbet ac')
    await said(civil, /yeniden açıldı/, c)
    ok(silent(target, /kilitliyken yazi/, t), 'kilitle, ac')
    t = mark(target)
    await menu('/sohbet', /Sohbet kontrol/)
    await press(19)
    await until('menuden filtre kapandi', () => /kufur:\n {2}aktif: false/.test(fs.readFileSync(file, 'utf8')), 5000)
    ok(true, 'menuden filtre kapandi')
    await press(19)
    ok(/kufur:\n {2}aktif: true/.test(fs.readFileSync(file, 'utf8')) && /# Yasaklı kelime yazan/.test(fs.readFileSync(file, 'utf8')), 'menuden yeniden acildi, aciklamalar duruyor')
  })
  await part('ceza menusu', async () => {
    const c = mark(civil)
    await menu('/ceza Sessiz', /Ceza ver: Sessiz/)
    ok(/Küfür/.test(names(target.currentWindow)[12]) && /1 saat/.test(names(target.currentWindow)[12]), 'sebepler ve siradaki ceza')
    await press(12)
    await press(49)
    await said(civil, /Susturuldun. Sebep: Küfür/, c)
    await menu('/ceza Sessiz', /Ceza ver: Sessiz/)
    ok(/▶ 2/.test(names(target.currentWindow)[12]), 'ikinci seferde bir ust basamak oneriliyor')
    target.closeWindow(target.currentWindow)
    run('unmute Sessiz')
  })
  await part('oyuncu dosyasi', async () => {
    const from = mark(target)
    await menu('/roseac sicil Sessiz', /Dosya: Sessiz/)
    ok(names(target.currentWindow).some(n => /Deneme sebebi/.test(n)) && names(target.currentWindow).some(n => /feather/.test(n)), 'sicil menude')
    await press(2)
    ok(target.currentWindow && /Dosya: Sessiz/.test(JSON.stringify(target.currentWindow.title)), 'ihlal sekmesi')
    await press(7)
    await until('mute sekmesi', () => target.currentWindow.slots.slice(9, 18).some(i => i && /Deneme sebebi|kisa|Küfür/.test(JSON.stringify(i))))
    ok(silent(target, /sicili|ihlal geçmişi/, from), 'mute sekmesi; sohbete yazilmiyor')
    target.closeWindow(target.currentWindow)
  })
  await part('yetkili kontrolu', async () => {
    await menu('/yetkilikontrol', /Yetkili kontrol/)
    ok(names(target.currentWindow).some(n => /Hedef/.test(n) && /Mute: /.test(n)), 'yetkili kontrolunde yetkilinin sayilari')
    target.closeWindow(target.currentWindow)
  })
  run('unmute Kaba')
  run('deop Hedef')
  civil.end()
  rude.end()
  await sleep(1000)
}

/** /ys, isaret, acik mod, vanish ile birlikte, Discord kanali. Kendi sahte Discord'unu acar. */
/** Ban itirazi ve VPN engeli. Botlar yerel agdan baglanir: engelleme yolu birim testlerde ve sahte sunucuda denenir. */
async function appealTests ({ server, run, connect, target, configFile }) {
  console.log('== Ban itirazi')
  const { listen, mark, said } = listener()
  const discord = new D.FakeDiscord(8198)
  discord.guilds = [{ id: D.GUILD, name: 'Gül Bahçesi' }]
  const put = (text, section, key, value) => {
    const at = text.search(new RegExp('^  ' + section + ':$', 'm')), line = new RegExp('^    ' + key + ': .*$', 'm')
    if (at < 0 || !line.test(text.slice(at))) throw new Error('ayar yok: ' + section + '.' + key)
    return text.slice(0, at) + text.slice(at).replace(line, '    ' + key + ': ' + value)
  }
  let c = fs.readFileSync(configFile, 'utf8')
  ok(/^ {2}itiraz:$/m.test(c), 'eski config.yml itiraz bolumunu aldi')
  for (const [a, b, v] of [['bot', 'aktif', 'true'], ['bot', 'token', `"${D.TOKEN}"`], ['bot', 'kanal', `"${D.ALERTS}"`], ['bot', 'yetkili-roller', `["${D.ADMIN_ROLE}"]`], ['itiraz', 'yetkili-kanal', `"${D.APPEAL}"`], ['itiraz', 'oyuncu-kanal', `"${D.APPEAL_ROOM}"`]]) c = put(c, a, b, v)
  fs.writeFileSync(configFile, c)
  await server.ask('roseac yenile', /Ayarlar yenilendi/)
  const text = m => JSON.stringify(m.body), room = (channel, r) => discord.messages.find(m => m.channel === channel && r.test(text(m))), button = D.FakeDiscord.button
  const panel = await until('itiraz iletisi', () => room(D.APPEAL_ROOM, /Ban itirazı/))
  const admin = { id: '1001', name: 'gulyetkili', shown: 'Gül Yetkili', roles: [D.ADMIN_ROLE] }, guest = { id: '2001', name: 'itirazci', roles: [] }
  run('op Hedef')
  listen(target)
  await sleep(500)
  // Girdikten sonra yetkili oldu: bildirimleri kendisi acar
  let on = mark(target)
  target.chat('/roseac bildirim')
  if (/kapat|kapan/.test(await said(target, /[Bb]ildirim/, on))) { on = mark(target); target.chat('/roseac bildirim'); await said(target, /[Bb]ildirim/, on) }
  const bad = await connect('Itirazci', 25565)
  await sleep(1000)
  run('ban Itirazci 7d Deneme bani')
  await until('atilma', () => bad.wasKicked || bad.gone)
  const back = async () => { try { const b = await connect('Itirazci', 25565); return b } catch (e) { return connect.last } }
  let again = await back()
  await until('kapida', () => again.wasKicked)
  const code = (again.wasKicked.replace(/§./g, '').match(/İtiraz kodun: .*?([A-Z2-9]{7})/) || [])[1]
  ok(!!code, 'ban ekraninda kod: ' + again.wasKicked.slice(-200))
  const from = mark(target)
  let r = await discord.press(guest, button(panel.body, 'İtiraz et'))
  r = await discord.submit(guest, r.data.custom_id, { kod: code, metin: 'Haksiz yere atildim', ek: '' })
  ok(/İtirazın alındı/.test(r.text), 'itiraz alindi')
  const card = await until('kart', () => room(D.APPEAL, /Ban itirazı #1: Itirazci/))
  await said(target, /Ban itirazı #1: Itirazci/, from)
  r = await discord.submit(admin, button(card.body, 'Kabul et'), { not: 'Tamam' })
  ok(/ban kalktı/.test(r.text), 'kabul edildi')
  await sleep(1000)
  again = await back()
  ok(!again.wasKicked && !!again.entity, 'kabul edilince girdi')
  r = await discord.command(admin, 'dosya', { oyuncu: 'Itirazci' })
  ok(/Oyunda/.test(r.text) && /1 ban/.test(r.text) && /kabul edildi/.test(r.text), 'oyuncu dosyasi')
  console.log('== VPN engeli')
  let at = mark(target)
  target.chat('/vpn bak Itirazci')
  await said(target, /Itirazci: ev ya da mobil/, at)
  at = mark(target)
  target.chat('/vpn mod uyar')
  await said(target, /VPN engeli: yalnızca uyar/, at)
  const windowOpen = once(target, 'windowOpen')
  target.chat('/vpn')
  await Promise.race([windowOpen, sleep(8000)])
  ok(target.currentWindow && /VPN engeli/.test(JSON.stringify(target.currentWindow.title)), 'VPN menusu acildi')
  if (target.currentWindow) target.closeWindow(target.currentWindow)
  ok(discord.errors.length === 0, 'Discord kurallarina aykiri istek yok ' + discord.errors.slice(0, 3).join(' | '))
  discord.close()
}

async function staffTests ({ server, run, connect, target, configFile }) {
  console.log('== Yetkili sohbeti')
  const { listen, mark, said, silent } = listener()
  const discord = new D.FakeDiscord(8198)
  discord.guilds = [{ id: D.GUILD, name: 'Gül Bahçesi' }]
  const reload = async change => {
    fs.writeFileSync(configFile, change(fs.readFileSync(configFile, 'utf8')))
    await server.ask('roseac yenile', /Ayarlar yenilendi/)
  }
  // Bolumun icindeki tek satir; alt bolumler iki bosluk iceride
  const put = (text, section, key, value) => {
    const at = text.search(new RegExp('^  ' + section + ':$', 'm'))
    if (at < 0) throw new Error('bolum yok: ' + section)
    const line = new RegExp('^    ' + key + ': .*$', 'm')
    if (!line.test(text.slice(at))) throw new Error('ayar yok: ' + section + '.' + key)
    return text.slice(0, at) + text.slice(at).replace(line, '    ' + key + ': ' + value)
  }
  const first = fs.readFileSync(configFile, 'utf8')
  ok(/^yetkili-sohbet:$/m.test(first) && /^ {2}yetkili-sohbet:$/m.test(first) && /Kanalı yalnızca yetkili rolüne aç/.test(first), 'eski config.yml yeni bolumleri aciklamalariyla aldi')
  run('op Hedef')
  listen(target)
  const civil = listen(await connect('Sivil', 25565))
  const mod = listen(await connect('Rehber', 25565))
  await sleep(1500)
  run('op Rehber')
  await sleep(500)

  let a = mark(target), b = mark(mod), c = mark(civil)
  target.chat('/ys gizli-bir &c{onek}')
  await said(mod, /YETKİLİ » Hedef: gizli-bir &c\{onek\}/, b)
  await said(target, /YETKİLİ » Hedef: gizli-bir/, a)
  mod.chat('#gizli-iki')
  await said(target, /YETKİLİ » Rehber: gizli-iki/, a)
  mod.chat('herkese-acik #1')
  await said(civil, /herkese-acik #1/, c)
  ok(silent(civil, /gizli-/, c) && server.lines.some(l => /YETKİLİ » Rehber: gizli-iki/.test(l)), 'komut ve isaret: yalniz yetkililer ve konsol goruyor, normal sohbet calisiyor')
  c = mark(civil)
  b = mark(mod)
  civil.chat('/ys sizma-denemesi')
  await said(civil, /iznin yok|Unknown|permission/i, c)
  civil.chat('#sivil-isareti')
  await said(mod, /#sivil-isareti/, b)
  ok(silent(mod, /sizma-denemesi|YETKİLİ/, b), 'izinsiz yazamiyor, isareti siradan mesaj')
  run('ys konsoldan-selam')
  await said(mod, /YETKİLİ » Konsol: konsoldan-selam/, b)

  // Acik mod, vanish ve yeniden giris
  a = mark(target)
  c = mark(civil)
  mod.chat('/ys')
  await said(mod, /Yetkili sohbeti açık/, b)
  mod.chat('gizli-uc')
  await said(target, /YETKİLİ » Rehber: gizli-uc/, a)
  mod.chat('/v')
  await said(mod, /Vanish açıldı/, b)
  mod.chat('gizli-dort')
  await said(target, /YETKİLİ » \(gizli\) Rehber: gizli-dort/, a)
  target.chat('/yetkililer')
  await said(target, /yetkililer \(2\): Hedef, Rehber \(gizli\)/, a)
  mod.chat('/v')
  await said(mod, /Vanish kapandı|görün/, b)
  mod.end()
  await sleep(2500)
  const back = listen(await connect('Rehber', 25565))
  await said(back, /hâlâ açık/)
  back.chat('gizli-bes')
  await said(target, /Rehber: gizli-bes/, a)
  back.chat('/ys')
  await said(back, /yeniden herkese yazıyorsun/)
  back.chat('artik-herkese')
  await said(civil, /artik-herkese/, c)
  ok(silent(civil, /gizli-|YETKİLİ/, c), 'acik mod vanish\'te ve yeniden giriste de sizdirmiyor')

  // Discord
  await reload(t => put(put(put(put(put(t, 'bot', 'aktif', 'true'), 'bot', 'token', `"${D.TOKEN}"`), 'bot', 'kanal', `"${D.ALERTS}"`), 'sohbet', 'kanal', `"${D.CHAT}"`), 'yetkili-sohbet', 'kanal', `"${D.STAFF}"`))
  const end = Date.now() + 40000
  let seen = ''
  while (!/Yetkili sohbeti: #yetkili-sohbet/.test(seen)) {
    if (Date.now() > end) throw new Error('kanal bulunamadi: ' + seen)
    const from = server.lines.length
    server.send('roseac discord')
    await sleep(800)
    seen = server.lines.slice(from).join('\n')
  }
  const inRoom = r => discord.messages.find(m => m.channel === D.STAFF && r.test(m.body.content || ''))
  target.chat('/ys dc-gizli @everyone')
  target.chat('dc-herkese')
  run('ys dc-konsol')
  const line = await until('yetkili kanali', () => inRoom(/dc-gizli/))
  await until('genel kanal', () => discord.messages.some(m => m.channel === D.CHAT && /dc-herkese/.test(m.body.content || '')))
  await until('konsoldan kanala', () => inRoom(/\*\*Konsol\*\*: dc-konsol/))
  ok(line.hook && line.body.username === 'Hedef' && line.body.allowed_mentions.parse.length === 0, 'yetkili sohbeti yetkili kanalinda, yazanin adiyla')
  ok(!discord.messages.some(m => m.channel === D.CHAT && /dc-gizli|dc-konsol/.test(m.body.content || '')) && !inRoom(/dc-herkese/), 'iki kanal karismiyor')
  a = mark(target)
  c = mark(civil)
  discord.write({ id: '1001', name: 'gulyetkili', shown: 'Gül Yetkili', roles: [D.ADMIN_ROLE] }, D.STAFF, 'dcden-gizli')
  await said(target, /YETKİLİ » \[Discord\] Gül Yetkili: dcden-gizli/, a)
  await sleep(700)
  ok(silent(civil, /dcden-gizli/, c), 'Discord\'dan yazilani yalniz yetkililer goruyor')

  // Yanlislikla ayni kanal
  await reload(t => put(t, 'yetkili-sohbet', 'kanal', `"${D.CHAT}"`))
  target.chat('/ys ayni-kanal')
  await said(target, /ayni-kanal/, a)
  await sleep(3500)
  ok(!discord.messages.some(m => /ayni-kanal/.test(m.body.content || '')) && server.lines.some(l => /başka bir işte de kullanılıyor/.test(l)), 'genel sohbet kanali yazilirsa kapali kaliyor ve uyariyor')
  ok(discord.errors.length === 0, 'Discord kurallarina aykiri istek yok' + (discord.errors.length ? '\n' + [...new Set(discord.errors)].slice(0, 10).join('\n') : ''))

  // Kapali
  await reload(t => t.replace(/^(yetkili-sohbet:\n {2}aktif: )true/m, '$1false'))
  a = mark(target)
  c = mark(civil)
  target.chat('/ys kapaliyken')
  await said(target, /Yetkili sohbeti kapalı/, a)
  target.chat('#kapaliyken-isaret')
  await said(civil, /#kapaliyken-isaret/, c)
  ok(true, 'ayardan kapaniyor')
  run('deop Hedef')
  run('deop Rehber')
}

/** Savas (combat log): gercek ClanSwordPlugin ve varsa WorldGuard ile. */
async function fightTests ({ server, run, connect, target, tp, F, discord }) {
  console.log('== Savas' + (clanSword ? ', ClanSwordPlugin ile' : '') + (worldGuard ? ', WorldGuard ile' : ''))
  const { listen, mark, said, silent, since } = listener()
  const file = path.join(dir, 'plugins', 'RoseAC', 'savas.yml')
  const set = async (...pairs) => {
    let c = fs.readFileSync(file, 'utf8')
    for (const [k, v] of pairs) c = c.replace(new RegExp('^' + k + ':.*$', 'm'), k + ': ' + v)
    fs.writeFileSync(file, c)
    await server.ask('roseac yenile', /Ayarlar yenilendi/)
  }
  const all = {}
  const join = async n => {
    const b = all[n] = listen(await connect(n, 25565))
    b.low = 20
    b.on('health', () => { b.low = Math.min(b.low, b.health) })
    await sleep(800)
    run('gamemode survival ' + n)
    run(`effect give ${n} minecraft:saturation 99999 0`)
    return b
  }
  const seen = (b, n) => Object.values(b.entities).find(e => e.username === n)
  const hit = async (a, b) => {
    // Onceki vurusun itmesi menzilden cikarabilir
    const v = b.entity.position
    if (a.entity.position.distanceTo(v) > 2.2) await tp(a, v.x - 1.5, v.y, v.z)
    const e = await until(a.username + ' goruyor: ' + b.username, () => seen(a, b.username))
    await a.lookAt(e.position.offset(0, 1.2, 0), true)
    await sleep(100)
    a.attack(e)
    await sleep(700)
  }
  const part = async (name, fn) => {
    const from = server.lines.length
    try { await fn() } catch (e) { ok(false, `savas, ${name}: ${e.message}`); console.log(server.lines.slice(from).filter(l => !/ iz /.test(l)).slice(-15).map(l => '      ' + l).join('\n')) }
    run('savas bitir hepsi')
    await sleep(400)
  }
  const fighting = async () => { const from = server.lines.length; await server.ask('savas liste', /Savaşta: \d+ oyuncu|kimse savaşta değil/); await sleep(200); return server.lines.slice(from).map(l => (l.match(/ - (\S+) \d+ sn/) || [])[1]).filter(x => x).sort().join() }
  const heal = () => run('effect give @a minecraft:instant_health 1 5')
  const place = async () => { let i = 0; for (const n in all) if (!all[n].gone) await tp(all[n], 40.5 + 1.5 * i++, F, 20.5); heal() }
  const has = (b, n) => b.inventory.items().some(i => i.name === n)

  if (target.username) run('deop ' + target.username)
  const a = await join('Ates'); const b = await join('Buz'); let c = await join('Cam')
  await place()

  let x = mark(a); let y = mark(b)
  await part('temel', async () => {
  await hit(a, b)
  await said(a, /Savaşa girdin: Buz. 15 saniye/, x)
  await said(b, /Savaşa girdin: Ates/, y)
  ok(await fighting() === 'Ates,Buz', 'vuran ve vurulan savasa girdi, yanindaki girmedi')
  x = mark(a)
  a.chat('/home')
  await said(a, /Savaştayken bu komutu kullanamazsın! Kalan: 1?\d sn/, x)
  await sleep(1700)
  x = mark(a)
  a.chat('/essentials:spawn')
  await said(a, /Savaştayken bu komutu/, x)
  await sleep(1700)
  x = mark(a); y = mark(b)
  a.chat('/msg Buz selam')
  await said(b, /selam/, y)
  a.chat('/savas')
  await said(a, /Savaştasın: \d+ sn \| Rakip: Buz/, x)
  ok(silent(a, /bu komutu kullanamazsın/, x), 'kacis komutlari kapali, mesaj ve /savas acik')
  x = mark(a)
  await server.ask('savas bitir Ates', /Ates savaştan çıkarıldı/)
  await said(a, /Savaş bitti/, x)
  await said(b, /Savaş bitti/, y)
  ok(await fighting() === '', 'yetkili bitirince ikisi de cikti')

  })
  await part('sure', async () => {
  await set(['sure', '4'])
  x = mark(a)
  await hit(b, a)
  await said(a, /Savaşa girdin: Buz. 4 saniye/, x)
  await said(a, /Savaş bitti/, x, 8000)
  x = mark(a)
  a.chat('/home')
  await sleep(1200)
  ok(silent(a, /Savaştayken/, x), 'suresi dolunca kendiliginden bitti, komutlar acildi')
  await set(['sure', '15'])

  })
  await part('ok ve kristal', async () => {
  // Yay ile uzaktan
  await place()
  run('give Ates bow')
  run('give Ates arrow 8')
  await until('yay', () => has(a, 'bow') && has(a, 'arrow'))
  await a.equip(a.inventory.items().find(i => i.name === 'bow'), 'hand')
  await tp(b, 46.5, F, 24.5)
  await tp(a, 40.5, F, 24.5)
  x = mark(a)
  await a.lookAt(b.entity.position.offset(0, 1.3, 0), true)
  a.activateItem()
  await sleep(1300)
  await a.lookAt(b.entity.position.offset(0, 1.3, 0), true)
  a.deactivateItem()
  await said(a, /Savaşa girdin: Buz/, x)
  ok(true, 'ok atan da savasa girdi')
  run('savas bitir hepsi')
  run('clear Ates')
  const at = b.entity.position
  // Kristal: patlatan oyuncu
  await sleep(700)
  run('effect give @a minecraft:resistance 20 3')
  run(`summon end_crystal ${(at.x + 3).toFixed(1)} ${F} ${(at.z + 2).toFixed(1)}`)
  await sleep(600)
  await tp(a, at.x + 1, F, at.z + 2.5)
  heal()
  x = mark(b)
  const crystal = await until('kristal', () => Object.values(a.entities).find(e => e.name === 'end_crystal' || e.name === 'ender_crystal'))
  a.attack(crystal)
  await said(b, /Savaşa girdin: Ates/, x)
  ok(true, 'kristali patlatan savasa girdi')
  run('savas bitir hepsi')
  // Zehir iksiri: hasar olayi yok, etkisi var. 1.20.5 - 1.21.1: bot kutuphanesi iksirli paketi okuyamiyor; Folia'da /item yok
  if (software !== 'folia' && (!atLeast(20, 5) || atLeast(21, 2))) {
  await place()
  await sleep(600)
  // Bot kutuphanesi 1.20.6'da iksiri okuyamiyor: dogrudan eline verilir
  const poison = atLeast(20, 5) ? 'splash_potion[potion_contents={potion:"minecraft:poison"}]' : 'splash_potion{Potion:"minecraft:poison"}'
  run(atLeast(17) ? 'item replace entity Ates weapon.mainhand with ' + poison : 'replaceitem entity Ates weapon.mainhand ' + poison)
  await tp(a, b.entity.position.x - 1.5, F, b.entity.position.z)
  await a.lookAt(b.entity.position.offset(0, 0.2, 0), true)
  x = mark(b)
  await sleep(200)
  a.activateItem()
  await said(b, /Savaşa girdin: Ates/, x, 5000).catch(async e => {
    run('data get entity Buz')
    await sleep(500)
    console.log('    elinde: ' + JSON.stringify(a.heldItem && a.heldItem.name) + ' ' + a.entity.position + ' hedef ' + b.entity.position + ' ' + (server.lines.slice(-6).join(' ').match(/active_?effects: \[[^\]]*\]/i) || ['etki yok'])[0])
    throw e
  })
  ok(true, 'zehir atan savasa girdi')
  run('savas bitir hepsi')
  run('effect clear @a minecraft:poison')
  }
  // Canlanma capasi: patlamanin sahibi olayda yazmaz
  await place()
  await sleep(600)
  run('effect give @a minecraft:resistance 20 3')
  run(`setblock 44 ${F} 24 respawn_anchor[charges=1]`)
  await tp(b, 46.5, F, 24.5)
  await tp(a, 42.5, F, 24.5)
  heal()
  x = mark(b)
  await a.unequip('hand').catch(() => {})
  const anchor = await until('capa', () => { const q = a.blockAt(new Vec3(44, F, 24)); return q && q.name === 'respawn_anchor' && q })
  await a.activateBlock(anchor).catch(() => {})
  await said(b, /Savaşa girdin: Ates/, x)
  ok(true, 'capa patlatan savasa girdi')
  run('savas bitir hepsi')
  run(`fill 36 ${F - 1} 14 52 ${F - 1} 30 stone`)
  run(`fill 36 ${F} 14 52 ${F + 2} 30 air`)
  run('kill @e[type=item]')
  await sleep(800)
  run('effect clear @a minecraft:resistance')
  await place()

  })
  await part('klan', async () => {
  if (clanSword) {
    // Dost atesi ACIK: vurus iptal olmaz, yani asagidaki sonuc RoseAC'nin klan bagindan gelir
    const clanFile = path.join(dir, 'plugins', 'ClanSwordPlugin', 'config.yml')
    const fire = async on => { fs.writeFileSync(clanFile, fs.readFileSync(clanFile, 'utf8').replace(/friendly-fire: \w+/, 'friendly-fire: ' + on)); run('klan reload'); await sleep(800) }
    const say = async (who, text, r, to = who) => { const m = mark(to); who.chat(text); await said(to, r, m) }
    await fire(true)
    await say(a, '/klan oluştur Gul', /Gul/)
    await say(a, '/klan davet Buz', /davet/i, b)
    await say(b, '/klan kabulet', /Gul|katıl/)
    await say(c, '/klan oluştur Lale', /Lale/)
    heal()
    x = mark(b)
    await sleep(500)
    b.low = 20
    await hit(a, b)
    ok(b.low < 20 && await fighting() === '' && silent(b, /Savaşa girdin/, x), `ayni klan savasa girmiyor (vurus isledi: ${b.low})`)
    await hit(a, c)
    ok(await fighting() === 'Ates,Cam', 'baska klanla savasa giriyor')
    run('savas bitir hepsi')
    await say(a, '/klan dost davet Lale', /dost/i, c)
    await say(c, '/klan dost kabulet Gul', /dostluk kuruldu/)
    heal()
    await sleep(500)
    c.low = 20
    await hit(b, c)
    ok(c.low < 20 && await fighting() === '', `dost klan savasa girmiyor (vurus isledi: ${c.low})`)
    await fire(false)
    heal()
    await sleep(500)
    c.low = 20
    await hit(b, c)
    ok(c.low === 20 && await fighting() === '', 'dost atesi kapaliyken vurus hic islemiyor, savas yok')
    await say(c, '/klan dost ayrıl', /sona erdi/)
    await hit(b, c)
    ok(await fighting() === 'Buz,Cam', 'dostluk bitince hemen savasa giriyor')
    run('savas bitir hepsi')
  }

  })
  await part('kacma', async () => {
  // Kacma
  if (software !== 'folia') run('scoreboard objectives add olduren playerKillCount')
  run('clear Cam')
  run('give Cam diamond 5')
  await until('elmas', () => has(c, 'diamond'))
  heal()
  await hit(a, c)
  await fighting()
  x = mark(a); y = mark(b)
  c.end()
  await said(b, /Cam savaştan kaçtı ve öldü! \(Rakibi: Ates\)/, y)
  await said(a, /Savaş bitti/, x)
  await sleep(1200)
  if (software !== 'folia') await server.ask('scoreboard players get Ates olduren', /Ates has 1 /).then(() => ok(true, 'oldurme rakibine yazildi'), e => ok(false, e.message))
  if (software === 'folia') await sleep(800)
  const ground = software === 'folia' ? await until('elmas yerde', () => has(a, 'diamond') || has(b, 'diamond') || Object.values(a.entities).some(e => e.name === 'item'), 5000).catch(() => null) : await server.ask('execute as @e[type=minecraft:item] run data get entity @s Item.id', /entity data: "minecraft:diamond"/, 4000).catch(() => null)
  ok(ground || has(a, 'diamond') || has(b, 'diamond'), 'esyalari yere dustu')
  c = await join('Cam')
  await sleep(1500)
  ok(!has(c, 'diamond') && c.health > 0, 'geri girince bos envanterle dogdu')
  await server.ask('savas bak Cam', /Cam: son 7 gün içinde 1 kez savaştan kaçmış. Şu an savaşta değil/).then(() => ok(true, 'sicile islendi'), e => ok(false, e.message))
  if (discord) {
    ok(discord.messages.some(m => m.channel === D.ALERTS && /Cam savaştan kaçtı/.test(JSON.stringify(m.body))), 'Discord karti dustu')
    const admin = { id: '1001', name: 'gulyetkili', shown: 'Gül Yetkili', roles: [D.ADMIN_ROLE] }; const viewer = { id: '1002', name: 'bakici', roles: [D.VIEW_ROLE] }
    await hit(a, b).catch(() => {})
    if (await fighting() === '') { await place(); await hit(a, c) }
    let q = await discord.command(viewer, 'savas liste')
    ok(/Savaşta: 2/.test(q.text) && /Ates/.test(q.text), 'Discord: savas listesi')
    q = await discord.command(viewer, 'savas bak', { oyuncu: 'Cam' })
    ok(/1 kez/.test(q.text), 'Discord: kac kez kacmis')
    q = await discord.command(viewer, 'savas bitir', { oyuncu: 'Ates' })
    ok(!/çıkarıldı/.test(q.text) && await fighting() !== '', 'Discord: izleyici bitiremez')
    q = await discord.command(admin, 'savas bitir', { oyuncu: 'hepsi' })
    ok(/2 oyuncu savaştan çıkarıldı/.test(q.text) && await fighting() === '', 'Discord: yetkili bitirdi')
  }

  })
  await part('atilma', async () => {
  // Atilan olmez
  await place()
  run('give Cam emerald 2')
  await until('zumrut', () => has(c, 'emerald'))
  await hit(a, c)
  y = mark(b)
  run('kick Cam deneme')
  await until('atildi', () => c.gone)
  await sleep(1000)
  c = await join('Cam')
  await sleep(1000)
  ok(silent(b, /savaştan kaçtı/, y) && has(c, 'emerald'), 'sunucudan atilan olmedi, esyasi duruyor')

  })
  await part('bozuk paket', async () => {
  // Ayni adla ikinci kez baglanip kendini attiran kurtulamaz
  await place()
  await hit(a, c)
  y = mark(b)
  const old = c
  c = await join('Cam')
  await until('eskisi atildi', () => old.gone)
  await said(b, /Cam savaştan kaçtı/, y)
  ok(true, 'kendini attiran oldu')
  })
  await part('olum', async () => {
  // Rakip olunce savas biter; olum normal
  await place()
  await hit(a, c)
  x = mark(a)
  run('kill Cam')
  await said(a, /Savaş bitti/, x)
  ok(silent(a, /savaştan kaçtı/, x), 'rakibi olunce savas hemen bitti')
  await sleep(1500)
  await place()

  })
  await part('elytra', async () => {
  // Elytra. Folia'da /item yok
  if (software === 'folia') return
  run(atLeast(17) ? 'item replace entity Ates armor.chest with elytra' : 'replaceitem entity Ates armor.chest elytra')
  await hit(a, b).catch(() => {})
  if (clanSword) await hit(a, c)
  run('roseac sifirla Ates')
  x = mark(a)
  await tp(a, 40.5, F + 25, 24.5).catch(() => {})
  a._client.write('entity_action', { entityId: a.entity.id, actionId: atLeast(21, 6) ? 6 : 8, jumpBoost: 0 })
  await said(a, /elytra açamazsın/, x, 5000).then(() => ok(true, 'savasta elytra acilmiyor'), e => ok(false, e.message))
  await sleep(3000)
  run('savas bitir hepsi')
  run(atLeast(17) ? 'item replace entity Ates armor.chest with air' : 'replaceitem entity Ates armor.chest air')
  await sleep(1500)
  heal()

  })
  await part('bolge', async () => {
  if (worldGuard) {
    run('op Buz')
    await sleep(500)
    for (const m of [`//pos1 50,${F - 3},10`, `//pos2 58,${F + 10},30`]) { b.chat(m); await sleep(700) }
    y = mark(b)
    b.chat('/rg define guvenli')
    await sleep(1200)
    b.chat('/rg flag guvenli pvp deny')
    await said(b, /pvp/i, y)
    console.log('    ' + since(b, y).join(' | '))
    run('deop Buz')
    await tp(c, 47.5, F, 20.5)
    await tp(a, 46.2, F, 20.5)
    const walk = async (who, ms) => { await who.look(-Math.PI / 2, 0, true); who.setControlState('forward', true); await sleep(ms); who.clearControlStates(); await sleep(600) }
    await hit(a, c)
    x = mark(c)
    await walk(c, 2500)
    ok(c.entity.position.x < 50.2, `savasta guvenli bolgeye giremedi: x=${c.entity.position.x.toFixed(2)}`)
    await said(c, /güvenli bölgeye giremezsin/, x)
    run('savas bitir hepsi')
    await sleep(500)
    await walk(c, 2500)
    ok(c.entity.position.x > 50.5, `savas bitince girdi: x=${c.entity.position.x.toFixed(2)}`)
    await tp(a, 53, F, 20.5); await tp(c, 54.2, F, 20.5)
    await hit(a, c)
    ok(await fighting() === '', 'pvp kapali bolgede vurus savasa sokmuyor')
  }

  })
  // Olunce esyalarin dagilmasi: hicbiri kaybolmaz, duvari gecmez, kenardan dusmez
  const things = ['diamond', 'emerald', 'gold_ingot', 'iron_ingot', 'coal', 'stick', 'bone', 'string', 'feather', 'flint']
  const lying = async () => {
    if (software === 'folia') return Object.values(b.entities).filter(e => e.name === 'item').map(e => [e.position.x, e.position.y, e.position.z])
    const from = server.lines.length
    run('execute as @e[type=minecraft:item] run data get entity @s Pos')
    await sleep(700)
    return server.lines.slice(from).map(l => l.match(/entity data: \[(-?[\d.E-]+)d, (-?[\d.E-]+)d, (-?[\d.E-]+)d\]/)).filter(m => m).map(m => m.slice(1).map(Number))
  }
  const fall = async (name, build, x0, y0, z0, check, die) => part('esya, ' + name, async () => {
    for (const n of ['Ates', 'Buz']) run(`tp ${n} 45.5 ${F} 32.5`)
    run('kill @e[type=minecraft:item]')
    run('clear Cam')
    for (const t of things) run('give Cam ' + t + ' 3')
    build.forEach(run)
    await tp(c, x0, y0, z0)
    await until('esyalar', () => things.every(t => has(c, t)))
    await sleep(800)
    if (die) await die()
    else run('kill Cam')
    await sleep(3500)
    const all = await lying()
    const at = all.map(q => q.map(k => k.toFixed(1)).join('/')).join(' ')
    // Ust uste dusen farkli esyalar birlesmez: sayi hep ayni kalmali
    ok(all.length === things.length && all.every(q => check(...q)), `esyalar, ${name}: ${all.length}/${things.length} (${at})`)
    run('kill @e[type=minecraft:item]')
  })
  const near = (x0, z0, r) => (q, w, e) => Math.hypot(q - x0, e - z0) <= r
  await fall('acik alan', [], 44.5, F, 20.5, (q, w, e) => near(44.5, 20.5, 2.2)(q, w, e) && Math.abs(w - F) < 0.3)
  await fall('duvar kosesi', [`fill 46 ${F} 17 46 ${F + 3} 23 stone`, `fill 40 ${F} 22 46 ${F + 3} 22 stone`], 45.69, F, 21.69, (q, w, e) => q < 46 && e < 22 && near(45.69, 21.69, 2.2)(q, w, e))
  await fall('yuksek platformun kenari', [`fill 40 ${F} 17 46 ${F + 3} 23 air`, `fill 43 ${F + 20} 19 45 ${F + 20} 21 stone`], 45.9, F + 21, 20.5, (q, w, e) => w > F + 20.9)
  await fall('duvarin icinde', [`fill 43 ${F + 20} 19 45 ${F + 20} 21 air`], 44.5, F, 20.5, (q, w, e) => near(44.5, 20.5, 4)(q, w, e) && w >= F - 0.1 && !(Math.floor(q) === 44 && Math.floor(e) === 20 && w < F + 1.9), async () => {
    run(`fill 44 ${F} 20 44 ${F + 1} 20 stone`)
    await sleep(150)
    run('kill Cam')
  })
  await fall('bosluga dusen', [`fill 44 ${F} 20 44 ${F + 1} 20 air`, `fill 44 ${F - 4} 19 47 ${F - 1} 21 air`], 42.5, F, 20.5, (q, w, e) => w > F - 0.3 && near(43, 20.5, 3.5)(q, w, e), async () => {
    await c.look(-Math.PI / 2, 0, true)
    c.setControlState('forward', true)
    await until('dustu', () => c.entity.position.y < F - 3 || c.health <= 0, 8000).catch(e => { throw new Error(e.message + ' ' + c.entity.position + ' onunde ' + (c.blockAt(new Vec3(44, F - 1, 20)) || {}).name) })
    c.clearControlStates()
    await until('oldu', () => c.health <= 0 || c.entity.position.y > F - 1, 15000).catch(() => {})
  })
  run(`fill 44 ${F - 4} 19 47 ${F - 1} 21 stone`)
  await sleep(500)
  await part('isinlanma yarisi', async () => {
    // Hile yakalanirken baskasi isinlarsa eski yere geri cekilmemeli
    let lost = 0
    for (let i = 0; i < 10; i++) {
      await tp(a, 40.5, F, 20.5).catch(() => {})
      const q = a.entity.position
      for (let k = 1; k <= 3; k++) a._client.write('position', { x: q.x + 1.3 * k, y: q.y, z: q.z, onGround: true, flags: { onGround: true, hasHorizontalCollision: false } })
      if (i % 2) await sleep(25 * (i % 3))
      run(`tp Ates 40.5 ${F} 30.5`)
      await sleep(1300)
      if (Math.abs(a.entity.position.z - 30.5) > 2) lost++
    }
    const f = await server.flags('Ates')
    ok(lost === 0, `hile aninda isinlanan yeni yerinde kaldi (geri donen: ${lost}/10, ${JSON.stringify(f)})`)
    run('roseac sifirla Ates')
  })
  await part('kapatma', async () => {
  await place()
  await hit(a, c)
  await set(['aktif', 'false'])
  x = mark(a)
  await hit(a, c)
  ok(silent(a, /Savaşa girdin/, x), 'kapatinca savas yok')
  await server.ask('savas liste', /Savaş sistemi kapalı/)
  await set(['aktif', 'true'])
  })
  for (const n in all) all[n].end()
  const unbound = server.lines.filter(l => /eklentisine bağlanamadı/.test(l))
  ok(!unbound.length, 'baglantilar kuruldu' + unbound.join('\n'))
  if (target.username) run('op ' + target.username)
  await sleep(1500)
}

async function vanishTests ({ server, run, connect, target, tp, F, discord }) {
  console.log('== Vanish')
  const { listen, mark, said, silent, since } = listener()
  const viewer = { id: '1002', name: 'bakici', roles: [D.VIEW_ROLE] }
  const admin = { id: '1001', name: 'gulyetkili', shown: 'Gül Yetkili', roles: [D.ADMIN_ROLE] }
  const flying = b => (b.flags & 2) > 0, may = b => (b.flags & 4) > 0
  const seesName = (b, n) => !!b.players[n]
  const seesBody = (b, n) => Object.values(b.entities).some(e => e.username === n)
  const ping = () => require('minecraft-protocol').ping({ host: '127.0.0.1', port: 25565, version })
  run('op Hedef')
  listen(target)
  const civil = listen(await connect('Sivil', 25565))
  let ghost = listen(await connect('Gozcu', 25565))
  await sleep(1500)
  run('op Gozcu')
  await tp(target, 10.5, F, 25.5)
  await tp(civil, 12.5, F, 25.5)
  await tp(ghost, 8.5, F, 25.5)
  await until('herkes birbirini goruyor', () => seesBody(civil, 'Gozcu') && seesName(civil, 'Gozcu'))
  const crowdBefore = (await ping()).players.online

  let at = mark(ghost), other = mark(target), plain = mark(civil)
  ghost.chat('/v')
  await said(ghost, /Vanish açıldı/, at)
  await until('listeden ve dunyadan silinme', () => !seesName(civil, 'Gozcu') && !seesBody(civil, 'Gozcu'))
  await until('ucus', () => flying(ghost) && may(ghost))
  await said(target, /Gozcu vanish'e geçti/, other)
  ok(seesName(target, 'Gozcu') && seesBody(target, 'Gozcu'), 'gizlenince yetkisiz goremiyor, yetkili goruyor, ucus acildi')
  const now = await ping()
  ok(now.players.online === crowdBefore - 1 && !JSON.stringify(now.players.sample || []).includes('Gozcu'), `sunucu listesinde sayilmiyor (${crowdBefore} -> ${now.players.online}, ${JSON.stringify((now.players.sample || []).map(x => x.name))})`)

  // Yazisma
  civil.chat('/msg Yokboyle selam')
  await sleep(1200)
  const missing = since(civil, plain).join('|')
  plain = mark(civil)
  at = mark(ghost)
  civil.chat('/msg Gozcu selam')
  civil.chat('/minecraft:tell gozcu selam')
  await sleep(1500)
  const lines = since(civil, plain)
  ok(silent(ghost, /selam/, at) && lines.length > 0 && lines.every(l => missing.includes(l) || !/gozcu/i.test(l)) && silent(civil, /You whisper|fısıldadın/i, plain), 'gizliye yazan, olmayan oyuncuyla ayni cevabi aldi: ' + lines.join('|').slice(0, 120))
  plain = mark(civil)
  civil.chat('/rapor Gozcu hile')
  await said(civil, /Gozcu çevrimiçi değil/, plain)
  const guess = await Promise.race([civil.tabComplete('/rapor G').catch(() => []), sleep(3000).then(() => [])])
  ok(!JSON.stringify(guess).includes('Gozcu'), 'rapor ve ad tamamlama ele vermiyor')
  plain = mark(civil)
  ghost.chat('/msg Sivil merhaba sivil')
  await said(civil, /merhaba sivil/, plain)
  at = mark(ghost)
  civil.chat('/r duydum seni')
  await said(civil, /Cevap verebileceğin kimse yok/, plain)
  ok(silent(ghost, /duydum seni/, at), 'cevap da atamiyor')
  target.chat('/msg Gozcu yetkiliden')
  await said(ghost, /yetkiliden/, at)
  ok(true, 'yetkili yazabiliyor')
  plain = mark(civil)
  at = mark(ghost)
  ghost.chat('dalginlikla yazdim')
  await said(ghost, /mesajın gönderilmedi/, at)
  ghost.chat('!bilerek yazdim')
  await said(civil, /bilerek yazdim/, plain)
  ok(silent(civil, /dalginlikla|!bilerek/, plain), 'sohbete yanlislikla yazilmiyor, isaretle yaziliyor')

  // Esya ve hasar
  run('clear Gozcu')
  await tp(ghost, 8.5, F, 25.5)
  run(`summon item 8.5 ${F} 25.5 {Item:{id:"minecraft:diamond",${atLeast(20, 5) ? 'count' : 'Count'}:1${atLeast(20, 5) ? '' : 'b'}},PickupDelay:0}`)
  await sleep(2500)
  const has = (b, n) => b.inventory.items().some(i => i.name === n)
  ok(!has(ghost, 'diamond'), 'yerden esya almiyor')
  run('give Gozcu emerald 3')
  await until('verilen esya', () => has(ghost, 'emerald'))
  await sleep(1000)
  const emeralds = () => ghost.inventory.items().filter(i => i.name === 'emerald').reduce((n, i) => n + i.count, 0)
  ok(emeralds() === 3 && silent(ghost, /eşya atamazsın/), '/give tam sayida veriyor, bosuna uyarmiyor: ' + emeralds())
  at = mark(ghost)
  // Bot kutuphanesinin envanter tiki eski surumlerde arada bir kaybolur
  for (let i = 0; i < 4 && silent(ghost, /eşya atamazsın/, at); i++) {
    const stone = ghost.inventory.items().find(i => i.name === 'emerald')
    if (stone) await Promise.race([ghost.tossStack(stone).catch(() => {}), sleep(2000)])
    await sleep(700)
  }
  await said(ghost, /eşya atamazsın/, at)
  await sleep(500)
  ok(!Object.values(civil.entities).some(e => e.name === 'item' && e.getDroppedItem && (e.getDroppedItem() || {}).name === 'emerald'), 'esya atamiyor')
  run('kill @e[type=item]')
  await tp(ghost, 11.5, F, 25.5)
  at = mark(ghost)
  const health = civil.health
  ghost.attack(civil.entity ? Object.values(ghost.entities).find(e => e.username === 'Sivil') : null)
  await said(ghost, /oyuncuya vuramazsın/, at)
  ok(civil.health === health, 'gizliyken vuramiyor')

  // Sandik
  run(`setblock 9 ${F} 23 chest`)
  run(atLeast(17) ? `item replace block 9 ${F} 23 container.0 with diamond 5` : `replaceitem block 9 ${F} 23 container.0 diamond 5`)
  await tp(ghost, 9.5, F, 25.5)
  let lids = 0
  civil._client.on('block_action', () => lids++)
  const opened = once(ghost, 'windowOpen')
  await ghost.activateBlock(ghost.blockAt(new Vec3(9, F, 23))).catch(() => {})
  const w = await Promise.race([opened, sleep(6000).then(() => null)])
  await sleep(500)
  // Folia konsoldan /item ile sandiga esya koydurmuyor
  ok(w && /Sessiz bakış/.test(JSON.stringify(w[0].title)) && (software === 'folia' || (w[0].slots[0] && w[0].slots[0].count === 5)), 'sandigin icini goruyor')
  await Promise.race([ghost.clickWindow(0, 0, 1).catch(() => {}), sleep(1500)])
  await sleep(500)
  if (ghost.currentWindow) ghost.closeWindow(ghost.currentWindow)
  await sleep(500)
  ok(lids === 0 && !has(ghost, 'diamond'), 'kapak oynamadi, kopyadan esya alinamadi')
  run(`setblock 9 ${F} 23 air`)

  // Blok koyma, kirma ve iz birakan diger isler
  const block = (x, y, z) => (civil.blockAt(new Vec3(x, y, z)) || {}).name
  const race = (p, ms = 2500) => Promise.race([Promise.resolve(p).catch(() => {}), sleep(ms)])
  const hold = async item => {
    run('clear Gozcu')
    await sleep(400)
    if (!item) return
    run('give Gozcu ' + item + ' 2')
    await until(item, () => has(ghost, item))
    await race(ghost.equip(ghost.inventory.items().find(i => i.name === item), 'hand'))
  }
  /** Bir parca bozulursa digerleri yine denensin. */
  const part = async (name, fn) => { try { await fn() } catch (x) { ok(false, `Vanish, ${name}: ${x.message}`) } }
  await part('kirma', async () => {
    run(`setblock 9 ${F} 23 dirt`)
    await tp(ghost, 9.5, F, 25.5)
    await until('kirilacak blok', () => block(9, F, 23) === 'dirt')
    at = mark(ghost)
    await race(ghost.dig(ghost.blockAt(new Vec3(9, F, 23)), true), 4000)
    await said(ghost, /blok koyamaz, kıramazsın/, at)
    await sleep(800)
    if (block(9, F, 23) === 'dirt' && ghost.blockAt(new Vec3(9, F, 23)).name !== 'dirt') {
      // Kutuphane blogu sunucunun cevabindan sonra kendisi siliyor; oyuncuya yeniden gonderilir
      run(`setblock 9 ${F} 23 stone`)
      run(`setblock 9 ${F} 23 dirt`)
      await sleep(800)
    }
    ok(block(9, F, 23) === 'dirt' && ghost.blockAt(new Vec3(9, F, 23)).name === 'dirt', 'blok kiramiyor: ' + block(9, F, 23) + ', kendi ekraninda ' + ghost.blockAt(new Vec3(9, F, 23)).name)
    run('gamemode creative Gozcu')
    await sleep(800)
    await race(ghost.dig(ghost.blockAt(new Vec3(9, F, 23)), true), 1500)
    await sleep(600)
    ok(block(9, F, 23) === 'dirt', 'yaratici modda da kiramiyor')
    run('gamemode survival Gozcu')
    await until('mod degisince ucus surmeli', () => flying(ghost) && may(ghost))
  })
  await part('koyma', async () => {
    await sleep(3200)
    await tp(ghost, 9.5, F, 25.5)
    await hold('stone')
    at = mark(ghost)
    await race(ghost.placeBlock(ghost.blockAt(new Vec3(9, F, 23)), new Vec3(0, 1, 0)))
    await said(ghost, /blok koyamaz, kıramazsın/, at)
    await sleep(500)
    ok(block(9, F + 1, 23) === 'air' && ghost.inventory.items().find(i => i.name === 'stone').count === 2, 'blok koyamiyor, eli eksilmiyor')
  })
  await part('kova', async () => {
    await hold('water_bucket')
    await ghost.lookAt(new Vec3(9.5, F + 1, 23.5), true)
    await race(ghost.activateBlock(ghost.blockAt(new Vec3(9, F, 23)), new Vec3(0, 1, 0)))
    ghost.activateItem()
    await sleep(1000)
    ok(block(9, F + 1, 23) === 'air' && has(ghost, 'water_bucket'), 'kovayi bosaltamiyor')
  })
  await part('firlatma', async () => {
    await hold('snowball')
    await ghost.lookAt(new Vec3(12.5, F + 3, 25.5), true)
    at = mark(ghost)
    ghost.activateItem()
    await said(ghost, /fırlatamazsın/, at)
    ok(!Object.values(civil.entities).some(e => e.name === 'snowball'), 'bir sey firlatamiyor')
  })
  await part('kol', async () => {
    await hold(null)
    run(`setblock 9 ${F} 23 lever[face=floor]`)
    await tp(ghost, 9.5, F, 25.5)
    const on = () => civil.blockAt(new Vec3(9, F, 23)).getProperties().powered
    await until('kol', () => block(9, F, 23) === 'lever')
    const before = String(on())
    at = mark(ghost)
    await race(ghost.activateBlock(ghost.blockAt(new Vec3(9, F, 23))))
    await said(ghost, /bunu kullanamazsın/, at)
    await sleep(500)
    ok(String(on()) === before, 'kolu yanlislikla cekemiyor')
    ghost.setControlState('sneak', true)
    if (atLeast(21, 2) && !atLeast(21, 6)) ghost._client.write('entity_action', { entityId: ghost.entity.id, actionId: 0, jumpBoost: 0 })
    await sleep(500)
    await race(ghost.activateBlock(ghost.blockAt(new Vec3(9, F, 23))))
    if (atLeast(21, 2) && !atLeast(21, 6)) ghost._client.write('entity_action', { entityId: ghost.entity.id, actionId: 1, jumpBoost: 0 })
    await until('egilerek kol', () => String(on()) !== before)
    ghost.setControlState('sneak', false)
    ok(true, 'egilerek, eli bosken kol calisiyor')
  })
  await part('masa', async () => {
    run(`setblock 9 ${F} 23 crafting_table`)
    await sleep(600)
    const table = once(ghost, 'windowOpen')
    await race(ghost.activateBlock(ghost.blockAt(new Vec3(9, F, 23))))
    ok(await Promise.race([table, sleep(4000).then(() => null)]), 'calisma masasi aciliyor')
  })
  if (ghost.currentWindow) ghost.closeWindow(ghost.currentWindow)
  await part('ayar menusu', async () => {
    const file = path.join(dir, 'plugins', 'RoseAC', 'vanish.yml')
    const saved = key => (fs.readFileSync(file, 'utf8').match(new RegExp('^' + key + ': (.*)$', 'm')) || [])[1]
    const comments = () => fs.readFileSync(file, 'utf8').split('\n').filter(l => l.startsWith('#')).length
    const notes = comments()
    const menu = async () => {
      const w = once(ghost, 'windowOpen')
      ghost.chat('/v ayar')
      const r = await Promise.race([w, sleep(6000).then(() => null)])
      if (!r) throw new Error('menu acilmadi')
      await sleep(700)
      return r[0]
    }
    const name = i => JSON.stringify(ghost.currentWindow.slots[i])
    const press = async (i, shift = 0) => { await race(ghost.clickWindow(i, 0, shift), 1200); await sleep(700) }
    run(`setblock 9 ${F} 23 dirt`)
    await tp(ghost, 9.5, F, 25.5)
    await menu()
    ok(/YASAK/.test(name(10)) && /Blok koyma/.test(name(10)) && ghost.currentWindow.slots[19].name === 'red_dye', 'menu: blok yasak gorunuyor')
    other = mark(target)
    await press(10)
    ok(/SERBEST/.test(name(10)) && ghost.currentWindow.slots[19].name === 'lime_dye' && saved('blok') === 'true', 'tikla blok serbest, dosyaya yazildi')
    await said(target, /Gozcu, vanish ayarı: Blok koyma ve kırma SERBEST/, other)
    ghost.closeWindow(ghost.currentWindow)
    await sleep(500)
    await race(ghost.dig(ghost.blockAt(new Vec3(9, F, 23)), true), 6000)
    await until('serbestken kirma', () => block(9, F, 23) === 'air')
    ok(true, 'serbest birakinca kirabiliyor')
    run(`setblock 9 ${F} 23 dirt`)
    await menu()
    await press(10)
    await press(29)
    ok(saved('blok') === 'false' && saved('sohbet-isareti') === '""', 'blok yeniden yasak, sohbet serbest')
    await press(30)
    await until('ucus hemen kapaniyor', () => !flying(ghost) && !may(ghost))
    await press(30)
    await until('ucus hemen aciliyor', () => flying(ghost) && may(ghost))
    await press(48)
    ok(saved('firlat') === 'false', 'hepsini serbest birak: tek tik yetmiyor')
    await press(48, 1)
    ok(['blok', 'etkilesim', 'firlat', 'oyuncuya-vur', 'canliya-vur', 'esya-al', 'esya-at', 'hasar-al'].every(k => saved(k) === 'true'), 'hepsi serbest')
    await press(47)
    ok(['blok', 'etkilesim', 'firlat', 'oyuncuya-vur', 'canliya-vur', 'esya-al', 'esya-at', 'hasar-al'].every(k => saved(k) === 'false') && saved('sohbet-isareti') === '"!"' && comments() === notes, 'hepsi yasak, aciklamalar duruyor')
    ghost.closeWindow(ghost.currentWindow)
    await sleep(3200)
    // Bes kez: sunucunun kendi blogu sorulur, istemcilerin ekrani o an eksik olabilir
    for (let n = 1; n <= 5; n++) {
      at = mark(ghost)
      await tp(ghost, 9.5, F, 25.5)
      const seen = () => `sivil ${block(9, F, 23)}, kendi ${(ghost.blockAt(new Vec3(9, F, 23)) || {}).name}`
      const before = seen()
      await race(ghost.dig(ghost.blockAt(new Vec3(9, F, 23)), true), 4000)
      if (n === 1) await said(ghost, /blok koyamaz, kıramazsın/, at)
      const answer = server.lines.length
      // Toprak cimene donebilir; Folia'da /execute yok
      run(`execute unless block 9 ${F} 23 air`)
      await sleep(700)
      const real = software === 'folia' ? block(9, F, 23) === 'dirt' : server.lines.slice(answer).some(l => /Test passed/.test(l))
      ok(real, `yeniden yasaklaninca kiramiyor (${n}/5)` + (real && /sivil dirt, kendi dirt/.test(seen()) ? '' : `: once ${before}; sonra ${seen()}; sunucuda ${real ? 'toprak duruyor' : 'toprak yok'}`))
    }
    plain = mark(civil)
    civil.chat('/v ayar')
    await said(civil, /iznin yok|Unknown|permission/i, plain)
  })
  run(`setblock 9 ${F} 23 air`)

  // Cikip girme
  plain = mark(civil)
  const news = discord ? discord.messages.length : 0
  ghost.end()
  await sleep(2500)
  const fresh = listen(await connect('YeniGelen', 25565))
  ghost = listen(await connect('Gozcu', 25565))
  await said(ghost, /Gizli girdin/, 0)
  await sleep(1500)
  ok(silent(civil, /Gozcu/, plain) && !(discord ? discord.messages : []).slice(news).some(m => m.channel === D.CHAT && /Gozcu/.test(JSON.stringify(m.body))), 'cikis ve giris kimseye gorunmedi: ' + since(civil, plain).join('|').slice(0, 100))
  ok(![civil, fresh].some(b => seesName(b, 'Gozcu') || seesBody(b, 'Gozcu')) && seesName(target, 'Gozcu') && flying(ghost), 'yeniden girince de gizli ve ucuyor')
  if (discord) ok(/Gozcu/.test((await discord.command(viewer, 'vanish liste')).text) && !/Gozcu/.test((await discord.command(viewer, 'sunucu')).text), 'Discord: /vanish liste goruyor, /sunucu soylemiyor')
  if (discord) ok(/Yetkin yok/.test((await discord.command(viewer, 'vanish kapat', { oyuncu: 'Gozcu' })).text), 'Discord: izleyici degistiremiyor')

  // Yetkisi sonradan verilen ve alinan
  run('op Sivil')
  await until('yetki verilince gormesi', () => seesName(civil, 'Gozcu'), 8000)
  run('deop Sivil')
  await until('yetki alininca kaybolmasi', () => !seesName(civil, 'Gozcu'), 8000)
  ok(true, 'yetki degisince gorunurluk de degisti')

  // Havada cikis: ucus kapanir, dusme hasari yok
  run('effect clear Gozcu')
  await tp(ghost, 8.5, F + 60, 25.5)
  at = mark(ghost)
  ghost.chat('/vanish')
  await said(ghost, /Vanish kapandı/, at)
  await until('ucusun kapanmasi', () => !flying(ghost) && !may(ghost))
  await until('herkese gorunme', () => seesName(civil, 'Gozcu'))
  await until('yere inme', () => ghost.entity.onGround && ghost.entity.position.y < F + 1, 12000)
  await sleep(1000)
  ok(ghost.health === 20 && !ghost.gone, 'cikinca ucus kapandi, duserken hasar almadi (can ' + ghost.health + ')')
  await until('yakina gelince gorunme', () => seesBody(civil, 'Gozcu'))
  await tp(ghost, 8.5, F, 25.5)
  run(`setblock 9 ${F} 23 dirt`)
  await sleep(600)
  await race(ghost.dig(ghost.blockAt(new Vec3(9, F, 23)), true), 5000)
  await until('gorunurken blok kirma', () => block(9, F, 23) === 'air')
  ok(true, 'vanish kapaninca blok kirabiliyor')
  // Kutuphane 1.20.4 - 1.21.1'de yaratici moddan cikisi goremeyip blogu aninda kiriyor (sure=0.0): hakli isaret
  { const f = await server.flags('Gozcu'); if (server.lines.filter(l => /Gozcu -> FastBreak/.test(l)).every(l => /sure=0\.0\//.test(l))) delete f['FastBreak A']; ok(Object.keys(f).length === 0, 'vanish anticheat isareti uretmedi ' + JSON.stringify(f) + server.lines.filter(l => /Gozcu ->/.test(l)).slice(-4).join('\n')) }
  await sleep(2500)
  run(`tp Gozcu 8.5 ${F + 8} 25.5`)
  await until('normal dusus', () => ghost.health < 20, 8000)
  ok(true, 'koruma yere inince bitti, normal oyuncu gibi hasar aliyor')

  // Baskasi, liste, yetkisiz
  if (discord) ok(/Gozcu gizlendi/.test((await discord.command(admin, 'vanish ac', { oyuncu: 'Gozcu' })).text), 'Discord ile gizlendi')
  else await server.ask('v Gozcu', /Gozcu gizlendi/)
  other = mark(target)
  target.chat('/v liste')
  await said(target, /Vanish'te 1: Gozcu/, other)
  target.chat('/v Gozcu')
  await said(target, /Gozcu artık görünüyor/, other)
  target.chat('/v Sivil')
  await said(target, /Sivil için roseac.vanish izni yok/, other)
  plain = mark(civil)
  civil.chat('/v')
  await said(civil, /iznin yok|Unknown|permission/i, plain)
  ok(seesName(target, 'Sivil') && seesName(fresh, 'Sivil'), 'yetkisiz gizlenemiyor')
  run('deop Gozcu')
  run('deop Hedef')
  for (const b of [civil, fresh, ghost]) b.end()
  await sleep(1000)
}

async function banTests ({ server, run, connect, target, configFile, hooks, discord }) {
  console.log('== Ban sistemi (' + database + ')')
  const { listen, mark, said } = listener()
  const admin = { id: '1001', name: 'gulyetkili', shown: 'Gül Yetkili', roles: [D.ADMIN_ROLE] }
  const viewer = { id: '1002', name: 'bakici', roles: [D.VIEW_ROLE] }
  const posts = (r, from = 0) => hooks.slice(from).filter(([u, b]) => u === '/ban' && r.test(b))
  const refused = async (name, r, host) => {
    let x = await connect(name, 25565, version, host).then(() => null, x => x)
    await sleep(300)
    if (x && !connect.last.wasKicked) {
      // Bot kutuphanesi bazen kapanan baglantidaki son paketi okumadan birakir
      x = await connect(name, 25565, version, host).then(() => null, x => x)
      await sleep(300)
    }
    const screen = connect.last.wasKicked || ''
    return ok(x && r.test(screen), `${name} giremedi: ${screen.replace(/\s+/g, ' ').slice(0, 160)}`)
  }
  const configure = async f => {
    const all = fs.readFileSync(configFile, 'utf8'), at = all.search(/^ {2}ban:$/m)
    fs.writeFileSync(configFile, all.slice(0, at) + f(all.slice(at)))
    await server.ask('roseac yenile', /Ayarlar yenilendi/)
  }
  run('op Hedef')
  listen(target)
  await sleep(500)
  // Haberler bildirimi acik yetkiliye gider
  const alerts = async on => {
    for (let i = 0; i < 2; i++) {
      const at = mark(target)
      target.chat('/roseac bildirim')
      if (on === /açıldı/.test(await said(target, /Bildirimler (açıldı|kapandı)/, at))) return
    }
  }
  await alerts(true)
  let rule = null
  /** Kural oyunda ve yasaksiz. */
  const ready = async () => {
    if (banOf('Kural')) { run('unban Kural'); await until('Kural icin af', () => !banOf('Kural')) }
    if (!rule || rule.gone) { rule = listen(await connect('Kural', 25565)); await sleep(1000) }
    return rule
  }
  /** Bir parca bozulursa digerleri yine denensin. */
  const part = async (name, fn) => { try { await fn() } catch (x) { ok(false, `Ban, ${name}: ${x.stack || x.message}`) } }
  await configure(t => t.replace('    webhook: ""', '    webhook: "http://127.0.0.1:8199/ban"').replace('    etiket: ""', '    etiket: "@here"'))
  ok(/^ {2}# Banlar ve aflar/m.test(fs.readFileSync(configFile, 'utf8')), 'eski config.yml ban bolumunu aciklamasiyla aldi')

  await part('sunucunun eski listesi', async () => {
    ok((banOf('EskiBanli') || {}).reason === 'eski listeden', 'sunucunun ban listesi iceri alindi')
    await refused('EskiBanli', /eski listeden/)
    await server.ask('unban EskiBanli', /EskiBanli adlı oyuncunun yasağı kaldırıldı/)
    await sleep(1500)
    ok(!banOf('EskiBanli') && !/EskiBanli/.test(fs.readFileSync(path.join(dir, 'banned-players.json'), 'utf8')), 'af iki listeyi de temizledi')
  })

  await part('oyundan ban', async () => {
    await ready()
    let at = mark(target)
    const from = hooks.length
    target.chat('/ban Kural 7x Hile')
    await said(target, /Süre anlaşılamadı: 7x/, at)
    target.chat('/ban Kural 1h Küfür etti')
    await until('oyundan atilma', () => rule.gone)
    await sleep(1200)
    const row = banOf('Kural') || {}
    ok(row.reason === 'Küfür etti' && row.who === 'Hedef' && row.source === 'Oyun' && Number(row.until) - Number(row.time) === 3600000, 'veritabanina yazildi: ' + JSON.stringify(row))
    ok(!rule.wasKicked || (/Küfür etti/.test(rule.wasKicked) && /1 saat/.test(rule.wasKicked) && rule.wasKicked.includes('#' + row.id)), 'ban ekrani: ' + String(rule.wasKicked).replace(/\s+/g, ' ').slice(0, 200))
    await until('ban webhook', () => posts(/Kural yasaklandı/, from).length === 1)
    const sent = posts(/Kural yasaklandı/, from)[0][1]
    ok(/Küfür etti/.test(sent) && /1 saat/.test(sent) && /Hedef/.test(sent) && /@here/.test(sent) && sent.includes('#' + row.id) && !hooks.slice(from).some(([u, b]) => u === '/ceza' && /Kural/.test(b)), 'ban kendi webhook\'una dustu, numarasiyla')
    at = mark(target)
    await refused('Kural', /Küfür etti[\s\S]*Kalan/)
    await said(target, /Yasaklı Kural girmeye çalıştı/, at)
    await refused('KURAL', /Küfür etti/)
    target.chat('/bansorgu Kural')
    await until('dosya menusu', () => target.currentWindow && /Dosya: Kural/.test(JSON.stringify(target.currentWindow.title)) && target.currentWindow.slots.slice(9, 18).some(i => i && /red_dye/.test(i.name)))
    target.closeWindow(target.currentWindow)
  })

  await part('menu', async () => {
    if (!banOf('Kural')) { run('ban Kural 1h Küfür etti'); await until('ban', () => banOf('Kural')) }
    const opened = once(target, 'windowOpen')
    target.chat('/banlar')
    const w = await Promise.race([opened, sleep(8000).then(() => null)])
    await sleep(600)
    const head = w && w[0].slots.find(i => i && /Kural/.test(JSON.stringify(i)))
    ok(head && /Yasaklılar: \d/.test(JSON.stringify(w[0].title)) && head.name === 'player_head' && /Küfür etti/.test(JSON.stringify(head)), '/banlar menusu')
    const from = hooks.length
    await Promise.race([target.clickWindow(head.slot, 0, 1).catch(() => {}), sleep(1500)])
    await until('menuden af', () => !banOf('Kural'))
    await until('af webhook', () => posts(/Kural affedildi/, from).length === 1)
    const sent = posts(/Kural affedildi/, from)[0][1]
    ok(/Affeden[\s\S]*Hedef[\s\S]*Küfür etti/.test(sent) && !/@here/.test(sent), 'Shift + tikla affetti, webhook\'a etiketsiz dustu')
    if (target.currentWindow) target.closeWindow(target.currentWindow)
    await ready()
    ok(!rule.gone, 'affedilen girebiliyor')
  })

  await part('sureli', async () => {
    await ready()
    const from = hooks.length
    run('ban Kural 8s Kısa ceza')
    await until('konsoldan ban', () => rule.gone && banOf('Kural'))
    await refused('Kural', /Kısa ceza/)
    await until('sure dolunca haber', () => posts(/Kural: yasağının süresi doldu/, from).length === 1, 20000)
    await ready()
    ok(!rule.gone, 'suresi dolan girebiliyor, haberi webhook\'a dustu')
  })

  await part('hic girmemis', async () => {
    const at = mark(target)
    target.chat('/ban Hayalet 2d deneme sebebi')
    await said(target, /Hayalet yasaklandı: 2 gün/, at)
    // Spigot ve 1.16.1 Paper oyuncu kaydini bekletmeden sorduramiyor
    if (software !== 'spigot' && version !== '1.16.1') await said(target, /hiç girmemiş/, at)
    await refused('Hayalet', /deneme sebebi/)
    await until('kimligi ogrenildi', () => (banOf('Hayalet') || {}).uuid === offlineId('Hayalet'))
    const no = banOf('Hayalet').id
    target.chat('/unban #' + no + ' yanlislikla')
    await until('numarayla af', () => !banOf('Hayalet'))
    ok(banRows(`SELECT kaldirma_sebebi AS why FROM roseac_yasak WHERE id=${no}`)[0].why === 'yanlislikla', 'numarayla affedildi, sebebi yazildi')
  })

  await part('yetkisiz ve yerel adres', async () => {
    await ready()
    let at = mark(rule)
    rule.chat('/ban Hedef')
    await said(rule, /iznin yok|Unknown|permission/i, at)
    ok(!banOf('Hedef'), 'yetkisiz ban atamiyor')
    at = mark(target)
    target.chat('/banip Kural 1h deneme')
    await said(target, /kendi ağından, yasaklanamaz/, at)
    ok(!rule.gone, 'sunucunun kendi adresi yasaklanamiyor')
  })

  await part('Discord', async () => {
    await ready()
    const from = hooks.length
    let r = await discord.command(viewer, 'yasak ver', { oyuncu: 'Kural', sebep: 'x' })
    ok(/Yetkin yok/.test(r.text), 'izleyici yasaklayamiyor')
    r = await discord.command(admin, 'yasak ver', { oyuncu: 'Kural', sure: '3d', sebep: 'Discord kararı' })
    await until('Discord ile ban', () => rule.gone && banOf('Kural'))
    ok(/3 gün/.test(r.text) && !r.hidden && banOf('Kural').source === 'Discord', '/yasak ver')
    await until('Discord bani da webhook\'a dustu', () => posts(/Kural yasaklandı/, from).length === 1)
    r = await discord.command(viewer, 'yasak liste')
    ok(/Yasaklılar: \d/.test(r.text) && /Kural/.test(r.text) && r.hidden, '/yasak liste')
    r = await discord.command(viewer, 'yasak bilgi', { oyuncu: 'Kural' })
    ok(/Discord kararı/.test(r.text) && /Küfür etti/.test(r.text) && /Süresi doldu/.test(r.text), '/yasak bilgi: simdiki ve eski yasaklari')
    r = await discord.complete(admin, 'yasak kaldir', 'oyuncu', 'kur')
    ok(r.data.choices.some(c => c.value === 'Kural'), 'yasakli adi tamamlaniyor')
    r = await discord.command(admin, 'yasak kaldir', { oyuncu: 'Kural', sebep: 'itirazı haklı' })
    // Kayit arka planda yazilir; yanit ondan once gelebilir
    await until('yasak kaydi kapandi', () => !banOf('Kural'), 5000)
    ok(/kaldırıldı/.test(r.text), '/yasak kaldir: ' + r.text)
    await until('sebepli af', () => posts(/Kural affedildi[\s\S]*itirazı haklı/, from).length === 1)
    r = await discord.command(viewer, 'sicil', { oyuncu: 'Kural' })
    ok(/af\*\* itirazı haklı/.test(r.text), 'af sicile islendi')
  })

  await part('ayri kanal', async () => {
    await configure(t => t.replace(/ {4}kanal: ""/, `    kanal: "${D.PUNISH}"`))
    await sleep(1500)
    const from = discord.messages.length
    run('ban Kural Kanal denemesi')
    const card = await until('kanal karti', () => discord.messages.slice(from).find(m => m.channel === D.PUNISH && /Kural yasaklandı/.test(JSON.stringify(m.body))))
    let r = await discord.press(viewer, D.FakeDiscord.button(card.body, 'Yasak geçmişi'))
    ok(/Kanal denemesi/.test(r.text), 'kart: Yasak geçmişi')
    r = await discord.press(admin, D.FakeDiscord.button(card.body, 'Affet'))
    ok(/kaldırıldı/.test(r.text) && !banOf('Kural'), 'kart: Affet')
    await configure(t => t.replace(`    kanal: "${D.PUNISH}"`, '    kanal: ""'))
  })

  await part('yan hesap ve IP', async () => {
    const real = '203.0.113.7'
    try { execFileSync('sudo', ['-n', 'ip', 'addr', 'add', real + '/32', 'dev', 'lo'], { stdio: 'ignore' }) } catch (x) {
      return console.log('    (bu makinede ek adres acilamadi, IP testleri atlandi)')
    }
    const one = await connect('Asil', 25565, version, real)
    await sleep(800)
    run('ban Asil Hile')
    await until('asil hesap', () => one.gone && (banOf('Asil') || {}).ip === real)
    let at = mark(target)
    const from = discord.messages.length
    const two = await connect('YanHesap', 25565, version, real)
    await said(target, /Yan hesap olabilir: YanHesap, yasaklı Asil/, at)
    await until('Discord haberi', () => discord.messages.slice(from).some(m => m.channel === D.ALERTS && /Yan hesap olabilir: YanHesap/.test(JSON.stringify(m.body))))
    ok(true, 'yan hesap haber verildi')
    const file = path.join(dir, 'plugins', 'RoseAC', 'yasak.yml')
    fs.writeFileSync(file, fs.readFileSync(file, 'utf8').replace(/^yan-hesap: uyar$/m, 'yan-hesap: engelle'))
    await server.ask('roseac yenile', /Ayarlar yenilendi/)
    await refused('YanHesap2', /yasaklı bir hesap var/, real)
    fs.writeFileSync(file, fs.readFileSync(file, 'utf8').replace(/^yan-hesap: engelle$/m, 'yan-hesap: uyar'))
    await server.ask('roseac yenile', /Ayarlar yenilendi/)
    await server.ask('unban Asil', /yasağı kaldırıldı/)
    const web = hooks.length
    at = mark(target)
    target.chat('/banip YanHesap 1h Toplu hesap')
    await until('IP ile atilma', () => two.gone)
    await refused('Baskasi', /internet adresi yasaklı[\s\S]*Toplu hesap/, real)
    await until('IP bani webhook', () => posts(/YanHesap[\s\S]*yasaklandı \(IP\)/, web).length === 1)
    ok(!hooks.slice(web).some(([, b]) => b.includes(real)), 'IP adresi Discord\'a acik yazilmadi')
    await server.ask('unban ' + real, /yasağı kaldırıldı/)
    const three = await connect('Baskasi', 25565, version, real)
    await sleep(800)
    ok(!three.gone, 'IP yasagi kalkinca girebiliyor')
    three.end()
  })
  await alerts(false)
  if (rule) rule.end()
  run('deop Hedef')
  await sleep(500)
}

async function controlTests ({ server, run, connect, target, tp, F, discord }) {
  console.log('== Rapor menusu ve hile kontrolu' + (hubThat ? ', HubThat ile' : ''))
  const home = path.join(dir, 'plugins', 'RoseAC')
  const file = path.join(home, 'kontrol.yml')
  fs.writeFileSync(file, fs.readFileSync(file, 'utf8').replace('cagri-suresi: 60s', 'cagri-suresi: 7s').replace('kod-suresi: 2m', 'kod-suresi: 12s').replace('bekleme: 3m', 'bekleme: 9s').replace('yetkili-bekleme: 5m', 'yetkili-bekleme: 25s').replace('duyuru: false', 'duyuru: true').replace('raporlu-giris: 3', 'raporlu-giris: 1'))
  await server.ask('roseac yenile', /Ayarlar yenilendi/)
  run('op Hedef')
  const heard = new Map()
  const listen = b => { const l = []; heard.set(b, l); b.on('messagestr', m => l.push(m)); b.titles = []; b.on('title', t => b.titles.push(typeof t === 'string' ? t : JSON.stringify(t))); return b }
  const mark = b => heard.get(b).length
  const said = (b, r, from = 0, ms) => until(b.username + ' <- ' + r, () => heard.get(b).slice(from).find(m => r.test(m)), ms)
  const silent = (b, r, from = 0) => !heard.get(b).slice(from).some(m => r.test(m))
  const near = (b, x, z, d = 1.5) => Math.hypot(b.entity.position.x - x, b.entity.position.z - z) < d
  const look = i => JSON.stringify(i || {})
  const open = async (b, c, title) => {
    const opened = once(b, 'windowOpen')
    b.chat(c)
    const w = await Promise.race([opened, sleep(8000).then(() => { throw new Error(c + ' menusu acilmadi') })])
    await sleep(500)
    ok(title.test(JSON.stringify(w[0].title)), 'menu: ' + c)
  }
  const click = async (b, slot, mode = 0, button = 0) => { await Promise.race([b.clickWindow(slot, button, mode).catch(() => {}), sleep(1000)]); await sleep(900) }
  const slot = (b, i) => look(b.currentWindow && b.currentWindow.slots[i])
  const banned = () => banOf('Supheli')
  const inReports = r => discord.messages.find(m => m.channel === D.REPORT && r.test(JSON.stringify(m.body)))
  listen(target)
  let suspect = listen(await connect('Supheli', 25565))
  const witness = listen(await connect('Sahit', 25565))
  await sleep(1500)

  // Alan kurma
  let at = mark(target)
  target.chat('/kontrol Supheli')
  await said(target, /Henüz kontrol alanı kurulmadı/, at)
  await tp(target, 50.5, F, -25.5)
  target.chat('/kontrolalani oyuncu')
  await said(target, /Şimdi yetkilinin duracağı/, at)
  await tp(target, 55.5, F, -25.5)
  target.chat('/kontrolalani yetkili')
  await said(target, /yetkilinin yeri ayarlandı/, at)
  await tp(target, 45.5, F, 25.5)
  target.chat(hubThat ? '/setspawn' : '/kontrolalani cikis')
  await said(target, hubThat ? /successfully set the spawn/ : /artık buraya gidilecek/, at)
  target.chat('/kontrolalani liste')
  await said(target, hubThat ? /Çıkış: HubThat, world 45/ : /Çıkış: world 45/, at)
  target.chat('/kontrolalani oda')
  await said(target, /Kontrol alanı kurma/, at)
  await tp(target, 10.5, F, 25.5)
  await tp(suspect, 5.5, F, 25.5)
  await tp(witness, 0.5, F, 25.5)
  ok(true, 'kontrol alani, yetkili yeri ve cikis kuruldu')

  // Raporlar: en cok raporlanan onde
  target.chat('/rapor Supheli killaura aciyor bence cok belli oluyor vurduklari hic kacmiyor izleyin')
  await said(target, /Raporun alındı/)
  witness.chat('/rapor supheli ucuyor')
  await sleep(300)
  witness.chat('/rapor Supheli ucuyor')
  await said(witness, /Raporun alındı|çevrimiçi değil/)
  await sleep(1200)
  suspect.chat('/rapor Sahit bana iftira atiyor')
  await said(suspect, /Raporun alındı/)
  await until('konsolda rapor', () => server.lines.some(l => /Rapor: Supheli -> Sahit: bana iftira atiyor \(toplam 1\)/.test(l)))
  const gone = await connect('Kacak', 25565)
  await sleep(800)
  gone.end()
  await sleep(5000)
  witness.chat('/rapor Kacak hile acip cikti')
  await said(witness, /Yetkililer Kacak için/)
  ok(true, 'az once cikan oyuncu da raporlaniyor')
  for (let i = 0, n = 0; i < 2; i++) {
    n = mark(target)
    target.chat('/roseac bildirim')
    await sleep(800)
    if (!silent(target, /Bildirimler açıldı/, n)) break
  }
  const returned = await connect('Kacak', 25565)
  await said(target, /Kacak oyuna girdi, 1 raporu var/)
  ok(true, 'raporlu oyuncu girince yetkiliye haber gidiyor')
  returned.end()
  await sleep(1000)
  await open(target, '/rapormenu', /Raporlar \(3\)/)
  ok(/player_head/.test(slot(target, 10)) && /Supheli/.test(slot(target, 10)), 'en cok raporlanan basta')
  ok(/Kacak/.test(slot(target, 11)) && /Sahit/.test(slot(target, 12)), 'esit olanlarda en yeni onde')
  await click(target, 4)
  ok(/Kacak/.test(slot(target, 10)) && /Sahit/.test(slot(target, 11)) && /Supheli/.test(slot(target, 12)), 'sira en yeniye cevrildi')
  await click(target, 4, 0, 1)
  ok(/Sahit/.test(slot(target, 10)) && /Supheli/.test(slot(target, 11)) && !/Kacak/.test(slot(target, 12)), 'sag tik: yalnizca cevrimiciler')
  await click(target, 4, 0, 1)
  await click(target, 10)
  ok(/spawner/.test(slot(target, 20)) && /çevrimdışı/.test(slot(target, 20)), 'cevrimdisi oyuncuda kontrol dugmesi kapali')
  await click(target, 20)
  ok(target.currentWindow, 'cevrimdisi oyuncu cekilemiyor')
  await click(target, 40)
  await click(target, 10)
  ok(/raporları/.test(JSON.stringify(target.currentWindow.title)) && /"paper"/.test(slot(target, 22)) && /ucuyor/.test(slot(target, 22)) && /killaura/.test(slot(target, 22)), 'ortada kagit, butun sebepler yaziyor')
  ok(/"spawner"/.test(slot(target, 20)) && /kontrole al/.test(slot(target, 20)), 'kagidin iki solunda spawner')

  // Kontrole cekme
  await click(target, 20)
  await until('oyuncu alanda', () => near(suspect, 50.5, -25.5))
  await until('yetkili yerinde', () => near(target, 55.5, -25.5))
  await said(suspect, /^HİLE KONTROLÜNE ALINDIN/)
  await said(suspect, /^1\. Geldiğini belirtmek/)
  ok(!heard.get(suspect).some(m => /^\[, |, , /.test(m)), 'cok satirli ileti satir satir geldi')
  await until('ekran yazisi', () => suspect.titles.some(t => /\/kontrol/.test(t) && /\/itiraf/.test(t)))
  ok(true, 'spawner ile cekildi, ikisi de yerinde, ekranda /kontrol & /itiraf')
  await until('Discord baslangic', () => inReports(/Hile kontrolü: Supheli/))
  ok(/Supheli/.test((await discord.command({ id: '1002', name: 'bakici', roles: [D.VIEW_ROLE] }, 'kontrol liste')).text), 'Discord\'da suren kontroller')

  // Kontrol sohbeti
  const from = new Map([target, suspect, witness].map(b => [b, mark(b)]))
  suspect.chat('/kontrol')
  await said(target, /Supheli \/kontrol yazdı/)
  await said(suspect, /AnyDesk kodunu sohbete yaz/)
  suspect.chat('merhaba yetkilim')
  await said(target, /\[Kontrol\] Supheli: merhaba yetkilim/)
  target.chat('selam kodunu bekliyorum')
  await said(suspect, /\[Kontrol\] Hedef: selam kodunu bekliyorum/)
  target.chat('!herkese selam')
  await said(witness, /herkese selam/)
  witness.chat('naber millet')
  await said(target, /naber millet/)
  suspect.chat('/tell Sahit beni kurtar')
  await said(suspect, /yalnızca \/kontrol ve \/itiraf/)
  witness.chat('/tell Supheli hileni sil')
  await said(witness, /şu an hile kontrolünde, ona mesaj gönderemezsin/)
  suspect.chat('0532 123 45 67')
  await said(suspect, /yazdığın sayı 11 haneli/)
  ok(silent(witness, /merhaba yetkilim|kodunu bekliyorum|kurtar|0532/, from.get(witness)), 'kontrol sohbetini baskasi gormuyor')
  ok(silent(suspect, /herkese selam|naber millet|hileni sil/, from.get(suspect)), 'kontroldeki oyuncu genel sohbeti gormuyor')

  // Kod
  suspect.chat('kodum 512 345 678 abi')
  await said(target, /AnyDesk kodu: 512 345 678/)
  await said(suspect, /Kodun alındı, süre durdu/)
  run(`tp Supheli 0 ${F} 0`)
  await sleep(2500)
  ok(near(suspect, 50.5, -25.5, 9), 'alandan isinlanarak cikilamiyor')
  suspect.look(Math.PI / 2, 0, true)
  suspect.setControlState('forward', true)
  suspect.setControlState('sprint', true)
  for (let i = 0; i < 40; i++) { await sleep(150); if (!near(suspect, 50.5, -25.5, 11.5)) break }
  suspect.clearControlStates()
  await sleep(1500)
  ok(near(suspect, 50.5, -25.5, 11.5), 'alandan yuruyerek cikilamiyor')
  await sleep(7000)
  ok(!suspect.gone && !banned(), 'kod gelince sure durdu, yasaklanmadi')
  ok(!server.lines.some(l => /512 345 678/.test(l)) && !discord.messages.some(m => /512 345 678/.test(JSON.stringify(m.body))), 'kod konsola ve Discord\'a yazilmadi')
  await open(target, '/kontrol', /Supheli kontrolü/)
  ok(/512 345 678/.test(slot(target, 4)) && [11, 13, 15, 29, 31, 33].every(i => target.currentWindow.slots[i]) && /30 gün/.test(slot(target, 19) + slot(target, 20)), 'kontrol menusu eksiksiz')
  target.closeWindow(target.currentWindow)
  await sleep(300)

  // Temiz: ikisi de spawna, raporlar silinir
  target.chat('/temiz Supheli iyi cocuk')
  await said(suspect, /temizsin/)
  await until('oyuncu spawnda', () => near(suspect, 45.5, 25.5, 2))
  await until('yetkili spawnda', () => near(target, 45.5, 25.5, 2))
  ok(true, '/temiz ile ikisi de ' + (hubThat ? 'HubThat spawnina' : 'cikis yerine') + ' gitti')
  await said(witness, /Supheli raporun üzerine kontrol edildi, temiz çıktı/)
  await said(target, /Supheli hakkındaki 2 rapor silindi/)
  await open(target, '/rapormenu', /Raporlar \(2\)/)
  ok(!/Supheli/.test(slot(target, 10) + slot(target, 11) + slot(target, 12)), 'raporlari veritabanindan silindi')
  target.closeWindow(target.currentWindow)
  await until('Discord sonuc', () => inReports(/Kontrol bitti: Supheli/) && inReports(/Kontrol edildi, temiz/))
  let n = mark(suspect)
  witness.chat('duydun mu simdi')
  await said(suspect, /duydun mu simdi/, n)
  const records = path.join(home, 'kontrol-kayitlari')
  const record = await until('konusma kaydi', () => { const f = fs.existsSync(records) && fs.readdirSync(records)[0]; return f && fs.readFileSync(path.join(records, f), 'utf8') })
  ok(/merhaba yetkilim/.test(record) && /\[AnyDesk kodu\]/.test(record) && !/512/.test(record), 'konusma kaydi yazildi, kod gizli')
  await server.ask('roseac sicil Supheli', /kontrol Temiz \(iyi cocuk\)/).then(() => ok(true, 'kontrol sicile islendi'), x => ok(false, x.message))

  // Hic cevap yok: yasak
  const again = async () => {
    run('pardon Supheli')
    await sleep(600)
    suspect = listen(await connect('Supheli', 25565))
    await sleep(3000)
    return suspect
  }
  const pull = async () => {
    target.chat('/kontrol Supheli')
    await until('yeniden alanda', () => near(suspect, 50.5, -25.5))
    await sleep(600)
  }
  await pull()
  await said(target, /Önceki kontrolleri: 1 kez, son: .*Temiz \(iyi cocuk\)/)
  let began = Date.now()
  await until('gelmeme yasagi', () => suspect.gone, 40000)
  let took = Date.now() - began
  ok(!/, , |\[\\u2740|\[❀/.test(suspect.wasKicked || ''), 'atilma ekrani satir satir')
  // Baglanti sifirlaninca bot atilma yazisini bazen okuyamaz; yasak kaydi yine de dogru sebebi tasimali
  ok((!suspect.wasKicked || /gelmeme/.test(suspect.wasKicked)) && /gelmeme/.test((banned() || {}).reason || '') && took > 15000 && took < 27000, `kod gelmeyince yasaklandi (${Math.round(took / 1000)} sn)`)
  await until('yetkili geri dondu', () => near(target, 45.5, 25.5, 2))

  await said(witness, /Supheli hile kontrolünde yasaklandı/)

  // Yasagi kalkinca alanda dogmasin; itiraf
  await again()
  ok(near(suspect, 45.5, 25.5, 2.5), 'yasagi kalkan oyuncu alanda degil spawnda basliyor')
  await pull()
  suspect.chat('/itiraf')
  await said(suspect, /Emin misin/)
  await sleep(1000)
  ok(!suspect.gone, 'itiraf once onay istiyor')
  suspect.chat('/itiraf')
  await until('itiraf yasagi', () => suspect.gone)
  ok(/itiraf/i.test((banned() || {}).reason || ''), 'itiraf edince yasaklandi')

  // Cikip donme ve kacma. HubThat giriste herkesi hub'a isinlar: yine de alanda kalmali
  await again()
  if (hubThat) {
    target.chat('/sethub')
    const f = path.join(dir, 'plugins', 'HubThat', 'config.yml')
    fs.writeFileSync(f, fs.readFileSync(f, 'utf8').replace('teleport-to-hub-on-join: false', 'teleport-to-hub-on-join: true'))
    run('hubthat reload')
    await sleep(800)
  }
  await pull()
  await said(suspect, /cezan 30 gün olur/)
  at = mark(target)
  suspect.end()
  await said(target, /oyundan çıktı/, at)
  await sleep(1500)
  suspect = listen(await connect('Supheli', 25565))
  await sleep(3000)
  ok(near(suspect, 50.5, -25.5, 9) && !banned(), 'geri donunce yine alanda')
  suspect.end()
  await until('kacma yasagi', banned, 25000)
  ok(/kaçma/.test(banned().reason), 'donmeyen kacmaktan yasaklandi')

  // Baska yoldan yasak kacma sayilmaz
  await again()
  await pull()
  at = mark(target)
  run('ban Supheli dogrudan')
  await said(target, /Kontroldeyken yasaklandı/, at)
  await sleep(500)
  ok(/dogrudan/.test(banned().reason), 'baska komutla yasaklanan kacmis sayilmadi')

  // Yetkili cikarsa sure durur, baskasi devralir; iptal eski yere dondurur
  await again()
  await tp(suspect, 5.5, F, 25.5)
  const other = listen(await connect('Yetkili2', 25565))
  run('op Yetkili2')
  await sleep(700)
  at = mark(target)
  target.chat('/kontrol Yetkili2')
  await said(target, /yetkili, kontrole çekilemez/, at)
  other.chat('/kontrol Supheli')
  await until('ikinci yetkili cekti', () => near(suspect, 50.5, -25.5))
  target.chat('/kontrol Supheli')
  await said(target, /zaten kontrolde/, at)
  other.end()
  await said(suspect, /Yetkilin oyundan çıktı/)
  await sleep(20000)
  ok(!suspect.gone, 'yetkili yokken sure islemiyor')
  target.chat('/kontrol Supheli')
  await said(suspect, /Kontrole Hedef devam ediyor/)
  target.chat('/kontrol iptal')
  await said(suspect, /iptal edildi, ceza almadın/)
  await until('eski yerine dondu', () => near(suspect, 5.5, 25.5, 2))
  ok(!banned(), 'devralindi, iptalde oyuncu eski yerine dondu')
  // Discord'dan yurutulen kontrol: oyunda yetkili yok
  const admin = { id: '1001', name: 'gulyetkili', shown: 'Gül Yetkili', roles: [D.ADMIN_ROLE] }
  const owner = { id: '1004', name: 'sahip', admin: true }
  const viewer = { id: '1002', name: 'bakici', roles: [D.VIEW_ROLE] }
  const button = D.FakeDiscord.button
  let r = await discord.command(admin, 'rapor ekle', { oyuncu: 'Supheli', sebep: 'videoda ucuyor' })
  ok(/Rapor alındı: Supheli/.test(r.text) && /toplam 1 rapor/.test(r.text), 'Discord\'dan rapor eklendi')
  await said(target, /Rapor: Supheli - videoda ucuyor \(Gül Yetkili\)/)
  ok(/videoda ucuyor/.test((await discord.command(viewer, 'rapor goster', { oyuncu: 'supheli' })).text) && /Supheli/.test((await discord.command(viewer, 'rapor liste')).text), 'raporlar Discord\'dan goruluyor')
  ok(/Yetkin yok/.test((await discord.command(viewer, 'kontrol baslat', { oyuncu: 'Supheli' })).text), 'izleyici kontrol baslatamiyor')
  ok(/çevrimiçi değil/.test((await discord.command(admin, 'kontrol baslat', { oyuncu: 'Yokoyle' })).text) && /kontrolde değil/.test((await discord.command(admin, 'kontrol temiz', { oyuncu: 'Supheli' })).text), 'olmayan oyuncu ve olmayan kontrol soyleniyor')
  const card = await until('rapor karti', () => inReports(/Rapor: Supheli/) && discord.messages.filter(m => m.channel === D.REPORT && /Rapor: Supheli/.test(JSON.stringify(m.body))).pop())
  r = await discord.press(admin, button(card.body, 'Kontrole al'))
  ok(r.hidden && /Supheli kontrole alındı/.test(r.text), 'rapor kartindan kontrole alindi')
  await until('uzaktan alanda', () => near(suspect, 50.5, -25.5))
  r = await discord.command(admin, 'kontrol sure', { oyuncu: 'Supheli' })
  ok(r.hidden && /Süre uzatıldı/.test(r.text), 'sure Discord\'dan uzatildi')
  const live = () => discord.messages.filter(m => m.channel === D.REPORT && /(Hile kontrolü|Kontrol bitti): Supheli/.test(JSON.stringify(m.body))).pop()
  await until('canli kart', () => /Gül Yetkili \(Discord\)/.test(JSON.stringify(live().body)) && button(live().body, 'Mesaj yaz'))
  n = mark(witness)
  suspect.chat('kim var orada')
  await until('yazdigi kanala dustu', () => inReports(/💬 Supheli.*kim var orada/))
  r = await discord.press(admin, button(live().body, 'Mesaj yaz'))
  ok(r.type === 9 && /oyuncusuna gitti/.test((await discord.submit(admin, r.data.custom_id, { metin: 'merhaba ben bakiyorum' })).text), 'yazma penceresi')
  await said(suspect, /\[Kontrol\] Gül Yetkili: merhaba ben bakiyorum/)
  ok(/henüz kod göndermedi/.test((await discord.command(admin, 'kontrol kod', { oyuncu: 'Supheli' })).text), 'kod gelmeden gosterilmiyor')
  suspect.chat('kodum 512 345 678')
  const alert = await until('kod haberi', () => discord.messages.find(m => m.channel === D.REPORT && m.body.content === '<@1001>' && button(m.body, 'Kodu göster')))
  r = await discord.press(admin, button(alert.body, 'Kodu göster'))
  ok(r.hidden && /512 345 678/.test(r.text), 'kod yalnizca kontrolu yapana gizli gosteriliyor')
  ok(/yalnızca kontrolü yapan/.test((await discord.press(owner, button(alert.body, 'Kodu göster'))).text), 'baskasina gosterilmiyor')
  await until('gizli kod', () => inReports(/kodum \\\\\[AnyDesk kodu/))
  ok(!discord.messages.some(m => /512 345 678|512345678/.test(JSON.stringify(m.body))) && silent(witness, /kim var|merhaba ben|512/, n), 'kod kanala yazilmadi, sohbeti baskasi gormedi')
  await discord.command(admin, 'kontrol izin', { oyuncu: 'Supheli' })
  await said(suspect, /oyundan çıkabilirsin/)
  await until('kartta durum', () => button(live().body, 'Çıkış iznini kaldır') && button(live().body, 'Kodu yeniden iste'))
  r = await discord.press(admin, button(live().body, 'Temiz'))
  ok(/Temiz mi/.test(r.text) && !silent(suspect, /çıkabilirsin/), 'karttan bitirmeden once soruluyor')
  n = mark(suspect)
  r = await discord.press(admin, button(r.data, 'Evet, yap'))
  ok(/kontrolü bitti: Temiz/.test(r.text), 'karttan temiz: ' + r.text.slice(0, 160))
  await said(suspect, /temizsin/, n)
  await until('uzaktan cikis', () => near(suspect, 45.5, 25.5, 2))
  await until('kart kapandi', () => /Kontrol bitti: Supheli/.test(JSON.stringify(live().body)) && !live().body.components.length)
  ok(/raporu yok/.test((await discord.command(viewer, 'rapor goster', { oyuncu: 'Supheli' })).text), 'raporlari silindi')
  ok((await discord.complete(admin, 'kontrol temiz', 'oyuncu', '')).data.choices.length === 0, 'suren kontrol yokken ad onerilmiyor')

  // Oyundaki yetkili Discord'dakinden devralir
  r = await discord.command(admin, 'kontrol baslat', { oyuncu: 'Supheli' })
  ok(!r.hidden && /kontrole alındı/.test(r.text), '/kontrol baslat')
  await until('yine alanda', () => near(suspect, 50.5, -25.5))
  n = mark(target)
  target.chat('/kontrol Supheli')
  await said(target, /Supheli kontrole alındı/, n)
  await until('devralan yerinde', () => near(target, 55.5, -25.5))
  r = await discord.command(admin, 'kontrol ban', { oyuncu: 'Supheli', sure: 'cok uzun' })
  ok(/Süre anlaşılamadı/.test(r.text) && !banned(), 'yanlis sureyle yasaklanmiyor')
  r = await discord.command(admin, 'kontrol ban', { oyuncu: 'Supheli', sure: '1d', sebep: 'uzaktan karar' })
  ok(/Yasaklandı, 1 gün: uzaktan karar/.test(r.text), 'Discord\'dan yasaklandi: ' + r.text.slice(0, 160))
  await until('uzaktan yasak', () => suspect.gone && banned())
  ok(/uzaktan karar/.test(banned().reason), 'devralma ve Discord\'dan yasak')

  // Alanlar ve istatistik
  r = await discord.command(admin, 'kontrol alan', { islem: 'oyuncu', ad: 'ikinci', konum: 'Sahit' })
  ok(/ikinci: oyuncunun yeri ayarlandı/.test(r.text) && /world 0/.test(r.text) && /world 50/.test(r.text), 'alan Discord\'dan kuruldu: ' + r.text.slice(60, 260))
  ok(/Alan silindi: ikinci/.test((await discord.command(admin, 'kontrol alan', { islem: 'sil', ad: 'ikinci' })).text) && /Yer belli değil/.test((await discord.command(admin, 'kontrol alan', { islem: 'cikis' })).text), 'alan silindi, yeri belirsiz istek reddedildi')
  ok(/Gül Yetkili/.test((await discord.command(viewer, 'kontrol istatistik')).text), 'istatistik Discord\'da')
  await again()

  const officer = listen(await connect('Yetkili2', 25565))
  await said(officer, /2 raporlanan oyuncu var, en çok: Kacak/)
  target.chat('/kontrol istatistik')
  await said(target, /Hedef: \d+ kontrol, \d+ yasak, 1 temiz/)
  ok(true, 'yetkili girince bekleyen raporlar soyleniyor, istatistik tutuluyor')
  officer.end()
  run('deop Yetkili2')
  run('deop Hedef')
  suspect.end()
  witness.end()
}

async function oldClients ({ server, run, connect, tp, F, face, ticks, lookAt, target, legitSuite }) {
  for (const v of old) {
    console.log(`== Istemci ${v}`)
    let b = null
    for (let i = 0; i < 3 && !b; i++) b = await connect('Bot', 25565, v).catch(async x => { console.log('    ' + x.message); await sleep(4000); return null })
    if (!ok(b, v + ' baglandi')) continue
    const since = Date.now()
    await sleep(7000)
    run('gamemode survival Bot')
    run('effect give Bot minecraft:saturation 99999 0')
    const e = () => b.entity
    const cheat = async (name, expected, fn) => {
      if (only && !only.test(name)) return
      if (b.wasKicked) return ok(false, `${v} hile: ${name}: bot atildi: ${b.wasKicked}`)
      const from = server.lines.length
      run('roseac sifirla Bot')
      await sleep(150)
      let error = ''
      try { await Promise.race([fn(), sleep(45000).then(() => { throw new Error('takildi') })]) } catch (x) { error = ' (' + x.message + ')' }
      b.clearControlStates()
      await sleep(400)
      const f = await server.flags('Bot')
      if (!ok(expected.some(k => f[k]), `${v} hile: ${name} -> ${JSON.stringify(f)}${error}`)) console.log(server.lines.slice(from).slice(only ? -90 : -14).map(l => '      | ' + l).join('\n'))
      run('effect give Bot minecraft:instant_health 1 3')
    }
    await legitSuite(b, v + ': ')
    await cheat('havada asili kalma', ['Fly A'], async () => {
      await tp(b, 0.5, F, 0.5)
      b.setControlState('jump', true)
      await sleep(250)
      b.setControlState('jump', false)
      const y = e().position.y
      await ticks(b, 30, () => { e().position.y = y; e().velocity.y = 0; e().onGround = false })
    })
    await cheat('hizli kosma (1.4x)', ['Speed A'], async () => {
      await tp(b, -20.5, F, 0.5, -90)
      face(b, -90)
      b.setControlState('forward', true)
      b.setControlState('sprint', true)
      await ticks(b, 40, () => { e().position.x += 0.09 })
    })
    await cheat('yuksek ziplama', ['HighJump A', 'Fly A'], async () => {
      await tp(b, 0.5, F, 0.5)
      await ticks(b, 30, i => { if (i === 5) { e().position.y += 0.75; e().velocity.y = 0.7; e().onGround = false } })
    })
    await cheat('oyunu hizlandirma (timer)', ['Timer A'], async () => {
      await tp(b, 0.5, F, 0.5)
      const kind = /^1\.8/.test(v) ? 'flying' : 'look'
      await ticks(b, 60, i => { for (let k = 0; k < 2; k++) b._client.write(kind, { yaw: i * 3.1 + k, pitch: 5 + k, onGround: true, flags: { onGround: true, hasHorizontalCollision: undefined } }) })
    })
    await cheat('uzaktan vurma (reach 4.4)', ['Reach A'], async () => {
      await tp(b, 0.5, F, 20.5)
      await tp(target, 4.9, F, 20.5)
      run('effect give Hedef minecraft:instant_health 1 3')
      await sleep(500)
      const t = b.players.Hedef.entity
      await lookAt(b, t.position.offset(0, 1.2, 0))
      for (let i = 0; i < 6; i++) { b.attack(t); await sleep(650) }
      await tp(target, -28.5, F, 28.5)
    })
    if (!only) ok(!b.wasKicked && Date.now() - since > 60000, `${v}: ${Math.round((Date.now() - since) / 1000)} saniye bagli kaldi` + (b.wasKicked ? ', atildi: ' + b.wasKicked : ''))
    b.end()
    await sleep(1500)
  }
}

/** Botun butun yolu: kurulum, kartlar, dugmeler, pencereler, komutlar, hesap esleme, kopma, kanal hatasi. */
async function botTests ({ server, run, connect, target, tp, F, configFile, hooks, discord }) {
  console.log('== Discord botu')
  const read = () => fs.readFileSync(configFile, 'utf8')
  const set = async values => {
    const all = read(), at = all.search(/^ {2}bot:$/m)
    let text = all.slice(at)
    for (const [k, v] of Object.entries(values)) {
      const line = new RegExp('^    ' + k + ': .*$', 'm')
      if (!line.test(text)) throw new Error('config.yml icinde yok: ' + k)
      text = text.replace(line, '    ' + k + ': ' + v)
    }
    fs.writeFileSync(configFile, all.slice(0, at) + text)
    await server.ask('roseac yenile', /Ayarlar yenilendi/)
  }
  const status = async pattern => {
    const end = Date.now() + 30000
    let seen
    do {
      const from = server.lines.length
      server.send('roseac discord')
      await sleep(700)
      seen = server.lines.slice(from).join('\n')
      if (pattern.test(seen)) return seen
    } while (Date.now() < end)
    throw new Error('durum ' + pattern + ' olmadi:\n' + seen)
  }
  const admin = { id: '1001', name: 'gulyetkili', shown: 'Gül Yetkili', roles: [D.ADMIN_ROLE] }
  const viewer = { id: '1002', name: 'bakici', roles: [D.VIEW_ROLE] }
  const nobody = { id: '1003', name: 'yabanci' }
  const owner = { id: '1004', name: 'sahip', admin: true }
  const text = m => JSON.stringify(m.body)
  // Bot tam o an yaziyorsa baglanti sifirlanir ve atilma yazisi yolda kalabilir (normal /kick'te de oyle): o zaman kopmus olmasi yeter
  const thrown = (b, reason) => b.wasKicked ? reason.test(b.wasKicked) : !!b.gone
  const banned = n => !!banOf(n)

  ok(/^ {2}bot:$/m.test(read()) && /Reset Token/.test(read()), 'eski config.yml bot bolumunu aciklamalariyla aldi')
  await set({ aktif: 'true', token: '"yanlis-token"' })
  await status(/Token geçersiz/)
  ok(true, 'yanlis token aciklaniyor')
  await set({ token: `"${D.TOKEN}"` })
  const empty = await status(/hiçbir Discord sunucusunda değil/)
  ok(empty.includes(`https://discord.com/oauth2/authorize?client_id=${D.APP}&scope=bot+applications.commands&permissions=`), 'davet baglantisi veriliyor')
  discord.guilds = [{ id: D.GUILD, name: 'Gül Bahçesi' }]
  await set({ kanal: `"${D.ALERTS}"`, 'ceza-kanal': `"${D.PUNISH}"`, 'yetkili-roller': `["${D.ADMIN_ROLE}"]`, 'izleyici-roller': `["${D.VIEW_ROLE}"]`, 'eslesen-rol': `"${D.LINK_ROLE}"` })
  const up = await status(/bağlı.*Gül Bahçesi[\s\S]*#uyarilar[\s\S]*#cezalar/)
  ok(up.length > 0 && discord.commands && discord.commands.length === 16, 'bot baglandi, komutlar yuklendi, kanallar bulundu')
  await until('selam', () => discord.messages.some(m => m.channel === D.ALERTS && /Bot bağlandı/.test(text(m))))
  await until('gul resmi', () => discord.avatar === 'gul')
  ok(true, 'baglanti haberi ve gul resmi')
  ok(discord.presences.some(p => /oyuncu \| TPS/.test(p)), 'durum yazisi: ' + discord.presences[discord.presences.length - 1])

  // Yetkiler
  let r = await discord.command(nobody, 'durum')
  ok(r.hidden && /Yetkin yok/.test(r.text), 'yetkisiz kisi hicbir sey goremiyor')
  r = await discord.command(viewer, 'durum')
  ok(r.hidden && /Eklenti yükü/.test(r.text) && /TPS/.test(r.text), 'izleyici durumu goruyor')
  r = await discord.command(viewer, 'dondur', { oyuncu: 'Hedef' })
  ok(/Yetkin yok/.test(r.text), 'izleyici donduramiyor')
  r = await discord.command(owner, 'durum', {}, { guild_id: '77' })
  ok(/Burada kullanılamaz/.test(r.text), 'baska Discord sunucusu reddedildi')
  r = await discord.complete(viewer, 'profil', 'oyuncu', 'hed')
  ok(r.type === 8 && r.data.choices.length === 1 && r.data.choices[0].value === 'Hedef', 'oyuncu adi tamamlaniyor')
  r = await discord.complete(nobody, 'profil', 'oyuncu', '')
  ok(r.data.choices.length === 0, 'yetkisize oyuncu listesi verilmiyor')

  // Canli kart
  run('roseac kontrol Fly-B ceza yok')
  let bad = await connect('Suclu_1', 25565)
  await sleep(6500)
  run('roseac sifirla Suclu_1')
  const hack = async (b, n) => { for (let i = 0; i < n; i++) { b._client.write('abilities', { flags: 2, flyingSpeed: 0.05, walkingSpeed: 0.1 }); await sleep(120) } }
  await hack(bad, 8)
  const cards = () => discord.messages.filter(m => m.channel === D.ALERTS && /Şüpheli: Suclu/.test(text(m)))
  await until('kart', () => cards().length > 0)
  await sleep(3500)
  await hack(bad, 8)
  await until('kartin guncellenmesi', () => cards()[0].edits > 0)
  const card = cards()[0]
  ok(cards().length === 1 && /Fly B/.test(text(card)) && /▰/.test(text(card)), `uyarilar tek canli kartta toplandi (${card.edits} duzenleme)`)
  const web = hooks.length
  r = await discord.press(admin, D.FakeDiscord.button(card.body, 'Profil'))
  ok(r.hidden && /Suclu/.test(r.text) && /Fly B/.test(r.text), 'Profil dugmesi')
  r = await discord.press(admin, D.FakeDiscord.button(card.body, 'Geçmiş'))
  const next = D.FakeDiscord.button(r.data, 'Sonraki')
  ok(r.hidden && /Sayfa 1\/2/.test(r.text) && next, 'Gecmis dugmesi')
  r = await discord.press(admin, next)
  ok(r.type === 7 && /Sayfa 2\/2/.test(r.text), 'gecmis sayfasi ayni iletide degisiyor')
  r = await discord.press(nobody, D.FakeDiscord.button(card.body, 'Dondur'))
  ok(/Yetkin yok/.test(r.text), 'yetkisiz kisi dugmeyi kullanamiyor')
  let from = server.lines.length
  r = await discord.press(admin, D.FakeDiscord.button(card.body, 'Dondur'))
  ok(/donduruldu/.test(r.text), 'Dondur dugmesi')
  await sleep(500)
  const stand = bad.entity.position.clone()
  bad.setControlState('forward', true)
  await sleep(1500)
  bad.setControlState('forward', false)
  ok(bad.entity.position.distanceTo(stand) < 0.8, 'Discord ile dondurulan oyuncu yuruyemiyor')
  ok(server.lines.slice(from).some(l => /\[Discord\] Gül Yetkili: Suclu_1 donduruldu/.test(l)), 'islem oyundaki yetkililere duyuruldu')
  await until('kart notu', () => /Donduruldu - Gül Yetkili/.test(text(card)))
  ok(/çözüldü/.test((await discord.press(admin, D.FakeDiscord.button(card.body, 'Dondur'))).text), 'yeniden basinca cozuldu')
  r = await discord.press(admin, D.FakeDiscord.button(card.body, 'At'))
  ok(r.type === 9 && /Suclu_1/.test(r.data.title), 'At dugmesi sebep soruyor')
  r = await discord.submit(admin, r.data.custom_id, { sebep: 'Deneme §csebebi' })
  await sleep(1200)
  ok(/atıldı/.test(r.text) && thrown(bad, /Deneme sebebi/), 'Discord ile atildi: ' + String(bad.wasKicked).slice(0, 60))
  await until('ceza iletisi', () => discord.messages.some(m => m.channel === D.PUNISH && /sunucudan atıldı/.test(text(m)) && /Gül Yetkili/.test(text(m)) && /@here/.test(text(m))))
  bad = await connect('Suclu_1', 25565)
  await sleep(1500)
  r = await discord.press(admin, D.FakeDiscord.button(card.body, 'Yasakla'))
  ok(r.type === 9 && r.data.components.length === 2, 'Yasakla dugmesi sure ve sebep soruyor')
  const form = r.data.custom_id
  r = await discord.submit(admin, form, { sure: 'uzun', sebep: '' })
  ok(/Süre anlaşılamadı/.test(r.text) && !banned('Suclu_1'), 'anlasilmayan surede ban atilmiyor')
  r = await discord.submit(admin, form, { sure: '7 gün', sebep: '' })
  await sleep(1500)
  ok(/7 gün/.test(r.text) && banned('Suclu_1') && thrown(bad, /yasaklandın/), 'Discord ile yasaklandi')
  const judged = await until('ban iletisi', () => discord.messages.find(m => m.channel === D.PUNISH && /yasaklandı/.test(text(m)) && /Suclu/.test(text(m))))
  r = await discord.press(admin, D.FakeDiscord.button(judged.body, 'Affet'))
  await sleep(500)
  ok(/kaldırıldı/.test(r.text) && !r.hidden && !banned('Suclu_1'), 'Affet dugmesi yasagi kaldirdi')
  ok(/yasaklı değil/.test((await discord.command(admin, 'af', { oyuncu: 'Suclu_1' })).text), 'yasakli olmayan affedilmiyor')
  ok(/Geçersiz/.test((await discord.command(admin, 'ban', { oyuncu: 'x; op Suclu_1' })).text), 'bozuk oyuncu adi reddedildi')

  // Komutlar
  bad = await connect('Suclu_1', 25565)
  await sleep(1500)
  ok(/Suclu/.test((await discord.command(viewer, 'oyuncular')).text), '/roseac oyuncular')
  ok(/İstemci/.test((await discord.command(viewer, 'profil', { oyuncu: 'hedef' })).text), '/roseac profil')
  ok(/Çevrimdışı/.test((await discord.command(viewer, 'profil', { oyuncu: 'Yok' })).text), 'cikmis oyuncunun profili')
  ok(/Sayfa 2/.test((await discord.command(viewer, 'gecmis', { oyuncu: 'Suclu_1', sayfa: 2 })).text), '/roseac gecmis')
  ok(/En çok işaretlenen/.test((await discord.command(viewer, 'ozet')).text), '/roseac ozet')
  ok(/Konu seç/.test((await discord.command(viewer, 'yardim')).text), '/roseac yardim')
  r = await discord.command(admin, 'muaf', { oyuncu: 'Suclu_1', sure: '1h' })
  ok(/1 saat/.test(r.text) && !r.hidden, '/roseac muaf')
  ok(/sıfırlandı/.test((await discord.command(admin, 'sifirla', { oyuncu: 'Suclu_1' })).text), '/roseac sifirla')
  const other = level === 'zor' ? 'basit' : 'zor'
  r = await discord.command(admin, 'duzey', { duzey: other })
  ok(new RegExp('koruma-duzeyi: ' + other).test(read()), '/roseac duzey: ' + r.text.slice(0, 90))
  await discord.command(admin, 'duzey', { duzey: level })
  ok(new RegExp('koruma-duzeyi: ' + level).test(read()), 'duzey geri alindi')

  // Hesap esleme
  const chat = []
  const onChat = m => chat.push(m)
  target.on('messagestr', onChat)
  run('op Hedef')
  await sleep(500)
  target.chat('/roseac bagla')
  const code = (await until('kod', () => chat.map(m => m.match(/bagla ([A-Z0-9]{6})/)).find(x => x)))[1]
  ok(/Kod yanlış/.test((await discord.command(nobody, 'bagla', { kod: 'AAAAAA' })).text), 'yanlis kod reddedildi')
  r = await discord.command(nobody, 'bagla', { kod: code })
  ok(/Hesabın eşlendi/.test(r.text) && r.hidden, 'hesap eslendi')
  await until('oyunda haber', () => chat.some(m => /Discord hesabın eşlendi: yabanci/.test(m)))
  await until('rol', () => discord.roles.some(x => x.join() === `PUT,${nobody.id},${D.LINK_ROLE}`))
  ok(/Kod yanlış/.test((await discord.command(viewer, 'bagla', { kod: code })).text), 'kod ikinci kez kullanilamiyor')
  ok(/Eklenti yükü/.test((await discord.command(nobody, 'durum')).text), 'eslenen OP komutlari kullanabiliyor')
  ok(/sunucu yetkilisi/.test((await discord.command(admin, 'ban', { oyuncu: 'Hedef' })).text) && !banned('Hedef'), 'Discord yoneticisi olmayan, OP oyuncuyu yasaklayamiyor')
  run('deop Hedef')
  await sleep(500)
  ok(/Yetkin yok/.test((await discord.command(nobody, 'durum')).text), 'oyundaki yetkisi alininca Discord yetkisi de gitti')
  run('op Hedef')
  await sleep(500)

  // Kopma
  const resumed = discord.resumed
  discord.drop()
  await until('surdurme', () => discord.resumed > resumed, 15000)
  await sleep(500)
  ok(/TPS/.test((await discord.command(viewer, 'durum')).text) && discord.identified === 1, `kopunca kaldigi yerden devam etti (${discord.identified} kimlik)`)

  // Yazilamayan kanal: webhook devreye girer
  await set({ kanal: `"${D.CLOSED}"` })
  await status(/göremiyor/)
  run('roseac muaf Suclu_1 kapat')
  await sleep(500)
  await hack(bad, 8)
  await until('webhook yedegi', () => hooks.slice(web).some(([u, b]) => u === '/uyari' && /Suclu/.test(b)), 12000)
  ok(true, 'kanala yazilamayinca uyari webhook ile geldi')
  await set({ kanal: `"${D.ALERTS}"` })
  await status(/#uyarilar/)

  // Oyun ici yeni araclar
  await tp(target, 0.5, F, 0.5)
  run('tp Suclu_1 8.5 ' + F + ' 8.5')
  await sleep(1500)
  const home = target.entity.position.clone()
  run('roseac sifirla Hedef')
  await sleep(300)
  target.chat('/roseac izle Suclu_1')
  await until('izleyici modu', () => target.game.gameMode === 'spectator' && target.entity.position.distanceTo(new Vec3(8.5, F, 8.5)) < 4, 8000)
  target.chat('/roseac izle')
  await until('geri donus', () => target.game.gameMode === 'survival' && target.entity.position.distanceTo(home) < 2, 8000)
  await sleep(2500)
  { const f = await server.flags('Hedef'); ok(Object.keys(f).length === 0, 'izleme modu: gidip geldi, isaretlenmedi ' + JSON.stringify(f) + server.lines.filter(l => /Hedef ->/.test(l)).slice(-4).join('\n')) }
  chat.length = 0
  target.chat('/roseac hakkinda')
  await until('gul', () => chat.filter(m => /█/.test(m)).length === 9)
  ok(chat.some(m => /RoseAC \d/.test(m)) && chat.some(m => /Gül Bahçesi/.test(m)), 'hakkinda: piksel gul')
  const opened = once(target, 'windowOpen')
  target.chat('/roseac profil Suclu_1')
  await Promise.race([opened, sleep(8000)])
  await sleep(500)
  const click = async slot => { await Promise.race([target.clickWindow(slot, 0, 0).catch(() => {}), sleep(1000)]); await sleep(800) }
  await click(30)
  ok(target.currentWindow && /Emin misin/.test(JSON.stringify(target.currentWindow.title)), 'atmadan once onay soruluyor')
  await click(11)
  ok(thrown(bad, /Hile kullanımı/), 'menuden atildi')
  target.chat('/roseac ban Suclu_1 1d12h test sebebi')
  await until('komutla ban', () => banned('Suclu_1'))
  await until('ban cevabi', () => chat.some(m => /yasaklandı: 1 gün 12 saat \(test sebebi\)/.test(m)))
  ok(true, '/roseac ban sureyi ve sebebi anladi')
  target.chat('/roseac af Suclu_1')
  await until('komutla af', () => !banned('Suclu_1'))
  target.chat('/roseac ban Hedef')
  await until('kendin', () => chat.some(m => /kendine yapamazsın/.test(m)))
  target.chat('/roseac bagla kaldir')
  await until('rolun alinmasi', () => discord.roles.some(x => x.join() === `DELETE,${nobody.id},${D.LINK_ROLE}`))
  ok(true, 'eslesme kaldirildi, rol geri alindi')
  from = discord.messages.length
  await server.ask('roseac discord dene', /Deneme mesajı gönderildi/)
  await until('deneme iletileri', () => discord.messages.slice(from).filter(m => /Deneme/.test(text(m))).length === 2)
  ok(true, 'deneme iki kanala da dustu')
  target.removeListener('messagestr', onChat)
  run('deop Hedef')
}

// Bot kutuphanesi giris sirasinda erken gelen paketlerde hata firlatabiliyor; bu eklentinin hatasi degildir
/** Yuk: N bot dolasir, dovusur; eklentinin tik basina suresi yazilir. */
async function load (server, connect, configFile) {
  server.send('gamerule fallDamage false')
  // Gercege yakin: bot, canli konsol, sohbet koprusu, panel ve kalabalik bir ciftlik
  const discord = new D.FakeDiscord(8198)
  discord.guilds = [{ id: D.GUILD, name: 'Gül Bahçesi' }]
  let c = fs.readFileSync(configFile, 'utf8')
  const put = (section, key, value) => { const at = c.search(new RegExp('^  ' + section + ':$', 'm')); c = c.slice(0, at) + c.slice(at).replace(new RegExp('^    ' + key + ': .*$', 'm'), '    ' + key + ': ' + value) }
  put('bot', 'aktif', 'true'); put('bot', 'token', `"${D.TOKEN}"`); put('bot', 'kanal', `"${D.ALERTS}"`); put('konsol', 'aktif', 'true'); put('konsol', 'kanal', `"${D.CONSOLE}"`); put('sohbet', 'kanal', `"${D.CHAT}"`); put('panel', 'kanal', `"${D.PANEL}"`)
  fs.writeFileSync(configFile, c)
  await server.ask('roseac yenile', /Ayarlar yenilendi/)
  await until('bot', () => discord.commands, 20000)
  const all = []
  for (let i = 0; i < crowd; i++) { all.push(await connect('Yuk' + i, 25565)); await sleep(150) }
  await sleep(4000)
  const p = all[0].entity.position
  server.send(`fill ${Math.floor(p.x) - 20} ${Math.floor(p.y)} ${Math.floor(p.z) - 20} ${Math.floor(p.x) + 20} ${Math.floor(p.y) + 5} ${Math.floor(p.z) + 20} air`)
  for (let i = 0; i < 150; i++) server.send(`summon minecraft:${['cow', 'zombie', 'sheep'][i % 3]} ${(p.x + Math.random() * 36 - 18).toFixed(1)} ${Math.floor(p.y) + 1} ${(p.z + Math.random() * 36 - 18).toFixed(1)}`)
  server.send('effect give @a minecraft:resistance 100000 10 true')
  const jobs = []
  const every = (f, ms) => jobs.push(setInterval(f, ms))
  every(() => { const b = all[Math.floor(Math.random() * all.length)]; if (b.entity) b.chat('merhaba ' + Math.floor(Math.random() * 1e6)) }, 700)
  every(() => { for (let i = 0; i < 10; i++) server.send('list') }, 1000)
  for (const b of all) {
    const step = () => {
      if (!b.entity) return
      b.look(Math.random() * 6.28, Math.random() - 0.5, true)
      b.setControlState('forward', Math.random() < 0.8)
      b.setControlState('sprint', Math.random() < 0.6)
      b.setControlState('jump', Math.random() < 0.4)
      b.swingArm()
    }
    every(step, 400 + Math.random() * 300)
  }
  for (let i = 0; i < 4; i++) {
    await sleep(25000)
    const from = server.lines.length
    server.send('roseac durum')
    await sleep(700)
    console.log(`== Yuk, ${crowd} oyuncu: ` + server.lines.slice(from).filter(l => /yükü|olcum|TPS/.test(l)).map(l => l.replace(/^.*?\]: /, '')).join(' | '))
  }
  jobs.forEach(clearInterval)
  console.log(`== Discord: ${discord.messages.length} ileti, konsol ${discord.messages.filter(m => m.channel === D.CONSOLE).length}`)
  await server.stop()
  await profile()
  process.exit(0)
}

/** Java'nin kendi kaydindan: eklentinin islemci ve bellek payi, en cok harcayan metotlar. */
async function profile () {
  const file = path.join(dir, 'profil.jfr')
  for (const [event, title] of [['jdk.ExecutionSample', 'Islemci'], ['jdk.ObjectAllocationSample', 'Bellek']]) {
    const p = spawn('jfr', ['print', '--events', event, '--stack-depth', '96', file])
    const lines = require('readline').createInterface({ input: p.stdout })
    const threads = {}; const mine = {}; const own = {}; const entry = {}
    let stack = null; let thread = '?'; let weight = 1
    const add = (o, k) => { o[k] = (o[k] || 0) + weight }
    const end = () => {
      if (!stack) return
      const t = thread.replace(/[-#\d]+/g, '#')
      add(threads, t)
      const i = stack.findIndex(f => f.startsWith('org.jestron'))
      if (i >= 0) {
        add(mine, t)
        add(own, stack[i].replace('org.jestron.roseac.', '') + (i ? '  <- ' + stack[0].split('(')[0].split('.').slice(-2).join('.') : ''))
        add(entry, stack.filter(f => f.startsWith('org.jestron')).slice(-3).reverse().map(f => f.replace('org.jestron.roseac.', '').split('(')[0]).join(' > '))
      }
      stack = null
    }
    for await (const l of lines) {
      const x = l.trim()
      if (x.startsWith('jdk.')) { end(); stack = []; thread = '?'; weight = 1 } else if (/^(sampledThread|eventThread) = /.test(x)) thread = x.split('"')[1] || '?'
      else if (x.startsWith('weight = ')) weight = parseFloat(x.slice(9)) * ({ kB: 1, MB: 1024, GB: 1048576 }[x.split(' ').pop()] || 0.001)
      else if (stack && /line:/.test(x)) stack.push(x.replace(/\s*line:.*/, ''))
    }
    end()
    const sum = o => Object.values(o).reduce((a, b) => a + b, 0)
    const top = (o, n) => Object.entries(o).sort((a, b) => b[1] - a[1]).slice(0, n).map(([k, v]) => `   ${Math.round(v)} (%${(100 * v / sum(threads)).toFixed(2)}) ${k}`).join('\n')
    console.log(`\n== ${title}: toplam ${Math.round(sum(threads))}, eklenti ${Math.round(sum(mine))} (%${(100 * sum(mine) / sum(threads)).toFixed(2)})\n is parcaciklari\n${top(threads, 8)}\n eklentinin payi\n${top(mine, 8)}\n en cok harcayan\n${top(own, 30)}\n giris noktalari\n${top(entry, 25)}`)
  }
}

process.on('uncaughtException', error => {
  if (/node_modules/.test(String(error.stack).split('\n').slice(1, 4).join(' '))) return console.log('    Bot kutuphanesi: ' + error.message)
  console.error(error)
  process.exit(1)
})

main().catch(error => { console.error(error); process.exit(1) })
