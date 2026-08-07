import { hasAdminPermission, firstAllowedTab } from './adminPermission.js'

/** 与后端 LicenseService.LICENSE_DENIED_MESSAGE 保持一致 */
export const LICENSE_DENIED_MESSAGE =
  '当前系统未授权，请前往 authorize.xxgkami.com 进行免费授权'

/** 未授权时受限的管理功能（概览/系统信息/设置中的授权页仍可用） */
export const LICENSE_GATED_FEATURES = [
  'keys',
  'pricing',
  'orders',
  'api',
  'api_open',
  'users',
  'notification',
  'maintenance',
  'admins',
  'logs'
]

export const LICENSE_GATED_LABELS = {
  keys: '卡密管理',
  pricing: '定价管理',
  orders: '订单管理',
  api: 'API 管理',
  api_open: 'API 开放中心',
  users: '用户管理',
  notification: '通知管理',
  maintenance: '系统维护',
  admins: '管理员管理',
  logs: '操作日志'
}

export function isLicenseValid(state) {
  if (!state) return false
  if (state.valid !== true && state.valid !== 'true') return false
  if (state.expiresAt) {
    const exp = Date.parse(state.expiresAt)
    if (!Number.isNaN(exp) && exp < Date.now()) return false
  }
  return true
}

export function isFeatureLicensed(featureCode, state) {
  if (!LICENSE_GATED_FEATURES.includes(featureCode)) return true
  return isLicenseValid(state)
}

export function firstLicensedTab(userInfo, state) {
  const order = ['overview', ...LICENSE_GATED_FEATURES, 'settings', 'system_info']
  for (const code of order) {
    if (!hasAdminPermission(userInfo, code)) continue
    if (isFeatureLicensed(code, state)) return code
  }
  return firstAllowedTab(userInfo)
}
