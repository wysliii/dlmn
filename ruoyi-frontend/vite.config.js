import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import path from 'path'

export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': path.resolve(__dirname, 'src')
    }
  },
  server: {
    host: '0.0.0.0',
    port: 8088,
    proxy: {
      '/api': {
        target: 'http://127.0.0.1:8080',
        changeOrigin: true
      }
    }
  },
  build: {
    outDir: 'dist',
    assetsDir: 'assets',
    sourcemap: false,
    rollupOptions: {
      output: {
        manualChunks(id) {
          if (!id.includes('node_modules')) {
            return undefined
          }
          if (id.includes('three') || id.includes('3d-tiles-renderer') || id.includes('supercluster')) {
            return 'vendor-gis-three'
          }
          if (id.includes('echarts') || id.includes('zrender')) {
            return 'vendor-echarts'
          }
          if (id.includes('element-plus') || id.includes('@element-plus')) {
            return 'vendor-element-plus'
          }
          if (
            id.includes('/vue/') ||
            id.includes('\\vue\\') ||
            id.includes('@vue') ||
            id.includes('pinia') ||
            id.includes('vue-router') ||
            id.includes('axios')
          ) {
            return 'vendor-vue-core'
          }
          return undefined
        }
      }
    }
  }
})
