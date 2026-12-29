const jsonHeaders = { 'Content-Type': 'application/json' }

async function request(url, options = {}) {
  let response
  try {
    response = await fetch(url, { ...options, signal: AbortSignal.timeout(15000) })
  } catch (cause) {
    throw new Error(cause.name === 'TimeoutError' ? '请求超时，请刷新牌桌确认结果后再操作' : '网络连接失败，请检查网络后重试')
  }
  const body = await response.json().catch(() => ({}))
  if (!response.ok) {
    const error = new Error(body.message || (response.status >= 500
      ? '服务暂时不可用，请稍后重试' : `请求失败（${response.status}）`))
    error.status = response.status
    error.code = body.code
    throw error
  }
  return body
}

export const api = {
  createAccount: (nickname) => request('/api/accounts', {
    method: 'POST', headers: jsonHeaders, body: JSON.stringify({ nickname })
  }),
  loginAccount: (nickname, loginCode) => request('/api/accounts/login', {
    method: 'POST', headers: jsonHeaders, body: JSON.stringify({ nickname, loginCode })
  }),
  accountProfile: (accountId, accountToken) => request(`/api/accounts/${accountId}`, {
    headers: { 'X-Account-Token': accountToken }
  }),
  activeAccountSeat: (accountId, accountToken) => request(`/api/accounts/${accountId}/active-seat`, {
    headers: { 'X-Account-Token': accountToken }
  }),
  // loginCode 为空时服务端随机生成（省略即保持原行为）
  rotateAccountLoginCode: (accountId, accountToken, loginCode) => request(`/api/accounts/${accountId}/login-code`, {
    method: 'POST', headers: { ...jsonHeaders, 'X-Account-Token': accountToken },
    body: JSON.stringify({ loginCode: loginCode || null })
  }),
  settings: () => request('/api/settings'),
  listTables: () => request('/api/tables'),
  // bombPot 为空时关闭，开启时传 { interval, blinds }。
  // sevenTwoBB 在建桌时确定，省略或 0 关闭，朋友桌可选 1–10 个大盲。
  createTable: (payload) => request('/api/tables', {
    method: 'POST', headers: jsonHeaders, body: JSON.stringify(payload)
  }),
  joinTable: (tableId, nickname, buyIn, account) => request(`/api/tables/${tableId}/join`, {
    method: 'POST', headers: jsonHeaders, body: JSON.stringify({ nickname, buyIn,
      accountId: account?.accountId, accountToken: account?.accountToken })
  }),
  changeSeat: (tableId, playerId, reconnectToken, seat) => request(`/api/tables/${tableId}/seat`, {
    method: 'POST', headers: jsonHeaders, body: JSON.stringify({ playerId, reconnectToken, seat })
  }),
  reconnect: (tableId, playerId, reconnectToken) => request(`/api/tables/${tableId}/reconnect`, {
    method: 'POST', headers: jsonHeaders, body: JSON.stringify({ playerId, reconnectToken })
  }),
  // 朋友局 players[].honors 为本桌已结算的公开统计，AI 桌及旧版响应允许为空。
  getTable: (tableId, playerId, reconnectToken) => request(`/api/tables/${tableId}?${new URLSearchParams({ playerId, reconnectToken })}`),
  advice: (tableId, playerId, reconnectToken) => request(`/api/tables/${tableId}/advice?${new URLSearchParams({ playerId, reconnectToken })}`),
  pause: (tableId, playerId, reconnectToken, paused) => request(`/api/tables/${tableId}/pause`, {
    method: 'POST', headers: jsonHeaders, keepalive: true, body: JSON.stringify({ playerId, reconnectToken, paused })
  }),
  cancelAutoStart: (tableId, playerId, reconnectToken, handNumber) => request(`/api/tables/${tableId}/cancel-auto-start`, {
    method: 'POST', headers: jsonHeaders, body: JSON.stringify({ playerId, reconnectToken, handNumber })
  }),
  start: (tableId, playerId, reconnectToken, handNumber, manual) => request(`/api/tables/${tableId}/start`, {
    method: 'POST', headers: jsonHeaders, body: JSON.stringify({ playerId, reconnectToken, handNumber, manual })
  }),
  leave: (tableId, playerId, reconnectToken) => request(`/api/tables/${tableId}/leave`, {
    method: 'POST', headers: jsonHeaders, body: JSON.stringify({ playerId, reconnectToken })
  }),
  act: (tableId, playerId, reconnectToken, type, raiseTo) => request(`/api/tables/${tableId}/actions`, {
    method: 'POST', headers: jsonHeaders, body: JSON.stringify({ playerId, reconnectToken, type, raiseTo })
  }),
  planChips: (tableId, playerId, reconnectToken, plan) => request(`/api/tables/${tableId}/chips/plan`, {
    method: 'POST', headers: jsonHeaders, body: JSON.stringify({ ...plan, playerId, reconnectToken })
  }),
  topUp: (tableId, playerId, reconnectToken, amount) => request(`/api/tables/${tableId}/chips/top-up`, {
    method: 'POST', headers: jsonHeaders, body: JSON.stringify({ playerId, reconnectToken, amount })
  }),
  rebuy: (tableId, playerId, reconnectToken, amount) => request(`/api/tables/${tableId}/chips/rebuy`, {
    method: 'POST', headers: jsonHeaders, body: JSON.stringify({ playerId, reconnectToken, amount })
  }),
  cashOut: (tableId, playerId, reconnectToken, amount) => request(`/api/tables/${tableId}/chips/cash-out`, {
    method: 'POST', headers: jsonHeaders, body: JSON.stringify({ playerId, reconnectToken, amount })
  }),
  emote: (tableId, playerId, reconnectToken, emoteId, targetPlayerId) => request(`/api/tables/${tableId}/emotes`, {
    method: 'POST', headers: jsonHeaders, body: JSON.stringify({ playerId, reconnectToken, emoteId, targetPlayerId })
  }),
  runVote: (tableId, playerId, reconnectToken, handNumber, agree) => request(`/api/tables/${tableId}/run-vote`, {
    method: 'POST', headers: jsonHeaders, body: JSON.stringify({ playerId, reconnectToken, handNumber, agree })
  }),
  showCards: (tableId, playerId, reconnectToken) => request(`/api/tables/${tableId}/show-cards`, {
    method: 'POST', headers: jsonHeaders, body: JSON.stringify({ playerId, reconnectToken })
  }),
  // 本局试算：只有创建人能开关，打开后所有人都能看到
  settle: (tableId, playerId, reconnectToken, open) => request(`/api/tables/${tableId}/settlement`, {
    method: 'POST', headers: jsonHeaders, body: JSON.stringify({ playerId, reconnectToken, open })
  }),
  // 鱿鱼赔付结算：鱿鱼补码后调用，把欠款付给有标记的玩家
  settleSquid: (tableId, playerId, reconnectToken) => request(`/api/tables/${tableId}/squid/settle`, {
    method: 'POST', headers: jsonHeaders, body: JSON.stringify({ playerId, reconnectToken })
  }),
  adminSettings: (token) => request('/api/admin/settings', {
    headers: { 'X-Admin-Token': token }
  }),
  updateAdminSettings: (token, settings) => request('/api/admin/settings', {
    method: 'PUT', headers: { ...jsonHeaders, 'X-Admin-Token': token },
    body: JSON.stringify(settings)
  }),
  adminTables: (token) => request('/api/admin/tables', {
    headers: { 'X-Admin-Token': token }
  }),
  deleteAdminTable: (token, tableId) => request(`/api/admin/tables/${tableId}`, {
    method: 'DELETE', headers: { 'X-Admin-Token': token }
  }),
  adminAccounts: (token) => request('/api/admin/accounts', {
    headers: { 'X-Admin-Token': token }
  }),
  // patch 可含 nickname / loginCode / mappedName，省略的字段保持不变
  updateAdminAccount: (token, accountId, { nickname, loginCode, mappedName }) => request(`/api/admin/accounts/${accountId}`, {
    method: 'PATCH', headers: { ...jsonHeaders, 'X-Admin-Token': token },
    body: JSON.stringify({ nickname, loginCode, mappedName })
  }),
  deleteAdminAccount: (token, accountId) => request(`/api/admin/accounts/${accountId}`, {
    method: 'DELETE', headers: { 'X-Admin-Token': token }
  })
}

