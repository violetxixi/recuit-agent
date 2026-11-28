/**
 * 全局类型定义：对齐后端 Result<T> 返回结构。
 * 后端约定：code=0 成功，401 认证失败，403 权限不足，其他业务错误码。
 */
export interface Result<T> {
  code: number
  message: string
  data: T
}

/** 当前登录用户信息（后端 AuthController /auth/me 返回） */
export interface CurrentUser {
  id: number
  username: string
  role: string // "ROOT" | "USER"
}

/** 登录成功返回体 */
export interface LoginData {
  accessToken: string
  refreshToken: string
  user: CurrentUser
}
