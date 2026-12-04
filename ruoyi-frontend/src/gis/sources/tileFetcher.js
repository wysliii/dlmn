/**
 * 天地图瓦片限流调度与退避重试工具（零 DOM 依赖）
 * 解决天地图单 tk 突发并发限流（HTTP 429 / code=302010）导致的解码错误与假断网误报。
 */

// 1x1 透明 PNG（用于空瓦片安全兜底，避免 createImageBitmap 抛出解码异常）
const TRANSPARENT_PNG_1X1 = new Uint8Array([
  0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a,
  0x00, 0x00, 0x00, 0x0d, 0x49, 0x48, 0x44, 0x52,
  0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
  0x08, 0x06, 0x00, 0x00, 0x00, 0x1f, 0x15, 0xc4, 0x89,
  0x00, 0x00, 0x00, 0x0a, 0x49, 0x44, 0x41, 0x54,
  0x78, 0x9c, 0x63, 0x00, 0x01, 0x00, 0x00, 0x05, 0x00, 0x01,
  0x0d, 0x0a, 0x2d, 0xb4,
  0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4e, 0x44,
  0xae, 0x42, 0x60, 0x82
])

const DEFAULT_RETRY_DELAYS_MS = [400, 950, 1900, 3200]

function createAbortError() {
  if (typeof DOMException === 'function') {
    return new DOMException('Aborted', 'AbortError')
  }
  const err = new Error('Aborted')
  err.name = 'AbortError'
  return err
}

function waitWithAbort(ms, signal) {
  if (signal?.aborted) {
    return Promise.reject(createAbortError())
  }
  if (ms <= 0) {
    return Promise.resolve()
  }
  return new Promise((resolve, reject) => {
    const onAbort = () => {
      clearTimeout(timer)
      reject(createAbortError())
    }
    const timer = setTimeout(() => {
      signal?.removeEventListener?.('abort', onAbort)
      resolve()
    }, ms)
    signal?.addEventListener?.('abort', onAbort, { once: true })
  })
}

/**
 * 将天地图子域按 TILECOL + TILEROW 哈希均匀分流到 t0~t7
 */
export function rotateTiandituSubdomain(url) {
  const raw = String(url || '')
  if (!/https:\/\/t\d\.tianditu\.gov\.cn\//i.test(raw)) {
    return raw
  }
  const colMatch = raw.match(/(?:^|[?&])(?:TILECOL|x)=(\d+)/i)
  const rowMatch = raw.match(/(?:^|[?&])(?:TILEROW|y)=(\d+)/i)
  const col = colMatch ? Number(colMatch[1]) : 0
  const row = rowMatch ? Number(rowMatch[1]) : 0
  const sub = Math.abs(col + row) % 8
  return raw.replace(/https:\/\/t\d\.tianditu\.gov\.cn\//i, `https://t${sub}.tianditu.gov.cn/`)
}

/**
 * 解析并分类瓦片响应（区分限流、鉴权失败、服务端错误、有效图片及非图片负载）
 */
export function classifyTileResponse(status, contentType = '', bodyText = '') {
  const ct = String(contentType || '').toLowerCase()
  const text = typeof bodyText === 'string' ? bodyText : ''

  let json = null
  if (text && (ct.includes('json') || text.trim().startsWith('{'))) {
    try {
      json = JSON.parse(text)
    } catch {
      json = null
    }
  }
  const code = json?.code
  const msg = json?.resolve || json?.msg || ''

  if (status === 429 || code === 302010) {
    return {
      kind: 'rate_limit',
      retryable: true,
      message: msg || '天地图请求频率受限 (HTTP 429)'
    }
  }

  if (status === 401 || status === 403 || code === 301012) {
    return {
      kind: 'auth_error',
      retryable: false,
      message: msg || `天地图密钥鉴权失败 (HTTP ${status})`
    }
  }

  if (status >= 500) {
    return {
      kind: 'server_error',
      retryable: true,
      message: msg || `天地图服务端响应异常 (HTTP ${status})`
    }
  }

  if (status === 200 && ct.startsWith('image/')) {
    return {
      kind: 'ok',
      retryable: false,
      message: ''
    }
  }

  return {
    kind: 'invalid_payload',
    retryable: status >= 200 && status < 300 ? false : true,
    message: msg || `瓦片响应异常 (HTTP ${status}, ${ct || 'unknown'})`
  }
}

export function isSameOriginProxyUrl(url) {
  const raw = String(url || '').trim()
  return raw.startsWith('/') && !raw.startsWith('//')
}

/**
 * 创建跨图层共享的天地图限流调度与退避重试器
 */
export function createTiandituTileFetcher(options = {}) {
  const {
    maxConcurrency = 3,
    minIntervalMs = 85,
    retryDelaysMs = DEFAULT_RETRY_DELAYS_MS,
    fetchImpl = (...args) => globalThis.fetch(...args),
    getAuthToken = null,
    onRateLimited = null,
    onTileSuccess = null,
    onFatalError = null
  } = options

  let disposed = false
  let activeCount = 0
  let lastStartAt = 0
  let drainTimer = null
  const queue = []

  const scheduleDrain = (delayMs = 0) => {
    if (disposed || drainTimer !== null) return
    drainTimer = setTimeout(() => {
      drainTimer = null
      drainQueue()
    }, Math.max(0, delayMs))
  }

  const drainQueue = () => {
    if (disposed) return

    while (queue.length > 0 && queue[0].signal?.aborted) {
      const dropped = queue.shift()
      dropped.reject(createAbortError())
    }

    while (activeCount < maxConcurrency && queue.length > 0) {
      const now = Date.now()
      const elapsed = now - lastStartAt
      if (elapsed < minIntervalMs) {
        scheduleDrain(minIntervalMs - elapsed)
        return
      }

      const task = queue.shift()
      if (!task) continue
      if (task.signal?.aborted) {
        task.reject(createAbortError())
        continue
      }

      activeCount += 1
      lastStartAt = now

      Promise.resolve()
        .then(() => task.run())
        .then(task.resolve, task.reject)
        .finally(() => {
          activeCount = Math.max(0, activeCount - 1)
          if (!disposed && queue.length > 0) {
            scheduleDrain(0)
          }
        })
    }
  }

  const enqueue = (run, signal) => {
    if (disposed || signal?.aborted) {
      return Promise.reject(createAbortError())
    }
    return new Promise((resolve, reject) => {
      let entry = null
      const onAbort = () => {
        const idx = queue.indexOf(entry)
        if (idx >= 0) {
          queue.splice(idx, 1)
          reject(createAbortError())
        }
      }
      entry = {
        signal,
        run,
        resolve: (val) => {
          signal?.removeEventListener?.('abort', onAbort)
          resolve(val)
        },
        reject: (err) => {
          signal?.removeEventListener?.('abort', onAbort)
          reject(err)
        }
      }
      signal?.addEventListener?.('abort', onAbort, { once: true })
      queue.push(entry)
      drainQueue()
    })
  }

  const fetchSingle = async (url, fetchOptions = {}) => {
    const signal = fetchOptions?.signal
    const isProxy = isSameOriginProxyUrl(url)
    const finalUrl = isProxy ? String(url) : rotateTiandituSubdomain(url)

    let attempt = 0
    while (true) {
      if (disposed || signal?.aborted) {
        throw createAbortError()
      }

      try {
        const res = await enqueue(
          () => {
            const reqOpts = { ...fetchOptions, mode: isProxy ? 'same-origin' : 'cors' }
            delete reqOpts.optionalOverlay
            if (isProxy) {
              const token = typeof getAuthToken === 'function' ? String(getAuthToken() || '').trim() : ''
              if (token) {
                const headers = new Headers(fetchOptions?.headers || undefined)
                if (!headers.has('Authorization')) {
                  headers.set('Authorization', `Bearer ${token}`)
                }
                reqOpts.headers = headers
              }
            }
            return fetchImpl(finalUrl, reqOpts)
          },
          signal
        )

        const status = Number(res?.status ?? 0)
        const contentType = res?.headers?.get?.('content-type') || ''

        if (status === 200 && contentType.toLowerCase().startsWith('image/')) {
          const buf = await res.arrayBuffer()
          if (buf.byteLength === 0) {
            onTileSuccess?.()
            return new Response(TRANSPARENT_PNG_1X1, {
              status: 200,
              headers: { 'content-type': 'image/png' }
            })
          }
          onTileSuccess?.()
          return new Response(buf, {
            status: 200,
            headers: { 'content-type': contentType }
          })
        }

        let text = ''
        try {
          text = await res.text()
        } catch {
          text = ''
        }

        const classified = classifyTileResponse(status, contentType, text)
        if (classified.kind === 'rate_limit') {
          onRateLimited?.(classified.message)
        }

        if (classified.retryable && attempt < retryDelaysMs.length) {
          const delay = retryDelaysMs[attempt]
          attempt += 1
          await waitWithAbort(delay, signal)
          continue
        }

        const err = new Error(classified.message)
        err.tileErrorKind = classified.kind
        err.httpStatus = status
        if (fetchOptions?.optionalOverlay && classified.kind !== 'auth_error') {
          return new Response(TRANSPARENT_PNG_1X1, {
            status: 200,
            headers: { 'content-type': 'image/png' }
          })
        }
        onFatalError?.(err)
        throw err
      } catch (err) {
        if (err?.name === 'AbortError' || disposed || signal?.aborted) {
          throw createAbortError()
        }
        if (err?.tileErrorKind) {
          throw err
        }
        if (attempt < retryDelaysMs.length) {
          const delay = retryDelaysMs[attempt]
          attempt += 1
          await waitWithAbort(delay, signal)
          continue
        }
        if (fetchOptions?.optionalOverlay) {
          return new Response(TRANSPARENT_PNG_1X1, {
            status: 200,
            headers: { 'content-type': 'image/png' }
          })
        }
        const netErr = new Error(err?.message || '瓦片网络请求失败')
        netErr.tileErrorKind = 'network_error'
        onFatalError?.(netErr)
        throw netErr
      }
    }
  }

  const dispose = () => {
    disposed = true
    if (drainTimer !== null) {
      clearTimeout(drainTimer)
      drainTimer = null
    }
    while (queue.length > 0) {
      const entry = queue.shift()
      entry.reject(createAbortError())
    }
  }

  return {
    fetch: fetchSingle,
    dispose
  }
}
