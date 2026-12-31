package com.remaslover.telegrambotaq.service.user;

import com.remaslover.telegrambotaq.entity.User;
import com.remaslover.telegrambotaq.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class UserSyncScheduler {

    private final UserRepository userRepository;
    private final LocalUserService localUserService;


    @Scheduled(fixedDelay = 60_000)
    public void syncPending() {
        if (!localUserService.hasPendingSync()) {
            return;
        }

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
    }
}
