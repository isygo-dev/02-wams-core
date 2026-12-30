package eu.isygoit.repository;


import eu.isygoit.model.LinkedFile;
import eu.isygoit.model.schema.ComSchemaColumnConstantName;
import eu.isygoit.model.schema.SchemaColumnConstantName;
import eu.isygoit.model.schema.SchemaTableConstantName;
import eu.isygoit.repository.tenancy.JpaPagingAndSortingTenantAndCodeAssignableRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * The interface Linked file repository.
 */
@Repository
public interface LinkedFileRepository extends JpaPagingAndSortingTenantAndCodeAssignableRepository<LinkedFile, Long> {

    /**
     * Find by tenant ignore case and original file name and check cancel false list.
     *
     * @param tenant           the tenant
     * @param originalFileName the origin file name
     * @return the list
     */
    List<LinkedFile> findByTenantIgnoreCaseAndOriginalFileNameOrderByCreateDateDesc(String tenant /*senderTenant*/, String originalFileName);

    Optional<LinkedFile> findFirstByTenantIgnoreCaseAndOriginalFileNameOrderByCreateDateDesc(
            String tenant, String originalFileName);

    long countByTenantIgnoreCaseAndOriginalFileName(String tenant, String originalFileName);

    /**
     * Find by tenant ignore case and original file name and check cancel false and version optional.
     *
     * @param tenant           the tenant
     * @param originalFileName the origin file name
     * @param version          the version
     * @return the optional
     */
    Optional<LinkedFile> findByTenantIgnoreCaseAndOriginalFileNameAndVersionOrderByCreateDateDesc(String tenant /*senderTenant*/, String originalFileName, Long version);

    @Query(value = "SELECT lf.* FROM " + SchemaTableConstantName.T_LINKED_FILE + " lf "
            + "WHERE LOWER(lf." + SchemaColumnConstantName.C_TENANT + ") = LOWER(:tenant) "
            + "AND EXISTS (SELECT 1 FROM unnest(string_to_array(:tags, ',')) AS terms(term) "
            + "WHERE TRIM(term) <> '' "
            + "AND POSITION(LOWER(TRIM(term)) IN LOWER(CONCAT(COALESCE(CAST(lf."
            + ComSchemaColumnConstantName.C_TAG + " AS text), ''), ' ', COALESCE(lf."
            + ComSchemaColumnConstantName.C_TYPE + ", ''), ' ', COALESCE(lf."
            + ComSchemaColumnConstantName.C_EXTENSION + ", ''), ' ', COALESCE(lf."
            + SchemaColumnConstantName.C_CATEGORY + ", '')))) > 0) "
            + "ORDER BY lf." + ComSchemaColumnConstantName.C_CREATE_DATE
            + " DESC, lf." + SchemaColumnConstantName.C_ID + " DESC",
            nativeQuery = true)
    List<LinkedFile> searchByTagTerms(@Param("tenant") String tenant, @Param("tags") String tags);

    /**
     * Find by tenant ignore case and category in and check cancel false list.
     *
     * @param tenant        the tenant
     * @param categoryNames the categories
     * @return the list
     */
    List<LinkedFile> findByTenantIgnoreCaseAndFileCategoryIn(String tenant, List<String> categoryNames);

    Page<LinkedFile> findByTenantIgnoreCaseAndFileCategoryIn(
            String tenant, List<String> categoryNames, Pageable pageable);

    @Query(value = "SELECT lf.* FROM " + SchemaTableConstantName.T_LINKED_FILE + " lf "
            + "WHERE LOWER(lf." + SchemaColumnConstantName.C_TENANT + ") = LOWER(:tenant) "
            + "AND (:category IS NULL OR lf." + SchemaColumnConstantName.C_CATEGORY + " = :category) "
            + "AND (:query IS NULL OR POSITION(LOWER(:query) IN LOWER(lf."
            + ComSchemaColumnConstantName.C_ORIGINAL_FILE_NAME + ")) > 0 OR POSITION(LOWER(:query) IN LOWER(lf."
            + ComSchemaColumnConstantName.C_CODE + ")) > 0) "
            + "AND (:tags IS NULL OR EXISTS ("
            + "SELECT 1 FROM unnest(string_to_array(:tags, ',')) AS terms(term) "
            + "WHERE TRIM(term) <> '' "
            + "AND POSITION(LOWER(TRIM(term)) IN LOWER(CONCAT(COALESCE(CAST(lf."
            + ComSchemaColumnConstantName.C_TAG + " AS text), ''), ' ', COALESCE(lf."
            + ComSchemaColumnConstantName.C_TYPE + ", ''), ' ', COALESCE(lf."
            + ComSchemaColumnConstantName.C_EXTENSION + ", ''), ' ', COALESCE(lf."
            + SchemaColumnConstantName.C_CATEGORY + ", '')))) > 0)) "
            + "ORDER BY lf." + ComSchemaColumnConstantName.C_CREATE_DATE
            + " DESC, lf." + SchemaColumnConstantName.C_ID + " DESC",
            countQuery = "SELECT COUNT(*) FROM " + SchemaTableConstantName.T_LINKED_FILE + " lf "
                    + "WHERE LOWER(lf." + SchemaColumnConstantName.C_TENANT + ") = LOWER(:tenant) "
                    + "AND (:category IS NULL OR lf." + SchemaColumnConstantName.C_CATEGORY + " = :category) "
                    + "AND (:query IS NULL OR POSITION(LOWER(:query) IN LOWER(lf."
                    + ComSchemaColumnConstantName.C_ORIGINAL_FILE_NAME + ")) > 0 OR POSITION(LOWER(:query) IN LOWER(lf."
                    + ComSchemaColumnConstantName.C_CODE + ")) > 0) "
                    + "AND (:tags IS NULL OR EXISTS ("
                    + "SELECT 1 FROM unnest(string_to_array(:tags, ',')) AS terms(term) "
                    + "WHERE TRIM(term) <> '' "
                    + "AND POSITION(LOWER(TRIM(term)) IN LOWER(CONCAT(COALESCE(CAST(lf."
                    + ComSchemaColumnConstantName.C_TAG + " AS text), ''), ' ', COALESCE(lf."
                    + ComSchemaColumnConstantName.C_TYPE + ", ''), ' ', COALESCE(lf."
                    + ComSchemaColumnConstantName.C_EXTENSION + ", ''), ' ', COALESCE(lf."
                    + SchemaColumnConstantName.C_CATEGORY + ", '')))) > 0))",
            nativeQuery = true)
    Page<LinkedFile> searchPage(@Param("tenant") String tenant,
                                @Param("query") String query,
                                @Param("tags") String tags,
                                @Param("category") String category,
                                Pageable pageable);
}
