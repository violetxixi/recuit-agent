/**
 * Axios 请求封装 —— 整个前端唯一的 axios 实例。
 * <p>
 * 拦截器职责：
 * 1) 请求拦截：自动注入 Authorization: Bearer <accessToken>
 * 2) 响应拦截：统一处理 code ≠ 0 → Element Plus ElMessage 报错；
 *              401 → 自动尝试 refresh（用 refreshToken 换一对新 token 后重放原请求）；
 *              refresh 也失败 → 强制跳 /login 并清 localStorage
 * <p>
 * 业务 API 模块只 import 这个 instance 并调用，不自己 new axios。
 * 页面组件只 import 业务 API 模块的方法，不直接 import 这里。
 */
import axios, { type AxiosInstance, type AxiosRequestConfig, type AxiosResponse, type InternalAxiosRequestConfig } from 'axios'
import { ElMessage } from 'element-plus'
import type { Result } from '@/types'
import { useAuthStore } from '@/stores/auth'
import router from '@/router'

// Vite dev 模式走 proxy，baseURL 留空让浏览器同源请求；
// 生产部署时（dist 放到 nginx）也走同源，这里留空就行。
// 如需要直连后端（不走 proxy），改成 'http://localhost:8080/recruit'。
const instance: AxiosInstance = axios.create({
  baseURL: '/recruit',
  timeout: 15000,
})

// ========== 请求拦截器 ==========
instance.interceptors.request.use(
  (config: InternalAxiosRequestConfig) => {
    const auth = useAuthStore()
    const token = auth.accessToken
    // skipAuth：候选人 AI 面试等免登录接口不携带 Authorization，
    // 避免浏览器里残留的过期 token 被 JwtAuthFilter 直接判 401，影响匿名访问
    const skipAuth = (config as InternalAxiosRequestConfig & { skipAuth?: boolean }).skipAuth
    if (token && !skipAuth) {
      config.headers.Authorization = `Bearer ${token}`
    }
    return config
  },
  (error) => Promise.reject(error),
)

// ========== 响应拦截器 ==========
// 关键点：返回 AxiosResponse.data（即 Result<T>），业务侧拿到就是 {code, message, data}
// 401 场景：区分"access 过期但 refresh 还有效"和"refresh 也过期/根本没有 refresh"
instance.interceptors.response.use(
  async (response: AxiosResponse) => {
    const body: Result<any> = response.data

    // HTTP 200 但业务 code ≠ 0
    if (body.code !== 0) {
      // 401 认证失败：尝试 refresh
      if (body.code === 401) {
        const auth = useAuthStore()
        if (auth.refreshToken && !auth.refreshing) {
          return tryRefreshThenRetry(response.config)
        } else {
          forceLogout('登录已过期')
          return Promise.reject(new Error(body.message || '未登录'))
        }
      }
      // 403 权限不足：不自动处理，提示即可（可能是 ROOT 操作被 USER 调了）
      ElMessage.error(body.message || '操作失败')
      return Promise.reject(new Error(body.message))
    }
    return body
  },
  (error) => {
    // HTTP 层 500 / 网络错误 / CORS 被拦截
    if (error.response?.status === 401) {
      forceLogout('未登录')
    } else {
      ElMessage.error(error.response?.data?.message || error.message || '网络错误')
    }
    return Promise.reject(error)
  },
)

/** 用 refreshToken 换一对新 token，成功后重放原请求；失败则强制登出 */
let refreshSubscribers: Array<(token: string) => void> = []
function tryRefreshThenRetry(failedConfig: AxiosRequestConfig) {
  const auth = useAuthStore()
  if (auth.refreshing) {
    // 多个请求同时 401，加入队列等 refresh 完成后统一重放
    return new Promise((resolve) => {
      refreshSubscribers.push((newToken: string) => {
        failedConfig.headers!.Authorization = `Bearer ${newToken}`
        resolve(instance.request(failedConfig))
      })
    })
  }
  auth.refreshing = true
  const originalRefresh = auth.refreshToken

  // 动态 import 避免循环依赖（stores/auth → api/auth → request → stores/auth）
  return import('@/api/auth').then(async ({ refresh }) => {
    try {
      const body = await refresh({ refreshToken: originalRefresh! })
      auth.setTokens(body.data.accessToken, body.data.refreshToken)
      auth.refreshing = false
      // 通知队列
      refreshSubscribers.forEach((cb) => cb(body.data.accessToken))
      refreshSubscribers = []
      // 重放原请求
      failedConfig.headers!.Authorization = `Bearer ${body.data.accessToken}`
      return instance.request(failedConfig)
    } catch {
      auth.refreshing = false
      refreshSubscribers = []
      forceLogout('登录已过期，请重新登录')
      return Promise.reject(new Error('refresh failed'))
    }
  })
}

function forceLogout(msg: string) {
  const auth = useAuthStore()
  auth.clear()
  ElMessage.error(msg)
  if (router.currentRoute.value.path !== '/login') {
    router.push({ path: '/login', query: { redirect: router.currentRoute.value.fullPath } })
  }
}

export default instance
export type { Result }
