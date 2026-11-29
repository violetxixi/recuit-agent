import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import path from 'path'

// Vite 开发服务器配置
// 关键点：用 proxy 把 /recruit 同源代理到后端 http://localhost:8080
// 这样浏览器直接访问前端 Vite 服务器时，/recruit/** 的请求会被转发到 Spring Boot，
// 从根上避免浏览器 CORS 预检。后端 WebMvcConfig 也放开了跨域双重保险。
export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': path.resolve(__dirname, 'src'),
    },
  },
  server: {
    port: 5173,
    host: '0.0.0.0', // 允许局域网访问
	allowedHosts: ['.trycloudflare.com'],
    proxy: {
      '/recruit': {
        target: 'http://localhost:8080',
        changeOrigin: true,
        // 不需要 rewrite——后端 context-path 就是 /recruit
      },
    },
  },
})
