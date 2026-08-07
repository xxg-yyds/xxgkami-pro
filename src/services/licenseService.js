/**
 * 授权：优先 Wasm 解密，不可用时回退 Web Crypto（开发环境）
 */
import { getLicenseCrypto } from '../wasm/licenseCoreLoader.js'

const LICENSE_API_BASE = import.meta.env.VITE_LICENSE_API_BASE || 'https://xxg-backend.xxgkami.com'
const LOCAL_API_BASE = import.meta.env.VITE_API_BASE_URL || '/api'

export async function normalizeLicenseCode(code) {
  const crypto = await getLicenseCrypto()
  return crypto.normalizeLicenseCode(code)
}

export async function decryptApiResponse(body, maxSkewSec = 300) {
  const crypto = await getLicenseCrypto()
  return crypto.decryptApiResponse(body, maxSkewSec)
}

async function postEncrypted(path, payload) {
  const res = await fetch(`${LICENSE_API_BASE}${path}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(payload)
  })
  const body = await res.json().catch(() => ({}))
  if (!body || typeof body !== 'object' || body.data == null) {
    throw new Error(body?.message || `授权接口请求失败 (${res.status})`)
  }
  return decryptApiResponse(body)
}

export async function verifyLicenseRemote({ serverIp, code, token }) {
  const normalized = await normalizeLicenseCode(code)
  return postEncrypted('/api/open/verify', {
    server_ip: serverIp,
    code: normalized,
    token,
    time: Math.floor(Date.now() / 1000)
  })
}

export async function privateCheckRemote({ serverIp, code }) {
  const normalized = await normalizeLicenseCode(code)
  return postEncrypted('/api/open/private-check', {
    server_ip: serverIp,
    code: normalized,
    time: Math.floor(Date.now() / 1000)
  })
}

export async function fetchServerIpHint() {
  try {
    const res = await fetch(`${LOCAL_API_BASE}/monitor/server-location`)
    const json = await res.json()
    const data = json?.data || json
    return data?.publicIp || data?.localIp || ''
  } catch {
    return ''
  }
}

export async function fetchLicenseStatus() {
  const res = await fetch(`${LOCAL_API_BASE}/license/status`)
  return res.json()
}

export function getCachedLicenseState() {
  try {
    const raw = localStorage.getItem('xxgkami_license_state')
    return raw ? JSON.parse(raw) : null
  } catch {
    return null
  }
}

export function setCachedLicenseState(state) {
  if (state) {
    localStorage.setItem('xxgkami_license_state', JSON.stringify(state))
  } else {
    localStorage.removeItem('xxgkami_license_state')
  }
}

export function isLicenseValid(state = getCachedLicenseState()) {
  if (!state) return false
  if (state.valid !== true && state.valid !== 'true') return false
  if (state.expiresAt) {
    const exp = Date.parse(state.expiresAt)
    if (!Number.isNaN(exp) && exp < Date.now()) return false
  }
  return true
}

/** 解析远程解密结果中的 valid 字段（兼容 boolean / 数字 / 字符串） */
export function isDecryptedLicenseValid(decrypted) {
  if (!decrypted || typeof decrypted !== 'object') return false
  const value = decrypted.valid
  if (value === true || value === 1) return true
  if (typeof value === 'string') {
    const normalized = value.trim().toLowerCase()
    return normalized === 'true' || normalized === '1'
  }
  return false
}

export async function refreshLicenseState() {
  const res = await fetchLicenseStatus()
  if (res?.success && res.data) {
    setCachedLicenseState(res.data)
    return res.data
  }
  return null
}

export async function verifyAndPersistLicense({ serverIp, code, token, mode = 'verify' }) {
  let decrypted
  try {
    decrypted = mode === 'private-check'
      ? await privateCheckRemote({ serverIp, code })
      : await verifyLicenseRemote({ serverIp, code, token })
  } catch (error) {
    console.error('[license] 远程验权或解密失败:', error)
    throw error instanceof Error ? error : new Error(String(error))
  }

  const valid = isDecryptedLicenseValid(decrypted)

  const saveRes = await fetch(`${LOCAL_API_BASE}/license/persist`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      serverIp,
      code: await normalizeLicenseCode(code),
      valid,
      message: decrypted.message || '',
      expiresAt: decrypted.expires_at || decrypted.expiresAt || null,
      username: decrypted.username || null,
      verifiedAt: new Date().toISOString(),
      mode
    })
  })
  const saved = await saveRes.json()
  if (!saveRes.ok || !saved.success) {
    throw new Error(saved.message || '授权状态写入失败')
  }
  notifyLicenseChanged(saved.data)
  return { decrypted: { ...decrypted, valid }, saved: saved.data }
}

function notifyLicenseChanged(state) {
  setCachedLicenseState(state)
  if (typeof window !== 'undefined') {
    window.dispatchEvent(new CustomEvent('xxgkami-license-changed', { detail: state }))
  }
}

export async function unbindLicense() {
  const res = await fetch(`${LOCAL_API_BASE}/license/unbind`, { method: 'POST' })
  const json = await res.json().catch(() => ({}))
  if (!res.ok || !json.success) {
    throw new Error(json.message || '解绑失败')
  }
  notifyLicenseChanged(json.data)
  return json.data
}
