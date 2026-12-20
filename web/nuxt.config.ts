export default defineNuxtConfig({
  compatibilityDate: '2025-07-15',
  devtools: { enabled: true },
  ssr: false, // SPA mode — static files served by Ktor
  css: ['~/assets/main.css'],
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
      '/api': { target: 'http://localhost:8080/api', changeOrigin: true }
    },
    preset: 'static'
  }
})
