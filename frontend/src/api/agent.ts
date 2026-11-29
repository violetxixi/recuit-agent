/**
 * Agent 写操作确认接口封装 —— 对齐后端 AgentConfirmationController。
 * <p>
 * 模型调用写工具时不会立即执行，而是返回待确认动作；
 * 用户在聊天页确认后才真正落库，取消/超时则不执行。
 */
import request from './request'
import type { Result } from '@/types'

/** 待确认动作（后端不返回执行参数，避免泄露内部细节） */
export interface PendingAction {
  id: string
  toolCode: string
  message: string
  /** 过期时间（epoch millis） */
  expireAt: number
}

/** 查询某会话待确认动作（刷新页面后恢复卡片） */
export function listPendingActions(sessionId?: number | null): Promise<Result<PendingAction[]>> {
  return request.get('/agent/confirmations', { params: sessionId ? { sessionId } : {} })
}

/** 确认执行 */
export function approvePendingAction(id: string): Promise<Result<any>> {
  return request.post(`/agent/confirmations/${id}/approve`)
}

/** 取消执行 */
export function rejectPendingAction(id: string): Promise<Result<void>> {
  return request.post(`/agent/confirmations/${id}/reject`)
}
