/**
 * Agent 工具分类接口封装 —— 对齐后端 ToolCategoryController（/recruit/tools）。
 * 页面组件只 import 这里的方法。
 */
import request from './request'
import type { Result } from '@/types'

/** 工具视图（比实体多了分类名称） */
export interface AgentTool {
  id: number
  toolCode: string
  toolName: string
  categoryId: number
  categoryName?: string | null
  description?: string | null
  enabled: number
  sort: number
}

/** 分类树节点：children 递归子分类，tools 为直属工具 */
export interface ToolCategoryNode {
  id: number
  parentId: number | null
  code: string
  name: string
  sort: number
  description?: string | null
  children: ToolCategoryNode[]
  tools: AgentTool[]
}

/** 分类树（含每个分类下的工具） */
export function getToolTree(): Promise<Result<ToolCategoryNode[]>> {
  return request.get('/tools/categories')
}

/** 工具列表；categoryId 非空时包含子分类下的工具 */
export function listTools(categoryId?: number | null, enabledOnly?: boolean): Promise<Result<AgentTool[]>> {
  const params: Record<string, unknown> = {}
  if (categoryId != null) params.categoryId = categoryId
  if (enabledOnly) params.enabledOnly = true
  return request.get('/tools', { params })
}
