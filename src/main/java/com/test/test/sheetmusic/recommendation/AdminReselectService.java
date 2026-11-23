package com.test.test.sheetmusic.recommendation;

import com.test.test.common.exception.BusinessRuleException;
import com.test.test.common.exception.DuplicateResourceException;
import com.test.test.common.exception.EntityNotFoundException;
import com.test.test.jwt.model.CustomUserAccount;
import com.test.test.sheetmusic.common.CurrentUser;
import com.test.test.sheetmusic.edition.AdminEditionService;
import com.test.test.sheetmusic.edition.EditionEntity;
import com.test.test.sheetmusic.edition.FileFetchStatus;
import com.test.test.sheetmusic.edition.KoreaCopyright;
import com.test.test.sheetmusic.edition.PracticeRanking;
import com.test.test.sheetmusic.edition.PracticeTier;
import com.test.test.sheetmusic.edition.repository.DownloadLogRepository;
import com.test.test.sheetmusic.edition.repository.EditionRepository;
import com.test.test.sheetmusic.recommendation.dto.ReselectDTOs;
import com.test.test.sheetmusic.work.WorkEntity;
import com.test.test.sheetmusic.work.repository.WorkRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 연습용 기준 재선정 (02 §13-8·§13-9, 기획 07 §7).
 *
 * <p>미리보기와 실행이 <b>같은 함수</b>({@link #evaluate})로 계산한다 — 화면이 보낸 판본 id 를 믿지 않고 서버가 다시 계산한다.
 * 순위·문턱은 {@link PracticeRanking} 에만 있고 여기서 복사하지 않는다. 파일 받기는 새 워커를 만들지 않고
 * {@link AdminEditionService#requestFetch} 를 재사용한다(IMSLP 커넥션 1개·2초 간격·재시작 복구가 그 경로에 있다).
 *
 * <p>클래스 전체에 트랜잭션을 걸지 않는다 — {@link #fetchFiles()} 는 읽기를 끝낸 뒤 판본마다 별도 트랜잭션
 * ({@code requestFetch})으로 대기열에 넣어야 하기 때문이다.
 */
@Service
@RequiredArgsConstructor
public class AdminReselectService {

    /** 파일 하나당 걸리는 시간 — 요청 간격 2초 + 파일 대기 15초 (02 §13-8). */
    static final int SECONDS_PER_FILE = 17;

    private final WorkRepository workRepository;
    private final EditionRepository editionRepository;
    private final DownloadLogRepository downloadLogRepository;
    private final RecommendationLogService recommendationLogService;
    private final AdminEditionService adminEditionService;
    private final TransactionTemplate transactionTemplate;

    private enum Group { AUTO, NO_RECORD, HUMAN }

    private enum Action { REPLACE, CLEAR }

    /** 한 곡의 재선정 계산 결과 — 미리보기와 실행이 공유한다. */
    private record Evaluation(Group group, Action action, EditionEntity current, EditionEntity next,
                              int candidateCount, boolean needsJudgment) {
    }

    // ===== §13-8 파일 계획 · 파일 받기 =====

    @Transactional(readOnly = true)
    public ReselectDTOs.FilePlan filePlan() {
        return buildFilePlan();
    }

    /** 대기열에 넣는 것은 {@code requestFetch} 가 판본마다 짧은 트랜잭션으로 한다(커밋 뒤 워커에 제출). */
    public ReselectDTOs.FetchFilesResult fetchFiles() {
        ReselectDTOs.FilePlan plan = transactionTemplate.execute(status -> buildFilePlan());
        int queued = 0;
        int alreadyInProgress = 0;
        for (ReselectDTOs.FilePlanItem item : plan.getItems()) {
            if (item.getFileFetchStatus() == FileFetchStatus.QUEUED
                    || item.getFileFetchStatus() == FileFetchStatus.FETCHING) {
                alreadyInProgress++;
                continue;
            }
            try {
                adminEditionService.requestFetch(item.getEditionId());
                queued++;
            } catch (DuplicateResourceException e) {
                alreadyInProgress++;
            } catch (BusinessRuleException e) {
                // 계획을 만든 뒤 파일이 생겼거나 표기가 바뀐 판본 — 일괄이라 한 건이 전체를 막으면 안 된다.
            }
        }
        return ReselectDTOs.FetchFilesResult.builder().queued(queued).alreadyInProgress(alreadyInProgress).build();
    }

    private ReselectDTOs.FilePlan buildFilePlan() {
        List<WorkEntity> works = workRepository.findAllVisible();
        Map<Long, List<EditionEntity>> byWork = editionsByWork(works);
        List<ReselectDTOs.FilePlanItem> items = new ArrayList<>();
        Set<Long> planWorks = new HashSet<>();
        int inProgress = 0;
        int failed = 0;
        for (WorkEntity work : works) {
            for (EditionEntity edition : PracticeRanking.filesToFetch(byWork.getOrDefault(work.getId(), List.of()))) {
                if (edition.getImslpFileId() == null || edition.getImslpFileId().isBlank()) {
                    continue;
                }
                planWorks.add(work.getId());
                FileFetchStatus fetchStatus = edition.getFileFetchStatus();
                if (fetchStatus == FileFetchStatus.QUEUED || fetchStatus == FileFetchStatus.FETCHING) {
                    inProgress++;
                } else if (fetchStatus == FileFetchStatus.FAILED) {
                    failed++;
                }
                items.add(ReselectDTOs.FilePlanItem.builder()
                        .workId(work.getId())
                        .titleKo(work.getTitleKo())
                        .editionId(edition.getId())
                        .imslpFileId(edition.getImslpFileId())
                        .editionNature(PracticeRanking.tierOf(edition).nature())
                        .publishYear(edition.getPublishYear())
                        .licenseCode(edition.getImslpLicenseCode())
                        .fileFetchStatus(fetchStatus)
                        .build());
            }
        }
        return ReselectDTOs.FilePlan.builder()
                .workCount(planWorks.size())
                .fileCount(items.size())
                .estimatedSeconds(items.size() * SECONDS_PER_FILE)
                .inProgress(inProgress)
                .failed(failed)
                .items(items)
                .build();
    }

    // ===== §13-9 미리보기 =====

    @Transactional(readOnly = true)
    public ReselectDTOs.Preview preview() {
        List<WorkEntity> works = workRepository.findAllVisible().stream()
                .filter(w -> w.getRecommendedEdition() != null)
                .toList();
        List<Long> workIds = works.stream().map(WorkEntity::getId).toList();
        Map<Long, List<EditionEntity>> editions = editionsByWork(works);
        Map<Long, WorkRecommendationLogEntity> tops = recommendationLogService.latestLineByWork(workIds);

        List<ReselectDTOs.PreviewItem> items = new ArrayList<>();
        int autoCount = 0;
        int noRecordCount = 0;
        int excludedHuman = 0;
        int needsJudgment = 0;
        for (WorkEntity work : works) {
            Evaluation e = evaluate(work, editions.getOrDefault(work.getId(), List.of()), tops.get(work.getId()));
            if (e.group() == Group.HUMAN) {
                excludedHuman++;
                continue;
            }
            if (e.needsJudgment()) {
                needsJudgment++;
            }
            if (e.action() == null) {
                continue;
            }
            if (e.group() == Group.AUTO) {
                autoCount++;
            } else {
                noRecordCount++;
            }
            items.add(ReselectDTOs.PreviewItem.builder()
                    .workId(work.getId())
                    .titleKo(work.getTitleKo())
                    .action(e.action().name())
                    .group(e.group().name())
                    .defaultChecked(e.group() == Group.AUTO)
                    .reviewed(work.isRecommendedEditionReviewed())
                    .hasDownloadHistory(downloadLogRepository.existsByWorkId(work.getId()))
                    .current(brief(e.current()))
                    .next(brief(e.next()))
                    .build());
        }
        return ReselectDTOs.Preview.builder()
                .changeCount(items.size())
                .autoCount(autoCount)
                .noRecordCount(noRecordCount)
                .excludedHumanCount(excludedHuman)
                .needsJudgmentCount(needsJudgment)
                .items(items)
                .build();
    }

    // ===== §13-9 실행 =====

    @Transactional
    public ReselectDTOs.ApplyResult apply(ReselectDTOs.ApplyRequest request, CustomUserAccount account) {
        String batchId = UUID.randomUUID().toString();
        Instant decidedAt = Instant.now();
        List<Long> workIds = new ArrayList<>(new LinkedHashSet<>(request.getWorkIds()));
        Map<Long, WorkEntity> works = workRepository.findAllById(workIds).stream()
                .collect(Collectors.toMap(WorkEntity::getId, w -> w));
        Map<Long, List<EditionEntity>> editions = editionsByWork(works.values());
        Map<Long, WorkRecommendationLogEntity> tops = recommendationLogService.latestLineByWork(workIds);

        int changed = 0;
        List<ReselectDTOs.Skipped> skipped = new ArrayList<>();
        for (Long workId : workIds) {
            WorkEntity work = works.get(workId);
            if (work == null || work.isHidden() || work.getRecommendedEdition() == null) {
                skipped.add(skip(workId, "NOT_ELIGIBLE"));
                continue;
            }
            Evaluation e = evaluate(work, editions.getOrDefault(workId, List.of()), tops.get(workId));
            if (e.group() == Group.HUMAN) {
                skipped.add(skip(workId, "HUMAN_CHOSEN"));
                continue;
            }
            if (e.action() == null) {
                skipped.add(skip(workId, "NO_CHANGE"));
                continue;
            }
            if (e.action() == Action.REPLACE) {
                recommendationLogService.recordPracticeReassigned(workId, e.next(), e.current(),
                        e.candidateCount(), batchId, decidedAt);
                work.recommend(e.next());
            } else {
                recommendationLogService.recordPracticeCleared(workId, CurrentUser.id(account), account.getNickname(),
                        e.current(), batchId, decidedAt);
                work.clearRecommendation();
            }
            changed++;
        }
        return ReselectDTOs.ApplyResult.builder().batchId(batchId).changed(changed).skipped(skipped).build();
    }

    // ===== §13-9 되돌리기 =====

    @Transactional
    public ReselectDTOs.UndoResult undo(ReselectDTOs.UndoRequest request) {
        String batchId = request.getBatchId();
        List<WorkRecommendationLogEntity> lines = recommendationLogService.linesOfBatch(batchId);
        if (lines.isEmpty()) {
            throw EntityNotFoundException.of("재선정 실행", batchId);
        }
        Set<Long> alreadyUndone = new HashSet<>();
        for (WorkRecommendationLogEntity line : lines) {
            if (line.getAutoRule() == RecommendationAutoRule.PRACTICE_TIER_UNDO) {
                alreadyUndone.add(line.getWorkId());
            }
        }
        List<WorkRecommendationLogEntity> targets = lines.stream()
                .filter(l -> l.getAutoRule() != RecommendationAutoRule.PRACTICE_TIER_UNDO)
                .filter(l -> !alreadyUndone.contains(l.getWorkId()))
                .toList();
        List<Long> workIds = targets.stream().map(WorkRecommendationLogEntity::getWorkId).toList();
        Map<Long, WorkRecommendationLogEntity> tops = recommendationLogService.latestLineByWork(workIds);
        Map<Long, WorkEntity> works = workRepository.findAllById(workIds).stream()
                .collect(Collectors.toMap(WorkEntity::getId, w -> w));

        int reverted = 0;
        int changedByHuman = 0;
        int unavailable = 0;
        Instant decidedAt = Instant.now();
        for (WorkRecommendationLogEntity line : targets) {
            WorkEntity work = works.get(line.getWorkId());
            WorkRecommendationLogEntity top = tops.get(line.getWorkId());
            if (work == null || top == null || !top.getId().equals(line.getId())
                    || !isStillInEffect(work, line)) {
                changedByHuman++;
                continue;
            }
            EditionEntity restore = line.getPreviousEditionId() == null ? null
                    : editionRepository.findById(line.getPreviousEditionId()).orElse(null);
            if (restore == null || !restore.hasFile()) {
                unavailable++;
                continue;
            }
            EditionEntity replaced = work.getRecommendedEdition();   // 내리기 줄이면 null
            work.recommend(restore);
            recommendationLogService.recordPracticeUndone(work.getId(), restore, replaced, batchId, decidedAt);
            reverted++;
        }
        return ReselectDTOs.UndoResult.builder()
                .reverted(reverted)
                .skippedChangedByHuman(changedByHuman)
                .skippedUnavailable(unavailable)
                .build();
    }

    /** 그 줄이 남긴 상태가 지금도 그대로인가 — 교체는 그 줄의 판본이 추천, 내리기는 추천 없음. */
    private boolean isStillInEffect(WorkEntity work, WorkRecommendationLogEntity line) {
        EditionEntity current = work.getRecommendedEdition();
        if (line.getAction() == RecommendationAction.CLEARED) {
            return current == null;
        }
        return current != null && current.getId().equals(line.getEditionId());
    }

    // ===== 공통 계산 =====

    private Evaluation evaluate(WorkEntity work, List<EditionEntity> editions, WorkRecommendationLogEntity top) {
        EditionEntity current = work.getRecommendedEdition();
        Group group = groupOf(top);

        List<EditionEntity> open = editions.stream()
                .filter(e -> e.hasFile() && e.getKoreaCopyright() == KoreaCopyright.FREE
                        && PracticeRanking.isPracticeCandidate(e))
                .sorted(PracticeRanking.order())
                .toList();
        EditionEntity next = open.isEmpty() ? null : open.get(0);
        Action action = decide(current, next);

        boolean needsJudgment = false;
        if (group != Group.HUMAN) {
            EditionEntity ifOpened = editions.stream()
                    .filter(e -> e.hasFile() && PracticeRanking.isPracticeCandidate(e)
                            && (e.getKoreaCopyright() == KoreaCopyright.FREE
                            || e.getKoreaCopyright() == KoreaCopyright.UNKNOWN))
                    .min(PracticeRanking.order())
                    .orElse(null);
            needsJudgment = ifOpened != null && (next == null || !ifOpened.getId().equals(next.getId()))
                    && decide(current, ifOpened) == Action.REPLACE;
        }
        return new Evaluation(group, action, current, next, open.size(), needsJudgment);
    }

    /** 맨 위 줄로 묶음을 가른다 — 사람이 정했거나 되돌린 곡은 HUMAN(C) 이라 건드리지 않는다. */
    private Group groupOf(WorkRecommendationLogEntity top) {
        if (top == null || top.getAction() == RecommendationAction.CLEARED) {
            return Group.NO_RECORD;
        }
        if (top.getSource() == RecommendationSource.AUTO
                && top.getAutoRule() != RecommendationAutoRule.PRACTICE_TIER_UNDO) {
            return Group.AUTO;
        }
        return Group.HUMAN;
    }

    /**
     * 교체: 새 1위가 다른 판본이고 계층이 더 위이거나 지금 추천이 문턱 밖(자필·독주 불가)일 때.
     * 내리기: 지금 추천이 문턱 밖인데 새 1위가 없을 때. 같은 계층의 다운로드 수 차이만으로는 바꾸지 않는다.
     */
    private Action decide(EditionEntity current, EditionEntity next) {
        boolean outside = current.isNonSolo() || PracticeRanking.tierOf(current) == PracticeTier.MANUSCRIPT;
        if (next == null) {
            return outside ? Action.CLEAR : null;
        }
        if (next.getId().equals(current.getId())) {
            return null;
        }
        boolean higher = PracticeRanking.tierOf(next).compareTo(PracticeRanking.tierOf(current)) < 0;
        return outside || higher ? Action.REPLACE : null;
    }

    private Map<Long, List<EditionEntity>> editionsByWork(Collection<WorkEntity> works) {
        List<Long> ids = works.stream().map(WorkEntity::getId).toList();
        Map<Long, List<EditionEntity>> map = new LinkedHashMap<>();
        if (ids.isEmpty()) {
            return map;
        }
        for (EditionEntity edition : editionRepository.findByWorkIds(ids)) {
            map.computeIfAbsent(edition.getWork().getId(), k -> new ArrayList<>()).add(edition);
        }
        return map;
    }

    private ReselectDTOs.EditionBrief brief(EditionEntity edition) {
        if (edition == null) {
            return null;
        }
        return ReselectDTOs.EditionBrief.builder()
                .editionId(edition.getId())
                .editionNature(PracticeRanking.tierOf(edition).nature())
                .publishYear(edition.getPublishYear())
                .publisher(edition.getPublisher())
                .editor(edition.getEditor())
                .imslpDownloadCount(edition.getImslpDownloadCount())
                .build();
    }

    private ReselectDTOs.Skipped skip(Long workId, String reason) {
        return ReselectDTOs.Skipped.builder().workId(workId).reason(reason).build();
    }
}
