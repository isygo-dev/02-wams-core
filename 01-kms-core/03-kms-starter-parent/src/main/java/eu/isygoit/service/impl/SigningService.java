package eu.isygoit.service.impl;

import eu.isygoit.dto.KmsDtos.*;
import eu.isygoit.enums.IEnumKeyStatus;
import eu.isygoit.enums.IEnumKeyUsage;
import eu.isygoit.enums.IEnumSignatureAlgorithm;
import eu.isygoit.exception.*;
import eu.isygoit.mapper.AlgorithmMapper;
import eu.isygoit.model.KmsKey;
import eu.isygoit.model.KmsKeyVersion;
import eu.isygoit.repository.KmsKeyRepository;
import eu.isygoit.repository.KmsKeyVersionRepository;
import eu.isygoit.service.ICryptoService;
import eu.isygoit.service.ISigningService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

/**
 * The type Signing service.
 * <p>
 * Write operations (sign, generate MAC) use the current enabled key version; read operations
 * (verify, verify MAC) accept an optional key version and otherwise try the enabled versions, current one first,
 * so that signatures/MACs produced before a rotation stay verifiable.
 * Keys that have no version row (legacy data) fall back to the material stored on the key itself.
 */
@Slf4j
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class SigningService implements ISigningService {

    private final KmsKeyRepository kmsKeyRepository;
    private final KmsKeyVersionRepository kmsKeyVersionRepository;
    private final ICryptoService cryptoService;

    /**
     * Key material of one key version (the private/secret part and the X.509 public key).
     */
    private record KeyMaterialRef(String versionId, byte[] keyMaterial, byte[] publicKey) {

        @Override
        public String toString() {
            return "KeyMaterialRef[versionId=" + versionId + "]";
        }
    }

    @Override
    public SignResponse sign(String tenant, SignRequest request) {

        log.info("Signing message for tenant: {} with keyId: {} using algorithm: {}",
                tenant,
                request.getKeyId(),
                request.getSigningAlgorithm());

        KmsKey kmsKey = kmsKeyRepository.findByTenantAndKeyId(
                        tenant,
                        request.getKeyId()
                )
                .orElseThrow(() -> new KeyNotFoundException(request.getKeyId()));

        if (kmsKey.isExpired()) {
            throw new KeyExpiredException("KMS Key material has expired: " + kmsKey.getKeyId());
        }

        if (!kmsKey.isEnabled()) {
            throw new DisabledKeyException(eu.isygoit.utils.KmsMessages.keyNotEnabled(kmsKey));
        }

        if (kmsKey.getKeyUsage() != IEnumKeyUsage.Types.SIGN_VERIFY) {
            throw new KeyNotAllowedForUsageException("KMS Key is not authorized for signing");
        }

        if (request.getSigningAlgorithm() == null) {
            throw new WrongAlgorithmException("Signing algorithm is required");
        }
        checkSigningAlgorithm(kmsKey, request.getSigningAlgorithm());

        byte[] message = Base64.getDecoder().decode(request.getMessage());

        KeyMaterialRef current = currentMaterial(tenant, kmsKey);

        byte[] signature = cryptoService.signData(
                message,
                current.keyMaterial(),
                request.getSigningAlgorithm()
        );

        return SignResponse.builder()
                .signature(Base64.getEncoder().encodeToString(signature))
                .keyId(kmsKey.getKeyId())
                .keyVersionId(current.versionId())
                .build();
    }

    @Override
    public VerifyResponse verify(String tenant, VerifyRequest request) {

        log.info("Verifying signature for tenant: {} with keyId: {}", tenant, request.getKeyId());

        KmsKey kmsKey = kmsKeyRepository.findByTenantAndKeyId(tenant, request.getKeyId())
                .orElseThrow(() -> new KeyNotFoundException(request.getKeyId()));

        if (!kmsKey.isEnabled()) {
            throw new DisabledKeyException(eu.isygoit.utils.KmsMessages.keyNotEnabled(kmsKey));
        }

        if (kmsKey.getKeyUsage() != IEnumKeyUsage.Types.SIGN_VERIFY) {
            throw new KeyNotAllowedForUsageException("KMS Key is not authorized for verifying");
        }

        if (request.getSigningAlgorithm() == null) {
            throw new WrongAlgorithmException("Signing algorithm is required");
        }
        checkSigningAlgorithm(kmsKey, request.getSigningAlgorithm());

        List<KeyMaterialRef> candidates = verificationCandidates(tenant, kmsKey, request.getKeyVersionId());

        try {
            byte[] message = Base64.getDecoder().decode(request.getMessage());
            byte[] signature = Base64.getDecoder().decode(request.getSignature());

            for (KeyMaterialRef candidate : candidates) {
                if (cryptoService.verifySignature(message, signature, candidate.publicKey(), request.getSigningAlgorithm())) {
                    return VerifyResponse.builder()
                            .valid(true)
                            .keyId(kmsKey.getKeyId())
                            .keyVersionId(candidate.versionId())
                            .build();
                }
            }

            return VerifyResponse.builder()
                    .valid(false)
                    .keyId(kmsKey.getKeyId())
                    .build();
        } catch (Exception e) {
            log.error("Signature verification failed", e);
            throw new SignatureVerificationException("Signature verification failed", e);
        }
    }

    @Override
    public GenerateMacResponse generateMac(String tenant, GenerateMacRequest request) {

        log.info("Generating MAC for tenant: {} with keyId: {}", tenant, request.getKeyId());

        KmsKey kmsKey = kmsKeyRepository.findByTenantAndKeyId(tenant, request.getKeyId())
                .orElseThrow(() -> new KeyNotFoundException(request.getKeyId()));

        if (kmsKey.isExpired()) {
            throw new KeyExpiredException("KMS Key material has expired: " + kmsKey.getKeyId());
        }

        if (!kmsKey.isEnabled()) {
            throw new DisabledKeyException(eu.isygoit.utils.KmsMessages.keyNotEnabled(kmsKey));
        }

        if (kmsKey.getKeyUsage() != IEnumKeyUsage.Types.GENERATE_VERIFY_MAC) {
            throw new KeyNotAllowedForUsageException("KMS Key is not authorized for generating MAC");
        }

        if (request.getMacAlgorithm() == null) {
            throw new WrongAlgorithmException("Generate mac algorithm is required");
        }

        KeyMaterialRef current = currentMaterial(tenant, kmsKey);

        try {
            Mac mac = Mac.getInstance(request.getMacAlgorithm().getJavaAlgorithm());

            SecretKeySpec keySpec =
                    new SecretKeySpec(current.keyMaterial(), request.getMacAlgorithm().getJavaAlgorithm());

            mac.init(keySpec);

            byte[] message = Base64.getDecoder().decode(request.getMessage());
            byte[] macBytes = mac.doFinal(message);

            return GenerateMacResponse.builder()
                    .mac(Base64.getEncoder().encodeToString(macBytes))
                    .keyId(kmsKey.getKeyId())
                    .keyVersionId(current.versionId())
                    .build();

        } catch (Exception e) {
            log.error("MAC generation failed", e);
            throw new MacGenerationException("MAC generation failed", e);
        }
    }

    @Override
    public VerifyMacResponse verifyMac(String tenant, VerifyMacRequest request) {

        log.info("Verifying MAC for tenant: {} with keyId: {}", tenant, request.getKeyId());

        KmsKey kmsKey = kmsKeyRepository.findByTenantAndKeyId(tenant, request.getKeyId())
                .orElseThrow(() -> new KeyNotFoundException(request.getKeyId()));

        if (!kmsKey.isEnabled()) {
            throw new DisabledKeyException(eu.isygoit.utils.KmsMessages.keyNotEnabled(kmsKey));
        }

        if (kmsKey.getKeyUsage() != IEnumKeyUsage.Types.GENERATE_VERIFY_MAC) {
            throw new KeyNotAllowedForUsageException("KMS Key is not authorized for verifying MAC");
        }

        if (request.getMacAlgorithm() == null) {
            throw new WrongAlgorithmException("Generate mac algorithm is required");
        }

        List<KeyMaterialRef> candidates = verificationCandidates(tenant, kmsKey, request.getKeyVersionId());

        try {
            byte[] message = Base64.getDecoder().decode(request.getMessage());
            byte[] providedMac = Base64.getDecoder().decode(request.getMac());

            for (KeyMaterialRef candidate : candidates) {
                Mac mac = Mac.getInstance(request.getMacAlgorithm().getJavaAlgorithm());
                mac.init(new SecretKeySpec(candidate.keyMaterial(), request.getMacAlgorithm().getJavaAlgorithm()));
                byte[] expectedMac = mac.doFinal(message);

                if (MessageDigest.isEqual(expectedMac, providedMac)) {
                    return VerifyMacResponse.builder()
                            .macValid(true)
                            .keyId(kmsKey.getKeyId())
                            .keyVersionId(candidate.versionId())
                            .build();
                }
            }

            return VerifyMacResponse.builder()
                    .macValid(false)
                    .keyId(kmsKey.getKeyId())
                    .build();

        } catch (Exception e) {
            log.error("MAC verification failed", e);
            throw new MacVerificationException("MAC verification failed", e);
        }
    }

    // ---------------------------------------------------------------------
    // Key version resolution
    // ---------------------------------------------------------------------

    /**
     * Rejects a signing algorithm that the key spec cannot use (e.g. ECDSA with an RSA key).
     */
    private void checkSigningAlgorithm(KmsKey kmsKey, IEnumSignatureAlgorithm algorithm) {
        if (!AlgorithmMapper.keySpecToSigningAlgo(kmsKey.getKeySpec()).contains(algorithm)) {
            throw new UnsupportedSignatureAlgorithmException(
                    "Signing algorithm " + algorithm + " is not supported by key spec " + kmsKey.getKeySpec());
        }
    }

    /**
     * Material used by write operations: the current version when enabled, otherwise the most recent enabled one.
     * A key without version rows (legacy) falls back to the material stored on the key.
     */
    private KeyMaterialRef currentMaterial(String tenant, KmsKey kmsKey) {
        String currentVersionId = kmsKey.getCurrentVersionId();
        if (currentVersionId != null) {
            Optional<KmsKeyVersion> current = kmsKeyVersionRepository
                    .findByTenantAndKeyIdAndVersionId(tenant, kmsKey.getKeyId(), currentVersionId);
            if (current.isPresent()) {
                if (current.get().isEnabled()) {
                    return toRef(current.get());
                }
                log.warn("Current version {} of key {} is not enabled, using the last enabled version",
                        currentVersionId, kmsKey.getKeyId());
                return kmsKeyVersionRepository
                        .findFirstByTenantAndKeyIdAndKeyStatusOrderByCreateDateDesc(
                                tenant, kmsKey.getKeyId(), IEnumKeyStatus.Types.ENABLED)
                        .map(this::toRef)
                        .orElseThrow(() -> new NoActiveVersionException(kmsKey.getKeyId()));
            }
        }
        return legacyRef(kmsKey);
    }

    /**
     * Material tried by read operations: the requested version only, or every enabled version (current first).
     */
    private List<KeyMaterialRef> verificationCandidates(String tenant, KmsKey kmsKey, String requestedVersionId) {
        if (StringUtils.hasText(requestedVersionId)) {
            KmsKeyVersion version = kmsKeyVersionRepository
                    .findByTenantAndKeyIdAndVersionId(tenant, kmsKey.getKeyId(), requestedVersionId)
                    .orElseThrow(() -> new KeyNotFoundException(kmsKey.getKeyId() + "/" + requestedVersionId));
            if (!version.isEnabled()) {
                throw new DisabledKeyException("KMS Key version is not enabled");
            }
            return List.of(toRef(version));
        }

        if (kmsKey.getCurrentVersionId() == null) {
            // Legacy key without version tracking: the material stored on the key is the only one
            return List.of(legacyRef(kmsKey));
        }

        List<KmsKeyVersion> enabledVersions = kmsKeyVersionRepository
                .findByTenantAndKeyIdAndKeyStatusOrderByCreateDateDesc(
                        tenant, kmsKey.getKeyId(), IEnumKeyStatus.Types.ENABLED);

        String currentVersionId = kmsKey.getCurrentVersionId();
        List<KeyMaterialRef> candidates = new ArrayList<>();
        enabledVersions.stream()
                .filter(v -> v.getVersionId() != null && v.getVersionId().equals(currentVersionId))
                .findFirst()
                .ifPresent(v -> candidates.add(toRef(v)));
        enabledVersions.stream()
                .filter(v -> v.getVersionId() == null || !v.getVersionId().equals(currentVersionId))
                .forEach(v -> candidates.add(toRef(v)));

        if (candidates.isEmpty()) {
            boolean hasVersionRows = currentVersionId != null && kmsKeyVersionRepository
                    .findByTenantAndKeyIdAndVersionId(tenant, kmsKey.getKeyId(), currentVersionId).isPresent();
            if (hasVersionRows) {
                throw new NoActiveVersionException(kmsKey.getKeyId());
            }
            candidates.add(legacyRef(kmsKey));
        }
        return candidates;
    }

    private KeyMaterialRef toRef(KmsKeyVersion version) {
        return new KeyMaterialRef(version.getVersionId(), version.getKeyMaterial(), version.getPublicKey());
    }

    private KeyMaterialRef legacyRef(KmsKey kmsKey) {
        return new KeyMaterialRef(kmsKey.getCurrentVersionId(), kmsKey.getKeyMaterial(), kmsKey.getPublicKey());
    }
}
