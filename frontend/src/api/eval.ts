/**
 * 评测治理接口封装 —— 对齐后端 EvalController（/recruit/eval）。
 * <p>
 * 数据来源：Agent 每次工具调用都会异步写入 tool_call_log；
 * 本模块负责读取指标、查询样本、提交人工标注（标注结果回流到准确率统计）。
 */
import request from './request'
import type { Result } from '@/types'

/** 核心评测指标（对齐后端 EvalMetricsVO） */
export interface EvalMetrics {
  /** 工具调用总数 */
  toolCallTotal: number
  /** 已标注样本数 */
  annotatedSamples: number
  /** 标注正确样本数 */
  correctSamples: number
  /** 工具选择准确率 0~1 */
  toolSelectionAccuracy: number
  /** 写操作调用总数 */
  writeCallTotal: number
  /** 写操作误触发次数 */
  writeMisfireCount: number
  /** 写操作误触发率 0~1 */
  writeMisfireRate: number
  /** 已完成长任务样本数 */
  longTaskSampleCount: number
  /** 长任务 P95 耗时（毫秒） */
  longTaskP95Ms: number
}

/** 单条评测样本（工具调用日志，对齐后端 ToolCallLogVO） */
export interface EvalSample {
  id: number
  toolCode: string
  queryText?: string | null
  writeOperation: boolean
  success: boolean
  elapsedMs: number
  expectedTool?: string | null
  annotated: boolean
  correct?: boolean | null
  annotateTime?: string | null
  createTime?: string
}

/** 样本分页结果（对齐后端 PageResult） */
export interface EvalSamplePage {
  page: number
  size: number
  total: number
  pages: number
  records: EvalSample[]
}

/** 单个会话的工具执行轨迹（P2） */
export interface ToolTraceItem {
  id: number
  sessionId?: number | null
  toolCode: string
  queryText?: string | null
  writeOperation: boolean
  success: boolean
  elapsedMs: number
  createTime: string
}

/** 查询核心指标 */
export function getEvalMetrics(): Promise<Result<EvalMetrics>> {
  return request.get('/eval/metrics')
}

/** 查询某会话的工具执行轨迹 */
export function getSessionTrace(sessionId: number, limit = 100): Promise<Result<ToolTraceItem[]>> {
  return request.get('/eval/trace', { params: { sessionId, limit } })
}

/** 黄金用例单条结果（P3） */
export interface GoldenCaseResult {
  caseCode: string
  domain: string
  inputText: string
  expectedTool: string
  routedDomains: string[]
  fallback: boolean
  matched: boolean
  precise: boolean
}

/** 黄金用例按域统计 */
export interface GoldenDomainStat {
  domain: string
  total: number
  matched: number
  fallback: number
}

/** 黄金用例运行结果 */
export interface GoldenEvalResult {
  total: number
  matched: number
  preciseMatched: number
  accuracy: number
  preciseAccuracy: number
  fallbackCount: number
  wrongCount: number
  cases: GoldenCaseResult[]
  domainStats: GoldenDomainStat[]
  failures: GoldenCaseResult[]
}

/** 查询黄金用例列表 */
export function listGoldenCases(): Promise<Result<any[]>> {
  return request.get('/eval/golden/cases')
}

/** 一键离线运行黄金用例 */
export function runGoldenEval(): Promise<Result<GoldenEvalResult>> {
  return request.post('/eval/golden/run')
}

/** 分页查询评测样本 */
export function listEvalSamples(params: {
  toolCode?: string
  annotated?: boolean
  success?: boolean
  page?: number
  size?: number
}): Promise<Result<EvalSamplePage>> {
  return request.get('/eval/samples', { params })
}

/** 人工标注期望工具（结果回流指标） */
export function annotateEvalSample(id: number, expectedTool: string): Promise<Result<EvalSample>> {
  return request.post(`/eval/samples/${id}/annotate`, { expectedTool })
}
