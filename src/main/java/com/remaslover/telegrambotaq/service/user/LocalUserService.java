package com.remaslover.telegrambotaq.service.user;

import com.remaslover.telegrambotaq.entity.User;
import org.springframework.stereotype.Service;
import org.telegram.telegrambots.meta.api.objects.Message;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class LocalUserService {

    private final Map<Long, User> cache = new ConcurrentHashMap<>();
    private final Set<Long> pendingSyncIds = ConcurrentHashMap.newKeySet();
    private final Set<Long> pendingDeleteIds = ConcurrentHashMap.newKeySet();


    public void addOrUpdate(User user) {
        cache.put(user.getId(), user);
    }


    public void addOrUpdate(Message message) {
        var chat = message.getChat();
        User user = cache.getOrDefault(message.getChatId(), new User());
        user.setId(message.getChatId());
        user.setFirstName(chat.getFirstName());
        user.setLastName(chat.getLastName());
        user.setUserName(chat.getUserName());
        user.setRegisteredAt(new Date());
        cache.put(user.getId(), user);
    }

    public User get(Long chatId) {
        return cache.get(chatId);
    }

    public List<User> getUserList() {
        return new ArrayList<>(cache.values());
    }


    public boolean remove(Long chatId) {
        return cache.remove(chatId) != null;
    }

    public void markPendingSync(Long chatId) {
        pendingSyncIds.add(chatId);
        pendingDeleteIds.remove(chatId);
    }

    public void clearPendingSync(Long chatId) {
        pendingSyncIds.remove(chatId);
    }

    public Set<Long> getPendingSyncIds() {
        return Set.copyOf(pendingSyncIds);
    }

    public void markPendingDelete(Long chatId) {
        pendingDeleteIds.add(chatId);
        pendingSyncIds.remove(chatId);
    }

    public void clearPendingDelete(Long chatId) {
        pendingDeleteIds.remove(chatId);
    }

    public Set<Long> getPendingDeleteIds() {
        return Set.copyOf(pendingDeleteIds);
    }

    public boolean hasPendingSync() {
        return !pendingSyncIds.isEmpty() || !pendingDeleteIds.isEmpty();
    }
}
