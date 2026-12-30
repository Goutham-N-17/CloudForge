import react from '@vitejs/plugin-react';
import { configDefaults, defineConfig } from 'vitest/config';

// The dashboard calls the Control Plane on its own origin: in
// development Vite forwards /api to the Control Plane on the
// loopback address, in the release nginx does the same.
export default defineConfig({
  plugins: [react()],
  server: {
    host: '127.0.0.1',
    port: 5173,
    strictPort: true,
    proxy: {
      '/api': 'http://127.0.0.1:8080',
    },
  },
  preview: {
    host: '127.0.0.1',
    port: 4173,
    strictPort: true,
  },
  build: {
    outDir: 'dist',
    sourcemap: false,
    rolldownOptions: {
      output: {
        codeSplitting: {
          // React and the router change at another pace than the
          // components and the pages, and the browser keeps them cached.
          groups: [{ name: 'react', test: /node_modules[\\/](react|react-dom|react-router|react-router-dom|scheduler)[\\/]/ }],
        },
      },
    },
  },
  test: {
    environment: 'jsdom',
    setupFiles: ['./src/test/setup.ts'],
    css: false,
    restoreMocks: true,
    // e2e/ holds the browser tests of Playwright, run against a stack.
    exclude: [...configDefaults.exclude, 'e2e/**'],
  },
});
