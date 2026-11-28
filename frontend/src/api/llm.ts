/**
 * 模型管理接口封装 —— 对齐后端 LlmModelController / LlmChatController。
 * 页面组件只 import 这里的方法。
 */
import request from './request'
import type { Result } from '@/types'

export interface LlmModel {
  id: number
  modelId: string
  modelName: string
  modelType: string      // BUILTIN / CUSTOM
  modelScope: string     // BUILTIN / PLATFORM / PRIVATE
  status: string         // ENABLED / DISABLED
  apiBase: string
  apiKey: string         // 后端脱敏返回 ****
  categoryId: number | null
  categoryName: string | null
  isActive: number       // 0/1
  remark?: string
  createdBy?: number | null
  createTime?: string
  updateTime?: string
}

export interface LlmModelSaveReq {
  modelId: string
  modelName: string
  apiBase: string
  apiKey?: string        // 空表示不修改原密钥
  modelScope?: string    // ROOT 可选，USER 会被强制 PRIVATE
  categoryId?: number | null
  status?: string
  remark?: string
}

export interface LlmChatReq {
  prompt: string
  /** 目标会话 id；首次对话不传，后端自动新建并返回 */
  sessionId?: number | null
}
/** 对话返回：sessionId 用于把多轮消息归入同一会话 */
export interface LlmChatResp {
  sessionId: number | null
  reply: string
}
export interface LlmModelTestReq { apiBase: string; apiKey: string; modelId: string }

/** 列表（自动按当前用户可见性过滤，后端做的） */
export function listModels(categoryId?: number): Promise<Result<LlmModel[]>> {
  return request.get('/llm/models', { params: categoryId ? { categoryId } : {} })
}
/** 详情（自己可见的才返回，别人的 PRIVATE → 403） */
export function getModel(id: number): Promise<Result<LlmModel>> {
  return request.get(`/llm/models/${id}`)
}
/** 新增 */
export function createModel(data: LlmModelSaveReq): Promise<Result<LlmModel>> {
  return request.post('/llm/models', data)
}
/** 修改 */
export function updateModel(id: number, data: LlmModelSaveReq): Promise<Result<LlmModel>> {
  return request.put(`/llm/models/${id}`, data)
}
/** 删除 */
export function deleteModel(id: number): Promise<Result<void>> {
  return request.delete(`/llm/models/${id}`)
}
/** 激活为当前对话模型（可见就能激活，不要求所有权） */
export function activateModel(id: number): Promise<Result<void>> {
  return request.put(`/llm/models/${id}/activate`)
}
/** 连接测试（临时调用，不走 DB） */
export function testConnection(data: LlmModelTestReq): Promise<Result<any>> {
  return request.post('/llm/models/test', data)
}
/** 对话：模型可能先调工具再总结，本地 7B 可能耗时 1-3 分钟，单独放宽超时；对话内容后端自动落库 */
export function chat(data: LlmChatReq): Promise<Result<LlmChatResp>> {
  return request.post('/llm/chat', data, { timeout: 300000 })
}
