/**
 * AI 面试接口封装。
 * <p>
 * 分两组：
 * 1) 招聘方接口（/interviews/{invitationId}/ai-interview）：需登录，前端不传 userId；
 * 2) 候选人接口（/interviews/public/ai/{token}）：免登录，仅凭 token 访问。
 * <p>
 * 出题与评分都由后端调用大模型，耗时可能达到几十秒，因此统一放宽超时时间。
 */
import request from './request'
import type { Result } from '@/types'

/** 单轮问答 */
export interface AiInterviewQa {
  roundNo: number
  question: string
  answer?: string | null
  askedAt?: string | null
  answeredAt?: string | null
}

/** 评分报告（四维各 0-25，总分 0-100） */
export interface AiInterviewReport {
  score: number
  technicalScore: number
  projectScore: number
  communicationScore: number
  fitScore: number
  summary?: string | null
  strengths?: string | null
  risks?: string | null
  suggestion?: string | null
}

/** 招聘方视角的面试场次 */
export interface AiInterviewSession {
  id: number
  invitationId: number
  resumeId?: number | null
  jdId?: number | null
  jdTitle?: string | null
  candidateName?: string | null
  candidateEmail?: string | null
  /** CREATED / IN_PROGRESS / COMPLETED / CANCELLED / EXPIRED */
  status: string
  totalRounds: number
  answeredRounds: number
  currentRound: number
  expireAt?: string | null
  startedAt?: string | null
  finishedAt?: string | null
  /** 候选人免登录面试链接 */
  roomUrl: string
  createTime?: string | null
  qaList: AiInterviewQa[]
  report?: AiInterviewReport | null
}

/** 候选人视角的面试状态 */
export interface AiInterviewPublicState {
  candidateName?: string | null
  jdTitle?: string | null
  status: string
  totalRounds: number
  answeredRounds: number
  currentRound: number
  currentQuestion?: string | null
  expireAt?: string | null
  startedAt?: string | null
  finishedAt?: string | null
  qaList: AiInterviewQa[]
  report?: AiInterviewReport | null
}

// ==================== 招聘方接口 ====================

/** 为指定面试邀约创建（或复用）AI 面试场次 */
export function createAiInterview(invitationId: number): Promise<Result<AiInterviewSession>> {
  return request.post(`/interviews/${invitationId}/ai-interview`, null, { timeout: 60000 })
}

/** 查询指定邀约的 AI 面试详情（未创建时 data 为 null） */
export function getAiInterview(invitationId: number): Promise<Result<AiInterviewSession | null>> {
  return request.get(`/interviews/${invitationId}/ai-interview`)
}

/** 取消 AI 面试（候选人链接随即失效） */
export function cancelAiInterview(invitationId: number): Promise<Result<AiInterviewSession>> {
  return request.post(`/interviews/${invitationId}/ai-interview/cancel`)
}

// ==================== 候选人接口（免登录） ====================

/**
 * 免登录接口的请求配置：不携带 Authorization。
 * 候选人浏览器里可能残留其他账号的过期 token，携带后会被后端 JwtAuthFilter 直接判 401。
 */
const PUBLIC_OPTS = { skipAuth: true, timeout: 120000 } as any

/** 查询面试状态 */
export function getPublicAiInterview(token: string): Promise<Result<AiInterviewPublicState>> {
  return request.get(`/interviews/public/ai/${encodeURIComponent(token)}`, PUBLIC_OPTS)
}

/** 开始面试（生成第一题） */
export function startPublicAiInterview(token: string): Promise<Result<AiInterviewPublicState>> {
  return request.post(`/interviews/public/ai/${encodeURIComponent(token)}/start`, null, PUBLIC_OPTS)
}

/** 提交本轮回答（返回下一题或最终报告） */
export function answerPublicAiInterview(token: string, answer: string): Promise<Result<AiInterviewPublicState>> {
  return request.post(
    `/interviews/public/ai/${encodeURIComponent(token)}/answer`,
    { answer },
    PUBLIC_OPTS,
  )
}

/** 提前结束并生成报告 */
export function finishPublicAiInterview(token: string): Promise<Result<AiInterviewPublicState>> {
  return request.post(`/interviews/public/ai/${encodeURIComponent(token)}/finish`, null, PUBLIC_OPTS)
}
