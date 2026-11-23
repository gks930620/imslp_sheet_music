import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

export default defineConfig({
  plugins: [react()],
  // 개발 서버는 화면만 띄우고 데이터·파일은 전부 백엔드(8104)로 넘긴다.
  // strictPort: 포트가 이미 쓰이면 조용히 다른 번호로 옮겨 가지 않고 실패한다 —
  // QA 중에 "5104 인 줄 알았는데 5105 였다" 를 만들지 않기 위한 것.
  server: {
    port: 5104,
    strictPort: true,
    proxy: {
      "/api": "http://localhost:8104",
      // 악보 미리보기 PNG (EditionDtoAssembler.previewUrl = FileEntity.filePath).
      // 이게 빠지면 개발 서버에서 썸네일이 전부 깨진다.
      "/uploads": "http://localhost:8104",
      "/custom-oauth2": "http://localhost:8104",
      "/login/oauth2": "http://localhost:8104",
      "/ws-chat": {
        target: "http://localhost:8104",
        ws: true,
      },
    },
  },
  // Vitest (docs/작업자_문서/설계/03_기술결정.md §6)
  test: {
    environment: "jsdom",
    globals: true,
    setupFiles: "./src/test/setup.js",
    css: false,
    include: ["src/**/*.test.{js,jsx}"],
    // vitest 기본 5초는 이 저장소의 화면 테스트에 너무 짧다 (2026-11-23).
    // userEvent 는 키 입력 사이에 실제 지연을 넣어, 긴 폼을 채우는 테스트가 5초를 턱걸이로 넘긴다
    // — ComposerFormPage 가 기계 부하에 따라 통과/실패를 번갈았다(단독 실행에서도 3회 중 2회 실패).
    // 단언은 그대로다. waitFor 는 각자의 타임아웃을 쓰므로 "느려도 통과" 가 되는 게 아니라
    // "느린 기계에서도 끝까지 돌아간다" 가 된다.
    testTimeout: 20000,
  },
});
