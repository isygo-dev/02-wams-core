package eu.isygoit.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.util.List;

/**
 * Admin flag and authorities of an account, as stored by the identity service.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@SuperBuilder
public class AccountClaimsDto {

    private Boolean isAdmin;
    private List<String> authorities;
}
