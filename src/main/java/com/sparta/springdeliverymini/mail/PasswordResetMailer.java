package com.sparta.springdeliverymini.mail;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

// 재설정과 이메일 인증 메일을 커밋된 뒤 전용 스레드에서 보낸다.
//
// - 응답 시간으로 가입 여부를 알 수 없도록 요청 스레드에서 보내지 않는다. 큐가 차도 마찬가지라 버린다.
// - 실패해도 재시도하지 않는다. 사용자가 다시 요청하면 된다.
// - Executor를 빈으로 등록하면 Spring Boot의 기본 applicationTaskExecutor가 만들어지지 않아 직접 만든다.
@Slf4j
@Component
public class PasswordResetMailer {

    private static final int QUEUE_CAPACITY = 100;

    private final EmailSender emailSender;
    private final ThreadPoolExecutor executor;

    public PasswordResetMailer(EmailSender emailSender) {
        this.emailSender = emailSender;
        this.executor = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(QUEUE_CAPACITY),
                r -> {
                    Thread t = new Thread(r, "password-reset-mailer");
                    t.setDaemon(true);
                    return t;
                },
                (r, pool) -> log.warn("메일 발송 대기열이 가득 차 메일을 보내지 못함"));
    }

    // 트랜잭션 밖이면 바로 보낸다
    public void sendAfterCommit(Long userId, EmailMessage message) {
        sendAfterCommit("비밀번호 재설정", userId, message);
    }

    // purpose는 로그에 남길 메일 종류
    public void sendAfterCommit(String purpose, Long userId, EmailMessage message) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    submit(purpose, userId, message);
                }
            });
        } else {
            submit(purpose, userId, message);
        }
    }

    private void submit(String purpose, Long userId, EmailMessage message) {
        executor.execute(() -> {
            try {
                emailSender.send(message);
                log.info("{} 메일 발송 userId={}", purpose, userId);
            } catch (RuntimeException e) {
                // 예외 메시지에는 API 키와 주소가 없다
                log.warn("{} 메일 발송 실패 userId={}: {}", purpose, userId, e.getMessage());
            }
        });
    }

    // 이미 응답한 요청의 메일이 사라지지 않도록 잠깐 기다린다
    @PreDestroy
    void shutdown() throws InterruptedException {
        executor.shutdown();
        if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
            executor.shutdownNow();
        }
    }
}
