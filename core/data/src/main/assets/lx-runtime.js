(function (meta) {
  const messages = [], callbacks = new Map(), timers = new Map()
  let handler, serial = 0, initialized = false
  const events = { inited: 'inited', request: 'request', updateAlert: 'updateAlert' }
  const fail = () => messages.push({ kind: 'error' })
  const alphabet = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/'
  const buffer = {
    from(value, format = 'utf8') {
      if (typeof value !== 'string') return new Uint8Array(value)
      if (format === 'hex') return Uint8Array.from(value.match(/[0-9a-f]{2}/gi) || [], pair => parseInt(pair, 16))
      if (format === 'base64') {
        let bits = 0, acc = 0
        const out = []
        for (const c of value.replace(/-/g, '+').replace(/_/g, '/')) {
          const digit = alphabet.indexOf(c)
          if (digit < 0) continue
          acc = (acc << 6) | digit
          bits += 6
          if (bits >= 8) {
            bits -= 8
            out.push((acc >>> bits) & 255)
          }
        }
        return Uint8Array.from(out)
      }
      const encoded = encodeURIComponent(value).replace(/%([0-9a-f]{2})/gi, (_, h) => String.fromCharCode(parseInt(h, 16)))
      return Uint8Array.from(encoded, c => c.charCodeAt(0))
    },
    bufToString(value, format = 'utf8') {
      const bytes = new Uint8Array(value)
      if (format === 'base64') {
        let result = ''
        for (let i = 0; i < bytes.length; i += 3) {
          const n = (bytes[i] << 16) | (bytes[i + 1] << 8) | bytes[i + 2]
          result += alphabet[n >>> 18] + alphabet[(n >>> 12) & 63] +
            (i + 1 < bytes.length ? alphabet[(n >>> 6) & 63] : '=') +
            (i + 2 < bytes.length ? alphabet[n & 63] : '=')
        }
        return result
      }
      const hex = Array.from(bytes, b => b.toString(16).padStart(2, '0'))
      return format === 'hex' ? hex.join('') : bytes.length ? decodeURIComponent('%' + hex.join('%')) : ''
    }
  }
  globalThis.self = globalThis
  globalThis.window = globalThis
  globalThis.lx = {
    utils: { buffer, crypto: {}, zlib: {} },
    env: 'mobile', version: '1.2.0', EVENT_NAMES: events, currentScriptInfo: meta,
    on(event, fn) { if (event === events.request) handler = fn },
    send(event, data) {
      if (event === events.inited && !initialized) {
        initialized = true
        messages.unshift({ kind: 'ready', data })
      }
      return Promise.resolve()
    },
    request(url, options, callback) {
      if (typeof options === 'function') { callback = options; options = {} }
      const id = ++serial
      callbacks.set(id, callback)
      messages.push({ kind: 'http', id, url, options: options || {} })
      return () => callbacks.delete(id)
    }
  }
  globalThis.setTimeout = (fn, ms, ...args) => {
    const id = ++serial
    timers.set(id, { at: Date.now() + (Number(ms) || 0), run: () => fn(...args) })
    return id
  }
  globalThis.clearTimeout = id => timers.delete(id)
  globalThis.console = { log(){}, warn(){}, error(){}, debug(){}, info(){} }
  globalThis.__lxPoll = () => {
    for (const [id, task] of Array.from(timers)) {
      if (task.at <= Date.now() && timers.delete(id)) task.run()
    }
    return JSON.stringify(messages.shift() || {})
  }
  globalThis.__lxReply = (id, response) => {
    const callback = callbacks.get(id)
    callbacks.delete(id)
    if (!callback) return
    if (!response) callback(new Error('Request failed'))
    else callback(null, response, response.body)
  }
  globalThis.__lxPlay = data => {
    Promise.resolve().then(() => handler(data)).then(url => messages.push({kind: 'url', url}), fail)
  }
  globalThis.__lxReady = () => typeof handler === 'function' ? 'yes' : 'no'
})