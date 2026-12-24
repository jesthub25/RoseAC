// Sahte Discord: REST + Gateway. Gercek Discord'un sinirlarini uygular: gecersiz govde 400 alir, kural disi her sey errors'a duser.
'use strict'
const http = require('http')
const { WebSocketServer } = require('ws')

const TOKEN = 'GIZLI.belirtec.sahte-1234567890'
const APP = '900000000000000001'
const GUILD = '900000000000000002'
const ALERTS = '900000000000000003'
const PUNISH = '900000000000000004'
const CLOSED = '900000000000000005'
const LINK_ROLE = '900000000000000006'
const ADMIN_ROLE = '900000000000000007'
const VIEW_ROLE = '900000000000000008'
const CONSOLE = '900000000000000011'
const CHAT = '900000000000000012'
const PANEL = '900000000000000013'
const REPORT = '900000000000000014'
const CONSOLE_ROLE = '900000000000000015'
const STAFF = '900000000000000016'
const APPEAL = '900000000000000017'
const APPEAL_ROOM = '900000000000000018'
const NAMES = { [APPEAL]: 'itirazlar', [APPEAL_ROOM]: 'ban-itiraz', [STAFF]: 'yetkili-sohbet', [ALERTS]: 'uyarilar', [PUNISH]: 'cezalar', [CONSOLE]: 'konsol', [CHAT]: 'sohbet', [PANEL]: 'durum', [REPORT]: 'raporlar' }

class FakeDiscord {
  constructor (port) {
    this.port = port
    this.errors = []
    this.guilds = []
    this.commands = null
    this.messages = [] // { id, channel, body, edits }
    this.avatar = null
    this.roles = []
    this.identified = 0
    this.resumed = 0
    this.presences = []
    this.closes = []
    this.reactions = []
    this.hooks = {}
    this.denyIntents = false
    this.intents = -1
    this.replies = new Map() // etkilesim -> [cevaplar]
    this.limited = false
    this.dmClosed = new Set() // ozel mesajlari kapali kisiler
    this.nextId = 910000000000000000n
    this.seq = 0
    this.server = http.createServer((req, res) => {
      const body = []
      req.on('data', d => { body.push(d) }).on('end', () => this.rest(req, res, Buffer.concat(body)))
    }).listen(port, '127.0.0.1')
    this.wss = new WebSocketServer({ server: this.server })
    this.wss.on('connection', ws => this.gateway(ws))
  }

  id () { return String(++this.nextId) }
  bad (what) { this.errors.push(what) }

  // ------------------------------------------------------------------ gateway

  gateway (ws) {
    this.ws = ws
    ws.send(JSON.stringify({ op: 10, d: { heartbeat_interval: 5000 } }))
    ws.on('close', code => this.closes.push(code))
    ws.on('message', raw => {
      const m = JSON.parse(raw)
      if (m.op === 1) return ws.send(JSON.stringify({ op: 11 }))
      if (m.op === 2) {
        this.identified++
        if (m.d.token !== TOKEN) return ws.close(4004, 'Authentication failed.')
        if (![0, 512 + 32768].includes(m.d.intents)) this.bad('intents ' + m.d.intents)
        if (m.d.intents && this.denyIntents) return ws.close(4014, 'Disallowed intent(s).')
        this.intents = m.d.intents
        this.presence(m.d.presence)
        return this.dispatch('READY', {
          v: 10, session_id: 'oturum', resume_gateway_url: 'ws://127.0.0.1:' + this.port, user: { id: APP, username: 'GulBot', avatar: this.avatar }, application: { id: APP }, guilds: this.guilds
        })
      }
      if (m.op === 6) {
        if (m.d.token !== TOKEN || m.d.session_id !== 'oturum' || m.d.seq !== this.seq) this.bad('surdurme ' + JSON.stringify({ ...m.d, token: '' }) + ' beklenen ' + this.seq)
        this.resumed++
        return this.dispatch('RESUMED', {})
      }
      if (m.op === 3) return this.presence(m.d)
      this.bad('bilinmeyen op ' + m.op)
    })
  }

  presence (p) {
    if (!p || p.status !== 'online' || !Array.isArray(p.activities) || p.afk !== false || p.since !== null) this.bad('durum ' + JSON.stringify(p))
    else this.presences.push(p.activities.map(a => a.state).join())
  }

  dispatch (t, d) { this.ws.send(JSON.stringify({ op: 0, t, s: ++this.seq, d })) }
  drop () { this.ws.terminate() }

  // ------------------------------------------------------------------ govde denetimi

  component (c, modal) {
    if (c.type !== 1 || !c.components.length || c.components.length > 5) return this.bad('satir ' + JSON.stringify(c))
    const ids = new Set()
    if (!modal && c.components[0].type === 3) {
      const l = c.components[0]
      if (c.components.length !== 1 || !l.custom_id || !l.options.length || l.options.length > 25 || l.options.some(o => !o.label || o.label.length > 100 || !o.value) || (l.placeholder || '').length > 150 || l.options.filter(o => o.default).length > 1) this.bad('liste ' + JSON.stringify(l))
      return
    }
    for (const b of c.components) {
      if (!b.custom_id || b.custom_id.length > 100 || ids.has(b.custom_id)) this.bad('custom_id ' + b.custom_id)
      ids.add(b.custom_id)
      if (modal ? b.type !== 4 || !b.label || b.label.length > 45 || ![1, 2].includes(b.style) || (b.value || '').length > (b.max_length || 4000) || (b.placeholder || '').length > 100
        : b.type !== 2 || !b.label || b.label.length > 80 || ![1, 2, 3, 4].includes(b.style) || !b.emoji.name) this.bad('oge ' + JSON.stringify(b))
    }
  }

  message (m) {
    if (!m.content && !(m.embeds && m.embeds.length)) this.bad('bos ileti ' + JSON.stringify(m))
    for (const e of m.embeds || []) {
      let size = 0
      const need = (s, max, what) => { size += (s || '').length; if (s !== undefined && (typeof s !== 'string' || !s.length || s.length > max)) this.bad(what + ' ' + JSON.stringify(s)) }
      need(e.title, 256, 'baslik')
      need(e.description, 4096, 'aciklama')
      need((e.author || {}).name, 256, 'yazar')
      need((e.footer || {}).text, 2048, 'altlik')
      if ((e.fields || []).length > 25) this.bad('alan sayisi')
      for (const f of e.fields || []) { need(f.name, 256, 'alan adi'); need(f.value, 1024, 'alan degeri') }
      if (size > 6000) this.bad('cok uzun ' + size)
      if (e.timestamp && isNaN(Date.parse(e.timestamp))) this.bad('zaman ' + e.timestamp)
      if (e.thumbnail && !/^https?:\/\//.test(e.thumbnail.url)) this.bad('resim ' + e.thumbnail.url)
      if (!/🌹 RoseAC/.test(JSON.stringify(e.author))) this.bad('gul yok ' + JSON.stringify(e))
    }
    for (const c of m.components || []) this.component(c, false)
  }

  schema (commands) {
    const name = /^[-_'\p{L}\p{N}]{1,32}$/u
    const option = (o, depth) => {
      if (!name.test(o.name) || o.name !== o.name.toLowerCase() || !o.description || o.description.length > 100) this.bad('komut adi/aciklamasi ' + JSON.stringify(o).slice(0, 200))
      const all = o.options || []
      if (all.length > 25) this.bad('secenek sayisi ' + o.name)
      let optional = false
      for (const x of all) {
        if (depth === 0 && all.some(y => y.type === 1) && x.type !== 1) this.bad('karisik secenek ' + x.name)
        if (x.type !== 1) { if (x.required && optional) this.bad('zorunlu secenek sonda ' + x.name); optional = optional || !x.required }
        if (x.choices && (x.choices.length > 25 || x.autocomplete)) this.bad('secenekler ' + x.name)
        option(x, depth + 1)
      }
    }
    const size = o => (o.name || '').length + (o.description || '').length + (o.options || []).reduce((n, x) => n + size(x), 0) + (o.choices || []).reduce((n, x) => n + x.name.length + String(x.value).length, 0)
    const names = new Set()
    for (const c of commands) {
      if (c.type === 2) { if (c.description || c.options || !c.name || c.name.length > 32) this.bad('sag tik komutu ' + JSON.stringify(c)); continue }
      if (c.type !== 1 || names.has(c.name)) this.bad('komut turu ' + c.name)
      names.add(c.name)
      if (size(c) > 8000) this.bad('komut cok buyuk ' + c.name + ' ' + size(c))
      option(c, 0)
    }
  }

  // ------------------------------------------------------------------ REST

  rest (req, res, raw) {
    const send = (code, o, headers = {}) => {
      res.writeHead(code, { 'Content-Type': 'application/json', ...headers })
      res.end(o === undefined ? undefined : JSON.stringify(o))
    }
    const path = req.url.replace(/^\/api\/v10/, '')
    let body
    let file = null
    const kind = (req.headers['content-type'] || '').match(/^multipart\/form-data; boundary=(.+)$/)
    if (kind) {
      const text = raw.toString('latin1')
      const parts = text.split('--' + kind[1])
      const find = n => parts.find(p => p.includes(`name="${n}"`))
      if (!parts[parts.length - 1].startsWith('--') || !find('payload_json') || !find('files[0]')) this.bad('bozuk multipart ' + path)
      const data = find('files[0]')
      file = { name: data.match(/filename="([^"]+)"/)[1], data: Buffer.from(data.slice(data.indexOf('\r\n\r\n') + 4, -2), 'latin1') }
      raw = Buffer.from(find('payload_json').split('\r\n\r\n')[1].replace(/\r\n$/, ''), 'latin1')
      if (JSON.stringify(raw.toString()).includes('attachment://') && !raw.toString().includes('attachment://' + file.name)) this.bad('resim adi uyusmuyor')
    }
    raw = raw.toString()
    try { body = raw ? JSON.parse(raw) : null } catch (e) { this.bad('JSON degil ' + path); return send(400, { message: 'json' }) }
    if (!/^DiscordBot \(https:\/\/.+, .+\)$/.test(req.headers['user-agent'] || '')) this.bad('user-agent ' + req.headers['user-agent'])
    let m
    if ((m = path.match(/^\/interactions\/(\d+)\/([^/]+)\/callback$/)) && req.method === 'POST') {
      if (req.headers.authorization) this.bad('etkilesimde belirtec yollandi')
      const list = this.replies.get(m[2])
      if (!list || list.length) { this.bad('etkilesime iki kez cevap ' + raw.slice(0, 200)); return send(400, { code: 40060, message: 'Interaction has already been acknowledged.' }) }
      if (body.type === 4 || body.type === 7) this.message(body.data)
      if (body.type === 9) {
        if (!body.data.title || body.data.title.length > 45 || !body.data.custom_id) this.bad('pencere ' + raw)
        body.data.components.forEach(c => this.component(c, true))
      }
      if (file) body.file = file
      list.push(body)
      return send(204)
    }
    if ((m = path.match(/^\/webhooks\/(\d+)\/([^/]+)\/messages\/@original$/)) && req.method === 'PATCH') {
      if (m[1] !== APP) this.bad('uygulama ' + m[1])
      this.message(body)
      this.replies.get(m[2]).push({ type: 'son', data: body, file })
      return send(200, {})
    }
    if (req.headers.authorization !== 'Bot ' + TOKEN) return send(401, { message: '401: Unauthorized', code: 0 })
    if ((m = path.match(/^\/webhooks\/(\d+)\/([^/]+)$/)) && req.method === 'POST') {
      const room = Object.keys(this.hooks).find(c => this.hooks[c].token === m[2])
      if (!room) return send(404, { message: 'Unknown Webhook', code: 10015 })
      if (!body.username || body.username.length > 80 || /discord|clyde/i.test(body.username)) this.bad('webhook adi ' + body.username)
      if (!body.content || body.content.length > 2000) this.bad('webhook icerigi')
      this.messages.push({ id: this.id(), channel: room, body, edits: 0, hook: true })
      return send(204)
    }
    if ((m = path.match(/^\/channels\/(\d+)\/webhooks$/))) {
      if (req.method === 'GET') return send(200, this.hooks[m[1]] ? [this.hooks[m[1]]] : [])
      if (![CHAT, STAFF].includes(m[1]) || !/^data:image\/png/.test(body.avatar)) this.bad('webhook acma ' + m[1])
      this.hooks[m[1]] = { id: '77', name: body.name, token: 'anahtar-' + m[1], application_id: APP }
      return send(200, this.hooks[m[1]])
    }
    if ((m = path.match(/^\/channels\/(\d+)\/messages\/(\d+)\/reactions\/([^/]+)\/@me$/)) && req.method === 'PUT') { this.reactions.push([m[2], decodeURIComponent(m[3])]); return send(204) }
    if (path === '/guilds/' + GUILD) {
      return send(200, { id: GUILD, owner_id: '1004', roles: [{ id: GUILD, color: 0, position: 0, permissions: '0' }, { id: ADMIN_ROLE, color: 0xff2e63, position: 3, permissions: '0' },
        { id: VIEW_ROLE, color: 0x00ff00, position: 1, permissions: '0' }, { id: CONSOLE_ROLE, color: 0, position: 5, permissions: '0' }] })
    }
    if (path === '/gateway/bot') return send(200, { url: 'ws://127.0.0.1:' + this.port, shards: 1, session_start_limit: { total: 1000, remaining: 999, reset_after: 0, max_concurrency: 1 } })
    if (path === '/users/@me/guilds') return send(200, this.guilds)
    if (path === '/users/@me' && req.method === 'PATCH') {
      if (!/^data:image\/png;base64,iVBOR/.test(body.avatar)) this.bad('resim bicimi')
      this.avatar = 'gul'
      return send(200, {})
    }
    if (path === `/applications/${APP}/guilds/${GUILD}/commands` && req.method === 'PUT') { this.schema(body); this.commands = body; return send(200, body) }
    if ((m = path.match(new RegExp(`^/guilds/${GUILD}/members/(\\d+)/roles/(\\d+)$`)))) { this.roles.push([req.method, m[1], m[2]]); return send(204) }
    if ((m = path.match(/^\/channels\/(\d+)$/)) && req.method === 'GET') {
      if (m[1] === CLOSED) return send(403, { message: 'Missing Access', code: 50001 })
      return NAMES[m[1]] ? send(200, { id: m[1], type: 0, name: NAMES[m[1]], guild_id: GUILD }) : send(404, { message: 'Unknown Channel', code: 10003 })
    }
    if (path === '/users/@me/channels' && req.method === 'POST') return /^\d+$/.test(body.recipient_id) ? send(200, { id: '5' + body.recipient_id, type: 1 }) : send(400, { message: 'recipient' })
    if ((m = path.match(/^\/channels\/5(\d+)\/messages$/)) && this.dmClosed.has(m[1])) return send(403, { message: 'Cannot send messages to this user', code: 50007 })
    if ((m = path.match(/^\/channels\/(\d+)\/messages(?:\/(\d+))?$/))) {
      if (!this.limited) { this.limited = true; return send(429, { message: 'You are being rate limited.', retry_after: 0.4, global: false }, { 'Retry-After': '1' }) }
      if (req.method === 'DELETE') {
        const i = this.messages.findIndex(y => y.id === m[2])
        if (i < 0) return send(404, { message: 'Unknown Message', code: 10008 })
        this.messages.splice(i, 1)
        return send(204)
      }
      this.message(body)
      if (req.method === 'POST') {
        const x = { id: this.id(), channel: m[1], body, edits: 0, file }
        this.messages.push(x)
        return send(200, { id: x.id }, { 'X-RateLimit-Remaining': '4', 'X-RateLimit-Reset-After': '1.0' })
      }
      const x = this.messages.find(y => y.id === m[2])
      if (!x) return send(404, { message: 'Unknown Message', code: 10008 })
      x.body = body
      x.edits++
      return send(200, { id: x.id }, { 'X-RateLimit-Remaining': '4', 'X-RateLimit-Reset-After': '1.0' })
    }
    this.bad('beklenmeyen istek ' + req.method + ' ' + path)
    send(404, { message: 'yok' })
  }

  // ------------------------------------------------------------------ kullanicilar

  /** Etkilesim yollar, son cevabi dondurur: { type, data, text, hidden, deferred } */
  async interact (user, type, data, extra = {}) {
    const token = 'etk' + this.id()
    const list = []
    this.replies.set(token, list)
    this.dispatch('INTERACTION_CREATE', {
      id: this.id(), application_id: APP, token, type, data, guild_id: GUILD, channel_id: ALERTS, version: 1,
      member: { user: { id: user.id, username: user.name, global_name: user.shown || null }, nick: null, roles: user.roles || [], permissions: user.admin ? '2147483656' : '2147483648' },
      ...extra
    })
    const from = Date.now()
    while (Date.now() - from < 15000) {
      const last = list[list.length - 1]
      if (last && last.type !== 5 && last.type !== 6) {
        const first = list[0]
        return { type: last.type, file: last.file, data: last.data, text: JSON.stringify(last.data), hidden: ((first.data || {}).flags & 64) === 64, deferred: list.length > 1, took: Date.now() - from }
      }
      if (!last && Date.now() - from > 3000) throw new Error('etkilesime 3 saniyede cevap gelmedi: ' + JSON.stringify(data))
      await new Promise(resolve => setTimeout(resolve, 20))
    }
    throw new Error('cevap tamamlanmadi: ' + JSON.stringify(data))
  }

  command (user, sub, options = {}, extra) {
    const list = Object.entries(options).map(([name, value]) => ({ name, type: typeof value === 'number' ? 4 : typeof value === 'boolean' ? 5 : 3, value }))
    return this.interact(user, 2, ['bagla', 'konsol', 'sunucu', 'itirazlar'].includes(sub) ? { id: '1', name: sub, type: 1, options: list } : /^(yonet|kontrol|rapor|yasak|vanish|mute|vpn|itiraz) /.test(sub) ? { id: '1', name: sub.split(' ')[0], type: 1, options: [{ name: sub.split(' ')[1], type: 1, options: list }] } : { id: '1', name: 'roseac', type: 1, options: [{ name: sub, type: 1, options: list }] }, extra)
  }

  complete (user, sub, name, value) {
    if (sub === 'konsol') return this.interact(user, 4, { id: '1', name: 'konsol', type: 1, options: [{ name, type: 3, value, focused: true }] })
    const [group, inner] = /^(kontrol|rapor|yasak|vanish|mute|vpn) /.test(sub) ? sub.split(' ') : ['roseac', sub]
    return this.interact(user, 4, { id: '1', name: group, type: 1, options: [{ name: inner, type: 1, options: [{ name, type: 3, value, focused: true }] }] })
  }

  /** Kanala yazilan mesaj; dondurdugu numara tepkilerde kullanilir. */
  write (user, channel, content, extra = {}) {
    const id = this.id()
    this.dispatch('MESSAGE_CREATE', { id, channel_id: channel, guild_id: GUILD, content, author: { id: user.id, username: user.name, global_name: user.shown || null, bot: !!user.bot },
      member: { nick: null, roles: user.roles || [] }, mentions: [], attachments: [], type: 0, ...extra })
    return id
  }

  /** Listeden secim. */
  choose (user, id, value) { return this.interact(user, 3, { custom_id: id, component_type: 3, values: [value] }) }

  /** Kisiye sag tik > Uygulamalar. */
  menu (user, name, target) { return this.interact(user, 2, { id: '1', name, type: 2, target_id: target }) }

  /** Ozel mesajdaki dugme ya da pencere: sunucu ve uye bilgisi gelmez. */
  static direct (user) { return { guild_id: undefined, member: undefined, user: { id: user.id, username: user.name } } }

  press (user, id, extra) { return extra ? this.interact(user, 3, { custom_id: id, component_type: 2 }, extra) : this.tap(user, id) }

  tap (user, id) { return this.interact(user, 3, { custom_id: id, component_type: 2 }) }

  submit (user, id, values, extra) {
    return this.interact(user, 5, { custom_id: id, components: Object.entries(values).map(([k, value]) => ({ type: 1, components: [{ type: 4, custom_id: k, value }] })) }, extra)
  }

  /** Iletideki dugmenin kimligi. */
  static button (message, label) {
    for (const row of message.components || []) for (const b of row.components) if (b.label === label) return b.custom_id
    return null
  }

  close () { this.wss.close(); this.server.close() }
}

module.exports = { FakeDiscord, TOKEN, APP, GUILD, ALERTS, PUNISH, CLOSED, LINK_ROLE, ADMIN_ROLE, VIEW_ROLE, CONSOLE, CHAT, PANEL, REPORT, STAFF, CONSOLE_ROLE, APPEAL, APPEAL_ROOM }
