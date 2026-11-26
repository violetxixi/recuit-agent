import http from './http'

export const authApi = {
  login: (data) => http.post('/auth/login', data),
  me: () => http.get('/auth/me'),
  password: (data) => http.post('/auth/password', data)
}

export const accountApi = {
  list: () => http.get('/mail/accounts'),
  create: (data) => http.post('/mail/accounts', data),
  update: (id, data) => http.put(`/mail/accounts/${id}`, data),
  remove: (id) => http.delete(`/mail/accounts/${id}`),
  sync: (id) => http.post(`/mail/accounts/${id}/sync`),
  status: (id) => http.get(`/mail/accounts/${id}/status`),
  oauthUrl: () => http.get('/mail/oauth/authorize-url')
}

export const mailApi = {
  page: (params) => http.get('/mails', { params }),
  detail: (id) => http.get(`/mails/${id}`),
  reclassify: (id, data) => http.post(`/mails/${id}/reclassify`, data),
  parse: (id) => http.post(`/mails/${id}/parse`),
  updateTags: (id, tags) => http.put(`/mails/${id}/tags`, { tags })
}

export const resumeApi = {
  page: (params) => http.get('/resumes', { params }),
  detail: (id) => http.get(`/resumes/${id}`),
  confirm: (id, data) => http.post(`/resumes/${id}/confirm`, data || {})
}

export const jobApi = {
  list: (params) => http.get('/jobs', { params }),
  detail: (id) => http.get(`/jobs/${id}`)
}

export const matchApi = {
  page: (params) => http.get('/matches', { params }),
  detail: (id) => http.get(`/matches/${id}`),
  decide: (id, data) => http.post(`/matches/${id}/decision`, data),
  batch: (data) => http.post('/matches/batch', data)
}

export const invitationApi = {
  page: (params) => http.get('/invitations', { params }),
  detail: (id) => http.get(`/invitations/${id}`),
  draft: (data) => http.post('/invitations/draft', data),
  submit: (id) => http.post(`/invitations/${id}/submit`),
  approve: (id, data) => http.post(`/invitations/${id}/approve`, data),
  send: (id) => http.post(`/invitations/${id}/send`),
  cancel: (id) => http.post(`/invitations/${id}/cancel`),
  preview: (id) => http.get(`/invitations/${id}/preview`),
  templates: () => http.get('/invitation-templates'),
  batchDraft: (data) => http.post('/invitations/batch-draft', data),
  batchSend: (data) => http.post('/invitations/batch-send', data)
}

export const approvalApi = {
  page: (params) => http.get('/approvals', { params }),
  pendingCount: () => http.get('/approvals/pending-count'),
  detail: (id) => http.get(`/approvals/${id}`),
  handle: (id, data) => http.post(`/approvals/${id}/handle`, data)
}

export const mcpApi = {
  servers: () => http.get('/mcp/servers'),
  saveServer: (data) => http.post('/mcp/servers', data),
  removeServer: (id) => http.delete(`/mcp/servers/${id}`),
  health: (id) => http.post(`/mcp/servers/${id}/health`),
  discover: (id) => http.post(`/mcp/servers/${id}/discover`),
  tools: (serverId) => http.get('/mcp/tools', { params: { serverId } }),
  authorize: (id, data) => http.post(`/mcp/tools/${id}/authorize`, data || {}),
  offline: (id) => http.post(`/mcp/tools/${id}/offline`)
}

export const agentApi = {
  tools: () => http.get('/agent/tools'),
  saveTool: (data) => http.post('/agent/tools', data),
  publish: (id) => http.post(`/agent/tools/${id}/publish`),
  offline: (id) => http.post(`/agent/tools/${id}/offline`),
  invocations: (params) => http.get('/agent/invocations', { params }),
  sessions: () => http.get('/agent/sessions'),
  messages: (sessionNo) => http.get(`/agent/sessions/${sessionNo}/messages`)
}

export const publicApi = {
  view: (token) => http.get(`/public/invitations/${token}`),
  respond: (token, data) => http.post(`/public/invitations/${token}/respond`, data)
}
