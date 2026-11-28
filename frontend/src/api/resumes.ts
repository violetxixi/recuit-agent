/**
 * 简历接口封装 —— 对齐后端 ResumeController（/recruit/resumes）。
 * 上传支持多文件；图片简历由后端调用当前用户激活的多模态模型识别。
 */
import request from './request'
import type { Result } from '@/types'
import type { PageResult } from './jobs'

/** 简历列表项 / 详情 */
export interface ResumeItem {
  id: number
  fileName: string
  fileType?: string
  fileSize?: number
  parseStatus: string // PENDING / PARSING / SUCCESS / FAILED
  parseError?: string | null
  name?: string | null
  phone?: string | null
  email?: string | null
  workYears?: number | null
  education?: string | null
  school?: string | null
  major?: string | null
  workExperience?: string | null
  skills?: string | null
  rawText?: string | null
  createTime?: string
  updateTime?: string
}

/** 批量上传结果：逐个文件独立处理，坏文件进 errors 不影响其他文件 */
export interface BatchUploadResult {
  items: ResumeItem[]
  errors: string[]
}

/** 人工修正请求（只传要修改的字段） */
export interface ResumeUpdateReq {
  name?: string
  phone?: string
  email?: string
  workYears?: number
  education?: string
  school?: string
  major?: string
  workExperience?: string
  skills?: string
  rawText?: string
}

/** 批量上传简历（PDF/Word/图片）；图片识别可能较慢，超时放宽到 300s */
export function uploadResumes(files: File[]): Promise<Result<BatchUploadResult>> {
  const form = new FormData()
  files.forEach((file) => form.append('files', file))
  return request.post('/resumes/upload', form, { timeout: 300000 })
}

/** 关键词分页搜索 */
export function listResumes(params: {
  keyword?: string
  parseStatus?: string
  page?: number
  size?: number
}): Promise<Result<PageResult<ResumeItem>>> {
  return request.get('/resumes', { params })
}

/** 简历详情（含全文） */
export function getResume(id: number): Promise<Result<ResumeItem>> {
  return request.get(`/resumes/${id}`)
}

/** 人工修正结构化字段 */
export function updateResume(id: number, data: ResumeUpdateReq): Promise<Result<ResumeItem>> {
  return request.put(`/resumes/${id}`, data)
}

/** 重新解析（文件丢失会提示重新上传） */
export function reparseResume(id: number): Promise<Result<ResumeItem>> {
  return request.post(`/resumes/${id}/reparse`, null, { timeout: 300000 })
}

/** 删除简历 */
export function deleteResume(id: number): Promise<Result<void>> {
  return request.delete(`/resumes/${id}`)
}
