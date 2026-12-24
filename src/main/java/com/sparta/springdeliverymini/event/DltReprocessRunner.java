package com.sparta.springdeliverymini.event;

import com.sparta.springdeliverymini.event.DltReprocessor.Result;
import com.sparta.springdeliverymini.lock.DistributedLock;
import com.sparta.springdeliverymini.lock.LockUnavailableException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

// DLT 재처리 CLI. dlt-reprocess 프로필로 띄우면 재처리만 하고 종료한다. 사용법은 docs/architecture.md Kafka 장.
//
// --all                       아직 처리하지 않은 메시지 전체
// --partition=N --offset=M    한 건만
//
// 종료 코드: 0 성공, 1 실패나 이미 실행 중, 2 인자 오류
// 원인을 고친 뒤 드물게 실행하는 작업이라 관리자 API로 열어 두지 않았다.
// 동시에 실행하면 같은 메시지를 두 번 보내므로 락을 잡고, 락을 확인할 수 없으면 실행하지 않는다.
@Slf4j
@Component
@Profile(DltReprocessRunner.PROFILE)
public class DltReprocessRunner implements ApplicationRunner {

    public static final String PROFILE = "dlt-reprocess";
    static final String LOCK_NAME = "dlt-reprocess";
    // 평소에는 비어 있어 금방 끝나지만 넉넉히 잡는다
    static final Duration LOCK_AT_MOST_FOR = Duration.ofMinutes(30);

    static final int EXIT_OK = 0;
    static final int EXIT_FAILED = 1;
    static final int EXIT_USAGE = 2;

    private static final String USAGE = "사용법: --all | --partition=<번호> --offset=<오프셋>";

    private final DltReprocessor reprocessor;
    private final DistributedLock lock;
    private final ConfigurableApplicationContext context;

    public DltReprocessRunner(DltReprocessor reprocessor, DistributedLock lock, ConfigurableApplicationContext context) {
        this.reprocessor = reprocessor;
        this.lock = lock;
        this.context = context;
    }

    @Override
    public void run(ApplicationArguments args) {
        int exitCode = execute(args);
        // Kafka나 Redis 클라이언트 스레드가 남아 프로세스가 끝나지 않는 것도 막는다
        System.exit(SpringApplication.exit(context, () -> exitCode));
    }

    // 테스트에서 프로세스를 끝내지 않고 종료 코드를 확인하려고 나눴다
    int execute(ApplicationArguments args) {
        Command command;
        try {
            command = Command.parse(args);
        } catch (IllegalArgumentException e) {
            log.error("{} — {}", e.getMessage(), USAGE);
            return EXIT_USAGE;
        }

        AtomicReference<Result> result = new AtomicReference<>();
        try {
            boolean acquired = lock.executeIfAcquired(LOCK_NAME, LOCK_AT_MOST_FOR, Duration.ZERO,
                    () -> result.set(command.all()
                            ? reprocessor.reprocessAll()
                            : reprocessor.reprocessOne(command.partition(), command.offset())));
            if (!acquired) {
                log.error("DLT 재처리가 이미 실행 중입니다 — 끝난 뒤 다시 실행하세요.");
                return EXIT_FAILED;
            }
        } catch (LockUnavailableException e) {
            log.error("Redis 장애로 실행 락을 확인할 수 없어 재처리하지 않습니다.", e);
            return EXIT_FAILED;
        } catch (IllegalArgumentException e) {
            log.error("{} — {}", e.getMessage(), USAGE);
            return EXIT_USAGE;
        } catch (RuntimeException e) {
            // 보낸 건까지는 진행 위치가 남아 있어 다시 실행하면 이어서 처리한다
            log.error("DLT 재처리 실패", e);
            return EXIT_FAILED;
        }

        Result done = result.get();
        if (done.succeeded()) {
            log.info("DLT 재처리 완료 — 재발행 {}건, 건너뜀 {}건", done.republished(), done.skipped());
            return EXIT_OK;
        }
        log.error("DLT 재처리 중단 — 재발행 {}건, 건너뜀 {}건, 실패 partition={}, offset={}, 원인: {} (원인 해결 후 다시 실행하면 이 건부터 이어서 처리)",
                done.republished(), done.skipped(), done.failure().partition(), done.failure().offset(),
                done.failure().reason());
        return EXIT_FAILED;
    }

    record Command(boolean all, int partition, long offset) {

        static Command parse(ApplicationArguments args) {
            if (!args.getNonOptionArgs().isEmpty()) {
                throw new IllegalArgumentException("알 수 없는 인자: " + args.getNonOptionArgs());
            }
            boolean all = args.containsOption("all");
            boolean partition = args.containsOption("partition");
            boolean offset = args.containsOption("offset");
            if (all && (partition || offset)) {
                throw new IllegalArgumentException("--all과 --partition·--offset은 함께 쓸 수 없습니다.");
            }
            if (all) {
                return new Command(true, 0, 0);
            }
            if (!partition || !offset) {
                throw new IllegalArgumentException("--all 또는 --partition과 --offset을 함께 지정하세요.");
            }
            int partitionNumber = (int) number(args, "partition");
            long offsetNumber = number(args, "offset");
            return new Command(false, partitionNumber, offsetNumber);
        }

        private static long number(ApplicationArguments args, String name) {
            List<String> values = args.getOptionValues(name);
            if (values.size() != 1) {
                throw new IllegalArgumentException("--" + name + " 값을 하나만 지정하세요.");
            }
            long value;
            try {
                value = Long.parseLong(values.getFirst().trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("--" + name + "는 숫자여야 합니다: " + values.getFirst());
            }
            if (value < 0 || ("partition".equals(name) && value > Integer.MAX_VALUE)) {
                throw new IllegalArgumentException("--" + name + "는 0 이상이어야 합니다: " + value);
            }
            return value;
        }
    }
}
