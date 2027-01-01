package com.remaslover.telegrambotaq.service.user;

import com.remaslover.telegrambotaq.entity.User;
import com.remaslover.telegrambotaq.repository.UserRepository;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.telegram.telegrambots.meta.api.objects.Message;

import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Service
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);

    private final UserRepository userRepository;
    @PersistenceContext
    private EntityManager entityManager;
    private final TransactionTemplate transactionTemplate;
    private final LocalUserService localUserService;

    public UserService(UserRepository userRepository, EntityManager entityManager, TransactionTemplate transactionTemplate, LocalUserService localUserService) {
        this.userRepository = userRepository;
        this.entityManager = entityManager;
        this.transactionTemplate = transactionTemplate;
        this.localUserService = localUserService;
    }

    @CircuitBreaker(name = "userDatabaseMultipleRead", fallbackMethod = "getAllUsersFallback")
    public List<User> getAllUsers() {
        return userRepository.findAll();
    }

    public List<User> getAllUsersFallback(Throwable ex) {
        log.warn("БД недоступна, getAllUsers fallback: {}", ex.getMessage());
        return null;
    }

    @CircuitBreaker(name = "userDatabaseSingleRead", fallbackMethod = "getUserFallback")
    public User getUser(Message message) {
        long chatId = message.getChatId();
        return userRepository.findById(chatId).orElse(null);
    }

    public User getUserFallback(Message message, Throwable ex) {
        log.warn("БД недоступна, getUser({}) fallback: {}", message.getChatId(), ex.getMessage());
        return localUserService.get(message.getChatId());
    }

    public Optional<User> getUserById(long chatId) {
        return userRepository.findById(chatId);
    }

    @CircuitBreaker(name = "userDatabaseWrite", fallbackMethod = "deleteUserFallback")
    @Transactional
    public boolean deleteUser(Message message) {
        long chatId = message.getChatId();
        Optional<User> user = userRepository.findById(chatId);
        if (user.isPresent()) {
            userRepository.delete(user.get());
            localUserService.remove(chatId);
            log.info("User deleted: {}", chatId);
            return true;
        } else {
            log.warn("User not found for deletion: {}", chatId);
            return false;
        }
    }

    public boolean deleteUserFallback(Message message, Throwable ex) {
        long chatId = message.getChatId();
        log.warn("БД недоступна, удаляю {} только из локального кэша: {}",
                chatId, ex.getMessage());
        boolean removed = localUserService.remove(chatId);
        if (removed) {
            localUserService.markPendingDelete(chatId);
        }
        return removed;
    }

    @CircuitBreaker(name = "userDatabaseWrite", fallbackMethod = "registerUserFallback")
    public void registerUser(Message message) {
        transactionTemplate.execute(status -> {
            long chatId = message.getChatId();

            User user = userRepository.findById(chatId)
                    .orElseGet(() -> {
                        var chat = message.getChat();
                        User newUser = new User();
                        newUser.setId(chatId);
                        newUser.setFirstName(chat.getFirstName());
                        newUser.setLastName(chat.getLastName());
                        newUser.setUserName(chat.getUserName());
                        newUser.setRegisteredAt(new Date());

                        return userRepository.saveAndFlush(newUser);
                    });

            entityManager.lock(user, LockModeType.PESSIMISTIC_WRITE);

            if (!Objects.equals(user.getFirstName(), message.getChat().getFirstName()) ||
                !Objects.equals(user.getLastName(), message.getChat().getLastName()) ||
                !Objects.equals(user.getUserName(), message.getChat().getUserName())) {

                user.setFirstName(message.getChat().getFirstName());
                user.setLastName(message.getChat().getLastName());
                user.setUserName(message.getChat().getUserName());
                user.setRegisteredAt(new Date());
            }

            userRepository.save(user);
            log.debug("User processed: {}", user.getId());

            return null;

        });
        localUserService.addOrUpdate(message);
    }

    public void registerUserFallback(Message message, Throwable ex) {
        log.warn("БД недоступна, регистрирую {} только локально: {}",
                message.getChatId(), ex.getMessage());
        localUserService.addOrUpdate(message);
        localUserService.markPendingSync(message.getChatId());
    }

    public String formatUserData(User user) {
        return """
                👤 Ваши данные:
                            
                • ID: %d
                • Имя: %s
                • Фамилия: %s
                • Username: @%s
                • Зарегистрирован: %s
                """.formatted(
                user.getId(),
                user.getFirstName() != null ? user.getFirstName() : "Не указано",
                user.getLastName() != null ? user.getLastName() : "Не указано",
                user.getUserName() != null ? user.getUserName() : "Не указано",
                user.getRegisteredAt().toString()
        );
    }
}
