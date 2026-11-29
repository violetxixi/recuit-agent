/**
 * 聊天页邮件卡片接口 —— 对齐后端 MailboxMailController（/recruit/mailbox/mails）。
 * <p>
 * 与「邮件同步」模块不同：这里读取当前用户默认邮箱的实时 IMAP 邮件（只读），
 * 仅用于补齐卡片摘要和打开邮件详情，不会修改已读状态。
 */
import request from './request'
import type { Result } from '@/types'

/** 邮件轻量摘要（含正文片段） */
export interface ImapMailBrief {
  messageNumber: number
  subject?: string
  from?: string
  fromAddress?: string
  sentDate?: string
  seen?: boolean
  snippet?: string
}

/** 邮件详情（IMAP 只读） */
export interface ImapMailDetail {
  messageNumber: number
  subject?: string
  from?: string
  fromAddress?: string
  to?: string
  cc?: string
  sentDate?: string
  seen?: boolean
  contentType?: string
  body?: string
  /** 本地副本详情才返回：是否含附件（1 有 / 0 无） */
  hasAttachment?: number | boolean
  attachments?: string[]
}

/** 批量获取邮件摘要（含正文片段），单次最多 50 封 */
export function getMailBriefs(numbers: number[]): Promise<Result<ImapMailBrief[]>> {
  return request.get('/mailbox/mails/briefs', {
    params: { numbers: numbers.join(',') },
    timeout: 30000,
  })
}

/** 查看指定序号的邮件详情 */
export function getImapMailDetail(messageNumber: number): Promise<Result<ImapMailDetail>> {
  return request.get(`/mailbox/mails/${messageNumber}`, { timeout: 30000 })
}
