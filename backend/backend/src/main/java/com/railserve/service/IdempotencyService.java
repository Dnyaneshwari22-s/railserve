package com.railserve.service;

import static com.railserve.exception.GlobalExceptionHandler.ApiException.conflict;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.railserve.entity.Entities.IdempotencyKey;
import com.railserve.exception.GlobalExceptionHandler.ApiException;
import com.railserve.repository.Repositories.IdempotencyRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.function.Supplier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Idempotency for create APIs.
 * 1. The key row is inserted (IN_PROGRESS) in its own transaction; the UNIQUE(user, endpoint, key) index lets exactly one request win.
 * 2. The business work and the COMPLETED + stored response are written in ONE transaction, so they commit or roll back together.
 * 3. If the work fails, the key row is deleted so the client can retry with the same key.
 * 4. A row stuck IN_PROGRESS (instance crashed) is taken over after STALE_MINUTES.
 */
@Service
public class IdempotencyService {
    private static final long STALE_MINUTES = 2, RETENTION_HOURS = 24;
    private final IdempotencyRepository repo;
    private final ObjectMapper om;
    private final TransactionTemplate tx, txNew;

    public IdempotencyService(IdempotencyRepository repo, ObjectMapper om, PlatformTransactionManager pm) {
        this.repo = repo; this.om = om;
        this.tx = new TransactionTemplate(pm);
        this.txNew = new TransactionTemplate(pm);
        this.txNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public <T> T execute(Long uid, String endpoint, String key, Object request, Class<T> type, Supplier<T> action) {
        if (key == null || key.isBlank()) return action.get(); // header is optional
        String hash = hash(request);
        Long id;
        try {
            id = txNew.execute(s -> repo.saveAndFlush(newRecord(uid, endpoint, key, hash)).getId());
        } catch (DataIntegrityViolationException duplicate) {
            IdempotencyKey r = repo.findByUserIdAndEndpointAndIdemKey(uid, endpoint, key).orElseThrow(() -> conflict("Please retry the request"));
            if (!r.getRequestHash().equals(hash))
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Idempotency-Key was already used with a different request");
            if ("COMPLETED".equals(r.getStatus())) return read(r.getResponseJson(), type);
            if (r.getCreatedAt().isBefore(LocalDateTime.now().minusMinutes(STALE_MINUTES))) { // abandoned by a crashed instance
                txNew.executeWithoutResult(s -> repo.deleteById(r.getId()));
                return execute(uid, endpoint, key, request, type, action);
            }
            throw conflict("A request with this Idempotency-Key is still in progress");
        }
        try {
            return tx.execute(s -> {
                T result = action.get();
                IdempotencyKey r = repo.findById(id).orElseThrow();
                r.setStatus("COMPLETED");
                r.setResponseJson(write(result));
                return result;
            });
        } catch (RuntimeException e) {
            txNew.executeWithoutResult(s -> repo.deleteById(id)); // failed: allow a retry with the same key
            throw e;
        }
    }

    @Scheduled(fixedDelay = 3_600_000)
    @Transactional
    public void purgeOld() { repo.deleteByCreatedAtBefore(LocalDateTime.now().minusHours(RETENTION_HOURS)); }

    private IdempotencyKey newRecord(Long uid, String endpoint, String key, String hash) {
        var r = new IdempotencyKey();
        r.setUserId(uid); r.setEndpoint(endpoint); r.setIdemKey(key); r.setRequestHash(hash);
        r.setStatus("IN_PROGRESS"); r.setCreatedAt(LocalDateTime.now());
        return r;
    }

    private String hash(Object request) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(om.writeValueAsString(request).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d);
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    private String write(Object o) { try { return om.writeValueAsString(o); } catch (Exception e) { throw new IllegalStateException(e); } }
    private <T> T read(String json, Class<T> t) { try { return om.readValue(json, t); } catch (Exception e) { throw new IllegalStateException(e); } }
}
