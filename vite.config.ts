import fs from 'node:fs';
import path from 'node:path';
import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import tailwindcss from '@tailwindcss/vite';

function readGradleVersion(): {
  major: string;
  minor: string;
  patch: string;
  stage: string;
  full: string;
} {
  try {
    const propsPath = path.resolve(process.cwd(), 'gradle.properties');
    const raw = fs.readFileSync(propsPath, 'utf-8');
    const map: Record<string, string> = {};
    for (const line of raw.split(/\r?\n/)) {
      const trimmed = line.trim();
      if (!trimmed || trimmed.startsWith('#')) continue;
      const eq = trimmed.indexOf('=');
      if (eq === -1) continue;
      map[trimmed.slice(0, eq).trim()] = trimmed.slice(eq + 1).trim();
    }
    const major = map['app.versionMajor'] ?? '1';
    const minor = map['app.versionMinor'] ?? '2';
    const patch = map['app.versionPatch'] ?? '0';
    const stage = map['app.versionStage'] ?? 'cemetery';
    return { major, minor, patch, stage, full: `${major}.${minor}.${patch}` };
  } catch {
    return { major: '1', minor: '2', patch: '12', stage: 'cemetery', full: '1.2.12' };
  }
}

const appVersion = readGradleVersion();

export default defineConfig({
  plugins: [react(), tailwindcss()],
  define: {
    __APP_VERSION_INFO__: JSON.stringify(appVersion),
  },
  server: {
    port: 3000,
    host: '0.0.0.0',
    strictPort: true,
    allowedHosts: true,
    hmr: false,
  },
  preview: {
    port: 3000,
    host: '0.0.0.0',
    strictPort: true,
    allowedHosts: true,
  },
  build: {
    outDir: 'dist',
    emptyOutDir: true,
  },
});
