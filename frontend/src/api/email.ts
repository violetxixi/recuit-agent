/**
 * 邮箱绑定接口封装 —— 对齐后端 EmailController（/recruit/user/email）。
 * 一个账号最多绑定 5 个邮箱，每个邮箱只能绑定一个账号；
 * 绑定 / 解绑 / 设为默认 都必须携带发往目标邮箱的验证码（用途隔离）。
 * 页面组件只 import 这里的方法，不直连 axios。
 */
import request from './request'
import type { Result } from '@/types'

/** 验证码用途：与后端 EmailCodeService 的常量保持一致 */
export type MailPurpose = 'BIND' | 'UNBIND' | 'DEFAULT'

/** 单个邮箱绑定信息（IMAP 密码后端恒为脱敏 ****） */
export interface MailboxInfo {
  email: string
  verified: number
  /** 1=默认邮箱：Agent 邮件工具与 IMAP 配置只作用于默认邮箱 */
  isDefault?: number
  imapHost?: string | null
  imapPort?: number | null
  imapSsl?: number | null
  imapUsername?: string | null
  imapPassword?: string | null
  createTime?: string
  updateTime?: string
}

/** 发送验证码结果：未配置 SMTP 时 sent=false 且返回 devCode（开发模式） */
export interface SendCodeResult {
  sent: boolean
  message: string
  devCode?: string | null
}

export interface ImapConfigReq {
  imapHost: string
  imapPort: number
  imapSsl?: boolean
  imapUsername?: string
  /** 为空或 **** 表示不修改原密码 */
  imapPassword?: string
}

export interface ImapTestResult {
  success: boolean
  message: string
}

/** 当前用户全部邮箱（默认邮箱排最前）；未绑定时为空数组 */
export function listMailboxes(): Promise<Result<MailboxInfo[]>> {
  return request.get('/user/email')
}

/** 默认邮箱信息（兼容旧接口）；未绑定 data 为 null */
export function getMailbox(): Promise<Result<MailboxInfo | null>> {
  return request.get('/user/email/current')
}

/** 发送验证码；purpose 决定验证码可用于绑定 / 解绑 / 设为默认 */
export function sendCode(email: string, purpose: MailPurpose = 'BIND'): Promise<Result<SendCodeResult>> {
  return request.post('/user/email/code', { email, purpose })
}

/** 校验验证码并绑定新邮箱（首个邮箱自动成为默认邮箱） */
export function bindEmail(email: string, code: string): Promise<Result<MailboxInfo>> {
  return request.post('/user/email/bind', { email, code })
}

/** 解绑邮箱（需验证码）；解绑默认邮箱后后端自动提升最早的剩余邮箱为默认 */
export function unbindEmail(email: string, code: string): Promise<Result<void>> {
  return request.post('/user/email/unbind', { email, code })
}

/** 设为默认邮箱（需验证码） */
export function setDefaultMailbox(email: string, code: string): Promise<Result<MailboxInfo>> {
  return request.put('/user/email/default', { email, code })
}

/** 保存默认邮箱的 IMAP 连接配置 */
export function saveImapConfig(data: ImapConfigReq): Promise<Result<MailboxInfo>> {
  return request.put('/user/email/imap-config', data)
}

/** IMAP 连接测试（结果在 data.success 中，业务失败不抛 HTTP 错误） */
export function testImap(data: ImapConfigReq): Promise<Result<ImapTestResult>> {
  return request.post('/user/email/imap-test', data)
}
