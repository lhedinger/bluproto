import { defineConfig } from 'vite';

// Dev: `npm run dev -- --host` serves on :5173 and proxies the API (including
// the WebSocket) to the Java backend on :7070 — open the page from a phone on
// the same LAN to feel the touch gestures for real.
// Prod: `npm run build` emits dist/, which the backend serves directly.
export default defineConfig({
  server: {
    proxy: {
      '/api': {
        target: 'http://localhost:7070',
        ws: true,
      },
    },
  },
  build: {
    outDir: 'dist',
    target: 'es2022',
    rollupOptions: {
      input: {
        main: 'index.html',
        help: 'help.html', // /help — the index of the reference
        topic: 'topic.html', // /help/<topic> — one mechanics topic a page
        art: 'art.html', // /help/art/<topic> — one art topic a page
        energy: 'energy.html', // /help/energy — the energy economy, in blocks
        edit: 'edit.html', // /edit — the genome editor
        compare: 'compare.html', // /compare — two genomes side by side
        design: 'design.html', // /help/design — Bulkhead, the viewer's design system
      },
    },
  },
});
