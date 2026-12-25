import { defineConfig } from 'vite';

export default defineConfig({
  root: 'frontend',
  base: '/',
  server: {
    port: 5173,
    proxy: {
      '/_forward': {
        target: 'http://127.0.0.1:8787',
      },
      '/auth': {
        target: 'http://127.0.0.1:8787',
      },
      '/api': {
        target: 'http://127.0.0.1:8787',
        ws: true,
      },
    },
  },
  esbuild: {
    // xterm 6 is already optimized; syntax minification can break DECRQM handling.
    minifySyntax: false,
  },
  build: {
    outDir: '../dist',
    rollupOptions: {
      output: {
        // Keep the terminal engine cacheable across dashboard-only releases.
        manualChunks(id) {
          if (id.includes('/node_modules/@xterm/')) return 'xterm';
        },
      },
    },
    emptyOutDir: true,
    sourcemap: false,
    modulePreload: { polyfill: false },
  },
});
