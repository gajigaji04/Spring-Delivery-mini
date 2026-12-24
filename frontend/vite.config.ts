import { defineConfig } from 'vitest/config';
import react from '@vitejs/plugin-react';

export default defineConfig({
  plugins: [react()],
  server: {
    // 백엔드 CORS가 5173만 허용하므로 다른 포트로 밀려나지 않게 고정한다
    port: 5173,
    strictPort: true,
    // backoffice는 같은 출처로 부른다. 배포에서는 프록시가 같은 일을 한다
    proxy: { '/api/backoffice': 'http://localhost:8092' },
  },
  build: {
    rollupOptions: {
      output: {
        // 라이브러리는 화면 코드보다 덜 바뀌므로 따로 묶어 배포한 뒤에도 캐시를 쓰게 한다
        manualChunks(id) {
          // 웹폰트 CSS는 첫 화면을 그린 뒤에 받으므로 vendor에 섞지 않는다
          if (id.includes('@fontsource')) return undefined;
          if (id.includes('node_modules')) return 'vendor';
        },
      },
    },
  },
  test: {
    environment: 'node',
  },
});
