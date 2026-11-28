/**
 * AI 面试邀约接口封装 —— 对齐后端 InterviewController（/recruit/interviews）。
 * <p>
 * 所有接口身份取自 JWT，前端不传 userId；后端按 user_id 做行级校验。
 * 候选人邮件里的确认/拒绝链接是后端匿名 HTML 页面，不经过本文件。
 */
import request from './request'
import type { Result } from '@/types'

/** 候选面试时间段 */
export interface InterviewSlot {
  slotId: number
  start: string
  end: string
  label: string
}

/** 面试邀约记录 */
export interface InterviewInvitation {
  id: number
  resumeId: number
  jdId: number
  matchId?: number | null
  agentModelId?: number | null

  resumeName?: string
  jdTitle?: string

  candidateName?: string
  candidateEmail: string
  interviewerEmail?: string
  score: number

  /** PENDING_CONFIRM/CONFIRMED/MEETING_CREATED/REJECTED/EXPIRED/CANCELLED/FAILED */
  status: string

  slots: InterviewSlot[]
  confirmedSlot?: number | null
  scheduledStart?: string | null
  scheduledEnd?: string | null

  meetingUrl?: string | null
  meetingCode?: string | null
  meetingCreatedAt?: string | null

  inviteSentAt?: string | null
  confirmedAt?: string | null
  rejectedAt?: string | null
  cancelledAt?: string | null

  lastError?: string | null
  createTime?: string
  updateTime?: string
}

/** 邀约设置 */
export interface InterviewSetting {
  autoInviteEnabled: boolean
  scoreThreshold: number
  defaultScoreThreshold?: number
}

/** 操作日志 */
export interface InterviewLog {
  id: number
  action: string
  detail?: string | null
  createTime?: string
}

/** 通用分页返回结构（对齐后端 PageResult） */
export interface PageResult<T> {
  page: number
  size: number
  total: number
  pages: number
  records: T[]
}

/** 查询当前用户邀约设置 */
export function getInterviewSetting(): Promise<Result<InterviewSetting>> {
  return request.get('/interviews/settings')
}

/** 更新邀约设置（提交一次完整表单） */
export function updateInterviewSetting(data: InterviewSetting): Promise<Result<InterviewSetting>> {
  return request.put('/interviews/settings', data)
}

/** 分页查询邀约（status 为空表示全部） */
export function listInterviews(params: {
  status?: string
  page?: number
  size?: number
}): Promise<Result<PageResult<InterviewInvitation>>> {
  return request.get('/interviews', { params })
}

/** 邀约详情 */
export function getInterview(id: number): Promise<Result<InterviewInvitation>> {
  return request.get(`/interviews/${id}`)
}

/** 邀约操作日志 */
export function listInterviewLogs(id: number): Promise<Result<InterviewLog[]>> {
  return request.get(`/interviews/${id}/logs`)
}

/** 手动发起邀约（按匹配结果 id） */
export function inviteInterview(matchId: number): Promise<Result<InterviewInvitation>> {
  return request.post('/interviews/invite', { matchId }, { timeout: 60000 })
}

/** 重新发送邀约邮件 */
export function resendInterview(id: number): Promise<Result<InterviewInvitation>> {
  return request.post(`/interviews/${id}/resend`, null, { timeout: 60000 })
}

/** 取消邀约 */
export function cancelInterview(id: number): Promise<Result<InterviewInvitation>> {
  return request.post(`/interviews/${id}/cancel`)
}

/** 失败重试 */
export function retryInterview(id: number): Promise<Result<InterviewInvitation>> {
  return request.post(`/interviews/${id}/retry`)
}
