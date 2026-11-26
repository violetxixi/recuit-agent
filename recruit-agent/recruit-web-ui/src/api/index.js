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
  status: (id) => http.get(`/mail/accounts/${id}/status`)
}

export const mailApi = {
  page: (params) => http.get('/mails', { params }),
  detail: (id) => http.get(`/mails/${id}`),
  reclassify: (id, data) => http.post(`/mails/${id}/reclassify`, data),
  parse: (id) => http.post(`/mails/${id}/parse`)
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
  decide: (id, data) => http.post(`/matches/${id}/decision`, data)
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
  templates: () => http.get('/invitation-templates')
}
