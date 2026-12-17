package eu.isygoit.service.impl;

import eu.isygoit.constants.TenantConstants;
import eu.isygoit.dto.data.KeyPairMaterial;
import eu.isygoit.enums.IEnumKeySpec;
import eu.isygoit.enums.IEnumSignatureAlgorithm;
import eu.isygoit.enums.IKmsActionType;
import eu.isygoit.exception.*;
import eu.isygoit.model.DigestConfig;
import eu.isygoit.model.KmsAuditLog;
import eu.isygoit.model.PEBConfig;
import eu.isygoit.repository.DigesterConfigRepository;
import eu.isygoit.repository.KmsAuditLogRepository;
import eu.isygoit.repository.PEBConfigRepository;
import eu.isygoit.service.ICryptoService;
import eu.isygoit.utils.AadEncoder;
import jakarta.validation.constraints.NotNull;
import lombok.extern.slf4j.Slf4j;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.jasypt.digest.PooledStringDigester;
import org.jasypt.digest.StringDigester;
import org.jasypt.digest.config.SimpleStringDigesterConfig;
import org.jasypt.encryption.ByteEncryptor;
import org.jasypt.encryption.StringEncryptor;
import org.jasypt.encryption.pbe.PooledPBEByteEncryptor;
import org.jasypt.encryption.pbe.PooledPBEStringEncryptor;
import org.jasypt.encryption.pbe.config.SimpleStringPBEConfig;
import org.jasypt.util.password.ConfigurablePasswordEncryptor;
import org.jasypt.util.password.PasswordEncryptor;
import org.jasypt.util.password.StrongPasswordEncryptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Jasypt based helpers (US-KMS-030): the PBE string encryptor, the string digester and the password encryptor of a
 * tenant (built from its PEBConfig / DigestConfig, cached by configuration content), and the decryption of imported
 * key material. Used by {@link CryptoService}, hence by PasswordService and TokenService.
 */
@Slf4j
public class PasswordCryptoHelper {

    private final PEBConfigRepository pebConfigRepository;
    private final DigesterConfigRepository digesterConfigRepository;

    /** Jasypt encryptors are expensive to build: cached by the content of their configuration (never stale). */
    private final Cache<List<Object>, Object> encryptorCache = Caffeine.newBuilder()
            .maximumSize(200)
            .expireAfterAccess(1, TimeUnit.HOURS)
            .build();

    public PasswordCryptoHelper(PEBConfigRepository pebConfigRepository, DigesterConfigRepository digesterConfigRepository) {
        this.pebConfigRepository = pebConfigRepository;
        this.digesterConfigRepository = digesterConfigRepository;
    }

    @SuppressWarnings("unchecked")
    private <T> T cachedEncryptor(java.util.function.Supplier<T> factory, Object... configFields) {
        return (T) encryptorCache.get(Arrays.asList(configFields), k -> factory.get());
    }

    // ====================== Jasypt Helpers ======================

    private StringEncryptor pebStringEncryptor(PEBConfig pebConfig) {
        PooledPBEStringEncryptor encryptor = new PooledPBEStringEncryptor();
        SimpleStringPBEConfig config = createPBEConfig(pebConfig);
        encryptor.setConfig(config);
        return encryptor;
    }

    private ByteEncryptor pebByteEncryptor(PEBConfig pebConfig) {
        PooledPBEByteEncryptor encryptor = new PooledPBEByteEncryptor();
        SimpleStringPBEConfig config = createPBEConfig(pebConfig);
        encryptor.setConfig(config);
        return encryptor;
    }

    private SimpleStringPBEConfig createPBEConfig(PEBConfig pebConfig) {
        SimpleStringPBEConfig config = new SimpleStringPBEConfig();
        config.setPassword(pebConfig.getPassword());
        config.setAlgorithm(pebConfig.getAlgorithm().name());
        config.setKeyObtentionIterations(pebConfig.getKeyObtentionIterations());
        config.setPoolSize(pebConfig.getPoolSize());
        config.setProviderName(pebConfig.getProviderName());
        config.setProviderClassName(pebConfig.getProviderClassName());
        config.setSaltGeneratorClassName("org.jasypt.iv." + pebConfig.getSaltGenerator().name());
        config.setStringOutputType(pebConfig.getStringOutputType().name());
        return config;
    }

    private StringDigester digestStringEncryptor(DigestConfig digestConfig) {
        PooledStringDigester digester = new PooledStringDigester();
        SimpleStringDigesterConfig config = new SimpleStringDigesterConfig();
        config.setAlgorithm(digestConfig.getAlgorithm().name().replace("_", "-"));
        config.setIterations(digestConfig.getIterations());
        config.setSaltSizeBytes(digestConfig.getSaltSizeBytes());
        config.setSaltGeneratorClassName("org.jasypt.iv." + digestConfig.getSaltGenerator().name());
        config.setProviderName(digestConfig.getProviderName());
        config.setProviderClassName(digestConfig.getProviderClassName());
        config.setInvertPositionOfSaltInMessageBeforeDigesting(digestConfig.getInvertPositionOfSaltInMessageBeforeDigesting());
        config.setInvertPositionOfPlainSaltInEncryptionResults(digestConfig.getInvertPositionOfPlainSaltInEncryptionResults());
        config.setUseLenientSaltSizeCheck(digestConfig.getUseLenientSaltSizeCheck());
        config.setPoolSize(digestConfig.getPoolSize());
        config.setStringOutputType(digestConfig.getStringOutputType().name());
        digester.setConfig(config);
        return digester;
    }

    private PasswordEncryptor passwordEncryptor(DigestConfig digestConfig) {
        ConfigurablePasswordEncryptor encryptor = new ConfigurablePasswordEncryptor();
        SimpleStringDigesterConfig config = new SimpleStringDigesterConfig();
        config.setAlgorithm(digestConfig.getAlgorithm().name().replace("_", "-"));
        config.setIterations(digestConfig.getIterations());
        config.setSaltSizeBytes(digestConfig.getSaltSizeBytes());

        String className = "org.jasypt.iv." + digestConfig.getSaltGenerator().name();
        try {
            // Validate that the class exists
            Class.forName(className);
        } catch (ClassNotFoundException e) {
            className = "org.jasypt.salt." + digestConfig.getSaltGenerator().name();
            try {
                Class.forName(className);
            } catch (ClassNotFoundException ex) {
                log.error("Invalid salt generator class for digest config: {}", className, ex);
                throw new DigestConfigCompositionException("Invalid salt generator: " + className);
            }
        }
        config.setSaltGeneratorClassName(className);

        config.setProviderName(digestConfig.getProviderName());
        config.setProviderClassName(StringUtils.hasText(digestConfig.getProviderClassName()) ? digestConfig.getProviderClassName() : null);
        config.setInvertPositionOfSaltInMessageBeforeDigesting(digestConfig.getInvertPositionOfSaltInMessageBeforeDigesting());
        config.setInvertPositionOfPlainSaltInEncryptionResults(digestConfig.getInvertPositionOfPlainSaltInEncryptionResults());
        config.setUseLenientSaltSizeCheck(digestConfig.getUseLenientSaltSizeCheck());
        config.setPoolSize(digestConfig.getPoolSize());
        config.setStringOutputType(digestConfig.getStringOutputType().name());
        encryptor.setConfig(config);
        return encryptor;
    }

    private static Object[] digestFields(String kind, DigestConfig c) {
        return new Object[]{kind, c.getAlgorithm(), c.getIterations(), c.getSaltSizeBytes(), c.getSaltGenerator(),
                c.getProviderName(), c.getProviderClassName(), c.getInvertPositionOfSaltInMessageBeforeDigesting(),
                c.getInvertPositionOfPlainSaltInEncryptionResults(), c.getUseLenientSaltSizeCheck(), c.getPoolSize(),
                c.getStringOutputType()};
    }

    public StringEncryptor getPebEncryptor(String tenant) {
        Optional<PEBConfig> optional = pebConfigRepository.findFirstByTenantIgnoreCase(tenant);
        if (optional.isEmpty()) {
            optional = pebConfigRepository.findFirstByTenantIgnoreCase(TenantConstants.DEFAULT_TENANT_NAME);
        }
        return optional.map(c -> this.<StringEncryptor>cachedEncryptor(() -> pebStringEncryptor(c),
                "peb", c.getPassword(), c.getAlgorithm(), c.getKeyObtentionIterations(), c.getPoolSize(),
                c.getProviderName(), c.getProviderClassName(), c.getSaltGenerator(), c.getStringOutputType()))
                .orElseGet(this::stringEncryptorDefault);
    }

    public StringDigester getDigestEncryptor(String tenant) {
        Optional<DigestConfig> optional = digesterConfigRepository.findFirstByTenantIgnoreCase(tenant);
        if (optional.isEmpty()) {
            optional = digesterConfigRepository.findFirstByTenantIgnoreCase(TenantConstants.DEFAULT_TENANT_NAME);
        }
        return optional.map(c -> this.<StringDigester>cachedEncryptor(() -> digestStringEncryptor(c), digestFields("digest", c)))
                .orElseGet(this::stringDigesterDefault);
    }

    public PasswordEncryptor getPasswordEncryptor(String tenant) {
        Optional<DigestConfig> optional = digesterConfigRepository.findFirstByTenantIgnoreCase(tenant);
        if (optional.isEmpty()) {
            optional = digesterConfigRepository.findFirstByTenantIgnoreCase(TenantConstants.DEFAULT_TENANT_NAME);
        }
        return optional.map(c -> this.<PasswordEncryptor>cachedEncryptor(() -> passwordEncryptor(c), digestFields("password", c)))
                .orElseGet(this::passwordEncryptorDefault);
    }

    public byte[] decryptKeyMaterial(String tenant, @NotNull byte[] encryptedKeyMaterial, @NotNull byte[] importToken) {
        try {
            PooledPBEByteEncryptor encryptor = new PooledPBEByteEncryptor();
            PEBConfig pebConfig = pebConfigRepository.findFirstByTenantIgnoreCase(tenant)
                    .orElseGet(this::getDefaultPebConfig);
            if (pebConfig != null) {
                encryptor.setConfig(createPBEConfig(pebConfig));
            } else {
                SimpleStringPBEConfig config = new SimpleStringPBEConfig();
                config.setPassword(new String(importToken));
                config.setAlgorithm("PBEWithHmacSHA256AndAES_256");
                config.setKeyObtentionIterations(1000);
                encryptor.setConfig(config);
            }
            return encryptor.decrypt(encryptedKeyMaterial);
        } catch (Exception e) {
            log.error("Failed to decrypt key material", e);
            throw new ImportKeyMaterialException("Failed to decrypt key material", e);
        }
    }

    // ====================== Default Fallbacks ======================

    private StringEncryptor stringEncryptorDefault() {
        return pebConfigRepository.findFirstByTenantIgnoreCase(TenantConstants.DEFAULT_TENANT_NAME)
                .map(this::pebStringEncryptor).orElseGet(PooledPBEStringEncryptor::new);
    }

    private StringDigester stringDigesterDefault() {
        return digesterConfigRepository.findFirstByTenantIgnoreCase(TenantConstants.DEFAULT_TENANT_NAME)
                .map(this::digestStringEncryptor).orElseGet(PooledStringDigester::new);
    }

    private PasswordEncryptor passwordEncryptorDefault() {
        return digesterConfigRepository.findFirstByTenantIgnoreCase(TenantConstants.DEFAULT_TENANT_NAME)
                .map(this::passwordEncryptor).orElseGet(StrongPasswordEncryptor::new);
    }

    private PEBConfig getDefaultPebConfig() {
        return pebConfigRepository.findFirstByTenantIgnoreCase(TenantConstants.DEFAULT_TENANT_NAME).orElse(null);
    }
}
