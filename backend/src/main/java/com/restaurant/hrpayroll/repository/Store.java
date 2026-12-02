package com.restaurant.hrpayroll.repository;

import static com.restaurant.hrpayroll.entity.Domain.*;



import jakarta.persistence.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;

@Repository
public class Store {

  @PersistenceContext
  EntityManager em;

  public <T> List<T> all(Class<T> type) {
    return em
      .createQuery("select e from " + type.getSimpleName() + " e", type)
      .getResultList();
  }

  public <T> T get(Class<T> type, String id) {
    T row = em.find(type, id);
    if (row == null) throw new ResponseStatusException(
      HttpStatus.NOT_FOUND,
      "Datensatz nicht gefunden."
    );
    return row;
  }

  public <T> T save(T row) {
    em.persist(row);
    return row;
  }

  public void flush() {
    em.flush();
  }

  public Optional<AccountSession> findSessionByHash(String sessionHash) {
    if (sessionHash == null || sessionHash.isBlank()) return Optional.empty();
    return em
      .createQuery("select s from AccountSession s where s.sessionHash=:h", AccountSession.class)
      .setParameter("h", sessionHash)
      .setMaxResults(1)
      .getResultStream()
      .findFirst();
  }

  public void touchSession(String id, java.time.Instant expiresAt) {
    em.createQuery(
      "update AccountSession s set s.expiresAt=:expiry where s.id=:id"
    )
      .setParameter("expiry", expiresAt)
      .setParameter("id", id)
      .executeUpdate();
  }

  public void detach(Object row) {
    if (row != null) em.detach(row);
  }

  public <T> T find(Class<T> type, String id) {
    return em.find(type, id);
  }

  public void lock(Object row) {
    em.lock(row, LockModeType.PESSIMISTIC_WRITE);
  }

  public UserAccount byEmail(String email) {
    if (email == null) return null;
    String q = email.toLowerCase(Locale.ROOT).trim();
    if (q.isEmpty()) return null;
    return em
      .createQuery(
        """
        select u from UserAccount u
        where lower(u.email)=:q or lower(u.email)=:domain or lower(u.email)=:atelier or lower(u.id)=:q
        order by case when lower(u.email)=:q then 0 when lower(u.id)=:q then 1
                      when lower(u.email)=:domain then 2 else 3 end, u.id
        """,
        UserAccount.class
      )
      .setParameter("q", q)
      .setParameter("domain", q + "@restaurant.example")
      .setParameter("atelier", q + "@atelier.local")
      .setMaxResults(1)
      .getResultStream()
      .findFirst()
      .orElse(null);
  }

  public Optional<AccountReset> findResetByTokenHash(String tokenHash) {
    return em
      .createQuery("select r from AccountReset r where r.tokenHash=:h", AccountReset.class)
      .setParameter("h", tokenHash)
      .setMaxResults(1)
      .getResultStream()
      .findFirst();
  }

  public void invalidateUnusedResets(String userId) {
    em
      .createQuery("update AccountReset r set r.used=true where r.userId=:uid and r.used=false")
      .setParameter("uid", userId)
      .executeUpdate();
  }

  public void revokeUserSessions(String userId, String keepSessionId) {
    if (keepSessionId == null) {
      em
        .createQuery("update AccountSession s set s.revoked=true where s.userId=:uid and s.revoked=false")
        .setParameter("uid", userId)
        .executeUpdate();
    } else {
      em
        .createQuery("update AccountSession s set s.revoked=true where s.userId=:uid and s.id<>:keep and s.revoked=false")
        .setParameter("uid", userId)
        .setParameter("keep", keepSessionId)
        .executeUpdate();
    }
  }

  public static void checkVersion(Row row, long expected) {
    if (row.version != expected) throw new ResponseStatusException(
      HttpStatus.CONFLICT,
      "Dieser Datensatz wurde geändert. Bitte neu laden."
    );
  }
}
