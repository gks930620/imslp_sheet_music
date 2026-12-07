let refreshPromise = null;

async function parseJsonSafely(response) {
  try {
    return await response.json();
  } catch {
    return null;
  }
}

export async function toApiError(response) {
  const body = await parseJsonSafely(response);
  return {
    status: response.status,
    message: body?.message ?? defaultErrorMessage(response.status),
    errorCode: body?.errorCode ?? "UNKNOWN_ERROR",
    errors: body?.errors ?? null,
  };
}

function defaultErrorMessage(status) {
  switch (status) {
    case 400:
      return "잘못된 요청입니다.";
    case 401:
      return "로그인이 필요합니다.";
    case 403:
      return "권한이 없습니다.";
    case 404:
      return "요청한 리소스를 찾을 수 없습니다.";
    case 409:
      return "중복된 요청입니다.";
    case 500:
      return "서버 오류가 발생했습니다.";
    default:
      return "오류가 발생했습니다.";
  }
}

async function tryRefreshToken() {
  // 네트워크 예외도 표준 계약(성공 여부 boolean)으로 흡수한다.
  // (raw Error가 callApi 밖으로 전파되면 표준 에러 객체 원칙을 우회하게 됨)
  try {
    const response = await fetch("/api/tokens/refresh", {
      method: "POST",
      credentials: "include",
    });
    return response.ok;
  } catch {
    return false;
  }
}

/**
 * refresh 실패(세션 만료/폐기) 시 전역으로 알린다.
 * AuthContext가 이 이벤트를 받아 인증 상태를 게스트로 강등한다.
 * (강등 배선이 없으면 "로그인된 것처럼 보이지만 아무 것도 안 되는" 상태가 됨)
 */
function notifyAuthExpired() {
  if (typeof window !== "undefined") {
    window.dispatchEvent(new CustomEvent("auth:expired"));
  }
}

export async function authFetch(url, options = {}) {
  const mergedOptions = {
    credentials: "include",
    ...options,
  };

  let response = await fetch(url, mergedOptions);
  if (response.status !== 401) {
    return response;
  }

  const errorBody = await parseJsonSafely(response.clone());
  if (errorBody?.errorCode !== "TOKEN_EXPIRED") {
    return response;
  }

  if (!refreshPromise) {
    refreshPromise = tryRefreshToken().finally(() => {
      refreshPromise = null;
    });
  }

  const refreshed = await refreshPromise;
  if (!refreshed) {
    notifyAuthExpired();
    return response;
  }

  return fetch(url, mergedOptions);
}

export async function callApi(url, options = {}) {
  const response = await authFetch(url, options);
  if (!response.ok) {
    throw await toApiError(response);
  }

  if (response.status === 204) {
    return { success: true };
  }

  const body = await parseJsonSafely(response);
  return body ?? { success: true };
}

/**
 * 응답 **헤더**를 읽어야 하는 공개 GET — 쪽 이미지의 `X-Page-Count`(02 §14-3) 하나를 위해 둔다.
 * 그 문은 JSON 래퍼가 없는 바이트 응답이라(§0-4) `callPublicApi` 로는 다룰 수 없고, 본문도 쓰지 않는다.
 * `<img src>` 와 **같은 주소**라 브라우저 캐시에서 재사용된다. HEAD 는 비로그인 401 이라 쓰지 않는다(§14-1).
 */
export async function fetchPublicRaw(url, options = {}) {
  return fetch(url, { credentials: "include", ...options });
}

export async function callPublicApi(url, options = {}) {
  const response = await fetch(url, { credentials: "include", ...options });
  if (!response.ok) {
    throw await toApiError(response);
  }

  if (response.status === 204) {
    return { success: true };
  }

  const body = await parseJsonSafely(response);
  return body ?? { success: true };
}

/**
 * 판본 PDF 업로드 (multipart, 필드명 file) — 02_API 명세서 §5-1 / §7.
 * 공용 `/api/files` 가 아니라 **판본 전용 문**(`/api/admin/edition-files`)이다 — 응답이 쪽수·미리보기까지 돌려준다.
 * @param {File} file
 * @returns {Promise<{fileId:number, previewFileId:number|null, fileName:string, fileSize:number, pageCount:number|null, previewUrl:string|null}>}
 */
export async function uploadEditionFile(file) {
  const formData = new FormData();
  formData.append("file", file);

  const response = await authFetch("/api/admin/edition-files", { method: "POST", body: formData });
  if (!response.ok) {
    throw await toApiError(response);
  }
  const body = await parseJsonSafely(response);
  return body?.data ?? null;
}
