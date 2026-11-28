/**
 * 认证相关接口封装 —— 页面组件只 import 这里的方法，不直连 axios。
 */
import request from './request'
import type { Result, LoginData, CurrentUser } from '@/types'

export interface LoginReq { username: string; password: string }
export interface RefreshReq { refreshToken: string }
export interface RegisterReq { username: string; password: string }
/** 注册接口返回体（后端 RegisterResponse：只有用户基础信息，不含 token） */
export interface RegisterResult { userId: number; username: string; role: string }

/** 登录 */
export function login(data: LoginReq): Promise<Result<LoginData>> {
  return request.post('/auth/login', data)
}
/** 注册（只创建账号，不发 token；需要自动登录请在注册成功后再调 login） */
export function register(data: RegisterReq): Promise<Result<RegisterResult>> {
  return request.post('/auth/register', data)
}
/** 刷新 token */
export function refresh(data: RefreshReq): Promise<Result<LoginData>> {
  return request.post('/auth/refresh', data)
}
/** 登出（服务端把 accessToken jti 加黑名单，refreshToken 作废） */
export function logout(refreshToken: string): Promise<Result<void>> {
  return request.post('/auth/logout', { refreshToken })
}
/** 获取当前登录用户 */
export function me(): Promise<Result<CurrentUser>> {
  return request.get('/auth/me')
}
