package com.restaurant.hrpayroll.service;

import static com.restaurant.hrpayroll.entity.Domain.AuthAttempt;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Persists authentication / MFA / reset rate-limit counters in MySQL (`auth_attempts`)
 * using independent transactions so blocked or rejected attempts are never lost on rollback.
 */
@Service
public class AuthThrottleService {

  @PersistenceContext
  private EntityManager em;

  @Transactional(propagation = Propagation.REQUIRES_NEW, noRollbackFor = ResponseStatusException.class)
  public void checkAndIncrement(String key, int limit) {
    Instant now = Instant.now();
    Instant cutoff = now.minusSeconds(900);
    em.createQuery("delete from AuthAttempt a where a.sinceUtc < :cutoff")
      .setParameter("cutoff", cutoff)
      .executeUpdate();

    AuthAttempt attempt = em.find(AuthAttempt.class, key, LockModeType.PESSIMISTIC_WRITE);
    if (attempt == null) {
      attempt = new AuthAttempt();
      attempt.attemptKey = key;
      attempt.attemptCount = 1;
      attempt.sinceUtc = now;
      em.persist(attempt);
      return;
    }

    if (attempt.sinceUtc.isBefore(cutoff)) {
      attempt.attemptCount = 1;
      attempt.sinceUtc = now;
      return;
    }

    int previous = attempt.attemptCount;
    attempt.attemptCount = previous + 1;
    if (previous >= limit) {
      throw new ResponseStatusException(
        HttpStatus.TOO_MANY_REQUESTS,
        "Quá nhiều lần thử đăng nhập (Zu viele Versuche). Vui lòng thử lại sau 15 phút."
      );
    }
  }

  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void clear(String key) {
    if (key == null || key.isBlank()) return;
    AuthAttempt attempt = em.find(AuthAttempt.class, key, LockModeType.PESSIMISTIC_WRITE);
    if (attempt != null) {
      em.remove(attempt);
    }
  }

  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void clearAll() {
    em.createQuery("delete from AuthAttempt").executeUpdate();
  }
}
