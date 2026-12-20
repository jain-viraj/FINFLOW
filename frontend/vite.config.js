import tailwindcss from '@tailwindcss/vite';
import react from '@vitejs/plugin-react';
import { defineConfig } from 'vite';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';

// The local runtime can switch API ports without changing application routes.
let localOrigin;
try {
  const value = readFileSync(resolve(import.meta.dirname, '../work/api-origin.txt'), 'utf8').trim();
  if (/^http:\/\/127\.0\.0\.1:[0-9]{1,5}$/.test(value)) localOrigin = value;
} catch { /* Standard development and deployment configuration still applies. */ }
const api = { '/api': process.env.FINFLOW_API_ORIGIN ?? localOrigin ?? 'http://127.0.0.1:8080' };

export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: { host: '127.0.0.1', port: 5173, strictPort: true, proxy: api },
  preview: { host: '127.0.0.1', port: 4173, strictPort: true, proxy: api },
});

