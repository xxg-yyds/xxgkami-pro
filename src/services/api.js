import { ElMessage } from 'element-plus'

// API服务配置
// 优先使用环境变量中的配置，如果没有则根据环境自动判断
// 开发环境使用 http://localhost:8080/api
// 生产环境使用 /api (通过Nginx反向代理)
const API_BASE_URL = import.meta.env.VITE_API_BASE_URL || '/api';
let isRefreshing = false;
let failedQueue = [];
let authRedirecting = false;

const AUTH_EXPIRED_PATTERNS = [
  '未登录或登录已失效',
  '未登录',
  '登录已失效',
  '登录已过期',
  'Login required',
  'token expired',
  'Unauthorized'
];

function isAuthExpiredMessage(message) {
  if (message == null) return false;
  const text = String(message).trim();
  if (!text) return false;
  return AUTH_EXPIRED_PATTERNS.some((pattern) => text.includes(pattern));
}

function isAuthExpiredPayload(data) {
  if (!data || typeof data !== 'object') return false;
  if (data.code === 401) return true;
  return isAuthExpiredMessage(data.message || data.error || data.msg);
}

function redirectToLoginAfterAuthExpired() {
  if (authRedirecting) return;
  authRedirecting = true;

  const storedUserInfo = localStorage.getItem('userInfo');
  let isAdmin = false;
  if (storedUserInfo) {
    try {
      const u = JSON.parse(storedUserInfo);
      if (u.role === 'admin') isAdmin = true;
    } catch (e) {}
  }

  localStorage.removeItem('token');
  localStorage.removeItem('refreshToken');
  localStorage.removeItem('user');
  localStorage.removeItem('userInfo');
  localStorage.removeItem('isLoggedIn');

  ElMessage.warning('登录已失效，请重新登录');

  if (isAdmin) {
    window.location.href = '/#/admin';
  } else {
    window.location.href = '/#/login';
  }
  window.location.reload();
}

function throwAuthExpired(message = '未登录或登录已失效') {
  redirectToLoginAfterAuthExpired();
  const err = new Error(message);
  err.authExpired = true;
  throw err;
}

async function readResponsePayload(response) {
  const contentType = response.headers.get('content-type') || '';
  if (contentType.includes('application/json')) {
    return await response.json();
  }
  return await response.text();
}

async function parseErrorMessage(response) {
  let errorMsg = `HTTP error! status: ${response.status}`;
  try {
    const payload = await readResponsePayload(response);
    if (typeof payload === 'string') {
      if (payload) errorMsg = payload;
    } else if (payload?.message) {
      errorMsg = payload.message;
    } else if (payload?.error) {
      errorMsg = payload.error;
    }
  } catch (e) {
    // ignore
  }
  return errorMsg;
}

async function finalizeSuccessfulResponse(response) {
  const payload = await readResponsePayload(response);
  if (typeof payload === 'object' && payload !== null && isAuthExpiredPayload(payload)) {
    throwAuthExpired(payload.message || payload.error || '未登录或登录已失效');
  }
  if (typeof payload === 'string' && isAuthExpiredMessage(payload)) {
    throwAuthExpired(payload);
  }
  return payload;
}

const processQueue = (error, token = null) => {
  failedQueue.forEach(prom => {
    if (error) {
      prom.reject(error);
    } else {
      prom.resolve(token);
    }
  });
  failedQueue = [];
};

/**
 * 通用的API请求函数
 */
async function apiRequest(endpoint, options = {}) {
  const url = `${API_BASE_URL}${endpoint}`;
  
  // Get token from storage
  const token = localStorage.getItem('token');
  
  const defaultOptions = {
    method: 'GET',
    headers: {
      'Content-Type': 'application/json',
      ...(token ? { 'Authorization': `Bearer ${token}` } : {})
    },
  };

  const config = { ...defaultOptions, ...options };
  // Merge headers carefully
  config.headers = { ...defaultOptions.headers, ...options.headers };

  // If body is FormData, let the browser set the Content-Type header
  if (options.body instanceof FormData) {
    delete config.headers['Content-Type'];
  }

  try {
    const response = await fetch(url, config);
    
    if (response.status === 401) {
       if (endpoint.includes('/login') || endpoint.includes('/refresh')) {
           throw new Error('Authentication failed');
       }

       if (isRefreshing) {
         return new Promise((resolve, reject) => {
           failedQueue.push({ resolve, reject });
         }).then(async (newToken) => {
           config.headers['Authorization'] = `Bearer ${newToken}`;
           const res = await fetch(url, config);
           if (!res.ok) {
             const errorMsg = await parseErrorMessage(res);
             if (isAuthExpiredMessage(errorMsg)) throwAuthExpired(errorMsg);
             throw new Error(errorMsg);
           }
           return finalizeSuccessfulResponse(res);
         });
       }

       isRefreshing = true;
       const refreshToken = localStorage.getItem('refreshToken');
       
       if (!refreshToken) {
           isRefreshing = false;
           throwAuthExpired('未登录或登录已失效');
       }

       try {
           const refreshResponse = await fetch(`${API_BASE_URL}/auth/refresh`, {
               method: 'POST',
               headers: { 'Content-Type': 'application/json' },
               body: JSON.stringify({ refreshToken })
           });

           const refreshData = await refreshResponse.json();

           if (refreshData.success) {
               const newToken = refreshData.data.token;
               localStorage.setItem('token', newToken);
               if (refreshData.data.refreshToken) {
                   localStorage.setItem('refreshToken', refreshData.data.refreshToken);
               }
               
               processQueue(null, newToken);
               isRefreshing = false;
               
               // Retry original request
               config.headers['Authorization'] = `Bearer ${newToken}`;
               const retryResponse = await fetch(url, config);
               if (!retryResponse.ok) {
                 const errorMsg = await parseErrorMessage(retryResponse);
                 if (isAuthExpiredMessage(errorMsg)) throwAuthExpired(errorMsg);
                 throw new Error(errorMsg);
               }
               return finalizeSuccessfulResponse(retryResponse);
           } else {
               throw new Error('Refresh failed');
           }
       } catch (refreshError) {
           processQueue(refreshError, null);
           isRefreshing = false;
           throwAuthExpired('当前登录已过期，请重新登录');
       }
    }

    // 非 401 但响应体提示未登录（如 CardController 返回 500）
    if (!response.ok) {
      const errorMsg = await parseErrorMessage(response);
      if (isAuthExpiredMessage(errorMsg)) {
        throwAuthExpired(errorMsg);
      }
      throw new Error(errorMsg);
    }

    return finalizeSuccessfulResponse(response);
  } catch (error) {
    if (error?.authExpired) throw error;
    console.error('API request failed:', error);
    throw error;
  }
}

/**
 * 认证API服务
 */
export const authApi = {
  /**
   * 管理员登录
   */
  async loginAdmin(username, password, totpCode) {
    return await apiRequest('/auth/admin/login', {
      method: 'POST',
      body: JSON.stringify({ username, password, totpCode })
    });
  },

  /**
   * 用户登录
   */
  async loginUser(username, password) {
    return await apiRequest('/auth/user/login', {
      method: 'POST',
      body: JSON.stringify({ username, password })
    });
  },

  /**
   * 发送邮箱验证码
   */
  async sendEmailCode(email, type = 'register') {
    return await apiRequest('/auth/email-code', {
      method: 'POST',
      body: JSON.stringify({ email, type })
    });
  },

  /**
   * 用户注册
   */
  async register(data) {
    return await apiRequest('/auth/register', {
      method: 'POST',
      body: JSON.stringify(data)
    });
  },

  /**
   * 绑定注册
   */
  async registerBind(data) {
    return await apiRequest('/auth/register-bind', {
      method: 'POST',
      body: JSON.stringify(data)
    });
  },

  async logout(id, role) {
    return await apiRequest('/auth/logout', {
      method: 'POST',
      body: JSON.stringify({ id, role })
    });
  },

  async updateAdmin(data) {
    return await apiRequest('/auth/admin/update', {
      method: 'POST',
      body: JSON.stringify(data)
    });
  },

  /**
   * 获取当前用户信息
   */
  async getUserInfo() {
    return await apiRequest('/auth/user/info');
  },

  /**
   * 获取TOTP配置信息
   */
  async setupTotp(id) {
    return await apiRequest('/auth/totp/setup', {
      method: 'POST',
      body: JSON.stringify({ id })
    });
  },

  /**
   * 启用TOTP
   */
  async enableTotp(id, secret, code) {
    return await apiRequest('/auth/totp/enable', {
      method: 'POST',
      body: JSON.stringify({ id, secret, code })
    });
  },

  /**
   * 禁用TOTP
   */
  async disableTotp(id) {
    return await apiRequest('/auth/totp/disable', {
      method: 'POST',
      body: JSON.stringify({ id })
    });
  },

  /**
   * 发送重置密码验证码
   */
  async sendResetCode(username, email) {
    return await apiRequest('/auth/reset-code', {
      method: 'POST',
      body: JSON.stringify({ username, email })
    });
  },

  /**
   * 重置密码
   */
  async resetPassword(data) {
    return await apiRequest('/auth/reset-password', {
      method: 'POST',
      body: JSON.stringify(data)
    });
  },

  /**
   * 获取绑定Token
   */
  async getBindToken() {
    return await apiRequest('/auth/bind/token', {
      method: 'GET'
    });
  },

  /**
   * 发送TOTP恢复验证码
   */
  async sendRecoveryCode(username) {
    return await apiRequest('/auth/totp/recovery-code', {
      method: 'POST',
      body: JSON.stringify({ username })
    });
  },

  /**
   * 通过恢复码禁用TOTP
   */
  async disableTotpByRecovery(username, code) {
    return await apiRequest('/auth/totp/disable-by-recovery', {
      method: 'POST',
      body: JSON.stringify({ username, code })
    });
  }
};

/**
 * 系统监控API服务
 */
export const monitorApi = {
  /**
   * 获取数据库状态
   */
  async getDatabaseStatus() {
    return await apiRequest('/monitor/database');
  },

  /**
   * 获取系统资源状态
   */
  async getSystemStatus() {
    return await apiRequest('/monitor/system');
  },

  /**
   * 获取API服务状态
   */
  async getApiStatus() {
    return await apiRequest('/monitor/api');
  },

  /**
   * 获取在线用户信息
   */
  async getOnlineUsers() {
    return await apiRequest('/monitor/users');
  },

  /**
   * 获取所有监控数据
   */
  async getAllMonitorData() {
    return await apiRequest('/monitor/all');
  },

  async checkUpdate() {
    const token = localStorage.getItem('token');
    const url = `${API_BASE_URL}/monitor/check-update`;
    const res = await fetch(url, {
      headers: token ? { Authorization: `Bearer ${token}` } : {}
    });
    const data = await res.json().catch(() => ({}));
    if (!res.ok) {
      throw new Error(data.error || data.message || '检查更新失败');
    }
    return { success: true, data, channel: res.headers.get('X-Update-Channel') };
  },

  async detectUpdatePaths() {
    return await apiRequest('/monitor/update/paths');
  },

  async startOnlineUpdate(payload) {
    return await apiRequest('/monitor/update/start', {
      method: 'POST',
      body: JSON.stringify(payload)
    });
  },

  async getOnlineUpdateStatus() {
    return await apiRequest('/monitor/update/status');
  },

  async getServerLocation() {
    const controller = new AbortController()
    const timeoutId = setTimeout(() => controller.abort(), 45000)
    try {
      return await apiRequest('/monitor/server-location', { signal: controller.signal })
    } finally {
      clearTimeout(timeoutId)
    }
  }
};

/**
 * 用户管理API服务 (管理员)
 */
export const userApi = {
  // 获取用户列表 (分页, 搜索)
  async getUsers(page = 1, size = 10, keyword = '') {
    const params = new URLSearchParams({ page, size });
    if (keyword) params.append('keyword', keyword);
    return await apiRequest(`/admin/users?${params.toString()}`);
  },

  // 创建用户
  async createUser(userData) {
    return await apiRequest('/admin/users', {
      method: 'POST',
      body: JSON.stringify(userData)
    });
  },

  // 更新用户
  async updateUser(id, userData) {
    return await apiRequest(`/admin/users/${id}`, {
      method: 'PUT',
      body: JSON.stringify(userData)
    });
  },

  // 删除用户
  async deleteUser(id) {
    return await apiRequest(`/admin/users/${id}`, {
      method: 'DELETE'
    });
  },

  // 更新用户状态
  async updateUserStatus(id, status) {
    return await apiRequest(`/admin/users/${id}/status`, {
      method: 'PUT',
      body: JSON.stringify({ status })
    });
  }
};

/**
 * 在线用户管理API服务
 */
export const onlineUserApi = {
  /**
   * 用户上线
   */
  async userLogin(userId, username, nickname) {
    return await apiRequest('/online/login', {
      method: 'POST',
      body: JSON.stringify({
        userId: userId.toString(),
        username,
        nickname
      })
    });
  },

  /**
   * 用户下线
   */
  async userLogout(userId) {
    return await apiRequest('/online/logout', {
      method: 'POST',
      body: JSON.stringify({
        userId: userId.toString()
      })
    });
  },

  /**
   * 发送心跳，更新用户活动时间
   */
  async sendHeartbeat(userId) {
    return await apiRequest('/online/heartbeat', {
      method: 'POST',
      body: JSON.stringify({
        userId: userId.toString()
      })
    });
  },

  /**
   * 检查用户是否在线
   */
  async checkUserOnline(userId) {
    return await apiRequest(`/online/check/${userId}`);
  },

  /**
   * 获取在线用户列表
   */
  async getOnlineUsers() {
    return await apiRequest('/online/list');
  }
};

/**
 * 卡密管理API服务
 */
export const cardApi = {
  /**
   * 批量创建卡密
   */
  async createCards(data) {
    return await apiRequest('/cards/admin/create', {
      method: 'POST',
      body: JSON.stringify(data)
    });
  },

  /**
   * 获取所有卡密（一次性全量，仅供导出等低频、需要完整数据集的场景按需调用）
   */
  async getAllCards() {
    return await apiRequest('/cards/admin/all');
  },

  /**
   * 卡密管理列表：真正的服务端分页，只拉取当页数据
   */
  async getCardsPage({ page = 1, pageSize = 10, storageScope = 'all', searchField = 'card_key', keyword = '' } = {}) {
    const params = new URLSearchParams({
      page: String(page),
      pageSize: String(pageSize),
      storageScope,
      searchField
    });
    if (keyword) {
      params.set('keyword', keyword);
    }
    return await apiRequest(`/cards/admin/page?${params.toString()}`);
  },

  /**
   * 跨分页批量勾选："选中已过期的" / "选中已使用的" 等，只返回命中的 {id, storage_type} 列表
   */
  async getIdsByFilter({ storageScope = 'all', searchField = 'card_key', keyword = '', condition } = {}) {
    const params = new URLSearchParams({ storageScope, searchField });
    if (keyword) {
      params.set('keyword', keyword);
    }
    if (condition) {
      params.set('condition', condition);
    }
    return await apiRequest(`/cards/admin/ids-by-filter?${params.toString()}`);
  },

  /**
   * 获取指定API Key的卡密
   */
  async getApiKeyCards(apiKeyId) {
    return await apiRequest(`/cards/apikey/${apiKeyId}`);
  },

  /**
   * 获取卡密使用趋势
   */
  async getUsageTrend(days = 7) {
    return await apiRequest(`/cards/trend?days=${days}`);
  },

  /**
   * 使用卡密
   */
  async useCard(cardKey, deviceId = 'Unknown', ipAddress = '') {
    return await apiRequest('/cards/use', {
      method: 'POST',
      body: JSON.stringify({ 
        card_key: cardKey,
        device_id: deviceId,
        ip_address: ipAddress
      })
    });
  },

  /**
   * 获取用户的卡密
   */
  async getUserCards(userId) {
    return await apiRequest(`/cards/user/${userId}`);
  },

  /**
   * 删除卡密
   */
  async deleteCard(cardId, storageType = 'encrypted') {
    const st = encodeURIComponent(storageType || 'encrypted');
    return await apiRequest(`/cards/${cardId}?storage_type=${st}`, {
      method: 'DELETE'
    });
  },

  /**
   * 管理员：批量删除卡密（可与单条相同的权限；含已使用/已过期等）
   */
  async batchDeleteCards(ids, storageTypes = null) {
    const body = storageTypes
      ? {
          ids: ids.map((id, i) => ({
            id,
            storage_type: storageTypes[i] || 'encrypted'
          }))
        }
      : { ids };
    return await apiRequest('/cards/admin/batch-delete', {
      method: 'POST',
      body: JSON.stringify(body)
    });
  },

  /**
   * 管理员：批量解绑机器码（all=true 时对全库）
   */
  async batchUnbindCards({ ids = null, storageTypes = null, all = false } = {}) {
    const body = { all: !!all };
    if (!all && ids?.length) {
      body.ids = storageTypes
        ? ids.map((id, i) => ({ id, storage_type: storageTypes[i] || 'encrypted' }))
        : ids;
    }
    return await apiRequest('/cards/admin/batch-unbind', {
      method: 'POST',
      body: JSON.stringify(body)
    });
  },

  /**
   * 管理员：批量加时/扣时（all=true 时对全库）
   */
  async batchAdjustCards({ ids = null, storageTypes = null, all = false, adjust_direction, adjust_unit, adjust_amount }) {
    const body = {
      all: !!all,
      adjust_direction,
      adjust_unit,
      adjust_amount
    };
    if (!all && ids?.length) {
      body.ids = storageTypes
        ? ids.map((id, i) => ({ id, storage_type: storageTypes[i] || 'encrypted' }))
        : ids;
    }
    return await apiRequest('/cards/admin/batch-adjust', {
      method: 'POST',
      body: JSON.stringify(body)
    });
  },

  /**
   * 管理员：编辑卡密
   */
  async updateCard(cardId, data) {
    return await apiRequest(`/cards/admin/${cardId}`, {
      method: 'PUT',
      body: JSON.stringify(data)
    });
  },

  /**
   * 管理员：暂停(2) / 恢复启用(1)
   */
  async updateAdminStatus(cardId, status, storageType = 'encrypted') {
    return await apiRequest(`/cards/admin/${cardId}/status`, {
      method: 'PATCH',
      body: JSON.stringify({ status, storage_type: storageType })
    });
  },

  /**
   * 公开页：查询卡密是否已绑定机器码（无需登录）
   */
  async publicMachineBindQuery(cardKey) {
    return await apiRequest('/public/cards/machine-bind/query', {
      method: 'POST',
      body: JSON.stringify({ card_key: cardKey })
    });
  },

  /**
   * 公开页：解绑机器码与设备 ID（无需登录，须已绑定）
   */
  async publicMachineUnbind(cardKey, machineCode) {
    const body = { card_key: cardKey }
    if (machineCode != null && String(machineCode).trim()) {
      body.machine_code = String(machineCode).trim()
    }
    return await apiRequest('/public/cards/machine-bind/unbind', {
      method: 'POST',
      body: JSON.stringify(body)
    });
  },

  /**
   * 管理员：从文件解析后的卡密列表导入（简单卡密）
   */
  async importCards(payload) {
    return await apiRequest('/cards/admin/import', {
      method: 'POST',
      body: JSON.stringify(payload)
    });
  }
};

/**
 * 管理员账号与日志 API
 */
export const adminApi = {
  async listAccounts() {
    return await apiRequest('/admin/accounts');
  },

  async listPermissionCodes() {
    return await apiRequest('/admin/accounts/permissions');
  },

  async createAccount(data) {
    return await apiRequest('/admin/accounts', {
      method: 'POST',
      body: JSON.stringify(data)
    });
  },

  async updateAccount(id, data) {
    return await apiRequest(`/admin/accounts/${id}`, {
      method: 'PUT',
      body: JSON.stringify(data)
    });
  },

  async deleteAccount(id) {
    return await apiRequest(`/admin/accounts/${id}`, {
      method: 'DELETE'
    });
  },

  async listLogs(params = {}) {
    const qs = new URLSearchParams();
    if (params.keyword) qs.set('keyword', params.keyword);
    if (params.operation_type) qs.set('operation_type', params.operation_type);
    if (params.page) qs.set('page', String(params.page));
    if (params.pageSize) qs.set('pageSize', String(params.pageSize));
    const query = qs.toString();
    return await apiRequest(`/admin/logs${query ? `?${query}` : ''}`);
  }
};

/**
 * 系统设置API服务
 */
export const settingsApi = {
  /**
   * 获取所有设置
   */
  async getAllSettings() {
    return await apiRequest('/settings/all');
  },

  /**
   * 批量保存设置
   */
  async saveSettings(settings) {
    return await apiRequest('/settings/save', {
      method: 'POST',
      body: JSON.stringify(settings)
    });
  },

  /**
   * 发送测试邮件
   */
  async sendTestEmail(to, settings = {}) {
    return await apiRequest('/settings/email/test', {
      method: 'POST',
      body: JSON.stringify({ to, ...settings })
    });
  }
};

/**
 * 用户统计API服务
 */
export const statsApi = {
  /**
   * 获取仪表盘统计数据
   */
  async getDashboardStats() {
    return await apiRequest('/stats/dashboard');
  },

  /**
   * 获取用户活跃度统计
   */
  async getUserActivityStats(period = '7d') {
    let days = period;
    // 如果传入的是 '7d' 格式，提取数字
    if (typeof period === 'string' && period.endsWith('d')) {
        days = period.replace('d', '');
    }
    return await apiRequest(`/stats/user-activity?days=${days}`);
  },

  /**
   * 获取卡片使用趋势
   */
  async getCardUsageTrends(period = '7') {
    const days = parseInt(period);
    return await apiRequest(`/cards/trend?days=${days}`);
  }
};

/**
 * 订单API服务
 */
export const orderApi = {
  /**
   * 创建订单
   */
  async createOrder(data) {
    return await apiRequest('/orders', {
      method: 'POST',
      body: JSON.stringify(data)
    });
  },

  /**
   * 获取用户订单列表
   * @param {number} userId 
   */
  async getOrders(userId) {
    return await apiRequest(`/orders?userId=${userId}`);
  },

  /**
   * 获取所有订单（管理员）
   */
  async getAllOrders(params = {}) {
    // Filter out empty params
    const queryParams = {};
    Object.keys(params).forEach(key => {
        if (params[key] !== null && params[key] !== '' && params[key] !== undefined) {
            queryParams[key] = params[key];
        }
    });
    const queryString = new URLSearchParams(queryParams).toString();
    return await apiRequest(`/orders/admin/all?${queryString}`);
  },

  /**
   * 更新订单状态（管理员）
   */
  async updateOrderStatus(orderNo, status) {
    return await apiRequest('/orders/admin/updateStatus', {
      method: 'POST',
      body: JSON.stringify({ orderNo, status })
    });
  }
};

/**
 * API Key管理服务
 */
export const apiKeyApi = {
  async getAllApiKeys() {
    return await apiRequest('/admin/apikeys');
  },

  async createApiKey(data) {
    return await apiRequest('/admin/apikeys', {
      method: 'POST',
      body: JSON.stringify(data)
    });
  },

  async updateApiKey(id, data) {
    return await apiRequest(`/admin/apikeys/${id}`, {
      method: 'PUT',
      body: JSON.stringify(data)
    });
  },

  async deleteApiKey(id) {
    return await apiRequest(`/admin/apikeys/${id}`, {
      method: 'DELETE'
    });
  },

  async assignUser(id, userId) {
    return await apiRequest(`/admin/apikeys/${id}/users`, {
      method: 'POST',
      body: JSON.stringify({ userId })
    });
  },

  async unassignUser(id, userId) {
    return await apiRequest(`/admin/apikeys/${id}/users/${userId}`, {
      method: 'DELETE'
    });
  },

  async getAllUsers() {
    return await apiRequest('/admin/users?size=9999');
  }
};

/**
 * 开放平台 Token 管理（管理员 JWT）
 */
export const openPlatformTokenApi = {
  async list() {
    return await apiRequest('/admin/open-platform-tokens');
  },

  async create(data) {
    return await apiRequest('/admin/open-platform-tokens', {
      method: 'POST',
      body: JSON.stringify(data)
    });
  },

  async revoke(id) {
    return await this.delete(id)
  },

  async delete(id) {
    return await apiRequest(`/admin/open-platform-tokens/${id}`, {
      method: 'DELETE'
    });
  }
};

/**
 * 开放平台全局参数加密设置（管理员 JWT）
 */
export const openApiEncryptionApi = {
  async getConfig() {
    return await apiRequest('/admin/open-api-encryption');
  },

  async saveConfig(data) {
    return await apiRequest('/admin/open-api-encryption', {
      method: 'PUT',
      body: JSON.stringify(data),
    });
  },
};

/**
 * 远程公告API服务（管理员 JWT）
 */
export const announcementApi = {
  async getSettings() {
    return await apiRequest('/admin/announcement');
  },

  async saveSettings(data) {
    return await apiRequest('/admin/announcement', {
      method: 'PUT',
      body: JSON.stringify(data)
    });
  },

  async uploadImage(file) {
    const formData = new FormData();
    formData.append('file', file);
    return await apiRequest('/admin/announcement/upload-image', {
      method: 'POST',
      body: formData
    });
  },

  /** 按当前编辑中的表单内容（未必已保存）实时预览对外接口的返回样例 */
  async preview({ format, title, content, enabled }) {
    const params = new URLSearchParams();
    params.set('format', format || 'json');
    if (title) params.set('title', title);
    if (content) params.set('content', content);
    params.set('enabled', enabled ? 'true' : 'false');
    return await apiRequest(`/admin/announcement/preview?${params.toString()}`);
  },

  /** 对外公开接口（无需鉴权） */
  async getPublic(format) {
    const query = format ? `?format=${encodeURIComponent(format)}` : '';
    return await apiRequest(`/announcement/public${query}`);
  }
};

/**
 * 测速页面API服务（管理员 JWT）：Gitee/GitHub/授权站/官方网站 的定时检测结果
 */
export const speedTestApi = {
  async getTargets() {
    return await apiRequest('/admin/speedtest/targets');
  },

  async getLatest() {
    return await apiRequest('/admin/speedtest/latest');
  },

  async getHistory(targetKey, limit = 144) {
    const params = new URLSearchParams();
    params.set('targetKey', targetKey);
    params.set('limit', String(limit));
    return await apiRequest(`/admin/speedtest/history?${params.toString()}`);
  },

  async checkNow() {
    return await apiRequest('/admin/speedtest/check-now', {
      method: 'POST'
    });
  }
};

/**
 * 卡密定价API服务
 */
export const pricingApi = {
  getAllPricing() {
    return apiRequest('/pricing');
  },
  
  addPricing(data) {
    return apiRequest('/pricing', {
      method: 'POST',
      body: JSON.stringify(data)
    });
  },
  
  updatePricing(id, data) {
    return apiRequest(`/pricing/${id}`, {
      method: 'PUT',
      body: JSON.stringify(data)
    });
  },
  
  deletePricing(id) {
    return apiRequest(`/pricing/${id}`, {
      method: 'DELETE'
    });
  }
};

/**
 * 用户个人信息API服务
 */
export const userProfileApi = {
  /**
   * 获取个人信息
   */
  async getProfile() {
    return await apiRequest('/user/profile');
  },

  /**
   * 更新个人信息
   */
  async updateProfile(data) {
    return await apiRequest('/user/profile', {
      method: 'PUT',
      body: JSON.stringify(data)
    });
  },

  /**
   * 上传头像
   */
  async uploadAvatar(file) {
    const formData = new FormData();
    formData.append('file', file);
    return await apiRequest('/user/avatar', {
      method: 'POST',
      body: formData
    });
  },

  /**
   * 修改密码
   */
  async changePassword(oldPassword, newPassword) {
    return await apiRequest('/user/password', {
      method: 'POST',
      body: JSON.stringify({ oldPassword, newPassword })
    });
  },

  /**
   * 获取社交账号绑定列表
   */
  async getSocialBindings() {
    return await apiRequest('/user/social');
  },

  /**
   * 绑定社交账号
   */
  async bindSocial(token) {
    return await apiRequest('/user/social/bind', {
      method: 'POST',
      body: JSON.stringify({ token })
    });
  },

  /**
   * 解绑社交账号
   */
  async unbindSocial(type) {
    return await apiRequest('/user/social/unbind', {
      method: 'POST',
      body: JSON.stringify({ type })
    });
  }
};

/**
 * 系统维护API服务
 */
export const maintenanceApi = {
  /**
   * 获取维护状态
   */
  async getStatus() {
    return await apiRequest('/maintenance/status');
  },

  /**
   * 更新维护设置
   */
  async updateSettings(settings) {
    return await apiRequest('/maintenance/update', {
      method: 'POST',
      body: JSON.stringify(settings)
    });
  },

  /**
   * 创建备份
   */
  async createBackup() {
    return await apiRequest('/backup/create', {
        method: 'POST'
    });
  },

  /**
   * 清理缓存
   */
  async clearCache() {
    return await apiRequest('/maintenance/clear-cache', {
        method: 'POST'
    });
  },

  /**
   * 清理日志
   */
  async clearLogs() {
    return await apiRequest('/maintenance/clear-logs', {
        method: 'POST'
    });
  }
};

/**
 * 首次安装向导 API
 */
export const setupApi = {
  async getStatus() {
    return await apiRequest('/setup/status')
  },
  async getEnvironment() {
    return await apiRequest('/setup/environment')
  },
  async testMysql(payload) {
    return await apiRequest('/setup/mysql/test', {
      method: 'POST',
      body: JSON.stringify(payload)
    })
  },
  async checkKamiDb(payload) {
    return await apiRequest('/setup/mysql/check-db', {
      method: 'POST',
      body: JSON.stringify(payload)
    })
  },
  async analyzeMerge(payload) {
    return await apiRequest('/setup/mysql/analyze-merge', {
      method: 'POST',
      body: JSON.stringify(payload)
    })
  },
  async analyzeMergeConfigured() {
    return await apiRequest('/setup/mysql/analyze-merge-configured', { method: 'POST' })
  },
  async installConfigured(payload) {
    return await apiRequest('/setup/mysql/install-configured', {
      method: 'POST',
      body: JSON.stringify(payload)
    })
  },
  async installDatabase(payload) {
    return await apiRequest('/setup/mysql/install', {
      method: 'POST',
      body: JSON.stringify(payload)
    })
  },
  async completeSetup(meta = {}) {
    return await apiRequest('/setup/complete', {
      method: 'POST',
      body: JSON.stringify(meta)
    })
  },
  async completeVersionUpgrade(meta = {}) {
    return await apiRequest('/setup/version-upgrade/complete', {
      method: 'POST',
      body: JSON.stringify(meta)
    })
  },
  async startSqlTranslate(payload = { sqlSeries: '56' }) {
    return await apiRequest('/setup/sql/translate', {
      method: 'POST',
      body: JSON.stringify(payload)
    })
  },
  async getSqlTranslateStatus() {
    return await apiRequest('/setup/sql/translate/status')
  }
}

/**
 * 支付API服务
 */
export const paymentApi = {
  /**
   * 发起支付
   */
  async createPayment(data) {
    return await apiRequest('/payment/pay', {
      method: 'POST',
      body: JSON.stringify(data)
    });
  }
};

export default {
  authApi,
  monitorApi,
  onlineUserApi,
  cardApi,
  settingsApi,
  statsApi,
  orderApi,
  apiKeyApi,
  userApi,
  userProfileApi,
  maintenanceApi,
  pricingApi,
  paymentApi,
  setupApi
};