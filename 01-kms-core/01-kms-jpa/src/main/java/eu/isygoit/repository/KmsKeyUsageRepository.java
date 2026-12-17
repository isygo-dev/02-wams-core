package eu.isygoit.repository;

import eu.isygoit.model.KmsKeyUsage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;

@Repository
public interface KmsKeyUsageRepository extends JpaRepository<KmsKeyUsage, Long> {

    Optional<KmsKeyUsage> findByTenantAndKeyId(String tenant, String keyId);

    /**
     * Atomic increment (safe with several nodes).
     */
    @Modifying
    @Transactional
    @Query("update KmsKeyUsage u set u.encryptCount = u.encryptCount + :encrypt, u.decryptCount = u.decryptCount + :decrypt, "
            + "u.lastUsedDate = :last where u.tenant = :tenant and u.keyId = :keyId")
    int increment(@Param("tenant") String tenant, @Param("keyId") String keyId,
                  @Param("encrypt") long encrypt, @Param("decrypt") long decrypt, @Param("last") LocalDateTime last);
}
