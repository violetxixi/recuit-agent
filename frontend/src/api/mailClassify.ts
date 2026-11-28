/**
 * 邮件自动分类（简历识别）接口封装 —— 对齐后端 MailClassifyController（/recruit/mail-classify）。
 * <p>
 * 所有接口身份取自 JWT，前端不传 userId；后端按 user_id 做行级校验。
 */
import request from './request'
import type { Result } from '@/types'

/** 分类记录（列表项） */
export interface ClassificationRecord {
  id: number
  mailId: number
  mailboxId: number

  subject?: string | null
  fromName?: string | null
  fromAddr?: string | null
  attachmentNames?: string | null
  snippet?: string | null
  receivedAt?: string | null

  /** AI 初步判定：1=简历 0=非简历 null=无法判定 */
  aiIsResume?: number | null
  /** 最终结果：1=简历 0=非简历 null=待审核 */
  isResume?: number | null
  confidence?: number
  /** RULE / LLM / NONE */
  judgeSource?: string
  reason?: string | null
  matchedRules?: string | null
  /** AUTO_APPROVED / PENDING_REVIEW / MANUAL_APPROVED / MANUAL_REJECTED */
  status: string
  modelId?: string | null
  costMs?: number
  syncedToResume?: number
  reviewTime?: string | null
  createTime?: string | null
}

/** 分类详情：附带解密后的邮件正文 */
export interface ClassificationDetail extends ClassificationRecord {
  mailboxEmail?: string | null
  toAddr?: string | null
  sentAt?: string | null
  body?: string | null
}

/** 分类效果统计 */
export interface ClassifyStats {
  total: number
  autoApproved: number
  pendingReview: number
  manualReviewed: number
  resumeCount: number
  nonResumeCount: number
  autoAccuracy?: number | null
  accuracySample: number
  avgCostMs?: number | null
}

/** 通用分页返回结构（对齐后端 PageResult） */
export interface PageResult<T> {
  page: number
  size: number
  total: number
  pages: number
  records: T[]
}

/** 分页查询分类记录，status 为空表示全部 */
export function listClassifications(params: {
  status?: string
  page?: number
  size?: number
}): Promise<Result<PageResult<ClassificationRecord>>> {
  return request.get('/mail-classify', { params })
}

/** 分类详情（含解密正文） */
export function getClassificationDetail(id: number): Promise<Result<ClassificationDetail>> {
  return request.get(`/mail-classify/${id}`)
}

/** 人工审核：确认该邮件是简历 / 非简历 */
export function reviewClassification(
  id: number,
  isResume: boolean,
): Promise<Result<ClassificationDetail>> {
  return request.post(`/mail-classify/${id}/review`, { isResume })
}

/** 分类效果统计 */
export function getClassifyStats(): Promise<Result<ClassifyStats>> {
  return request.get('/mail-classify/stats')
}
