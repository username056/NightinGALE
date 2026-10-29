import js from '@eslint/js'
import prettier from 'eslint-config-prettier/flat'
import reactHooks from 'eslint-plugin-react-hooks'
import reactRefresh from 'eslint-plugin-react-refresh'
import { defineConfig, globalIgnores } from 'eslint/config'
import globals from 'globals'
import tseslint from 'typescript-eslint'

export default defineConfig([
  globalIgnores(['dist', 'coverage']),
  {
    files: ['**/*.{ts,tsx}'],
    extends: [
      js.configs.recommended,
      tseslint.configs.recommended,
      reactHooks.configs.flat['recommended-latest'],
      reactRefresh.configs.vite,
    ],
    languageOptions: {
      globals: globals.browser,
    },
  },
  {
    // 브라우저 기능은 src/platform/ 에서만 쓴다(frontend/CLAUDE.md).
    files: ['src/**/*.{ts,tsx}'],
    ignores: ['src/platform/**', 'src/main.tsx', 'src/test/**', 'src/**/*.test.{ts,tsx}'],
    rules: {
      'no-restricted-globals': [
        'error',
        ...['window', 'navigator', 'document', 'localStorage', 'sessionStorage'].map((name) => ({
          name,
          message: '브라우저 기능은 src/platform/ 을 거쳐 쓴다.',
        })),
      ],
    },
  },
  prettier,
])
