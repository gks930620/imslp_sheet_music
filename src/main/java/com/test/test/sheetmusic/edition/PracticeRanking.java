package com.test.test.sheetmusic.edition;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 초보자 연습용 순위·선택 (기획 07 §1-3·§3-3, 02 §13-1·§13-7). 자동 추천 지정(§5-11)·파일 받기(§6-10)·
 * 재선정(§13-9)이 <b>이 클래스 하나</b>를 공유한다 — 규칙이 세 곳에 복사되면 "받아 둔 판본과 고르는 판본이 달라지는"
 * 사고(기획 07 §0-2 원인 ②)가 재발한다.
 */
public final class PracticeRanking {

    private static final Comparator<EditionEntity> ORDER = Comparator
            .comparing((EditionEntity e) -> tierOf(e))
            .thenComparing(EditionEntity::getImslpDownloadCount, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(EditionEntity::getId, Comparator.nullsLast(Comparator.naturalOrder()));

    /**
     * 전곡 악보임을 스스로 말하는 설명 (02 §13-12) — <b>화이트리스트다.</b>
     * 블랙리스트로 막으려 했더니 실데이터 설명 290종 중 12종만 걸리고 228종이 새어 나갔다(표지·머리말·분권·개별 악장).
     * 뒤집어 재보니 파일 있는 후보 147개 중 137개가 {@code complete} 시작 또는 빈 값이고, 제외되는 215종에
     * "정상 전곡인데 과제외" 되는 설명은 <b>0건</b>이었다 — 그래서 시작어는 이 하나로 충분하다.
     */
    private static final Pattern COMPLETE_DESCRIPTION = Pattern.compile("^complete");

    /**
     * 번호 접두사({@code "1. Sonatina in G major"}) — <b>묶음 곡이 아닐 때만</b> 통과한다 (02 §13-12).
     * 설명만으로는 가를 수 없다: work 109(소나티네 G장조)는 곡 자체가 한 곡이라 묶음 악보의 1번 파일이 정답이지만,
     * work 111(뒤베르누아 연습곡 25곡)의 {@code "24. Etude in C major"} 는 25곡 중 한 곡일 뿐이다.
     * 그래서 곡 쪽 {@code collection_guide}(묶음 악보에만 붙는 수록곡 안내)를 함께 본다.
     */
    private static final Pattern NUMERIC_PREFIX = Pattern.compile("^\\d+\\.\\s");

    private PracticeRanking() {
    }

    /** 판본의 계층. {@link PracticeTier#of} 에 엔티티 값을 넘기는 얇은 어댑터. */
    public static PracticeTier tierOf(EditionEntity edition) {
        return PracticeTier.of(edition.getPublisher(), edition.getImslpImageType(), edition.getPublishYear(),
                edition.getImslpLicenseCode(), edition.getEditor(), edition.getArranger());
    }

    /**
     * 순위: 계층(위가 먼저) → IMSLP 다운로드 수 내림차순(없으면 뒤) → id 오름차순(먼저 등록).
     * <b>다운로드 수는 같은 계층 안의 동점 처리로만 쓴다.</b>
     */
    public static Comparator<EditionEntity> order() {
        return ORDER;
    }

    /**
     * 문턱 중 <b>판본 자체의 성질</b>로 판단되는 것: 전체 악보 + 전곡 + 자필 원고 아님 + 혼자 칠 수 있음({@code nonSolo == false}).
     * 저작권(FREE)·파일·라이선스는 호출자가 목적에 맞게 따로 건다 — 파일 받기는 "파일 없음·재배포 라이선스",
     * 추천 지정은 "파일 있음·FREE" 이므로 한 곳에 못 박을 수 없다.
     */
    public static boolean isPracticeCandidate(EditionEntity edition) {
        return edition.isImslpCandidateEligible()
                && !edition.isNonSolo()
                && describesWholeWork(edition)
                && tierOf(edition) != PracticeTier.MANUSCRIPT;
    }

    /**
     * 설명이 "이 파일이 그 곡 전체다" 라고 말하는가 (02 §13-12). 빈 값은 통과 — 대부분의 판본이 그렇고,
     * 비어 있다는 것이 "부분이다" 를 뜻하지는 않는다.
     */
    private static boolean describesWholeWork(EditionEntity edition) {
        String description = edition.getImslpDescription();
        if (description == null || description.isBlank()) {
            return true;
        }
        String normalized = description.trim().toLowerCase(Locale.ROOT);
        if (COMPLETE_DESCRIPTION.matcher(normalized).find()) {
            return true;
        }
        return NUMERIC_PREFIX.matcher(normalized).find() && !belongsToCollection(edition);
    }

    /** 그 곡이 묶음 악보인가 — 수록곡 안내가 붙어 있으면 묶음이다. 곡이 없으면 안내 없음으로 본다(NPE 금지). */
    private static boolean belongsToCollection(EditionEntity edition) {
        if (edition.getWork() == null) {
            return false;
        }
        String guide = edition.getWork().getCollectionGuide();
        return guide != null && !guide.isBlank();
    }

    /**
     * 파일 두 칸을 채울 판본 — <b>1위 + 성격이 다른 것 중 최고 순위 1개</b>(기획 07 §3-3).
     * 입력은 호출자가 이미 호출자 고유 문턱(라이선스 등)으로 거른 후보 전체(<b>파일이 있는 것도 포함</b>)다.
     * {@link #isPracticeCandidate}를 통과하지 못한 것은 여기서 제외한다. 같은 성격의 2등은 채우지 않는다.
     * 반환 순서 = [1위, 다른 성격 1개]. 후보가 없으면 빈 리스트, 성격이 다른 후보가 없으면 1개.
     */
    public static List<EditionEntity> pickPair(List<EditionEntity> candidates) {
        List<EditionEntity> sorted = new ArrayList<>(candidates.stream()
                .filter(PracticeRanking::isPracticeCandidate)
                .toList());
        sorted.sort(ORDER);
        List<EditionEntity> pair = new ArrayList<>();
        if (sorted.isEmpty()) {
            return pair;
        }
        EditionEntity best = sorted.get(0);
        pair.add(best);
        EditionNature bestNature = tierOf(best).nature();
        for (EditionEntity other : sorted) {
            if (tierOf(other).nature() != bestNature) {
                pair.add(other);
                break;
            }
        }
        return pair;
    }

    /**
     * 그 곡에서 <b>새로 받을</b> 판본 (02 §13-7) — 재배포 라이선스인 판본(이미 파일이 있는 것 포함)으로 {@link #pickPair} 를 고른 뒤
     * 파일이 없는 것만 남긴다. 수집(§6-10)과 파일 계획(§13-8)이 이 메서드 하나를 쓴다.
     *
     * @param workEditions 그 곡의 모든 판본
     */
    public static List<EditionEntity> filesToFetch(List<EditionEntity> workEditions) {
        List<EditionEntity> redistributable = workEditions.stream()
                .filter(e -> LicenseCode.isRedistributable(e.getImslpLicenseCode()))
                .toList();
        return pickPair(redistributable).stream().filter(e -> !e.hasFile()).toList();
    }
}
