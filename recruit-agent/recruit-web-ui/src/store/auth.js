import { defineStore } from 'pinia'
import { authApi } from '../api'

export const useAuthStore = defineStore('auth', {
  state: () => ({
    token: localStorage.getItem('recruit_token') || '',
    user: JSON.parse(localStorage.getItem('recruit_user') || 'null')
  }),
  getters: {
    isLogin: (state) => !!state.token,
    permissions: (state) => state.user?.permissions || [],
    roles: (state) => state.user?.roles || []
  },
  actions: {
    async login(form) {
      const data = await authApi.login(form)
      this.token = data.accessToken
      this.user = data.user
      localStorage.setItem('recruit_token', data.accessToken)
      localStorage.setItem('recruit_refresh_token', data.refreshToken)
      localStorage.setItem('recruit_user', JSON.stringify(data.user))
      return data
    },
    async loadMe() {
      const user = await authApi.me()
      this.user = user
      localStorage.setItem('recruit_user', JSON.stringify(user))
      return user
    },
    logout() {
      this.token = ''
      this.user = null
      localStorage.removeItem('recruit_token')
      localStorage.removeItem('recruit_refresh_token')
      localStorage.removeItem('recruit_user')
    },
    has(perm) {
      return this.permissions.includes(perm)
    }
  }
})
