/**
 * Agent 记忆管理接口封装 —— 对齐后端 MemoryController（/recruit/memories）。
 * <p>
 * 记忆由对话链路自动捕获：短期对话记忆、长期用户偏好、关键信息三层；
 * 本模块只负责管理操作（查看/编辑/删除/标记永久/导出/清空），所有接口身份取自 JWT。
 */
import request from './request'
import type { Result } from '@/types'

/** 记忆类型：短期对话 / 长期偏好 / 关键信息 */
export type MemoryType = 'SHORT_TERM' | 'LONG_TERM' | 'KEY_FACT'

/** 单条记忆（对齐后端 AgentMemory 实体） */
export interface AgentMemoryItem {
  id: number
  sessionId?: number | null
  memoryType: MemoryType | string
  content: string
  keywords?: string | null
  /** 重要度 1-5 */
  importance?: number
  /** 1=永久保留，0=临时（参与 90 天过期清理） */
  permanent?: number
  accessCount?: number
  lastAccessTime?: string | null
  expireTime?: string | null
  createTime?: string
  updateTime?: string
}

/** 编辑记忆入参（字段可选，只更新传入的字段） */
export interface MemoryUpdatePayload {
  content?: string
  importance?: number
  permanent?: number
}

/** 通用分页返回结构（对齐后端 PageResult） */
export interface MemoryPageResult {
  page: number
  size: number
  total: number
  pages: number
  records: AgentMemoryItem[]
}

/** 分页查询当前用户记忆（可按类型、关键词过滤） */
export function listMemories(params: {
  type?: string
  keyword?: string
  page?: number
  size?: number
}): Promise<Result<MemoryPageResult>> {
  return request.get('/memories', { params })
}

/** 编辑记忆内容/重要度/永久保留标记 */
export function updateMemory(id: number, payload: MemoryUpdatePayload): Promise<Result<AgentMemoryItem>> {
  return request.put(`/memories/${id}`, payload)
}

/** 删除单条记忆 */
export function deleteMemory(id: number): Promise<Result<void>> {
  return request.delete(`/memories/${id}`)
}

/** 导出当前用户全部记忆（前端组装 JSON 文件下载） */
export function exportMemories(): Promise<Result<AgentMemoryItem[]>> {
  return request.get('/memories/export')
}

/** 清空当前用户全部记忆，返回删除条数 */
export function clearMemories(): Promise<Result<number>> {
  return request.delete('/memories')
}
