package eu.isygoit.repository;

import eu.isygoit.model.LinkedFileUploadSession;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface LinkedFileUploadSessionRepository extends JpaRepository<LinkedFileUploadSession, String> {

    Optional<LinkedFileUploadSession> findByIdAndTenantIgnoreCase(String id, String tenant);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select uploadSession from LinkedFileUploadSession uploadSession "
            + "where uploadSession.id = :id and lower(uploadSession.tenant) = lower(:tenant)")
    Optional<LinkedFileUploadSession> findForUpdateByIdAndTenant(
            @Param("id") String id, @Param("tenant") String tenant);

    List<LinkedFileUploadSession> findAllByStatusAndExpiresAtBefore(String status, Instant expiresAt);

    List<LinkedFileUploadSession> findAllByStatusInAndExpiresAtBefore(List<String> statuses, Instant expiresAt);
}
