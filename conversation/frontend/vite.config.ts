/// <reference types="vitest/config" />
import react from '@vitejs/plugin-react';
import { resolve } from 'node:path';
import { defineConfig, loadEnv, ProxyOptions } from 'vite';
import tsconfigPaths from 'vite-tsconfig-paths';
import { serveLocalI18nPlugin } from './plugins/serveLocalI18n';
import {
  hashEdificeBootstrap,
  queryHashVersion,
} from './plugins/vite-plugin-edifice';

const bootstrapImagesPath = resolve(
  __dirname,
  'node_modules/@edifice.io/bootstrap/dist/images',
);
const linkedBootstrapImagesPath = resolve(
  __dirname,
  '../../../edifice-frontend-framework/packages/bootstrap/dist/images',
);

// https://vitejs.dev/config/
export default ({ mode }: { mode: string }) => {
  // Checking environement files
  const envFile = loadEnv(mode, process.cwd());
  const envs = { ...process.env, ...envFile };
  const hasEnvFile = Object.keys(envFile).length;

  // Proxy variables
  const headers = hasEnvFile
    ? {
        'set-cookie': [
          `oneSessionId=${envs.VITE_ONE_SESSION_ID}`,
          `XSRF-TOKEN=${envs.VITE_XSRF_TOKEN}`,
        ],
        'Cache-Control': 'public, max-age=300',
      }
    : {};

  const proxyObj: ProxyOptions = hasEnvFile
    ? {
        target: envs.VITE_RECETTE,
        changeOrigin: true,
        headers: {
          cookie: `oneSessionId=${envs.VITE_ONE_SESSION_ID};authenticated=true; XSRF-TOKEN=${envs.VITE_XSRF_TOKEN}`,
        },
        configure: (proxy) => {
          proxy.on('proxyReq', (proxyReq) => {
            proxyReq.setHeader('X-XSRF-TOKEN', envs.VITE_XSRF_TOKEN || '');
          });
        },
      }
    : {
        target: 'http://localhost:8090',
        changeOrigin: false,
      };

  // Common proxy configuration
  const commonProxyConfig = {
    '/applications-list': proxyObj,
    '/conf/public': proxyObj,
    '^/(?=help-1d|help-2d)': proxyObj,
    '^/(?=assets)': proxyObj,
    '^/(?=theme|locale|i18n|skin)': proxyObj,
    '^/(?=auth|appregistry|cas|userbook|directory|communication|conversation|portal|session|timeline|workspace|infra)':
      proxyObj,
    '/explorer': proxyObj,
    '/moderation': proxyObj,
  };

  const proxyConfig = {
    ...commonProxyConfig,
    '/conversation': proxyObj,
  };

  return defineConfig({
    base: mode === 'production' ? '/conversation' : '',
    root: __dirname,
    cacheDir: './node_modules/.vite/conversation',

    resolve: {
      alias: {
        '@images': bootstrapImagesPath,
      },
    },

    server: {
      fs: {
        /**
         * Allow the server to access the node_modules folder (for the images)
         * This is a solution to allow the server to access the images and fonts of the bootstrap package for 1D theme
         */
        // '../../' is the workspace root: with the pnpm workspace, node_modules
        // (and so the bootstrap images) live there, outside this folder.
        allow: ['.', '../../', bootstrapImagesPath, linkedBootstrapImagesPath],
      },
      proxy: proxyConfig,
      port: 4200,
      headers,
      host: 'localhost',
    },

    preview: {
      port: 4300,
      headers,
      host: 'localhost',
    },

    plugins: [
      serveLocalI18nPlugin({
        routes: [
          {
            routePath: '/conversation/i18n',
            filePath: '../backend/src/main/resources/i18n/fr.json',
          },
          {
            routePath: '/i18n',
            filePath: '../../portal/backend/src/main/resources/i18n/fr.json',
          },
        ],
        rootDir: __dirname,
      }),
      react(),
      tsconfigPaths({ root: '.' }),
      hashEdificeBootstrap({
        hash: queryHashVersion,
      }),
    ],

    build: {
      outDir: './dist',
      emptyOutDir: true,
      reportCompressedSize: true,
      commonjsOptions: {
        transformMixedEsModules: true,
      },
      assetsDir: 'public',
      chunkSizeWarningLimit: 1500,
    },

    test: {
      watch: false,
      globals: true,
      environment: 'jsdom',
      include: ['src/**/*.{test,spec}.{js,mjs,cjs,ts,mts,cts,jsx,tsx}'],
      setupFiles: ['./src/mocks/setup.ts'],
      reporters: ['default'],
      coverage: {
        reportsDirectory: './coverage/conversation',
        provider: 'v8',
      },
      server: {
        deps: {
          inline: ['@edifice.io/react'],
        },
      },
    },
  });
};
