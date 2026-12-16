package eu.isygoit.dto.data;

import eu.isygoit.annotation.ExcludeOnResponse;
import eu.isygoit.dto.extendable.AuditableIdAssignableDto;
import eu.isygoit.enums.IEnumToken;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.util.List;


/**
 * The type Token config dto.
 */
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
public class TokenConfigDto extends AuditableIdAssignableDto<Long> {

    private Long id;
    private String tenant;
    private String code;
    private IEnumToken.Types tokenType;
    private String issuer;
    private List<String> audience;
    private String signatureAlgorithm;
    private Integer lifeTimeInMs;
    private String kmsKeyId;

    @ExcludeOnResponse
    @lombok.ToString.Exclude
    private String secretKey;
    @ExcludeOnResponse
    private String publicKey;
}
