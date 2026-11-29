/**
 * 独立邮件同步接口封装 —— 对齐后端 MailSyncController（/recruit/mail-sync）。
 * <p>
 * 该模块只服务于"邮件同步"页面，Agent 不调用、也无权访问；
 * 所有接口身份取自 JWT，前端不传 userId，后端按邮箱/邮件做行级权限校验。
 */
import request from './request'
import type { Result } from '@/types'

/** 单个邮箱的同步状态 */
export interface SyncAccount {
  mailboxId: number
  email: string
  /** 1=默认邮箱（Agent 邮件工具使用） */
  isDefault?: number
  /** 是否已配置 IMAP（未配置时不能同步） */
  imapConfigured: boolean
  /** IDLE / SYNCING / SUCCESS / FAILED */
  syncStatus: string
  lastSyncAt?: string | null
  lastUid?: number | null
  /** 本地已缓存邮件数 */
  messageCount: number
  syncError?: string | null
}

/** 一次同步的结果摘要 */
export interface SyncResultData {
  mode: 'FULL' | 'INCREMENTAL'
  fetched: number
  lastUid: number
  message: string
}

/** 邮件列表项（不含正文） */
export interface MailMessageItem {
  id: number
  subject?: string | null
  fromName?: string | null
  fromAddr?: string | null
  sentAt?: string | null
  receivedAt?: string | null
  snippet?: string | null
  /** 1=含附件 */
  hasAttachment?: number
  /** 1=本地已读 */
  isRead?: number
  sizeBytes?: number
}

/** 邮件详情（正文为后端解密后的明文） */
export interface MailMessageDetail extends MailMessageItem {
  mailboxEmail?: string | null
  toAddr?: string | null
  body?: string | null
  /** 附件文件名列表（后端由 attachment_names 拆分） */
  attachments?: string[] | null
}

/** 通用分页返回结构（对齐后端 PageResult） */
export interface PageResult<T> {
  page: number
  size: number
  total: number
  pages: number
  records: T[]
}

/** 当前用户全部邮箱的同步状态 */
export function listSyncAccounts(): Promise<Result<SyncAccount[]>> {
  return request.get('/mail-sync/accounts')
}

/** 手动同步：full=true 全量重扫，false 增量 */
export function syncMailbox(mailboxId: number, full = false): Promise<Result<SyncResultData>> {
  // 同步需要逐封拉取正文，可能持续几十秒；默认 15s 超时会被前端误判为失败，
  // 这里单独放宽到 300s（后端仍在继续执行，且页面会轮询同步状态）
  return request.post(`/mail-sync/accounts/${mailboxId}/sync`, null, {
    params: { full },
    timeout: 300000,
  })
}

/** 按邮箱分页查询本地邮件 */
export function listMessages(
  mailboxId: number,
  params: { keyword?: string; page?: number; size?: number },
): Promise<Result<PageResult<MailMessageItem>>> {
  return request.get(`/mail-sync/accounts/${mailboxId}/messages`, { params })
}

/** 邮件详情（正文解密返回） */
export function getMessageDetail(id: number): Promise<Result<MailMessageDetail>> {
  return request.get(`/mail-sync/messages/${id}`)
}

/** 删除本地副本（不影响服务端邮件） */
export function deleteLocalMessage(id: number): Promise<Result<void>> {
  return request.delete(`/mail-sync/messages/${id}`)
}
