/**
 * 认证状态管理 —— Pinia store。
 * <p>
 * 状态持久化：所有字段写到 localStorage（key 前缀 recruit.auth.*），
 * 页面刷新后自动恢复，避免 SPA 刷新丢失登录态。
 * <p>
 * 重要：user 里的 role 决定前端权限判断（isRoot），一旦 user 缺失/role 为空，
 * ROOT 账号也会被前端当成 USER。因此：
 * 1) setUser 对无效值做保护，不会把 undefined 写进 localStorage；
 * 2) hydrate() 在"有 token 但本地没有可信 user"时调 /auth/me 重新拉取身份。
 */
import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import type { CurrentUser } from '@/types'

const LS_ACCESS = 'recruit.auth.accessToken'
const LS_REFRESH = 'recruit.auth.refreshToken'
const LS_USER   = 'recruit.auth.user'

/** 是否是有效用户信息：必须含 id / username / role */
function isValidUser(u: any): u is CurrentUser {
  return !!u && typeof u === 'object' && u.id != null && !!u.username && !!u.role
}

/** 从 localStorage 读取 user；旧版本残留的 "undefined"/缺字段数据统一视为无效 */
function readPersistedUser(): CurrentUser | null {
  const raw = localStorage.getItem(LS_USER)
  if (!raw) return null
  try {
    const u = JSON.parse(raw)
    return isValidUser(u) ? u : null
  } catch {
    return null
  }
}

export const useAuthStore = defineStore('auth', () => {
  const accessToken  = ref<string | null>(localStorage.getItem(LS_ACCESS))
  const refreshToken = ref<string | null>(localStorage.getItem(LS_REFRESH))
  const user         = ref<CurrentUser | null>(readPersistedUser())
  /** 是否正在执行 refresh（防止多个 401 并发触发多次 refresh） */
  const refreshing   = ref(false)
  /** 是否已用 /auth/me 校准过身份，避免每次路由跳转都发请求 */
  const hydrated     = ref(isValidUser(user.value))

  const isLoggedIn = computed(() => !!accessToken.value)
  const isRoot     = computed(() => user.value?.role === 'ROOT')

  function setTokens(access: string, refresh: string) {
    accessToken.value  = access
    refreshToken.value = refresh
    localStorage.setItem(LS_ACCESS, access)
    localStorage.setItem(LS_REFRESH, refresh)
  }

  /**
   * 写入当前用户信息。
   * 传 null / undefined / 缺字段的对象时直接忽略——避免 JSON.stringify(undefined)
   * 把 "undefined" 写进 localStorage，导致下次启动 user 解析失败、ROOT 被误判成 USER。
   */
  function setUser(u?: CurrentUser | null) {
    if (!isValidUser(u)) {
      console.warn('[auth] setUser 收到无效用户信息，已忽略：', u)
      return
    }
    user.value = u
    hydrated.value = true
    localStorage.setItem(LS_USER, JSON.stringify(u))
  }

  /**
   * 用本地 accessToken 调 /auth/me 校准用户身份。
   * 场景：升级前登录的旧会话只有 token、localStorage 里没有 user（或 role 为空），
   * 此时前端会把 ROOT 当成 USER，导致模型管理的编辑/删除按钮被禁用。
   */
  async function hydrate() {
    if (!accessToken.value) return
    if (hydrated.value && isValidUser(user.value)) return
    try {
      // 动态 import：request.ts → stores/auth，若这里静态 import api/auth 会形成循环依赖
      const { me } = await import('@/api/auth')
      const body = await me()
      setUser(body.data)
    } catch {
      // /auth/me 失败（token 失效等）由 request.ts 的 401 流程统一处理，这里不重复弹错，
      // 标记 hydrated 防止路由守卫里无限重试
      hydrated.value = true
    }
  }

  function clear() {
    accessToken.value  = null
    refreshToken.value = null
    user.value         = null
    hydrated.value     = false
    localStorage.removeItem(LS_ACCESS)
    localStorage.removeItem(LS_REFRESH)
    localStorage.removeItem(LS_USER)
  }

  return {
    accessToken, refreshToken, user, refreshing, hydrated,
    isLoggedIn, isRoot, setTokens, setUser, hydrate, clear,
  }
})
