package com.remaslover.telegrambotaq.service.user;

import com.remaslover.telegrambotaq.entity.User;
import com.remaslover.telegrambotaq.repository.UserRepository;
import com.remaslover.telegrambotaq.service.integration.S3BackupService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
@Component
@RequiredArgsConstructor
public class UserSyncScheduler {

    private final UserRepository userRepository;
    private final LocalUserService localUserService;
    private final S3BackupService s3BackupService;

    private final AtomicBoolean syncInProgress = new AtomicBoolean(false);
    private final AtomicBoolean backupInProgress = new AtomicBoolean(false);

    /**
     * При старте: если БД пуста — восстановить из S3.
     * Если БД не пуста — ничего не делать.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void restoreFromS3IfDbEmpty() {
        long dbCount = userRepository.count();
        if (dbCount > 0) {
            log.info("В БД {} пользователей, восстановление не требуется", dbCount);
            return;
        }
        List<User> backup = s3BackupService.loadAll();
        if (backup.isEmpty()) {
            log.info("S3 пуст, восстанавливать нечего");
            return;
        }
        log.info("БД пуста, восстанавливаю {} пользователей из S3", backup.size());
        userRepository.saveAll(backup);
    }

    /**
     * Синхронизация pending-пользователей в БД (раз в минуту).
     */
    @Scheduled(fixedDelay = 60_000)
    public void syncPending() {
        if (!localUserService.hasPendingSync()) {
            return;
        }
        if (!syncInProgress.compareAndSet(false, true)) {
            log.debug("syncPending уже выполняется, пропускаем");
            return;
        }
        try {
            for (Long chatId : localUserService.getPendingDeleteIds()) {
                try {
                    userRepository.deleteById(chatId);
                    localUserService.clearPendingDelete(chatId);
                    log.info("Удаление {} синхронизировано с БД", chatId);
                } catch (Exception e) {
                    log.warn("Не удалось синхронизировать удаление {}: {}", chatId, e.getMessage());
                    break;
                }
            }

            for (Long chatId : localUserService.getPendingSyncIds()) {
                User user = localUserService.get(chatId);
                if (user == null) {
                    localUserService.clearPendingSync(chatId);
                    continue;
                }
                try {
                    userRepository.save(user);
                    localUserService.clearPendingSync(chatId);
                    log.info("Пользователь {} синхронизирован с БД", chatId);
                } catch (Exception e) {
                    log.warn("Не удалось синхронизировать {}: {}", chatId, e.getMessage());
                    break;
                }
            }

            if (!localUserService.hasPendingSync()) {
                backupToS3();
            }
        } finally {
            syncInProgress.set(false);
        }
    }

    /**
     * Периодическое резервное копирование (раз в час).
     */
    @Scheduled(fixedDelay = 3_600_000)
    public void hourlyBackup() {
        backupToS3();
    }

    /**
     * Общая логика записи в S3 с защитой от параллельного запуска.
     */
    private void backupToS3() {
        if (!backupInProgress.compareAndSet(false, true)) {
            log.debug("backupToS3 уже выполняется, пропускаем");
            return;
        }
        try {
            List<User> allUsers = userRepository.findAll();
            if (!allUsers.isEmpty()) {
                s3BackupService.saveAll(allUsers);
            }
        } finally {
            backupInProgress.set(false);
        }
    }
}
