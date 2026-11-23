package com.test.test.sheetmusic.crawl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link HttpImslpClient#isFileHostRedirect(String)} — 302 봇 게이트 대 정상 파일 리다이렉트 판별 (TDD Red).
 *
 * <p><b>실측 결함</b>(운영 로그 {@code server-8104.log}, 2026-09-22): {@code Special:ImagefromIndex/{id}}
 * 를 쿠키 2개(정상 조합)로 호출했는데도 302 가 오고, {@code Location} 은 정상 파일 호스트
 * ({@code https://s9.imslp.org/files/imglnks/...}) 다. 지금 {@code HttpImslpClient.getText()} 는
 * 이런 3xx 도 전부 봇 게이트로 보고 {@code ImslpUnavailableException} 을 던진다 — 받을 수 있는 파일을
 * 계속 놓치는 원인. 이 테스트는 {@code isFileHostRedirect()} 가 아직 항상 {@code false} 인 스텁이라
 * "파일 리다이렉트" 케이스에서 실패한다({@code false} 여야 할 게이트 케이스는 우연히 통과한다 — 스텁 상태의
 * 정상적인 모습이다). backend-dev 가 판별 로직을 채우면 전부 통과해야 한다.
 *
 * <p>실 네트워크를 치지 않는다(컨벤션 §6) — {@code Location} 문자열만으로 판별하는 순수 함수 테스트다.
 */
class HttpImslpClientFileRedirectTest {

    @Test
    @DisplayName("운영 로그 실측: s9.imslp.org/files/... 302 는 파일 리다이렉트다 — 따라가야 한다")
    void observedProductionRedirect_isFileHostRedirect() {
        assertThat(HttpImslpClient.isFileHostRedirect(
                "https://s9.imslp.org/files/imglnks/usimg/1/1a/IMSLP06644-Some_Work.pdf"))
                .isTrue();
    }

    @ParameterizedTest(name = "[{index}] {0} → 파일 리다이렉트(true)")
    @DisplayName("00_IMSLP_수집_조사 §2-1 실측: 파일 호스트는 요청마다 바뀐다(ks15/vmirror/s3…) — 접미사로만 가른다")
    @ValueSource(strings = {
            "https://ks15.imslp.org/files/imglnks/usimg/a/a8/IMSLP00014-Beethoven,_L.v._-_Piano_Sonata_14.pdf",
            "https://vmirror.imslp.org/files/imglnks/usimg/a/a8/IMSLP00014-Beethoven.pdf",
            "https://s3.imslp.org/files/imglnks/usimg/2/2b/IMSLP12345-Foo.pdf",
            "http://ks3.imslp.org/files/imglnks/usimg/x/xy/IMSLP1.pdf",
            "HTTPS://S9.IMSLP.ORG/files/imglnks/usimg/1/1a/IMSLP1.pdf",
    })
    void knownFileHostPatterns_areFileHostRedirects(String location) {
        assertThat(HttpImslpClient.isFileHostRedirect(location)).isTrue();
    }

    @ParameterizedTest(name = "[{index}] {0} → 게이트(false)")
    @DisplayName("봇 게이트·면책 흐름 302 는 여전히 게이트다 (00_IMSLP_수집_조사 §2-1 1번·3번·4번 행)")
    @ValueSource(strings = {
            // 1번 행: 쿠키 없이 치면 상대경로 friendlyredirect.html 로 튕긴다
            "/friendlyredirect.html#/wiki/Special:ImagefromIndex/00014",
            // 3번 행: 면책 수락 302 는 imslp.org 본체(위키)로 간다 — 파일 호스트가 아니다
            "http://imslp.org/wiki/Special:IMSLPImageHandler/00014",
            "https://imslp.org/wiki/Special:ImagefromIndex/00014",
    })
    void gateAndDisclaimerRedirects_areNotFileHostRedirects(String location) {
        assertThat(HttpImslpClient.isFileHostRedirect(location)).isFalse();
    }

    @ParameterizedTest(name = "[{index}] {0} → 게이트(false), 예외 없이")
    @DisplayName("위조·경계 케이스: 호스트 접미사만 보는 순진한 구현이 속으면 안 된다")
    @ValueSource(strings = {
            // 본체 imslp.org 에 /files/ 경로가 와도 파일 호스트로 보지 않는다 (파일 호스트는 항상 서브도메인)
            "https://imslp.org/files/imglnks/usimg/a/a8/IMSLP00014.pdf",
            // 올바른 서브도메인이지만 경로가 /files/ 가 아니다
            "https://s9.imslp.org/wiki/Special:ImagefromIndex/00014",
            // 문자열 포함(contains)만으로 가르면 속는 위조 호스트 — 접미사 경계를 봐야 한다
            "https://s9.imslp.org.evil.com/files/imglnks/usimg/a/a8/IMSLP1.pdf",
            "https://evil-imslp.org/files/imglnks/usimg/a/a8/IMSLP1.pdf",
            "https://not-imslp.org/files/imglnks/usimg/a/a8/IMSLP1.pdf",
            // http/https 가 아닌 스킴
            "ftp://s9.imslp.org/files/imglnks/usimg/a/a8/IMSLP1.pdf",
            // 파싱 자체가 불가능한 문자열 — 예외를 던지면 안 된다(호출부가 그 예외를 못 받는다)
            "not a url at all",
            "https://",
    })
    void spoofedOrMalformedHosts_areNotFileHostRedirects(String location) {
        assertThat(HttpImslpClient.isFileHostRedirect(location)).isFalse();
    }

    @ParameterizedTest(name = "[{index}] \"{0}\" → 게이트(false)")
    @DisplayName("null / 빈 문자열 / 공백만 → false (무응답·헤더 없음과 동일 취급)")
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void nullOrBlank_isNotFileHostRedirect(String location) {
        assertThat(HttpImslpClient.isFileHostRedirect(location)).isFalse();
    }

    /**
     * 2026-11-23 실사고 — IMSLP 는 지역 미러로 튕긴다. 2026-09 의 {@code .imssp.org} 접미사 검사만으로는
     * 파일 70개 중 <b>8개가 "봇 게이트" 로 오인</b>돼 실패했다(왈츠 A단조·어린이 차지·죽은 왕녀를 위한 파반느·
     * 그노시엔느·엔터테이너·기쁨의 섬·소나티네 G장조·어린이 음악).
     * 미러는 도메인도 다르고 경로도 {@code /files/} 가 아니라 {@code /linkhandler.php?path=/imglnks/...} 다.
     */
    @ParameterizedTest(name = "[{index}] {0} → 파일 호스트(true)")
    @DisplayName("운영 로그 실측: 지역 미러(imslp.eu·petruccimusiclibrary.ca)도 파일 호스트다 — 따라가야 한다")
    @ValueSource(strings = {
            "https://imslp.eu/linkhandler.php?path=/imglnks/euimg/c/cf/IMSLP931514-PMLP5499-x.pdf",
            "https://imslp.eu/linkhandler.php?path=/imglnks/euimg/d/d8/IMSLP152284-PMLP04523-y.pdf",
            "https://petruccimusiclibrary.ca/linkhandler.php?path=/imglnks/caimg/7/7b/IMSLP925576-z.pdf",
    })
    void observedMirrorRedirects_areFileHostRedirects(String location) {
        assertThat(HttpImslpClient.isFileHostRedirect(location)).isTrue();
    }

    @ParameterizedTest(name = "[{index}] {0} → 게이트(false)")
    @DisplayName("미러를 허용해도 화이트리스트 밖 호스트·엉뚱한 경로는 막는다 — 리다이렉트 추적은 SSRF 면이다")
    @ValueSource(strings = {
            // 화이트리스트 밖 도메인. 경로 모양만 흄내도 따라가면 안 된다.
            "https://evil.example.com/linkhandler.php?path=/imglnks/euimg/a/a1/IMSLP1.pdf",
            "https://imslp.eu.evil.com/linkhandler.php?path=/imglnks/euimg/a/a1/IMSLP1.pdf",
            "https://not-imslp.eu/linkhandler.php?path=/imglnks/euimg/a/a1/IMSLP1.pdf",
            "https://evilpetruccimusiclibrary.ca/linkhandler.php?path=/imglnks/caimg/a/a1/x.pdf",
            // 허용 호스트지만 파일 경로가 아니다 — 로그인·에러 페이지를 파일로 오인하면 안 된다.
            "https://imslp.eu/index.php?title=Special:UserLogin",
            "https://imslp.eu/linkhandler.php?path=/wiki/Main_Page",
            "https://petruccimusiclibrary.ca/",
    })
    void mirrorWhitelistDoesNotOpenOtherHostsOrPaths(String location) {
        assertThat(HttpImslpClient.isFileHostRedirect(location)).isFalse();
    }

    /**
     * 미러의 {@code linkhandler.php} 는 <b>파일이 아니라 면책 동의 페이지</b>다(실측: HTTP 200, 약 2.9KB HTML,
     * "I understand, continue" 링크 하나). 그 링크가 가리키는 실제 파일은 <b>같은 호스트의 {@code /files/} +
     * 질의값 {@code path}</b> 다 — 즉 본가({@code s9.imslp.org/files/...})와 같은 모양이다.
     * 그래서 <b>추가 요청 없이 문자열 변환만으로</b> 1홉 고정 설계를 지킨다.
     */
    @Test
    @DisplayName("미러 linkhandler 주소는 같은 호스트의 /files/ 경로로 바꿔 쓴다 — 동의 페이지를 PDF 로 저장하지 않는다")
    void mirrorLinkHandlerIsRewrittenToTheRealFilePath() {
        assertThat(HttpImslpClient.toDirectFileUrl(
                "https://imslp.eu/linkhandler.php?path=/imglnks/euimg/d/d8/IMSLP152284-PMLP04523-Prokofieff.pdf"))
                .isEqualTo("https://imslp.eu/files/imglnks/euimg/d/d8/IMSLP152284-PMLP04523-Prokofieff.pdf");
        assertThat(HttpImslpClient.toDirectFileUrl(
                "https://petruccimusiclibrary.ca/linkhandler.php?path=/imglnks/caimg/7/7b/IMSLP925576-x.pdf"))
                .isEqualTo("https://petruccimusiclibrary.ca/files/imglnks/caimg/7/7b/IMSLP925576-x.pdf");
    }

    @ParameterizedTest(name = "[{index}] {0} → 그대로")
    @DisplayName("본가 파일 주소는 변환하지 않고 그대로 쓴다 (회귀)")
    @ValueSource(strings = {
            "https://s9.imslp.org/files/imglnks/usimg/a/a8/IMSLP00014-PMLP1458-x.pdf",
            "https://ks15.imslp.org/files/imglnks/usimg/1/16/IMSLP926972-y.pdf",
    })
    void mainFileHostUrlsAreLeftAlone(String location) {
        assertThat(HttpImslpClient.toDirectFileUrl(location)).isEqualTo(location);
    }

    /**
     * 2026-11-23 실사고 — <b>HTTP 헤더는 규격(RFC 7230)상 ISO-8859-1 이라 자바가 그렇게 디코딩한다.</b>
     * IMSLP 는 {@code Location} 에 UTF-8 바이트를 담아 보내므로, 비(非)ASCII 파일명이 글자 깨짐으로 들어온다:
     * {@code ê}(UTF-8 {@code C3 AA}) → {@code Ã}+{@code ª}. 그 주소로 요청하면 IMSLP 가 404 를 준다.
     * 프랑스·독일어 제목이 많은 저장소라 영향이 넓다(Rêverie·Clavierstück·Für Elise…).
     */
    @Test
    @DisplayName("Location 헤더의 UTF-8 파일명을 되살린다 — 안 하면 비ASCII 제목이 전부 404 다")
    void latin1DecodedHeaderIsRestoredToUtf8() {
        assertThat(HttpImslpClient.decodeHeaderValue(
                "https://s9.imslp.org/files/imglnks/usimg/9/94/IMSLP931482-PMLP2404-Debussy_RÃªverie_ZXH.pdf"))
                .isEqualTo("https://s9.imslp.org/files/imglnks/usimg/9/94/IMSLP931482-PMLP2404-Debussy_Rêverie_ZXH.pdf");
        assertThat(HttpImslpClient.decodeHeaderValue(
                "https://s9.imslp.org/files/imglnks/usimg/1/10/IMSLP926971-PMLP14377-Beethoven_ClavierstÃ¼ck_FÃ¼rElise-WoO59.pdf"))
                .isEqualTo("https://s9.imslp.org/files/imglnks/usimg/1/10/IMSLP926971-PMLP14377-Beethoven_Clavierstück_FürElise-WoO59.pdf");
    }

    @ParameterizedTest(name = "[{index}] {0} → 그대로")
    @DisplayName("ASCII 전용 주소·퍼센트 인코딩된 주소는 건드리지 않는다 (회귀)")
    @ValueSource(strings = {
            "https://s9.imslp.org/files/imglnks/usimg/a/a8/IMSLP00014-PMLP1458-Beethoven.pdf",
            "https://s9.imslp.org/files/imglnks/usimg/a/a8/IMSLP1-PMLP1-R%C3%AAverie.pdf",
            "/friendlyredirect.html",
    })
    void asciiHeaderValuesAreUnchanged(String raw) {
        assertThat(HttpImslpClient.decodeHeaderValue(raw)).isEqualTo(raw);
    }

    @Test
    @DisplayName("UTF-8 로 해석할 수 없는 바이트열이면 원문을 그대로 쓴다 — 멋대로 깨뜨리지 않는다")
    void invalidUtf8SequenceFallsBackToTheOriginal() {
        // 0xFF 는 UTF-8 에서 어떤 위치에도 올 수 없는 바이트다.
        String raw = "https://s9.imslp.org/files/aÿb.pdf";
        assertThat(HttpImslpClient.decodeHeaderValue(raw)).isEqualTo(raw);
        assertThat(HttpImslpClient.decodeHeaderValue(null)).isNull();
    }
}
