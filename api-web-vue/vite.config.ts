import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import path from 'path'
import AutoImport from 'unplugin-auto-import/vite'
import Components from 'unplugin-vue-components/vite'
import { ElementPlusResolver } from 'unplugin-vue-components/resolvers'

// https://vite.dev/config/
export default defineConfig({
  plugins: [
    vue(),
    AutoImport({
      resolvers: [ElementPlusResolver()],
    }),
    Components({
      resolvers: [ElementPlusResolver()],
    }),
  ],
  resolve: {
    alias: {
      '@': path.resolve(__dirname, 'src'),
    },
  },
  // 预构建 Element Plus 及其子依赖，避免开发服务器运行时解析失败。
  optimizeDeps: {
    include: [
      'vue',
      'vue-router',
      'pinia',
      'axios',
      'element-plus',
      '@element-plus/icons-vue',
      'crypto-js',
      'spark-md5',
      'dompurify',
      'marked',
    ],
  },
  server: {
    port: 3000,
    // 启动时预转换首屏要用的模块，第一次打开/刷新不必等它们现场编译
    warmup: {
      clientFiles: [
        './src/main.ts',
        './src/App.vue',
        './src/router/index.ts',
        './src/layout/UserLayout.vue',
        './src/layout/AdminLayout.vue',
        './src/views/user/Home.vue',
        './src/views/Login.vue',
        './src/views/Register.vue',
      ],
    },
    proxy: {
      '/api': {
        target: 'http://localhost:9002',
        changeOrigin: true,
        rewrite: (path) => path.replace(/^\/api/, ''),
      },
      '/agent': {
        target: 'http://localhost:9100',
        changeOrigin: true,
      },
    },
  },
})
