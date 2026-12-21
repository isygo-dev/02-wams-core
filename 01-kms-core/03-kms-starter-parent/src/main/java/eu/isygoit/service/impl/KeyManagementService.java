package eu.isygoit.service.impl;

import eu.isygoit.builder.WrnBuilder;
import eu.isygoit.dto.KmsDtos.*;
import eu.isygoit.dto.data.KeyPairMaterial;
import eu.isygoit.enums.IEnumKeyOrigin;
import eu.isygoit.enums.IEnumKeyStatus;
import eu.isygoit.enums.IKmsActionType;
import eu.isygoit.exception.*;
import eu.isygoit.mapper.AlgorithmMapper;
import eu.isygoit.model.*;
import eu.isygoit.repository.*;
import eu.isygoit.service.ICryptoService;
import eu.isygoit.service.IKeyManagementService;
import eu.isygoit.utils.PaginationUtils;
import eu.isygoit.validator.KeyPolicyValidator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * The type Key management service.
 * Implements WAMS KMS-compliant key management operations
 */
@Slf4j
@Service
@Transactional
public class KeyManagementService implements IKeyManagementService {

    private static final int DEFAULT_PAGE_SIZE = 100;
    private static final int MIN_DELETION_WINDOW_DAYS = 7;
    private static final int MAX_DELETION_WINDOW_DAYS = 30;
    private static final java.util.regex.Pattern ALIAS_NAME_PATTERN = java.util.regex.Pattern.compile("^[a-zA-Z0-9:/_-]{1,255}$");
    /**
     * Prefix reserved for the keys managed by WAMS services (US-KMS-049).
     */
    private static final String RESERVED_ALIAS_PREFIX = "alias/wams/";
    /**
     * Pending window used when the request gives none. Default 30 (as AWS KMS; it was 7 before), configurable with
     * app.kms.deletion.default-window-days; it applies to new schedules only, keys already pending keep their date.
     * Must stay within the 7-30 days bounds.
     */
    @org.springframework.beans.factory.annotation.Value("${app.kms.deletion.default-window-days:30}")
    private int defaultDeletionWindowDays = MAX_DELETION_WINDOW_DAYS;
    /**
     * When true a pending key can only be deleted once its deletion date is reached (decision D-14).
     */
    @org.springframework.beans.factory.annotation.Value("${app.kms.deletion.enforce-waiting-period:false}")
    private boolean enforceDeletionWaitingPeriod = false;
    /**
     * Resource quotas per tenant (US-KMS-050); 0 or less = unlimited.
     */
    @org.springframework.beans.factory.annotation.Value("${app.kms.quota.max-keys:0}")
    private int quotaMaxKeys = 0;
    @org.springframework.beans.factory.annotation.Value("${app.kms.quota.max-aliases:0}")
    private int quotaMaxAliases = 0;
    @Autowired(required = false)
    private TenantQuotaService tenantQuotaService;
    /**
     * AWS style: listKeys entries carry only the key id and WRN (details through describeKey). Off by default.
     */
    @org.springframework.beans.factory.annotation.Value("${app.kms.list-keys.reduced:false}")
    private boolean listKeysReduced = false;
    /**
     * While true (default) the key row keeps a copy of the current key material (readers fall back to it); the
     * material of reference is the one of the key version (US-KMS-032). Set to false once every key has a version
     * row (see app.kms.key-material.backfill-on-startup): the copy is then no longer written.
     */
    @org.springframework.beans.factory.annotation.Value("${app.kms.key-material.legacy-column-write:true}")
    private boolean legacyColumnWrite = true;
    @Autowired(required = false)
    private KmsKeyUsageRepository kmsKeyUsageRepository;

    @Autowired(required = false)
    private KeyUsageCounterService keyUsageCounterService;
    /**
     * Maximum number of tags per key (AWS KMS: 50); 0 or less disables the limit.
     */
    @org.springframework.beans.factory.annotation.Value("${app.kms.limits.max-tags-per-key:50}")
    private int maxTagsPerKey = eu.isygoit.dto.KmsLimits.MAX_TAGS_PER_KEY;
    /**
     * Bounds of the automatic rotation period (US-KMS-042); AWS KMS uses 90-2560 days.
     */
    @org.springframework.beans.factory.annotation.Value("${app.kms.rotation.min-period-days:90}")
    private int rotationMinPeriodDays = 90;
    @org.springframework.beans.factory.annotation.Value("${app.kms.rotation.max-period-days:2560}")
    private int rotationMaxPeriodDays = 2560;
    /**
     * WAMS extension: allow automatic rotation of asymmetric and HMAC keys (off by default, as AWS KMS).
     */
    @org.springframework.beans.factory.annotation.Value("${app.kms.rotation.allow-asymmetric:false}")
    private boolean rotationAllowAsymmetric = false;
    /**
     * Maximum number of on-demand rotations per key (AWS KMS: 10); 0 or less disables the limit.
     */
    @org.springframework.beans.factory.annotation.Value("${app.kms.rotation.on-demand-limit:10}")
    private int onDemandRotationLimit = 10;
    /**
     * When true listKeyRotations returns rotation events only (the initial version is not a rotation).
     */
    @org.springframework.beans.factory.annotation.Value("${app.kms.rotation.list-only-rotation-events:true}")
    private boolean listOnlyRotationEvents = true;
    @Autowired
    private CustomKeyStoreRepository customKeyStoreRepository;
    @Autowired
    private TokenConfigRepository tokenConfigRepository;
    @Autowired
    private KmsKeyRepository kmsKeyRepository;
    @Autowired
    private KmsAuditLogRepository kmsAuditLogRepository;
    @Autowired
    private KmsKeyGrantRepository kmsKeyGrantRepository;
    @Autowired
    private KmsKeyVersionRepository kmsKeyVersionRepository;
    @Autowired
    private ICryptoService cryptoService;
    @Autowired
    private KmsAliasRepository kmsAliasRepository;
    @Autowired
    private KmsTagRepository kmsTagRepository;
    @Autowired
    private KmsKeyPolicyRepository kmsKeyPolicyRepository;
    @Autowired
    private KeyPolicyValidator keyPolicyValidator;
    /**
     * AWS style: when true every new alias must be named alias/<name> (off by default: existing clients use free names).
     */
    @org.springframework.beans.factory.annotation.Value("${app.kms.alias.require-prefix:false}")
    private boolean aliasRequirePrefix = false;

    private byte[] legacyColumn(byte[] value) {
        return legacyColumnWrite ? value : null;
    }

    /**
     * Material of the current version of the key, falling back to the copy held by the key row.
     */
    private byte[] currentMaterial(KmsKey key) {
        if (key.getCurrentVersionId() != null) {
            Optional<KmsKeyVersion> version = kmsKeyVersionRepository
                    .findByTenantAndKeyIdAndVersionId(key.getTenant(), key.getKeyId(), key.getCurrentVersionId());
            if (version != null && version.isPresent() && version.get().getKeyMaterial() != null) {
                return version.get().getKeyMaterial();
            }
        }
        return key.getKeyMaterial();
    }

    private int quota(String tenant, String name, int globalValue) {
        return tenantQuotaService != null ? tenantQuotaService.limit(tenant, name, globalValue) : globalValue;
    }

    @Override
    public CreateKeyResponse createKey(String tenant, CreateKeyRequest request) {
        log.info("Creating key for tenant: {} with spec: {}",
                tenant,
                request.getKeySpec());

        if (StringUtils.hasText(request.getKeyAlias())) {
            validateAliasName(request.getKeyAlias());
            if (kmsAliasRepository.findByTenantAndAliasName(tenant, request.getKeyAlias()).isPresent()) {
                throw new AliasAlreadyExistsException("Alias already exists: " + request.getKeyAlias());
            }
        }

        int maxKeys = quota(tenant, "max-keys", quotaMaxKeys);
        if (maxKeys > 0 && kmsKeyRepository.countByTenant(tenant) >= maxKeys) {
            throw new KeyLimitExceededException("Key quota reached for the tenant (" + maxKeys + ")");
        }
        if (request.getTags() != null) {
            if (maxTagsPerKey > 0 && request.getTags().size() > maxTagsPerKey) {
                throw new KeyLimitExceededException("A key cannot have more than " + maxTagsPerKey + " tags");
            }
            request.getTags().forEach(tag -> assertTagShape(tag.getTagKey(), tag.getTagValue()));
        }
        if (Boolean.TRUE.equals(request.getRotationEnabled())) {
            assertRotationRules(request.getKeySpec(), request.getRotationPeriodInDays());
        }

        UUID keyId = UUID.randomUUID();

        String keyWrn = WrnBuilder.builder()
                .region(WrnBuilder.REGION_NORTH)
                .accountId(tenant)
                .resource("key", keyId.toString())
                .build();

        String versionId = "v-" + UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();

        try {
            // Generate key material
            // A BYOK (EXTERNAL) key has no material until the customer imports it
            boolean external = request.getOrigin() == IEnumKeyOrigin.Types.EXTERNAL;
            KeyPairMaterial keyMaterial = external ? null : cryptoService.generateKeyMaterial(request.getKeySpec());

            // Compute signing algorithm for the version (if applicable)
            String signingAlgorithm = AlgorithmMapper.getDefaultAlgorithm(request.getKeySpec(), request.getKeyUsage());

            // Calculate validTo for this version
            LocalDateTime versionValidTo = null;
            if (request.getOrigin() == IEnumKeyOrigin.Types.EXTERNAL && request.getValidTo() != null) {
                // For BYOK keys, use the explicit expiration date from the request
                versionValidTo = request.getValidTo();
            } else if (Boolean.TRUE.equals(request.getRotationEnabled()) && request.getRotationPeriodInDays() != null) {
                // For keys with rotation enabled, the version "expires" at the next rotation date
                versionValidTo = LocalDateTime.now().plusDays(request.getRotationPeriodInDays());
            } else {
                versionValidTo = null; // No expiration
            }

            // Create and save KMS Key
            KmsKey key = KmsKey.builder()
                    .tenant(tenant)
                    .keyId(keyId.toString())
                    .keyWrn(keyWrn)
                    .keySpec(request.getKeySpec())
                    .keyUsage(request.getKeyUsage())
                    .primaryKeyAlias(request.getKeyAlias())
                    .description(request.getDescription())
                    .keyStatus(request.getOrigin() == IEnumKeyOrigin.Types.EXTERNAL
                            ? IEnumKeyStatus.Types.PENDING_IMPORT
                            : IEnumKeyStatus.Types.ENABLED) // BYOK keys start as PENDING_IMPORT by default
                    .origin(request.getOrigin())
                    .multiRegion(request.getMultiRegion())
                    .currentVersionId(versionId)
                    .rotationEnabled(request.getRotationEnabled())
                    .rotationPeriodInDays(request.getRotationPeriodInDays())
                    .rotationEnabledDate(Boolean.TRUE.equals(request.getRotationEnabled()) ? now : null)
                    .keyMaterial(external ? null : legacyColumn(keyMaterial.privateKey()))
                    .publicKey(external ? null : legacyColumn(keyMaterial.publicKey()))
                    .expirationModel(request.getExpirationModel())
                    .validTo(versionValidTo)
                    .build();

            if (Boolean.TRUE.equals(request.getMultiRegion())) {
                // This is a primary key
                key.setPrimaryKeyId(null);
                key.setPrimaryRegion("region:" + tenant); // e.g., from tenant or config
                key.setReplicaRegions(null); // or empty string
            }

            key.validateBeforeSave();
            KmsKey savedKey = kmsKeyRepository.save(key);

            // Create initial version with extended fields (BYOK keys get theirs at import time)
            if (!external) {
                KmsKeyVersion keyVersion = KmsKeyVersion.builder()
                        .tenant(tenant)
                        .keyId(savedKey.getKeyId())
                        .versionId(versionId)
                        .keyStatus(IEnumKeyStatus.Types.ENABLED)
                        .keyMaterial(keyMaterial.privateKey())
                        .publicKey(keyMaterial.publicKey())
                        .origin(request.getOrigin())
                        .expirationModel(request.getExpirationModel())
                        .validTo(versionValidTo)          // calculated as above
                        .signingAlgorithm(signingAlgorithm)
                        .build();

                kmsKeyVersionRepository.save(keyVersion);
            }

            if (request.getPolicy() != null && !request.getPolicy().isEmpty()) {
                String policyString = KmsKeyPolicy.serializePolicy(request.getPolicy());
                keyPolicyValidator.validatePolicyLockout(policyString, request.getBypassPolicyLockoutSafetyCheck(), tenant);
                KmsKeyPolicy keyPolicy = KmsKeyPolicy.builder()
                        .tenant(tenant)
                        .keyId(savedKey.getKeyId())
                        .policyDocument(policyString)
                        .description("Default key policy")
                        .build();
                kmsKeyPolicyRepository.save(keyPolicy);
            }

            // Create Alias
            if (StringUtils.hasText(request.getKeyAlias())) {
                KmsAlias kmsAlias = KmsAlias.builder()
                        .tenant(tenant)
                        .targetKeyId(savedKey.getKeyId())
                        .primaryKey(true)
                        .aliasName(request.getKeyAlias())
                        .build();
                kmsAliasRepository.save(kmsAlias);
            }

            // Create Tags
            if (request.getTags() != null && !request.getTags().isEmpty()) {
                List<KmsTag> tags = request.getTags().stream()
                        .map(tag -> KmsTag.builder()
                                .tenant(tenant)
                                .keyId(savedKey.getKeyId())
                                .tagKey(tag.getTagKey())
                                .tagValue(tag.getTagValue())
                                .build())
                        .collect(Collectors.toList());
                kmsTagRepository.saveAll(tags);
            }

            log.info("Key created successfully: keyId={}, wrn={}",
                    savedKey.getKeyId(),
                    keyWrn);

            Map<String, Object> multiRegionConfig = null;
            if (Boolean.TRUE.equals(savedKey.getMultiRegion())) {
                multiRegionConfig = new HashMap<>();
                if (savedKey.getPrimaryKeyId() != null) {
                    multiRegionConfig.put("primaryKeyId", savedKey.getPrimaryKeyId());
                }
                if (savedKey.getPrimaryRegion() != null) {
                    multiRegionConfig.put("primaryRegion", savedKey.getPrimaryRegion());
                }
                if (savedKey.getReplicaRegions() != null) {
                    // Assuming replicaRegions is a comma‑separated string; split into list if desired
                    multiRegionConfig.put("replicaRegions", savedKey.getReplicaRegions());
                }
            }

            return CreateKeyResponse.builder()
                    .keyMetadata(CreateKeyResponse.KeyMetadata.builder()
                            .tenant(savedKey.getTenant())
                            .keyId(savedKey.getKeyId())
                            .wrn(savedKey.getKeyWrn())
                            .createDate(savedKey.getCreateDate())
                            .enabled(savedKey.isEnabled())
                            .description(savedKey.getDescription())
                            .rotationEnabled(savedKey.getRotationEnabled())
                            .keySpec(savedKey.getKeySpec())
                            .keyUsage(savedKey.getKeyUsage())
                            .currentVersion(savedKey.getCurrentVersionId())
                            .origin(savedKey.getOrigin())
                            .rotationEnabled(savedKey.getRotationEnabled())
                            .rotationPeriodInDays(savedKey.getRotationPeriodInDays())
                            .keyStatus(savedKey.getKeyStatus())
                            .createDate(savedKey.getCreateDate())
                            .updateDate(savedKey.getUpdateDate())
                            .keyAlias(savedKey.getPrimaryKeyAlias())
                            .expirationModel(savedKey.getExpirationModel())
                            .customerMasterKeySpec(
                                    savedKey.getKeySpec() != null
                                            ? savedKey.getKeySpec().name()
                                            : null
                            )
                            .keyManager(
                                    IEnumKeyOrigin.Types.EXTERNAL.equals(savedKey.getOrigin())
                                            ? "CUSTOMER"
                                            : "WAMS"
                            )
                            .multiRegion(savedKey.getMultiRegion())
                            .multiRegionConfiguration(multiRegionConfig)
                            .build())
                    .build();
        } catch (Exception e) {
            log.error("Error creating key for tenant: {}", tenant, e);
            throw new CreateKeyException(
                    "Failed to create key: " + e.getMessage(),
                    e
            );
        }
    }

    @Override
    @Transactional(readOnly = true)
    public DescribeKeyResponse describeKey(String tenant, String keyId, List<String> grantTokens) {
        log.info("Getting key metadata for tenant: {} keyId: {}", tenant, keyId);

        KmsKey key = kmsKeyRepository.findByTenantAndKeyId(tenant, keyId)
                .orElseThrow(() -> new KeyNotFoundException(keyId));

        // Fetch tags associated with this key
        List<CreateKeyRequest.Tag> tags = kmsTagRepository.findByTenantAndKeyId(tenant, key.getKeyId())
                .stream()
                .map(t -> CreateKeyRequest.Tag.builder()
                        .tagKey(t.getTagKey())
                        .tagValue(t.getTagValue())
                        .build())
                .collect(Collectors.toList());

        // Fetch key policy (if any)
        Optional<KmsKeyPolicy> policy = kmsKeyPolicyRepository.findByTenantAndKeyId(tenant, key.getKeyId());

        DescribeKeyResponse.KeyMetadata metadata = DescribeKeyResponse.KeyMetadata.builder()
                .keyId(key.getKeyId())
                .wrn(key.getKeyWrn())
                .keyStatus(key.getKeyStatus())
                .keySpec(key.getKeySpec())
                .keyUsage(key.getKeyUsage())
                .currentVersion(key.getCurrentVersionId())
                .createDate(key.getCreateDate())
                .updateDate(key.getUpdateDate())
                .keyAlias(key.getPrimaryKeyAlias())
                .description(key.getDescription())
                .rotationEnabled(key.getRotationEnabled())
                .rotationPeriodInDays(key.getRotationPeriodInDays())
                .origin(key.getOrigin())
                .expirationModel(key.getExpirationModel())
                .validTo(key.getValidTo())
                .keyManager(key.getPrimaryKeyAlias() != null && key.getPrimaryKeyAlias().startsWith(RESERVED_ALIAS_PREFIX)
                        ? "SERVICE"
                        : (IEnumKeyOrigin.Types.EXTERNAL.equals(key.getOrigin()) ? "CUSTOMER" : "WAMS"))
                .encryptionAlgorithmSpecs(algorithmNames(key, eu.isygoit.enums.IEnumKeyUsage.Types.ENCRYPT_DECRYPT))
                .signingAlgorithms(algorithmNames(key, eu.isygoit.enums.IEnumKeyUsage.Types.SIGN_VERIFY))
                .macAlgorithms(algorithmNames(key, eu.isygoit.enums.IEnumKeyUsage.Types.GENERATE_VERIFY_MAC))
                .multiRegion(key.getMultiRegion())
                .enabled(IEnumKeyStatus.Types.ENABLED.equals(key.getKeyStatus()))
                .pendingDeletionWindowDays(key.getPendingDeletionWindowDays())
                .deletionDate(key.getDeletionDate())
                .build();

        return DescribeKeyResponse.builder().keyMetadata(metadata).build();
    }

    @Override
    @Transactional(readOnly = true)
    public ListKeysResponse listKeys(
            String tenant,
            Integer limit,
            String nextToken) {

        log.info("Listing keys for tenant: {} with limit: {}",
                tenant,
                limit);

        int pageSize = (limit != null && limit > 0)
                ? Math.min(limit, DEFAULT_PAGE_SIZE)
                : DEFAULT_PAGE_SIZE;

        int pageNum = PaginationUtils.pageNumber(nextToken);

        Pageable pageable = PageRequest.of(
                pageNum,
                pageSize,
                Sort.by("createDate").descending()
        );

        Page<KmsKey> page = kmsKeyRepository.findByTenant(tenant, pageable);

        return ListKeysResponse.builder()
                .keys(page.getContent().stream()
                        .map(key -> listKeysReduced
                                ? ListKeysResponse.KeyEntry.builder().keyId(key.getKeyId()).keyWrn(key.getKeyWrn()).build()
                                : ListKeysResponse.KeyEntry.builder()
                                .keyId(key.getKeyId())
                                .alias(key.getPrimaryKeyAlias())
                                .keyWrn(key.getKeyWrn())
                                .status(key.getKeyStatus())
                                .keySpec(key.getKeySpec())
                                .keyUsage(key.getKeyUsage())
                                .origin(key.getOrigin())
                                .currentVersion(key.getCurrentVersionId())
                                .description(key.getDescription())
                                .rotationEnabled(key.getRotationEnabled())
                                .rotationPeriodInDays(key.getRotationPeriodInDays())
                                .pendingDeletionWindowDays(key.getPendingDeletionWindowDays())
                                .deletionDate(key.getDeletionDate())
                                .build())
                        .toList())
                .totalGrantCount(kmsKeyGrantRepository.countByTenant(tenant))
                .nextToken(page.hasNext() ? String.valueOf(pageable.getPageNumber() + 1) : null)
                .numberOfElements(page.getNumberOfElements())
                .totalPages(page.getTotalPages())
                .totalElements(page.getTotalElements())
                .truncated(page.hasNext())
                .build();
    }

    @Override
    public EnableKeyResponse enableKey(String tenant, String keyId) {

        log.info("Enabling key: {} for tenant: {}", keyId, tenant);

        KmsKey key = kmsKeyRepository.findByTenantAndKeyId(tenant, keyId)
                .orElseThrow(() -> new KeyNotFoundException(keyId));

        if (IEnumKeyStatus.Types.PENDING_DELETION.equals(key.getKeyStatus())) {
            throw new InvalidKeyStateException(
                    "Cannot enable key scheduled for deletion, cancel the deletion first: " + keyId
            );
        }
        if (IEnumKeyStatus.Types.PENDING_IMPORT.equals(key.getKeyStatus())) {
            throw new InvalidKeyStateException(
                    "Cannot enable key waiting for its key material import: " + keyId
            );
        }

        if (IEnumKeyStatus.Types.ENABLED.equals(key.getKeyStatus())) {
            log.warn("Key {} is already enabled", keyId);
        } else {
            key.validateBeforeSave();
            key.setKeyStatus(IEnumKeyStatus.Types.ENABLED);
            kmsKeyRepository.save(key);
        }

        return EnableKeyResponse.builder()
                .keyId(key.getKeyId())
                .keyStatus(key.getKeyStatus())
                .build();
    }

    @Override
    public DisableKeyResponse disableKey(String tenant, String keyId) {

        log.info("Disabling key: {} for tenant: {}", keyId, tenant);

        KmsKey key = kmsKeyRepository.findByTenantAndKeyId(tenant, keyId)
                .orElseThrow(() -> new KeyNotFoundException(keyId));
        assertNotServiceManaged(key);

        if (IEnumKeyStatus.Types.PENDING_DELETION.equals(key.getKeyStatus())) {
            throw new InvalidKeyStateException(
                    "Cannot disable key scheduled for deletion: " + keyId
            );
        }

        if (IEnumKeyStatus.Types.DISABLED.equals(key.getKeyStatus())) {
            log.warn("Key {} is already disabled", keyId);
        } else {
            key.validateBeforeSave();
            key.setKeyStatus(IEnumKeyStatus.Types.DISABLED);
            kmsKeyRepository.save(key);
        }

        return DisableKeyResponse.builder()
                .keyId(key.getKeyId())
                .status(key.getKeyStatus())
                .build();
    }

    @Override
    public ScheduleKeyDeletionResponse scheduleKeyDeletion(
            String tenant,
            String keyId,
            Integer pendingWindowInDays) {

        log.info("Scheduling deletion for key: {} for tenant: {} with window: {} days",
                keyId,
                tenant,
                pendingWindowInDays);

        KmsKey key = kmsKeyRepository.findByTenantAndKeyId(tenant, keyId)
                .orElseThrow(() -> new KeyNotFoundException(keyId));
        assertNotServiceManaged(key);

        if (IEnumKeyStatus.Types.PENDING_DELETION.equals(key.getKeyStatus())) {
            // Scheduling again would silently move the deletion date
            throw new KeyDeletionException("Key is already pending deletion: " + keyId);
        }

        int windowDays = (pendingWindowInDays != null)
                ? pendingWindowInDays
                : defaultDeletionWindowDays;

        if (windowDays < MIN_DELETION_WINDOW_DAYS || windowDays > MAX_DELETION_WINDOW_DAYS) {
            throw new KeyDeletionException(
                    String.format(
                            "Pending window must be between %d and %d days",
                            MIN_DELETION_WINDOW_DAYS,
                            MAX_DELETION_WINDOW_DAYS
                    )
            );
        }

        key.setKeyStatus(IEnumKeyStatus.Types.PENDING_DELETION);
        key.setPendingDeletionWindowDays(windowDays);
        key.setDeletionDate(LocalDateTime.now().plusDays(windowDays));

        if (key.getOrigin() != IEnumKeyOrigin.Types.EXTERNAL) {
            // Non‑external keys must have material generated
            if (currentMaterial(key) == null) {
                throw new KeyDeletionException("Key material cannot be null for non‑external keys");
            }
        }

        key.validateBeforeSave();
        kmsKeyRepository.save(key);

        return ScheduleKeyDeletionResponse.builder()
                .keyId(key.getKeyId())
                .keyStatus(key.getKeyStatus())
                .pendingWindowInDays(windowDays)
                .deletionDate(key.getDeletionDate())
                .build();
    }

    @Override
    public RotateKeyResponse rotateKey(
            String tenant,
            String keyId) {
        return rotate(tenant, keyId, eu.isygoit.enums.IEnumRotationType.Types.ON_DEMAND);
    }

    @Override
    public RotateKeyResponse rotateKeyAutomatic(String tenant, String keyId) {
        return rotate(tenant, keyId, eu.isygoit.enums.IEnumRotationType.Types.AUTOMATIC);
    }

    private RotateKeyResponse rotate(
            String tenant,
            String keyId,
            eu.isygoit.enums.IEnumRotationType.Types rotationType) {

        log.info("Rotating key: {} for tenant: {} ({})", keyId, tenant, rotationType);

        KmsKey key = kmsKeyRepository.findByTenantAndKeyId(tenant, keyId)
                .orElseThrow(() -> new KeyNotFoundException(keyId));

        if (IEnumKeyOrigin.Types.EXTERNAL.equals(key.getOrigin())) {
            throw new OperationNotAllowedException(
                    "Cannot rotate key with origin: " + key.getOrigin()
            );
        }

        if (!IEnumKeyStatus.Types.ENABLED.equals(key.getKeyStatus())) {
            throw new KeyRotationException(
                    "Cannot rotate key with status: " + key.getKeyStatus()
            );
        }

        if (eu.isygoit.enums.IEnumRotationType.Types.ON_DEMAND == rotationType && onDemandRotationLimit > 0
                && kmsKeyVersionRepository.countByTenantAndKeyIdAndRotationType(tenant, keyId, eu.isygoit.enums.IEnumRotationType.Types.ON_DEMAND)
                >= onDemandRotationLimit) {
            throw new KeyLimitExceededException(
                    "On-demand rotation limit (" + onDemandRotationLimit + ") reached for key: " + keyId);
        }

        String versionId = "v-" + UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();

        try {
            // Compute signing algorithm for the version (if applicable)
            String signingAlgorithm = AlgorithmMapper.getDefaultAlgorithm(key.getKeySpec(), key.getKeyUsage());

            // Calculate validTo for this version
            LocalDateTime versionValidTo = null;
            if (key.getOrigin() == IEnumKeyOrigin.Types.EXTERNAL && key.getValidTo() != null) {
                // For BYOK keys, use the explicit expiration date from the request
                versionValidTo = key.getValidTo();
            } else if (Boolean.TRUE.equals(key.getRotationEnabled()) && key.getRotationPeriodInDays() != null) {
                // For keys with rotation enabled, the version "expires" at the next rotation date
                versionValidTo = LocalDateTime.now().plusDays(key.getRotationPeriodInDays());
            } else {
                versionValidTo = null; // No expiration
            }

            // Generate new key material
            KeyPairMaterial keyMaterial =
                    cryptoService.generateKeyMaterial(key.getKeySpec());

            // Create new key version
            KmsKeyVersion keyVersion = KmsKeyVersion.builder()
                    .tenant(tenant)
                    .keyId(key.getKeyId())
                    .versionId(versionId)
                    .keyStatus(IEnumKeyStatus.Types.ENABLED)
                    .keyMaterial(keyMaterial.privateKey())
                    .publicKey(keyMaterial.publicKey())
                    .origin(key.getOrigin())
                    .expirationModel(key.getExpirationModel())
                    .validTo(versionValidTo)          // calculated as above
                    .rotationType(rotationType)
                    .signingAlgorithm(signingAlgorithm)
                    .build();

            kmsKeyVersionRepository.save(keyVersion);

            // Update main key metadata
            key.setCurrentVersionId(versionId);
            key.setLastRotationDate(now);
            // The material denormalized on the key must follow the current version: operations that still read it
            // (data keys) would otherwise keep using the first version after a rotation.
            key.setKeyMaterial(legacyColumn(keyMaterial.privateKey()));
            key.setPublicKey(legacyColumn(keyMaterial.publicKey()));

            key.validateBeforeSave();
            kmsKeyRepository.save(key);

            log.info("Key {} rotated successfully with new version {}",
                    keyId,
                    versionId);

            return RotateKeyResponse.builder()
                    .keyId(keyId)
                    .newVersionId(versionId)
                    .rotationDate(now)
                    .build();

        } catch (Exception e) {
            log.error("Error rotating key: {}", keyId, e);

            throw new KeyRotationException(
                    "Failed to rotate key: " + e.getMessage(),
                    e
            );
        }
    }

    /**
     * Algorithms usable with the key for one usage (empty when the key has another usage), derived from its spec.
     */
    private List<String> algorithmNames(KmsKey key, eu.isygoit.enums.IEnumKeyUsage.Types usage) {
        List<String> names = new ArrayList<>();
        if (key.getKeySpec() == null || key.getKeyUsage() != usage) {
            return names;
        }
        switch (usage) {
            case ENCRYPT_DECRYPT ->
                    AlgorithmMapper.keySpecToEncryptionAlgo(key.getKeySpec()).forEach(a -> names.add(a.name()));
            case SIGN_VERIFY ->
                    AlgorithmMapper.keySpecToSigningAlgo(key.getKeySpec()).forEach(a -> names.add(a.name()));
            case GENERATE_VERIFY_MAC ->
                    AlgorithmMapper.keySpecToMacAlgo(key.getKeySpec()).forEach(a -> names.add(a.name()));
            default -> {
            }
        }
        return names;
    }

    /**
     * Service-managed keys (alias/wams/<service>, US-KMS-049) cannot be disabled or deleted by tenant users.
     */
    private void assertNotServiceManaged(KmsKey key) {
        if (key.getPrimaryKeyAlias() != null && key.getPrimaryKeyAlias().startsWith(RESERVED_ALIAS_PREFIX)) {
            throw new OperationNotAllowedException("A service-managed key cannot be disabled or deleted: " + key.getKeyId());
        }
    }

    @Override
    public String getOrCreateServiceKey(String tenant, String service) {
        if (service == null || !service.matches("[a-z0-9-]{1,64}")) {
            throw new KeyValidationException("Invalid service name, expected [a-z0-9-]{1,64}");
        }
        String aliasName = RESERVED_ALIAS_PREFIX + service;
        Optional<KmsAlias> existing = kmsAliasRepository.findByTenantAndAliasName(tenant, aliasName);
        if (existing.isPresent()) {
            return existing.get().getTargetKeyId();
        }

        CreateKeyResponse created = createKey(tenant, CreateKeyRequest.builder()
                .description("Service-managed key of " + service)
                .keySpec(eu.isygoit.enums.IEnumKeySpec.Types.SYMMETRIC_DEFAULT)
                .keyUsage(eu.isygoit.enums.IEnumKeyUsage.Types.ENCRYPT_DECRYPT)
                .origin(IEnumKeyOrigin.Types.WAMS_KMS)
                .rotationEnabled(true)
                .rotationPeriodInDays(365)
                .multiRegion(false)
                .build());
        String keyId = String.valueOf(created.getKeyMetadata().getKeyId());

        KmsKey key = kmsKeyRepository.findByTenantAndKeyId(tenant, keyId)
                .orElseThrow(() -> new KeyNotFoundException(keyId));
        KmsAlias alias = KmsAlias.builder()
                .tenant(tenant)
                .aliasName(aliasName)
                .targetKeyId(keyId)
                .primaryKey(true)
                .build();
        key.setPrimaryKeyAlias(aliasName);
        kmsKeyRepository.save(key);
        kmsAliasRepository.save(alias);
        log.info("Service-managed key {} created for service {} (tenant {})", keyId, service, tenant);
        return keyId;
    }

    private void assertTagShape(String tagKey, String tagValue) {
        if (tagKey == null || tagKey.isBlank()) {
            throw new KeyValidationException("Tag key is required");
        }
        if (tagKey.length() > eu.isygoit.dto.KmsLimits.MAX_TAG_KEY_LENGTH) {
            throw new KeyValidationException("Tag key too long (max " + eu.isygoit.dto.KmsLimits.MAX_TAG_KEY_LENGTH + ")");
        }
        if (tagValue != null && tagValue.length() > eu.isygoit.dto.KmsLimits.MAX_TAG_VALUE_LENGTH) {
            throw new KeyValidationException("Tag value too long (max " + eu.isygoit.dto.KmsLimits.MAX_TAG_VALUE_LENGTH + ")");
        }
    }

    /**
     * Rules for enabling automatic rotation or changing its period (US-KMS-042). Keys that already rotate with
     * another spec or period are grandfathered: they are not re-validated unless their rotation settings change.
     */
    private void assertRotationRules(eu.isygoit.enums.IEnumKeySpec.Types keySpec, Integer periodInDays) {
        if (!rotationAllowAsymmetric && !eu.isygoit.enums.IEnumKeySpec.Types.SYMMETRIC_DEFAULT.equals(keySpec)) {
            throw new KeyRotationException("UnsupportedOperation: automatic rotation is only supported for symmetric encryption keys (key spec: " + keySpec + ")");
        }
        if (periodInDays != null && (periodInDays < rotationMinPeriodDays || periodInDays > rotationMaxPeriodDays)) {
            throw new InvalidRotationPeriodException(
                    "Rotation period must be between " + rotationMinPeriodDays + " and " + rotationMaxPeriodDays + " days");
        }
    }

    @Override
    @Transactional
    public UpdateKeyDescriptionResponse updateKeyDescription(String tenant, String keyId, UpdateKeyDescriptionRequest request) {
        log.info("Updating key description, alias, and tags for tenant: {} keyId: {}", tenant, keyId);

        KmsKey key = kmsKeyRepository.findByTenantAndKeyId(tenant, keyId)
                .orElseThrow(() -> new KeyNotFoundException(keyId));

        // 1. Update description if provided
        if (request.getDescription() != null) {
            key.setDescription(request.getDescription());
        }

        // Rotation settings are only changed when provided (a description-only update must not reset them)
        if (request.getRotationEnabled() != null) {
            key.setRotationEnabled(request.getRotationEnabled());
        }
        if (request.getRotationPeriodInDays() != null) {
            key.setRotationPeriodInDays(request.getRotationPeriodInDays());
        }

        // 2. Update alias if provided
        String newAlias = request.getKeyAlias();
        String currentAlias = key.getPrimaryKeyAlias();
        if (newAlias != null && !newAlias.equals(currentAlias)) {

            validateAliasName(newAlias);
            assertAliasTargetUsable(key);

            // An alias already bound to another key is never re-targeted silently
            Optional<KmsAlias> existingAlias = kmsAliasRepository.findByTenantAndAliasName(tenant, newAlias);
            KmsAlias alias;
            if (existingAlias.isPresent()) {
                alias = existingAlias.get();
                if (!key.getKeyId().equals(alias.getTargetKeyId())) {
                    throw new AliasAlreadyExistsException("Alias already bound to another key: " + newAlias);
                }
            } else {
                alias = KmsAlias.builder()
                        .tenant(tenant)
                        .aliasName(newAlias)
                        .targetKeyId(key.getKeyId())
                        .build();
            }
            makePrimaryAlias(key, alias);
        }

        // 3. Update tags if provided (replace all existing tags)
        List<CreateKeyRequest.Tag> newTags = request.getTags();
        if (newTags != null) {
            // Remove all existing tags for this key
            if (kmsTagRepository.existsByTenantAndKeyId(tenant, keyId)) {
                kmsTagRepository.deleteByTenantAndKeyId(tenant, keyId);
                kmsKeyRepository.flush();
            }
            // Add new tags
            if (!newTags.isEmpty()) {
                List<KmsTag> tagsToAdd = newTags.stream()
                        .map(tag -> KmsTag.builder()
                                .tenant(tenant)
                                .keyId(key.getKeyId())
                                .tagKey(tag.getTagKey())
                                .tagValue(tag.getTagValue())
                                .build())
                        .collect(Collectors.toList());
                kmsTagRepository.saveAll(tagsToAdd);
            }
        }

        key.validateBeforeSave();
        KmsKey updated = kmsKeyRepository.save(key);

        // Build response metadata
        CreateKeyResponse.KeyMetadata keyMetadata = CreateKeyResponse.KeyMetadata.builder()
                .keyId(updated.getKeyId())
                .wrn(updated.getKeyWrn())
                .keyAlias(updated.getPrimaryKeyAlias())
                .description(updated.getDescription())
                .keyStatus(updated.getKeyStatus())
                .rotationEnabled(updated.getRotationEnabled())
                .rotationPeriodInDays(updated.getRotationPeriodInDays())
                .keySpec(updated.getKeySpec())
                .keyUsage(updated.getKeyUsage())
                .origin(updated.getOrigin())
                .createDate(updated.getCreateDate())
                .updateDate(updated.getUpdateDate())
                .currentVersion(updated.getCurrentVersionId())
                .enabled(updated.isEnabled())
                .multiRegion(updated.getMultiRegion())
                .build();

        // Optionally include tags in response (if needed)
        // keyMetadata.setTags(convertTagsToDto(newTags));

        return UpdateKeyDescriptionResponse.builder()
                .keyMetadata(keyMetadata)
                .build();
    }

    @Override
    public CancelKeyDeletionResponse cancelKeyDeletion(
            String tenant,
            String keyId) {

        log.info("Cancelling deletion for key: {} for tenant: {}",
                keyId,
                tenant);

        KmsKey key = kmsKeyRepository.findByTenantAndKeyId(tenant, keyId)
                .orElseThrow(() -> new KeyNotFoundException(keyId));

        if (!IEnumKeyStatus.Types.PENDING_DELETION.equals(key.getKeyStatus())) {
            throw new KeyDeletionException(
                    "Key is not pending deletion: " + keyId
            );
        }

        key.setKeyStatus(IEnumKeyStatus.Types.DISABLED);
        key.setPendingDeletionWindowDays(null);
        key.setDeletionDate(null);

        key.validateBeforeSave();
        kmsKeyRepository.save(key);

        return CancelKeyDeletionResponse.builder()
                .keyId(key.getKeyId())
                .keyStatus(key.getKeyStatus())
                .build();
    }

    @Override
    public UpdateKeyRotationResponse updateKeyRotation(
            String tenant,
            String keyId,
            UpdateKeyRotationRequest request) {

        log.info("Updating key rotation for tenant: {} keyId: {} autoRotate: {}",
                tenant,
                keyId,
                request.getEnableRotation());

        KmsKey key = kmsKeyRepository.findByTenantAndKeyId(tenant, keyId)
                .orElseThrow(() -> new KeyNotFoundException(keyId));

        if (request.getEnableRotation() == null) {
            throw new MissingEnabledRotationException("enableRotation is required");
        }
        boolean enable = request.getEnableRotation();
        boolean currentlyEnabled = Boolean.TRUE.equals(key.getRotationEnabled());
        boolean periodChange = enable && request.getRotationPeriodInDays() != null
                && !request.getRotationPeriodInDays().equals(key.getRotationPeriodInDays());

        if (enable == currentlyEnabled && !periodChange) {
            throw new KeyRotationException(
                    "Key rotation is already " + (enable ? "enabled" : "disabled") + " for key: " + keyId
            );
        }

        if (enable) {
            Integer effectivePeriod = request.getRotationPeriodInDays() != null
                    ? request.getRotationPeriodInDays()
                    : (key.getRotationPeriodInDays() != null ? key.getRotationPeriodInDays() : request.getEffectiveRotationPeriod());
            assertRotationRules(key.getKeySpec(), effectivePeriod);
        }
        if (enable && !currentlyEnabled) {
            key.setRotationEnabledDate(LocalDateTime.now());
        }
        key.setRotationEnabled(enable);

        if (enable) {
            if (request.getRotationPeriodInDays() != null) {
                key.setRotationPeriodInDays(request.getRotationPeriodInDays());
            } else if (key.getRotationPeriodInDays() == null) {
                key.setRotationPeriodInDays(request.getEffectiveRotationPeriod());
            }
        }
        // Disabling rotation never requires a period: the stored period is kept for a later re-enable

        key.validateBeforeSave();
        kmsKeyRepository.save(key);

        // Enabling rotation does not rotate by itself: only when applyImmediately is explicitly true
        if (enable && Boolean.TRUE.equals(request.getApplyImmediately())) {
            this.rotateKey(tenant, keyId);
        }

        return UpdateKeyRotationResponse.builder()
                .keyId(key.getKeyId())
                .rotationEnabled(key.getRotationEnabled())
                .rotationPeriodInDays(key.getRotationPeriodInDays())
                .lastRotationDate(key.getLastRotationDate())
                .build();
    }

    @Override
    public UpdateKeyRotationResponse enableKeyRotation(String tenant, String keyId) {
        log.info("Enable key rotation for tenant: {} keyId: {}",
                tenant,
                keyId);

        KmsKey key = kmsKeyRepository.findByTenantAndKeyId(tenant, keyId)
                .orElseThrow(() -> new KeyNotFoundException(keyId));

        if (!Boolean.TRUE.equals(key.getRotationEnabled())) {
            assertRotationRules(key.getKeySpec(), key.getRotationPeriodInDays());
            key.setRotationEnabledDate(LocalDateTime.now());
        }
        key.setRotationEnabled(true);

        key.validateBeforeSave();
        kmsKeyRepository.save(key);

        return UpdateKeyRotationResponse.builder()
                .keyId(key.getKeyId())
                .rotationEnabled(key.getRotationEnabled())
                .rotationPeriodInDays(key.getRotationPeriodInDays())
                .lastRotationDate(key.getLastRotationDate())
                .build();
    }

    @Override
    public UpdateKeyRotationResponse disableKeyRotation(String tenant, String keyId) {
        log.info("Disable key rotation for tenant: {} keyId: {}",
                tenant,
                keyId);

        KmsKey key = kmsKeyRepository.findByTenantAndKeyId(tenant, keyId)
                .orElseThrow(() -> new KeyNotFoundException(keyId));

        key.setRotationEnabled(false);

        key.validateBeforeSave();
        kmsKeyRepository.save(key);

        return UpdateKeyRotationResponse.builder()
                .keyId(key.getKeyId())
                .rotationEnabled(key.getRotationEnabled())
                .rotationPeriodInDays(key.getRotationPeriodInDays())
                .lastRotationDate(key.getLastRotationDate())
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public GetKeyRotationStatusResponse getKeyRotationStatus(
            String tenant,
            String keyId) {

        log.info("Getting key rotation status for tenant: {} keyId: {}",
                tenant,
                keyId);

        KmsKey key = kmsKeyRepository.findByTenantAndKeyId(tenant, keyId)
                .orElseThrow(() -> new KeyNotFoundException(keyId));

        return GetKeyRotationStatusResponse.builder()
                .keyId(key.getKeyId())
                .rotationEnabled(key.getRotationEnabled())
                .rotationPeriodInDays(key.getRotationPeriodInDays())
                .lastRotationDate(key.getLastRotationDate())
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public GetPublicKeyResponse getPublicKey(String tenant, String keyId) {
        log.info("Getting public key for tenant: {} keyId: {}", tenant, keyId);

        KmsKey key = kmsKeyRepository.findByTenantAndKeyId(tenant, keyId)
                .orElseThrow(() -> new KeyNotFoundException(keyId));

        if (key.getKeySpec() == null || !key.getKeySpec().isAsymmetric()) {
            throw new KeyNotAllowedForUsageException("Public key is only available for asymmetric keys");
        }
        if (!key.isEnabled()) {
            throw new DisabledKeyException(eu.isygoit.utils.KmsMessages.keyNotEnabled(key));
        }

        // Public key of the current version (or of the last enabled one when the current version is disabled);
        // a key without version row (legacy) falls back to the public key stored on the key.
        String versionId = key.getCurrentVersionId();
        byte[] publicKey = key.getPublicKey();
        if (versionId != null) {
            Optional<KmsKeyVersion> current = kmsKeyVersionRepository
                    .findByTenantAndKeyIdAndVersionId(tenant, key.getKeyId(), versionId);
            if (current.isPresent()) {
                KmsKeyVersion version = current.get();
                if (!version.isEnabled()) {
                    version = kmsKeyVersionRepository
                            .findFirstByTenantAndKeyIdAndKeyStatusOrderByCreateDateDesc(
                                    tenant, key.getKeyId(), IEnumKeyStatus.Types.ENABLED)
                            .orElseThrow(() -> new NoActiveVersionException(key.getKeyId()));
                }
                versionId = version.getVersionId();
                publicKey = version.getPublicKey();
            }
        }
        if (publicKey == null || publicKey.length == 0) {
            throw new AsymmetricKeyMissingPublicKeyException("Asymmetric key has no public key");
        }

        List<String> encryptionAlgorithms = new ArrayList<>();
        List<String> signingAlgorithms = new ArrayList<>();
        if (key.getKeyUsage() == eu.isygoit.enums.IEnumKeyUsage.Types.ENCRYPT_DECRYPT) {
            AlgorithmMapper.keySpecToEncryptionAlgo(key.getKeySpec()).forEach(a -> encryptionAlgorithms.add(a.name()));
        } else if (key.getKeyUsage() == eu.isygoit.enums.IEnumKeyUsage.Types.SIGN_VERIFY) {
            AlgorithmMapper.keySpecToSigningAlgo(key.getKeySpec()).forEach(a -> signingAlgorithms.add(a.name()));
        }

        return GetPublicKeyResponse.builder()
                .keyId(key.getKeyId())
                .keyVersionId(versionId)
                .publicKey(Base64.getEncoder().encodeToString(publicKey))
                .customerMasterKeySpec(key.getKeySpec())
                .keyUsage(key.getKeyUsage())
                .encryptionAlgorithmSpecs(encryptionAlgorithms)
                .signingAlgorithms(signingAlgorithms)
                .build();
    }

    @Override
    public AliasResponse createAlias(String tenant, CreateAliasRequest request) {
        log.info("Creating alias: {} for tenant: {} keyId: {}",
                request.getAliasName(), tenant, request.getTargetKeyId());

        validateAliasName(request.getAliasName());

        // Check if alias already exists
        if (kmsAliasRepository.findByTenantAndAliasName(tenant, request.getAliasName()).isPresent()) {
            throw new AliasAlreadyExistsException("Alias already exists: " + request.getAliasName());
        }
        int maxAliases = quota(tenant, "max-aliases", quotaMaxAliases);
        if (maxAliases > 0 && kmsAliasRepository.countByTenant(tenant) >= maxAliases) {
            throw new KeyLimitExceededException("Alias quota reached for the tenant (" + maxAliases + ")");
        }

        KmsKey key = kmsKeyRepository.findByTenantAndKeyId(tenant, request.getTargetKeyId())
                .orElseThrow(() -> new KeyNotFoundException(request.getTargetKeyId()));
        assertAliasTargetUsable(key);

        KmsAlias alias = KmsAlias.builder()
                .tenant(tenant)
                .aliasName(request.getAliasName())
                .targetKeyId(key.getKeyId())
                .primaryKey(request.getPrimary() != null ? request.getPrimary() : false)
                .build();

        // If primary alias, mark existing primary alias as non-primary
        if (Boolean.TRUE.equals(request.getPrimary())) {
            makePrimaryAlias(key, alias);
        }

        KmsAlias savedAlias = kmsAliasRepository.save(alias);

        return AliasResponse.builder()
                .aliasName(savedAlias.getAliasName())
                .targetKeyId(savedAlias.getTargetKeyId())
                .build();
    }

    @Override
    public AliasResponse updateAlias(String tenant, String aliasName, UpdateAliasRequest request) {
        log.info("Updating alias: {} for tenant: {} to keyId: {}", aliasName, tenant, request.getTargetKeyId());

        KmsAlias alias = kmsAliasRepository.findByTenantAndAliasName(tenant, aliasName)
                .orElseThrow(() -> new KeyAliasNotFoundException("Alias not found: " + aliasName));

        KmsKey key = kmsKeyRepository.findByTenantAndKeyId(tenant, request.getTargetKeyId())
                .orElseThrow(() -> new KeyNotFoundException(request.getTargetKeyId()));

        assertAliasTargetUsable(key);

        // The alias leaves its previous key: that key's primary alias must stay consistent
        String previousKeyId = alias.getTargetKeyId();
        if (Boolean.TRUE.equals(alias.getPrimaryKey()) && previousKeyId != null && !previousKeyId.equals(key.getKeyId())) {
            alias.setPrimaryKey(false);
            releasePrimaryAlias(tenant, previousKeyId, alias);
        }

        alias.setTargetKeyId(key.getKeyId());
        kmsAliasRepository.save(alias);

        return AliasResponse.builder()
                .aliasName(alias.getAliasName())
                .targetKeyId(alias.getTargetKeyId())
                .build();
    }

    @Override
    public void deleteAlias(String tenant, String aliasName) {
        log.info("Deleting alias: {} for tenant: {}", aliasName, tenant);

        KmsAlias alias = kmsAliasRepository.findByTenantAndAliasName(tenant, aliasName)
                .orElseThrow(() -> new KeyAliasNotFoundException("Alias not found: " + aliasName));

        kmsAliasRepository.delete(alias);

        if (Boolean.TRUE.equals(alias.getPrimaryKey()) && alias.getTargetKeyId() != null) {
            releasePrimaryAlias(tenant, alias.getTargetKeyId(), alias);
        }
    }

    private void validateAliasName(String aliasName) {
        if (aliasName == null || !ALIAS_NAME_PATTERN.matcher(aliasName).matches()) {
            throw new KeyValidationException("Invalid alias name, expected pattern " + ALIAS_NAME_PATTERN.pattern());
        }
        if (aliasName.startsWith(RESERVED_ALIAS_PREFIX)) {
            throw new KeyValidationException("The alias prefix " + RESERVED_ALIAS_PREFIX + " is reserved");
        }
        if (aliasRequirePrefix && !aliasName.startsWith("alias/")) {
            throw new KeyValidationException("An alias name must start with alias/");
        }
    }

    private void assertAliasTargetUsable(KmsKey key) {
        if (IEnumKeyStatus.Types.PENDING_DELETION.equals(key.getKeyStatus())) {
            throw new InvalidKeyStateException("An alias cannot target a key pending deletion: " + key.getKeyId());
        }
    }

    /**
     * Makes the given alias the only primary alias of the key and syncs the denormalized KmsKey field.
     * The alias itself is persisted by the caller's flow (saved here).
     */
    private void makePrimaryAlias(KmsKey key, KmsAlias alias) {
        for (KmsAlias other : kmsAliasRepository.findByTenantAndTargetKeyId(key.getTenant(), key.getKeyId())) {
            if (Boolean.TRUE.equals(other.getPrimaryKey()) && !other.getAliasName().equals(alias.getAliasName())) {
                other.setPrimaryKey(false);
                kmsAliasRepository.save(other);
            }
        }
        alias.setPrimaryKey(true);
        kmsAliasRepository.save(alias);
        key.setPrimaryKeyAlias(alias.getAliasName());
        kmsKeyRepository.save(key);
    }

    /**
     * After the primary alias left a key (deleted or re-targeted), promote another alias of that key, or clear the field.
     */
    private void releasePrimaryAlias(String tenant, String keyId, KmsAlias leaving) {
        kmsKeyRepository.findByTenantAndKeyId(tenant, keyId).ifPresent(oldKey -> {
            KmsAlias next = kmsAliasRepository.findByTenantAndTargetKeyId(tenant, keyId).stream()
                    .filter(a -> !a.getAliasName().equals(leaving.getAliasName()))
                    .findFirst()
                    .orElse(null);
            if (next != null) {
                next.setPrimaryKey(true);
                kmsAliasRepository.save(next);
            }
            oldKey.setPrimaryKeyAlias(next != null ? next.getAliasName() : null);
            kmsKeyRepository.save(oldKey);
        });
    }

    @Override
    @Transactional(readOnly = true)
    public ListAliasesResponse listAliases(String tenant, Integer limit, String nextToken) {
        log.info("Listing aliases for tenant: {} with limit: {}", tenant, limit);

        int pageSize = (limit != null && limit > 0) ? Math.min(limit, DEFAULT_PAGE_SIZE) : DEFAULT_PAGE_SIZE;
        int pageNum = PaginationUtils.pageNumber(nextToken);

        Pageable pageable = PageRequest.of(pageNum, pageSize, Sort.by("createDate"));
        Page<KmsAlias> page = kmsAliasRepository.findByTenant(tenant, pageable);

        return ListAliasesResponse.builder()
                .aliases(page.getContent().stream()
                        .map(alias -> ListAliasesResponse.AliasEntry.builder()
                                .aliasName(alias.getAliasName())
                                .primaryKey(alias.getPrimaryKey())
                                .targetKeyId(alias.getTargetKeyId())
                                .build())
                        .collect(Collectors.toList()))
                .nextToken(page.hasNext() ? String.valueOf(pageable.getPageNumber() + 1) : null)
                .numberOfElements(page.getNumberOfElements())
                .totalPages(page.getTotalPages())
                .totalElements(page.getTotalElements())
                .truncated(page.hasNext())
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public ListAliasesResponse listAliasesForKey(String tenant, String keyId, Integer limit, String nextToken) {
        log.info("Listing aliases for key: {} tenant: {}", keyId, tenant);

        PaginationUtils.pageNumber(nextToken); // reject a malformed token with InvalidPaginationTokenException
        Pageable pageable = RepoHelper.resolvePageable(limit, nextToken, "createDate");

        Page<KmsAlias> page = kmsAliasRepository.findByTenantAndKeyId(tenant, keyId, pageable);

        return ListAliasesResponse.builder()
                .aliases(page.stream()
                        .map(alias -> ListAliasesResponse.AliasEntry.builder()
                                .aliasName(alias.getAliasName())
                                .targetKeyId(alias.getTargetKeyId())
                                .primaryKey(alias.getPrimaryKey())
                                .build())
                        .collect(Collectors.toList()))
                .nextToken(page.hasNext() ? String.valueOf(pageable.getPageNumber() + 1) : null)
                .numberOfElements(page.getNumberOfElements())
                .totalPages(page.getTotalPages())
                .totalElements(page.getTotalElements())
                .truncated(page.hasNext())
                .build();
    }

    @Override
    public Object tagResource(String tenant, String keyId, TagResourceRequest request) {
        log.info("Tagging resource for tenant: {} keyId: {}", tenant, keyId);

        KmsKey key = kmsKeyRepository.findByTenantAndKeyId(tenant, keyId)
                .orElseThrow(() -> new KeyNotFoundException(keyId));

        List<ListResourceTagsResponse.Tag> tags = request.getTags() != null ? request.getTags() : List.of();

        // Shape of the request: valid tags, no duplicated tag key
        Set<String> requested = new HashSet<>();
        for (ListResourceTagsResponse.Tag tag : tags) {
            assertTagShape(tag.getTagKey(), tag.getTagValue());
            if (!requested.add(tag.getTagKey())) {
                throw new KeyValidationException("Duplicate tag key in the request: " + tag.getTagKey());
            }
        }

        // TagResource is an upsert on the tag key
        Map<String, KmsTag> existing = new HashMap<>();
        List<KmsTag> stored = kmsTagRepository.findByTenantAndKeyId(tenant, keyId);
        if (stored != null) {
            stored.forEach(t -> existing.putIfAbsent(t.getTagKey(), t));
        }
        long created = requested.stream().filter(k -> !existing.containsKey(k)).count();
        if (maxTagsPerKey > 0 && existing.size() + created > maxTagsPerKey) {
            throw new KeyLimitExceededException("A key cannot have more than " + maxTagsPerKey + " tags: " + keyId);
        }

        for (ListResourceTagsResponse.Tag tag : tags) {
            KmsTag kmsTag = existing.get(tag.getTagKey());
            if (kmsTag != null) {
                kmsTag.setTagValue(tag.getTagValue());
            } else {
                kmsTag = KmsTag.builder()
                        .tenant(tenant)
                        .keyId(keyId)
                        .tagKey(tag.getTagKey())
                        .tagValue(tag.getTagValue())
                        .build();
            }
            kmsTagRepository.save(kmsTag);
        }

        return new Object(); // Return empty response
    }

    @Override
    public Object untagResource(String tenant, String keyId, UntagResourceRequest request) {
        log.info("Untagging resource for tenant: {} keyId: {} tags: {}", tenant, keyId, request.getTagKeys());

        kmsTagRepository.deleteByTenantAndKeyIdAndTagKeyIn(tenant, keyId, request.getTagKeys());

        return new Object(); // Return empty response
    }

    @Override
    @Transactional(readOnly = true)
    public ListResourceTagsResponse listResourceTags(String tenant,
                                                     String keyId,
                                                     Integer limit,
                                                     String nextToken) {
        log.info("Listing resource tags for tenant: {} keyId: {}", tenant, keyId);

        int pageSize = (limit != null && limit > 0)
                ? Math.min(limit, 1000)
                : 100;

        int pageNum = PaginationUtils.pageNumber(nextToken);

        Pageable pageable = PageRequest.of(
                pageNum,
                pageSize,
                Sort.by("createDate").descending()
        );

        Page<KmsTag> page = kmsTagRepository.findByTenantAndKeyId(tenant, keyId, pageable);

        return ListResourceTagsResponse.builder()
                .tags(page.stream()
                        .map(tag -> ListResourceTagsResponse.Tag.builder()
                                .tagKey(tag.getTagKey())
                                .tagValue(tag.getTagValue())
                                .build())
                        .collect(Collectors.toList()))
                .nextToken(page.hasNext() ? String.valueOf(page.getNumber() + 1) : null)
                .numberOfElements(page.getNumberOfElements())
                .totalPages(page.getTotalPages())
                .totalElements(page.getTotalElements())
                .truncated(page.hasNext())
                .build();
    }

    @Override
    public ImportParametersResponse getParametersForImport(String tenant, String keyId) {
        KmsKey key = kmsKeyRepository.findByTenantAndKeyId(tenant, keyId)
                .orElseThrow(() -> new KeyNotFoundException(keyId));

        // 1. Verify key is suitable for BYOK
        if (key.getOrigin() != IEnumKeyOrigin.Types.EXTERNAL) {
            throw new IllegalKeyOriginException("Key origin must be EXTERNAL for BYOK");
        }
        if (key.getKeyStatus() == IEnumKeyStatus.Types.PENDING_DELETION) {
            throw new DisabledKeyException("Key is pending deletion");
        }
        if (key.hasImportedMaterial()) {
            throw new ImportedMaterialExistsException("Key already has imported material. Delete it first.");
        }

        // 2. Generate parameters
        KeyPairMaterial wrappingKey = cryptoService.generateWrappingKey(); // RSA 2048 key pair
        byte[] importToken = cryptoService.generateImportToken();         // 32 random bytes
        LocalDateTime validTo = LocalDateTime.now().plusHours(24);

        // 3. Store token, its expiration, and the private wrapping key
        key.setImportToken(importToken);
        key.setImportTokenValidTo(validTo);
        key.setPrivateWrappingKey(wrappingKey.privateKey());   // store the private part

        key.validateBeforeSave();
        kmsKeyRepository.save(key);

        // 4. Return the public wrapping key and token (private key stays in DB)
        return ImportParametersResponse.builder()
                .keyId(keyId)
                .wrappingKey(wrappingKey)   // includes public key only
                .importToken(importToken)
                .validTo(validTo)
                .build();
    }

    @Override
    public KeyDescriptionResponse importKeyMaterial(String tenant, String keyId, ImportKeyMaterialRequest request) {
        KmsKey key = kmsKeyRepository.findByTenantAndKeyId(tenant, keyId)
                .orElseThrow(() -> new KeyNotFoundException(keyId));

        // 1. Validate key state
        if (key.getOrigin() != IEnumKeyOrigin.Types.EXTERNAL) {
            throw new IllegalKeyOriginException("Key origin must be EXTERNAL for BYOK");
        }
        if (key.getKeyStatus() == IEnumKeyStatus.Types.PENDING_DELETION) {
            throw new DisabledKeyException("Key is pending deletion");
        }
        if (key.hasImportedMaterial()) {
            throw new ImportedMaterialExistsException("Key already has imported material. Delete it first.");
        }

        // 2. Validate import token
        byte[] requestToken = Base64.getDecoder().decode(request.getImportToken());
        if (key.getImportToken() == null || !java.security.MessageDigest.isEqual(key.getImportToken(), requestToken)) {
            throw new InvalidImportTokenException("Invalid or missing import token");
        }
        if (key.getImportTokenValidTo() == null || key.getImportTokenValidTo().isBefore(LocalDateTime.now())) {
            throw new ExpiredImportTokenException("Import token has expired. Generate new parameters.");
        }

        // 3. Decrypt the key material using the stored private wrapping key
        byte[] encryptedMaterial = Base64.getDecoder().decode(request.getEncryptedKeyMaterial());
        byte[] privateWrappingKey = key.getPrivateWrappingKey();
        if (privateWrappingKey == null) {
            throw new InvalidImportTokenException("No private wrapping key found for this key.");
        }
        byte[] decryptedMaterial;
        try {
            decryptedMaterial = cryptoService.decryptWithPrivateKey(privateWrappingKey, encryptedMaterial);
        } catch (Exception e) {
            log.error("Decryption of key material failed", e);
            throw new ImportKeyMaterialException("Failed to decrypt key material: " + e.getMessage(), e);
        }

        // 4. Set the key material and clear import parameters
        if (decryptedMaterial == null || decryptedMaterial.length == 0) {
            throw new ImportKeyMaterialException("Imported key material is empty");
        }
        key.setKeyMaterial(legacyColumn(decryptedMaterial));
        key.setImportDate(LocalDateTime.now());
        key.setValidTo(request.getValidTo());
        if (request.getExpirationModel() != null) {
            key.setExpirationModel(request.getExpirationModel());
        }
        key.setKeyStatus(IEnumKeyStatus.Types.ENABLED);
        // Invalidate the import token and private wrapping key
        key.setImportToken(null);
        key.setImportTokenValidTo(null);
        key.setPrivateWrappingKey(null);

        // The crypto operations read the key version: the imported material must live there too
        String versionId = key.getCurrentVersionId() != null ? key.getCurrentVersionId() : "v-" + UUID.randomUUID();
        key.setCurrentVersionId(versionId);
        KmsKeyVersion version = kmsKeyVersionRepository
                .findByTenantAndKeyIdAndVersionId(tenant, key.getKeyId(), versionId)
                .orElseGet(() -> KmsKeyVersion.builder()
                        .tenant(tenant)
                        .keyId(key.getKeyId())
                        .versionId(versionId)
                        .origin(key.getOrigin())
                        .signingAlgorithm(AlgorithmMapper.getDefaultAlgorithm(key.getKeySpec(), key.getKeyUsage()))
                        .build());
        version.setKeyMaterial(decryptedMaterial);
        version.setKeyStatus(IEnumKeyStatus.Types.ENABLED);
        version.setRotationType(eu.isygoit.enums.IEnumRotationType.Types.IMPORT);
        version.setDeactivationDate(null);
        version.setExpirationModel(key.getExpirationModel());
        version.setValidTo(key.getValidTo());

        key.validateBeforeSave();
        kmsKeyRepository.save(key);
        kmsKeyVersionRepository.save(version);

        return KeyDescriptionResponse.builder()
                .keyId(key.getKeyId())
                .status(key.getKeyStatus())
                .build();
    }

    @Override
    public KeyDescriptionResponse deleteImportedKeyMaterial(String tenant, String keyId) {
        log.info("Deleting imported key material for tenant: {} keyId: {}", tenant, keyId);

        KmsKey key = kmsKeyRepository.findByTenantAndKeyId(tenant, keyId)
                .orElseThrow(() -> new KeyNotFoundException(keyId));

        if (!key.getImported()) {
            throw new InvalidKeyStateException("Key material was not imported: " + keyId);
        }

        // Remove key material and reset to PENDING_IMPORT state. The version rows hold a copy of the material
        // (not nullable): an EXTERNAL key has a single version, re-created with the same id at the next import.
        kmsKeyVersionRepository.deleteByTenantAndKeyId(tenant, key.getKeyId());
        key.setKeyMaterial(null);
        key.setValidTo(null);
        key.setExpirationModel(null);
        key.setImportDate(null);
        key.setKeyStatus(IEnumKeyStatus.Types.PENDING_IMPORT);
        // Clean up any leftover BYOK temporary fields
        key.setImportToken(null);
        key.setImportTokenValidTo(null);
        key.setPrivateWrappingKey(null);

        key.validateBeforeSave();
        kmsKeyRepository.save(key);

        return KeyDescriptionResponse.builder()
                .keyId(key.getKeyId())
                .status(key.getKeyStatus())
                .build();
    }

    @Override
    public boolean isValidKey(String tenant, String keyId) {
        log.info("Validating key for tenant: {} keyId: {}", tenant, keyId);

        KmsKey key = kmsKeyRepository.findByTenantAndKeyId(tenant, keyId)
                .orElseThrow(() -> new KeyNotFoundException(keyId));

        if (IEnumKeyStatus.Types.PENDING_DELETION.equals(key.getKeyStatus())) {
            throw new InvalidKeyStateException("Key is pending deletion: " + keyId);
        }

        byte[] material = currentMaterial(key);
        if (material == null) {
            throw new InvalidKeyStateException("Key has no key material: " + keyId);
        }

        // Validate key integrity
        boolean isValid = cryptoService.validateKeyIntegrity(material, key.getKeySpec());
        if (!isValid) {
            throw new InvalidKeyStateException("Key integrity validation failed: " + keyId);
        }

        return true;
    }

    @Override
    public void deleteKey(String tenant, String keyId) {

        log.info("Deleting key for tenant: {} keyId: {}", tenant, keyId);

        KmsKey key = kmsKeyRepository.findByTenantAndKeyId(tenant, keyId)
                .orElseThrow(() -> new KeyNotFoundException(keyId));

        // Optional safety guard (recommended in KMS-like systems)
        if (!IEnumKeyStatus.Types.PENDING_DELETION.equals(key.getKeyStatus())) {
            throw new InvalidKeyStateException(
                    "Key must be in PENDING_DELETION state before permanent deletion: " + keyId
            );
        }
        assertNotServiceManaged(key);
        // Optional: the waiting period must be over (off by default, immediate deletion of a pending key is the legacy behavior)
        if (enforceDeletionWaitingPeriod
                && (key.getDeletionDate() == null || key.getDeletionDate().isAfter(LocalDateTime.now()))) {
            throw new InvalidKeyStateException("The deletion waiting period is not over for key: " + keyId);
        }

        // A key still used to sign tokens must not disappear: that would break token issuance
        if (tokenConfigRepository.existsByTenantIgnoreCaseAndKmsKeyId(tenant, keyId)) {
            throw new KeyDeletionException("Key is used by a token configuration, change it first: " + keyId);
        }

        // Leave the custom key store it was registered in (keeps its key count right)
        if (key.getKeyStoreId() != null) {
            customKeyStoreRepository.findByTenantAndId(tenant, key.getKeyStoreId()).ifPresent(store -> {
                store.removeKey(key);
                customKeyStoreRepository.save(store);
            });
        }

        // Delete associated resources
        kmsKeyVersionRepository.deleteByTenantAndKeyId(tenant, keyId);
        kmsAliasRepository.deleteByTenantAndTargetKeyId(tenant, keyId);
        kmsTagRepository.deleteByTenantAndKeyId(tenant, keyId);
        kmsKeyGrantRepository.deleteByTenantAndKeyId(tenant, keyId);
        kmsKeyPolicyRepository.deleteByTenantAndKeyId(tenant, keyId);

        // Delete key
        kmsKeyRepository.delete(key);

        log.info("Key {} deleted successfully", keyId);
    }

    @Override
    @Transactional(readOnly = true)
    public ListKeyRotationsResponse listKeyRotations(
            String tenant,
            String keyId,
            Integer limit,
            String nextToken) {

        log.info("Listing key rotations for tenant: {} keyId: {} with limit: {}",
                tenant,
                keyId,
                limit);

        int pageSize = (limit != null && limit > 0)
                ? Math.min(limit, DEFAULT_PAGE_SIZE)
                : DEFAULT_PAGE_SIZE;

        int pageNum = PaginationUtils.pageNumber(nextToken);

        Pageable pageable = PageRequest.of(
                pageNum,
                pageSize,
                Sort.by("createDate")
        );

        Page<KmsKeyVersion> page = null;
        if (listOnlyRotationEvents) {
            // The initial version is the key creation, not a rotation
            Optional<KmsKeyVersion> initial = kmsKeyVersionRepository.findFirstByTenantAndKeyIdOrderByCreateDateAsc(tenant, keyId);
            if (initial != null && initial.isPresent()) {
                page = kmsKeyVersionRepository.findByTenantAndKeyIdAndVersionIdNot(
                        tenant, keyId, initial.get().getVersionId(), pageable);
            }
        }
        if (page == null) {
            page = kmsKeyVersionRepository.findByTenantAndKeyIdAndCreateDateIsNotNull(
                    tenant,
                    keyId,
                    pageable
            );
        }

        return ListKeyRotationsResponse.builder()
                .rotations(page.getContent().stream()
                        .map(version -> ListKeyRotationsResponse.Rotation.builder()
                                .versionId(version.getVersionId())
                                .rotationDate(version.getCreateDate())
                                .type(version.getRotationType() != null ? version.getRotationType().name() : null)
                                .build())
                        .collect(Collectors.toList()))
                .nextToken(page.hasNext() ? String.valueOf(pageable.getPageNumber() + 1) : null)
                .numberOfElements(page.getNumberOfElements())
                .totalPages(page.getTotalPages())
                .totalElements(page.getTotalElements())
                .truncated(page.hasNext())
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public KeyUsageStatsResponse getKeyUsageStats(String tenant, String keyId) {
        log.info("Getting key usage stats for tenant: {} keyId: {}", tenant, keyId);

        KmsKey key = kmsKeyRepository.findByTenantAndKeyId(tenant, keyId)
                .orElseThrow(() -> new KeyNotFoundException(keyId));

        // Cheap counters (US-KMS-029) when enabled and initialised for this key, otherwise the audit scan
        if (keyUsageCounterService != null && keyUsageCounterService.isEnabled() && kmsKeyUsageRepository != null) {
            Optional<KmsKeyUsage> counters = kmsKeyUsageRepository.findByTenantAndKeyId(tenant, keyId);
            if (counters.isPresent()) {
                return KeyUsageStatsResponse.builder()
                        .keyId(keyId)
                        .encryptCount(counters.get().getEncryptCount())
                        .decryptCount(counters.get().getDecryptCount())
                        .lastUsedDate(counters.get().getLastUsedDate())
                        .build();
            }
        }

        KmsAuditLogRepository.UsageStatsProjection usageStats =
                kmsAuditLogRepository.getUsageStatsByTenantAndKeyId(
                        tenant,
                        keyId,
                        IKmsActionType.Types.ENCRYPT,
                        IKmsActionType.Types.DECRYPT);

        return KeyUsageStatsResponse.builder()
                .keyId(keyId)
                .encryptCount(usageStats.getEncryptCount() != null ? usageStats.getEncryptCount() : 0L)
                .decryptCount(usageStats.getDecryptCount() != null ? usageStats.getDecryptCount() : 0L)
                .lastUsedDate(usageStats.getLastUsedDate())
                .build();
    }


    @Override
    public void registerKeyInCustomStore(String tenant, Long keyStoreId, String keyId) {
        log.debug("Registering key {} in custom store {}/{}", keyId, tenant, keyStoreId);

        // Fetch the CustomKeyStore (ensure tenant isolation)
        KmsCustomKeyStore store = customKeyStoreRepository
                .findByTenantAndId(tenant, keyStoreId)
                .orElseThrow(() -> new CustomKeyStoreNotFoundException(
                        "Custom key store not found: " + keyStoreId));

        // Fetch the KmsKey (ensure tenant isolation)
        KmsKey key = kmsKeyRepository
                .findByTenantAndKeyId(tenant, keyId)
                .orElseThrow(() -> new KmsKeyNotFoundException(
                        "KMS key not found: " + keyId));

        // Set the bidirectional relationship
        store.addKey(key);  // updates keyCount and the in‑memory list

        // Persist both sides (cascade is not configured, so save both)
        key.validateBeforeSave();
        kmsKeyRepository.save(key);

        customKeyStoreRepository.save(store);

        log.info("Registered key {} in custom store {}/{}", keyId, tenant, keyStoreId);
    }

    @Override
    public void unregisterKeyFromCustomStore(String tenant, Long keyStoreId, String keyId) {
        log.debug("Unregistering key {} from custom store {}/{}", keyId, tenant, keyStoreId);

        KmsCustomKeyStore store = customKeyStoreRepository
                .findByTenantAndId(tenant, keyStoreId)
                .orElse(null);
        if (store == null) {
            log.warn("Custom store {} not found – cannot unregister key {}", keyStoreId, keyId);
            return;
        }

        KmsKey key = kmsKeyRepository
                .findByTenantAndKeyId(tenant, keyId)
                .orElse(null);
        if (key == null) {
            log.warn("KMS key {} not found – cannot unregister from store {}", keyId, keyStoreId);
            return;
        }

        store.removeKey(key);

        // Save changes
        key.validateBeforeSave();
        kmsKeyRepository.save(key);

        customKeyStoreRepository.save(store);

        log.info("Unregistered key {} from custom store {}/{}", keyId, tenant, keyStoreId);
    }

    @Override
    public int countKeysInCustomKeyStore(String tenant, Long keyStoreId) {
        return customKeyStoreRepository
                .findByTenantAndId(tenant, keyStoreId)
                .map(store -> store.getKeys().size())
                .orElse(0);
    }
}
