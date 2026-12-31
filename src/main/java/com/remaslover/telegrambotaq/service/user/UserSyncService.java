package com.remaslover.telegrambotaq.service.user;

import com.remaslover.telegrambotaq.entity.User;
import com.remaslover.telegrambotaq.repository.UserRepository;
import com.remaslover.telegrambotaq.service.integration.S3BackupService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@Slf4j
@RequiredArgsConstructor
public class UserSyncService {

    private final UserRepository userRepository;
    private final LocalUserService localUserService;
    private final S3BackupService s3BackupService;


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

    @Scheduled(fixedDelay = 60_000)
    public void syncPendingToDb() {
        if (!localUserService.hasPendingSync()) {
            return;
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
            } catch (Exception ex) {
                log.warn("Не удалось синхронизировать {}: {}", chatId, ex.getMessage());
                break;
            }
        }
        if (!localUserService.hasPendingSync()) {
            s3BackupService.saveAll(userRepository.findAll());
        }
    }

    @Scheduled(fixedDelay = 3_600_000)
    public void hourlyBackup() {
        if (localUserService.hasPendingSync()) {
            return;
        }
        List<User> allUsers = userRepository.findAll();
        if (!allUsers.isEmpty()) {
            s3BackupService.saveAll(allUsers);
        }
    }

}
