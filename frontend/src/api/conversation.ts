/**
 * 会话/历史消息接口封装 —— 对齐后端 ConversationController（/recruit/conversations）。
 * 页面组件只 import 这里的方法，不直连 axios。
 */
import request from './request'
import type { Result } from '@/types'

/** 会话列表项（对应后端 SessionVO） */
export interface SessionItem {
  id: number
  title: string
  status: string            // ACTIVE / ARCHIVED
  messageCount: number
  lastMessagePreview?: string | null
  lastMessageAt?: string | null
  createTime?: string
  updateTime?: string
}

/** 单条历史消息（对应后端 MessageVO） */
export interface ConversationMessage {
  id: number
  sessionId: number
  role: 'USER' | 'ASSISTANT' | 'SYSTEM' | 'TOOL'
  content: string
  createTime?: string
}

/** 后端分页结构：page / size / total / pages / records */
export interface PageResult<T> {
  page: number
  size: number
  total: number
  pages: number
  records: T[]
}

/** 当前用户的会话列表（按最后更新时间倒序） */
export function listSessions(page = 1, size = 50, status?: string): Promise<Result<PageResult<SessionItem>>> {
  return request.get('/conversations', { params: { page, size, ...(status ? { status } : {}) } })
}

/** 会话内消息分页（后端按 id 正序，即时间正序） */
export function listMessages(sessionId: number, page = 1, size = 200): Promise<Result<PageResult<ConversationMessage>>> {
  return request.get(`/conversations/${sessionId}/messages`, { params: { page, size } })
}
