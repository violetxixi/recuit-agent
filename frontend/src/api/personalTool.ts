/**
 * 个人工具扩展接口封装 —— 对齐后端 PersonalToolController / PersonalMcpServerController。
 * <p>
 * 路径前缀（含 context-path）：/recruit/personal-tools
 * 所有接口身份取自 JWT，后端按用户隔离；凭据返回时统一脱敏为 ****。
 */
import request from './request'
import type { Result } from '@/types'

/** 工具类型：外部 HTTP 接口 / MCP 远端工具 / 自定义函数 */
export type ToolType = 'HTTP' | 'MCP' | 'FUNCTION'

/** 参数定义（与后端 ParamDefinition 对齐） */
export interface ParamDefinition {
  name: string
  type: 'string' | 'integer' | 'number' | 'boolean' | 'object' | 'array'
  required?: boolean
  description?: string
  defaultValue?: any
}

/** 个人工具 */
export interface PersonalToolItem {
  id: number
  toolCode: string
  toolName: string
  toolType: ToolType
  description?: string | null
  params: ParamDefinition[]
  config: Record<string, any>
  hasSecret: boolean
  secretMasked: string
  enabled: boolean
  needConfirm: boolean
  timeoutMs: number
  callCount?: number
  lastCallTime?: string | null
  lastCallSuccess?: boolean | null
  createTime?: string
  updateTime?: string
}

/** 新增/编辑个人工具入参 */
export interface PersonalToolPayload {
  toolCode: string
  toolName: string
  toolType: ToolType
  description?: string
  params: ParamDefinition[]
  config: Record<string, any>
  secret?: string
  enabled: boolean
  needConfirm: boolean
  timeoutMs: number
}

/** MCP 服务器 */
export interface McpServerItem {
  id: number
  serverName: string
  endpointUrl: string
  transport: string
  authType: 'NONE' | 'BEARER' | 'API_KEY' | string
  authHeader?: string | null
  hasSecret: boolean
  secretMasked: string
  enabled: boolean
  status: 'UNKNOWN' | 'CONNECTED' | 'ERROR' | string
  remoteServerName?: string | null
  remoteServerVersion?: string | null
  protocolVersion?: string | null
  lastConnectTime?: string | null
  lastError?: string | null
  createTime?: string
  updateTime?: string
}

/** 新增/编辑 MCP 服务器入参 */
export interface McpServerPayload {
  serverName: string
  endpointUrl: string
  authType: 'NONE' | 'BEARER' | 'API_KEY'
  authHeader?: string
  secret?: string
  enabled: boolean
}

/** MCP 远端工具快照 */
export interface McpToolItem {
  id: number
  serverId: number
  name: string
  description?: string | null
  inputSchema?: any
  enabled: boolean
  lastSyncTime?: string | null
}

/** 个人工具调用日志 */
export interface PersonalToolCallLogItem {
  id: number
  toolId?: number | null
  toolCode?: string | null
  toolType?: string | null
  success: number
  elapsedMs: number
  requestSummary?: string | null
  responseSummary?: string | null
  errorMessage?: string | null
  sessionId?: number | null
  createTime?: string
}

/** 通用分页结构（对齐后端 PageResult） */
export interface ToolPageResult<T> {
  page: number
  size: number
  total: number
  pages: number
  records: T[]
}

// ==================== 个人工具 ====================

export function listPersonalTools(): Promise<Result<PersonalToolItem[]>> {
  return request.get('/personal-tools')
}

export function getPersonalTool(id: number): Promise<Result<PersonalToolItem>> {
  return request.get(`/personal-tools/${id}`)
}

export function createPersonalTool(payload: PersonalToolPayload): Promise<Result<PersonalToolItem>> {
  return request.post('/personal-tools', payload)
}

export function updatePersonalTool(id: number, payload: PersonalToolPayload): Promise<Result<PersonalToolItem>> {
  return request.put(`/personal-tools/${id}`, payload)
}

export function deletePersonalTool(id: number): Promise<Result<void>> {
  return request.delete(`/personal-tools/${id}`)
}

export function setPersonalToolEnabled(id: number, enabled: boolean): Promise<Result<PersonalToolItem>> {
  return request.put(`/personal-tools/${id}/enabled`, { enabled })
}

/** 测试调用：跳过确认门禁与启用状态，真实执行一次 */
export function testPersonalTool(id: number, args: Record<string, unknown>): Promise<Result<any>> {
  return request.post(`/personal-tools/${id}/test`, { args })
}

// ==================== MCP 服务器 ====================

export function listMcpServers(): Promise<Result<McpServerItem[]>> {
  return request.get('/personal-tools/mcp-servers')
}

export function createMcpServer(payload: McpServerPayload): Promise<Result<McpServerItem>> {
  return request.post('/personal-tools/mcp-servers', payload)
}

export function updateMcpServer(id: number, payload: McpServerPayload): Promise<Result<McpServerItem>> {
  return request.put(`/personal-tools/mcp-servers/${id}`, payload)
}

export function deleteMcpServer(id: number): Promise<Result<void>> {
  return request.delete(`/personal-tools/mcp-servers/${id}`)
}

export function setMcpServerEnabled(id: number, enabled: boolean): Promise<Result<McpServerItem>> {
  return request.put(`/personal-tools/mcp-servers/${id}/enabled`, { enabled })
}

/** 测试连接（initialize） */
export function testMcpServer(id: number): Promise<Result<{ name: string; version: string; protocolVersion: string }>> {
  return request.post(`/personal-tools/mcp-servers/${id}/test`)
}

/** 同步远端工具列表 */
export function discoverMcpTools(id: number): Promise<Result<McpToolItem[]>> {
  return request.post(`/personal-tools/mcp-servers/${id}/discover`)
}

export function listMcpTools(id: number): Promise<Result<McpToolItem[]>> {
  return request.get(`/personal-tools/mcp-servers/${id}/tools`)
}

export function setMcpToolEnabled(serverId: number, toolId: number, enabled: boolean): Promise<Result<McpToolItem>> {
  return request.put(`/personal-tools/mcp-servers/${serverId}/tools/${toolId}/enabled`, { enabled })
}

// ==================== 调用日志 ====================

export function listPersonalToolLogs(params: {
  toolCode?: string
  success?: boolean
  page?: number
  size?: number
}): Promise<Result<ToolPageResult<PersonalToolCallLogItem>>> {
  return request.get('/personal-tools/logs', { params })
}
