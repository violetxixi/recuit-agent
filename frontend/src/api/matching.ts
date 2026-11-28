/**
 * 简历-岗位匹配接口封装 —— 对齐后端 MatchController（/recruit/matches）。
 * 评分权重按用户独立保存；resumeIds 为空表示对全部已解析简历批量匹配。
 */
import request from './request'
import type { Result } from '@/types'
import type { PageResult } from './jobs'

/** 五维权重 */
export interface MatchWeight {
  educationWeight: number
  experienceWeight: number
  skillWeight: number
  dutyWeight: number
  requirementWeight: number
}

/** 匹配结果项 */
export interface MatchResultItem {
  id: number
  resumeId: number
  jdId: number
  resumeName?: string
  jdTitle?: string
  totalScore: number
  educationScore: number
  experienceScore: number
  skillScore: number
  dutyScore: number
  requirementScore: number
  matchedPoints: string[]
  unmatchedPoints: string[]
  summary?: string
  createTime?: string
  updateTime?: string
}

/** 执行匹配请求 */
export interface MatchRunReq {
  jdId: number
  resumeIds?: number[]
}

/** 查询当前用户权重（未配置返回默认值） */
export function getWeights(): Promise<Result<MatchWeight>> {
  return request.get('/matches/weights')
}

/** 更新权重 */
export function updateWeights(data: MatchWeight): Promise<Result<MatchWeight>> {
  return request.put('/matches/weights', data)
}

/** 执行匹配：单条或批量，匹配计算在规则层，通常很快；仍放宽超时以容忍大批量 */
export function runMatch(data: MatchRunReq): Promise<Result<MatchResultItem[]>> {
  return request.post('/matches/run', data, { timeout: 120000 })
}

/** 分页查询匹配结果（可按 JD 过滤） */
export function listMatches(params: { jdId?: number; page?: number; size?: number }): Promise<Result<PageResult<MatchResultItem>>> {
  return request.get('/matches', { params })
}

/** 匹配结果详情 */
export function getMatch(id: number): Promise<Result<MatchResultItem>> {
  return request.get(`/matches/${id}`)
}

/** 删除匹配结果 */
export function deleteMatch(id: number): Promise<Result<void>> {
  return request.delete(`/matches/${id}`)
}
