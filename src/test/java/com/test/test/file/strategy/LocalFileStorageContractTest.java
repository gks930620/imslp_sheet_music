package com.test.test.file.strategy;

import java.nio.file.Path;
import org.springframework.test.util.ReflectionTestUtils;

/** 로컬 구현(= 로컬 개발·통합테스트가 쓰는 쪽)이 공통 계약을 지킨다. */
class LocalFileStorageContractTest extends FileStorageStrategyContractTest {

    @Override
    FileStorageStrategy strategy(Path workDir) {
        LocalFileStorage storage = new LocalFileStorage();
        ReflectionTestUtils.setField(storage, "uploadDir", workDir.resolve("uploads").toString());
        return storage;
    }
}
