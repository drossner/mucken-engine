import { env } from 'node:process'

export default defineNuxtConfig({
  compatibilityDate: '2025-07-15',
  devtools: { enabled: true },
  ssr: false, // SPA mode — static files served by Ktor
  css: ['~/assets/main.css', '~/assets/table.css', '~/assets/viewport.css'],
  runtimeConfig: {
    public: { gameSocketUrl: '' }
  },
  app: {
    head: {
      title: 'Mucken',
      meta: [
        { name: 'viewport', content: 'width=device-width, initial-scale=1' },
        { name: 'description', content: 'Bayerisches Kartenspiel — spiel gegen KI oder Freunde' }
      ]
    }
  },
  nitro: {
    devProxy: {
      '/api': { target: `${env.MUCKEN_DEV_BACKEND_URL || 'http://localhost:8080'}/api`, changeOrigin: true }
    },
    preset: 'static'
  }
})
