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

  /** 面试方式：ONLINE 视频 / ONSITE 现场 */
  interviewMode?: 'ONLINE' | 'ONSITE'
  /** 现场面试地点 */
  location?: string | null
  /** 给候选人的补充说明 */
  note?: string | null
  /** 候选人确认截止时间 */
  expireAt?: string | null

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

/** 发起邀约时的自定义时间段（ISO 本地时间：YYYY-MM-DDTHH:mm:ss） */
export interface InterviewSlotReq {
  start: string
  end: string
}

/** 发起邀约请求：matchId 或 resumeId + jdId 二选一 */
export interface InterviewCreateReq {
  matchId?: number
  resumeId?: number
  jdId?: number
  interviewMode?: 'ONLINE' | 'ONSITE'
  location?: string
  note?: string
  slots?: InterviewSlotReq[]
}

/** 重复邀约预校验结果 */
export interface InterviewDuplicate {
  exists: boolean
  invitationId?: number
  status?: string
}

/** 各状态数量（缺失状态后端补 0） */
export type InterviewStats = Record<string, number>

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

/** 分页查询邀约（status / keyword 为空表示不过滤） */
export function listInterviews(params: {
  status?: string
  keyword?: string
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

/** 手动发起邀约（完整请求：对象 + 方式 + 地点 + 时间段 + 说明） */
export function createInterview(data: InterviewCreateReq): Promise<Result<InterviewInvitation>> {
  return request.post('/interviews/invite', data, { timeout: 60000 })
}

/** 兼容旧调用：按匹配结果 id 发起邀约 */
export function inviteInterview(matchId: number): Promise<Result<InterviewInvitation>> {
  return createInterview({ matchId })
}

/** 重复邀约预校验（选择岗位 + 候选人后即时调用） */
export function checkInterview(resumeId: number, jdId: number): Promise<Result<InterviewDuplicate>> {
  return request.get('/interviews/check', { params: { resumeId, jdId } })
}

/** 各状态邀约数量（看板卡片） */
export function getInterviewStats(): Promise<Result<InterviewStats>> {
  return request.get('/interviews/stats')
}

/** 重新发送 / 重新邀约（可传新的候选时间段；不传时后端使用默认时间段） */
export function resendInterview(id: number, data?: InterviewCreateReq): Promise<Result<InterviewInvitation>> {
  return request.post(`/interviews/${id}/resend`, data, { timeout: 60000 })
}

/** 取消邀约 */
export function cancelInterview(id: number): Promise<Result<InterviewInvitation>> {
  return request.post(`/interviews/${id}/cancel`)
}

/** 失败重试 */
export function retryInterview(id: number): Promise<Result<InterviewInvitation>> {
  return request.post(`/interviews/${id}/retry`)
}
